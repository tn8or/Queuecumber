// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import { DurableObject } from "cloudflare:workers";
import {
  EXPIRY_SLACK_MS,
  INLINE_FILE_BYTES,
  INLINE_TOTAL_BYTES,
  MAX_GROUP_BYTES,
  MAX_GROUP_FILES,
  UNUSED_AFTER_MS,
} from "./limits";

export interface ListedFile {
  name: string;
  size: number;
  /** The contents, for small files newer than the cursor the app sent. */
  data?: Uint8Array;
}

export interface Listing {
  files: ListedFile[];
  /** Sent back with the next list, so only newer contents come along. */
  cursor: number;
}

export type PutResult = "created" | "same" | "exists" | "noGroup" | "full";

/**
 * One group of devices: a folder of files it can't read. A group exists
 * from its first file (the marker) until its data is deleted, by a device
 * or because nobody used it for a year.
 *
 * Nothing is written for a group that doesn't exist, so asking about a
 * made-up group leaves no trace.
 */
export class Group extends DurableObject<Env> {
  private readonly sql = this.ctx.storage.sql;

  private exists(): boolean {
    return this.sql.exec("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'file'").toArray().length > 0;
  }

  private create(): void {
    // AUTOINCREMENT: a number is never used again, so a cursor can't skip a new file.
    this.sql.exec(`CREATE TABLE file (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      name TEXT NOT NULL UNIQUE,
      size INTEGER NOT NULL,
      data BLOB NOT NULL
    )`);
    // Kept up to date with every change, so a write needn't add up every file.
    this.sql.exec("CREATE TABLE total (files INTEGER NOT NULL, bytes INTEGER NOT NULL)");
    this.sql.exec("INSERT INTO total VALUES (0, 0)");
  }

  /** Moves the deletion date on, at most once a day. */
  private async used(): Promise<void> {
    const due = Date.now() + UNUSED_AFTER_MS;
    const set = await this.ctx.storage.getAlarm();
    if (set === null || due - set > EXPIRY_SLACK_MS) await this.ctx.storage.setAlarm(due);
  }

  async list(after: number): Promise<Listing> {
    if (!this.exists()) return { files: [], cursor: 0 };
    await this.used();
    const files: ListedFile[] = [];
    let cursor = 0;
    let room = INLINE_TOTAL_BYTES;
    for (const row of this.sql.exec<{ id: number; name: string; size: number }>("SELECT id, name, size FROM file ORDER BY id")) {
      cursor = row.id;
      const file: ListedFile = { name: row.name, size: row.size };
      if (row.id > after && row.size <= INLINE_FILE_BYTES && row.size <= room) {
        file.data = this.read(row.name);
        room -= row.size;
      }
      files.push(file);
    }
    return { files, cursor };
  }

  async get(name: string): Promise<Uint8Array | null> {
    if (!this.exists()) return null;
    await this.used();
    return this.read(name) ?? null;
  }

  private read(name: string): Uint8Array | undefined {
    const row = this.sql.exec<{ data: ArrayBuffer }>("SELECT data FROM file WHERE name = ?", name).toArray()[0];
    return row && new Uint8Array(row.data);
  }

  /**
   * Files never change once written. The same file again is fine: it's an
   * app that didn't hear the answer the first time.
   */
  async put(name: string, data: Uint8Array, mayCreate: boolean): Promise<PutResult> {
    const result = this.ctx.storage.transactionSync((): PutResult => {
      if (!this.exists()) {
        if (!mayCreate) return "noGroup";
        this.create();
      }
      const existing = this.read(name);
      if (existing) return equal(existing, data) ? "same" : "exists";
      const total = this.sql.exec<{ files: number; bytes: number }>("SELECT files, bytes FROM total").one();
      if (total.files >= MAX_GROUP_FILES || total.bytes + data.byteLength > MAX_GROUP_BYTES) return "full";
      this.sql.exec("INSERT INTO file (name, size, data) VALUES (?, ?, ?)", name, data.byteLength, data);
      this.sql.exec("UPDATE total SET files = files + 1, bytes = bytes + ?", data.byteLength);
      return "created";
    });
    if (result !== "noGroup") await this.used();
    return result;
  }

  async remove(name: string): Promise<void> {
    if (!this.exists()) return;
    this.ctx.storage.transactionSync(() => {
      const row = this.sql.exec<{ size: number }>("SELECT size FROM file WHERE name = ?", name).toArray()[0];
      if (!row) return;
      this.sql.exec("DELETE FROM file WHERE name = ?", name);
      this.sql.exec("UPDATE total SET files = files - 1, bytes = bytes - ?", row.size);
    });
    await this.used();
  }

  /** Deletes the group and all it holds, deletion date included. */
  async removeAll(): Promise<void> {
    await this.ctx.storage.deleteAlarm();
    await this.ctx.storage.deleteAll();
  }

  override async alarm(): Promise<void> {
    await this.removeAll();
  }
}

export function equal(a: Uint8Array, b: Uint8Array): boolean {
  return a.byteLength === b.byteLength && a.every((byte, i) => byte === b[i]);
}
