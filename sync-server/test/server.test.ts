// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import { runDurableObjectAlarm, runInDurableObject } from "cloudflare:test";
import { env, exports } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { groups, network, pairings } from "../src/index";
import { INLINE_FILE_BYTES, MAX_FILE_BYTES, MAX_GROUP_BYTES, MAX_PAIRING_BYTES, PAIRING_MS, UNUSED_AFTER_MS } from "../src/limits";

const MARKER = "k-11111111-1111-4111-8111-111111111111.qcsync";
const change = (seq: number) => `c-22222222-2222-4222-8222-222222222222-${String(seq).padStart(12, "0")}.qcsync`;
const bytes = (...values: number[]) => new Uint8Array(values);

interface Listed {
  cursor: number;
  files: { name: string; size: number; data?: string }[];
}

/** One group's devices, each test with its own token and network. */
class Client {
  readonly token = hex(crypto.getRandomValues(new Uint8Array(32)));
  address = `test-${crypto.randomUUID()}`;

  send(method: string, path = "", body?: Uint8Array) {
    return exports.default.fetch(
      new Request(`https://sync.test/v1/files${path}`, {
        method,
        body,
        headers: { Authorization: `Bearer ${this.token}`, "CF-Connecting-IP": this.address },
      }),
    );
  }
  async put(name: string, body: Uint8Array) {
    return (await this.send("PUT", `/${name}`, body)).status;
  }
  async list(after = 0) {
    return (await this.send("GET", `?after=${after}`)).json<Listed>();
  }
  async stub() {
    const hash = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(this.token));
    return groups(env).getByName(hex(new Uint8Array(hash)));
  }
}

function hex(data: Uint8Array) {
  return Array.from(data, (b) => b.toString(16).padStart(2, "0")).join("");
}

async function group() {
  const client = new Client();
  expect(await client.put(MARKER, bytes(1))).toBe(201);
  return client;
}

describe("files", () => {
  it("stores, lists, reads and deletes", async () => {
    const client = await group();
    expect(await client.put(change(1), bytes(1, 2, 255))).toBe(201);

    const listed = await client.list();
    expect(listed.files).toEqual([
      { name: MARKER, size: 1, data: btoa("\x01") },
      { name: change(1), size: 3, data: btoa("\x01\x02\xff") },
    ]);
    const read = await client.send("GET", `/${change(1)}`);
    expect(new Uint8Array(await read.arrayBuffer())).toEqual(bytes(1, 2, 255));
    expect(read.headers.get("Cache-Control")).toBe("no-store");

    expect((await client.send("DELETE", `/${change(1)}`)).status).toBe(204);
    expect((await client.send("GET", `/${change(1)}`)).status).toBe(404);
    expect((await client.list()).files.map((f) => f.name)).toEqual([MARKER]);
  });

  it("sends contents only for files after the cursor", async () => {
    const client = await group();
    const { cursor } = await client.list();
    await client.put(change(1), bytes(7));
    const { files } = await client.list(cursor);
    expect(files.map((f) => f.data)).toEqual([undefined, btoa("\x07")]);
  });

  it("never gives a new file an old cursor", async () => {
    const client = await group();
    await client.put(change(1), bytes(1));
    const { cursor } = await client.list();
    await client.send("DELETE", `/${change(1)}`);
    await client.put(change(2), bytes(2));
    expect((await client.list(cursor)).files.at(-1)?.data).toBe(btoa("\x02"));
  });

  it("leaves big files out of the list's contents", async () => {
    const client = await group();
    await client.put(change(1), new Uint8Array(INLINE_FILE_BYTES + 1));
    expect((await client.list()).files[1]).toEqual({ name: change(1), size: INLINE_FILE_BYTES + 1 });
  });

  it("takes the same file twice, but never changes one", async () => {
    const client = await group();
    expect(await client.put(change(1), bytes(1))).toBe(201);
    expect(await client.put(change(1), bytes(1))).toBe(200);
    expect(await client.put(change(1), bytes(2))).toBe(409);
  });

  it("refuses odd names, empty files and unknown addresses", async () => {
    const client = await group();
    expect(await client.put("notes.txt", bytes(1))).toBe(400);
    expect(await client.put("c-..%2Fx.qcsync", bytes(1))).toBe(400);
    expect(await client.put(change(1), new Uint8Array())).toBe(400);
    expect((await client.send("GET", "?after=-1")).status).toBe(400);
    expect((await client.send("POST")).status).toBe(405);
    expect((await exports.default.fetch("https://sync.test/")).status).toBe(404);
  });
});

describe("access", () => {
  it("needs a well-formed token", async () => {
    for (const header of [undefined, "Bearer abc", `Basic ${"a".repeat(64)}`]) {
      const answer = await exports.default.fetch("https://sync.test/v1/files", {
        headers: header ? { Authorization: header } : {},
      });
      expect(answer.status).toBe(401);
    }
  });

  it("keeps groups apart", async () => {
    const mine = await group();
    const other = await group();
    await mine.put(change(1), bytes(1));
    expect((await other.send("GET", `/${change(1)}`)).status).toBe(404);
    await other.send("DELETE");
    expect((await mine.list()).files).toHaveLength(2);
  });

  it("doesn't store the token", async () => {
    const client = await group();
    await runInDurableObject(await client.stub(), (_, state) => {
      const tables = state.storage.sql.exec<{ name: string }>("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE '\\_cf%' ESCAPE '\\' AND name NOT LIKE 'sqlite%'");
      expect(tables.toArray().map((t) => t.name).sort()).toEqual(["file", "total"]);
    });
  });
});

describe("a group's life", () => {
  it("stores nothing for a group that doesn't exist", async () => {
    const client = new Client();
    expect(await client.list()).toEqual({ cursor: 0, files: [] });
    expect((await client.send("GET", `/${MARKER}`)).status).toBe(404);
    expect((await client.send("DELETE", `/${MARKER}`)).status).toBe(204);
    await runInDurableObject(await client.stub(), async (_, state) => {
      expect(state.storage.sql.exec("SELECT 1 FROM sqlite_master WHERE name = 'file'").toArray()).toEqual([]);
      expect(await state.storage.getAlarm()).toBeNull();
    });
  });

  it("starts with a marker, so a deleted group isn't brought back by a late change", async () => {
    const client = await group();
    expect((await client.send("DELETE")).status).toBe(204);
    expect((await client.list()).files).toEqual([]);
    expect(await client.put(change(1), bytes(1))).toBe(410);
    expect((await client.list()).files).toEqual([]);
    expect(await client.put(MARKER, bytes(1))).toBe(201);
  });

  it("is deleted when nobody has used it for a year", async () => {
    const client = await group();
    const stub = await client.stub();
    await runInDurableObject(stub, async (_, state) => {
      const left = (await state.storage.getAlarm())! - Date.now();
      expect(Math.abs(left - UNUSED_AFTER_MS)).toBeLessThan(60_000);
    });
    expect(await runDurableObjectAlarm(stub)).toBe(true);
    expect((await client.list()).files).toEqual([]);
    expect(await runDurableObjectAlarm(stub)).toBe(false);
  });

  it("gets its year back when it's used, without writing each time", async () => {
    const client = await group();
    const stub = await client.stub();
    const set = (at: number) => runInDurableObject(stub, (_, state) => state.storage.setAlarm(at));
    const get = () => runInDurableObject(stub, (_, state) => state.storage.getAlarm());

    await set(Date.now() + 60_000_000);
    await client.list();
    expect(await get()).toBeGreaterThan(Date.now() + UNUSED_AFTER_MS - 60_000);

    const recent = Date.now() + UNUSED_AFTER_MS - 3_600_000;
    await set(recent);
    await client.list();
    expect(await get()).toBe(recent);
  });
});

describe("limits", () => {
  it("refuses a file that's too big, with or without a stated length", async () => {
    const client = await group();
    expect(await client.put(change(1), new Uint8Array(MAX_FILE_BYTES))).toBe(201);
    expect(await client.put(change(2), new Uint8Array(MAX_FILE_BYTES + 1))).toBe(413);
    const stream = new Response(new Uint8Array(MAX_FILE_BYTES + 1)).body!;
    const answer = await exports.default.fetch(
      new Request(`https://sync.test/v1/files/${change(3)}`, {
        method: "PUT",
        body: stream,
        headers: { Authorization: `Bearer ${client.token}` },
      }),
    );
    expect(answer.status).toBe(413);
  });

  it("refuses more once the group is full, until something is deleted", async () => {
    const client = await group();
    await client.put(change(1), new Uint8Array(100));
    await runInDurableObject(await client.stub(), (_, state) => {
      state.storage.sql.exec("UPDATE total SET bytes = ?", MAX_GROUP_BYTES - 5);
    });
    expect(await client.put(change(2), new Uint8Array(6))).toBe(507);
    expect(await client.put(change(2), new Uint8Array(5))).toBe(201);
    await client.send("DELETE", `/${change(1)}`);
    expect(await client.put(change(3), new Uint8Array(100))).toBe(201);
  });

  it("slows down a network that makes many groups, but not the groups it has", async () => {
    const first = await group();
    let refused = 0;
    for (let i = 0; i < 12; i++) {
      const client = new Client();
      client.address = first.address;
      if ((await client.put(MARKER, bytes(1))) === 429) refused++;
    }
    expect(refused).toBeGreaterThan(0);
    expect(await first.put(change(1), bytes(1))).toBe(201);
  });

  it("counts an IPv6 home as one network", () => {
    const from = (ip: string) => network(new Request("https://sync.test", { headers: { "CF-Connecting-IP": ip } }));
    expect(from("192.0.2.7")).toBe("192.0.2.7");
    expect(from("2001:db8:1:2:3:4:5:6")).toBe("2001:db8:1:2");
    expect(from("2001:db8:1:2::9")).toBe("2001:db8:1:2");
    expect(from("2001:db8::9")).toBe("2001:db8:0:0");
  });
});

describe("pairing", () => {
  const box = () => hex(crypto.getRandomValues(new Uint8Array(32)));
  const send = (method: string, id: string, body?: Uint8Array, address = `test-${crypto.randomUUID()}`) =>
    exports.default.fetch(
      new Request(`https://sync.test/v1/pairings/${id}`, { method, body, headers: { "CF-Connecting-IP": address } }),
    );

  it("hands a message on to the waiting device", async () => {
    const id = box();
    expect((await send("GET", id)).status).toBe(404);
    expect((await send("PUT", id, bytes(1, 2, 255))).status).toBe(201);
    const read = await send("GET", id);
    expect(new Uint8Array(await read.arrayBuffer())).toEqual(bytes(1, 2, 255));
    expect(read.headers.get("Cache-Control")).toBe("no-store");
  });

  it("keeps the first message", async () => {
    const id = box();
    await send("PUT", id, bytes(1));
    expect((await send("PUT", id, bytes(1))).status).toBe(200);
    expect((await send("PUT", id, bytes(2))).status).toBe(409);
    expect(new Uint8Array(await (await send("GET", id)).arrayBuffer())).toEqual(bytes(1));
  });

  it("deletes the message after ten minutes", async () => {
    const id = box();
    await send("PUT", id, bytes(1));
    const stub = pairings(env).getByName(id);
    const due = await runInDurableObject(stub, (_, state) => state.storage.getAlarm());
    expect(due! - Date.now()).toBeGreaterThan(PAIRING_MS - 60_000);
    expect(due! - Date.now()).toBeLessThanOrEqual(PAIRING_MS);
    expect(await runDurableObjectAlarm(stub)).toBe(true);
    expect((await send("GET", id)).status).toBe(404);
    expect(await runInDurableObject(stub, async (_, state) => (await state.storage.list()).size)).toBe(0);
  });

  it("leaves no trace of a question about nothing", async () => {
    const id = box();
    await send("GET", id);
    const stub = pairings(env).getByName(id);
    expect(await runInDurableObject(stub, async (_, state) => [(await state.storage.list()).size, await state.storage.getAlarm()])).toEqual([0, null]);
  });

  it("refuses what isn't a pairing", async () => {
    expect((await send("GET", "abc")).status).toBe(400);
    expect((await send("PUT", box(), new Uint8Array(0))).status).toBe(400);
    expect((await send("PUT", box(), new Uint8Array(MAX_PAIRING_BYTES + 1))).status).toBe(413);
    expect((await send("DELETE", box())).status).toBe(405);
  });

  it("limits new pairings from one network", async () => {
    const address = `test-${crypto.randomUUID()}`;
    const statuses = [];
    for (let i = 0; i < 11; i++) statuses.push((await send("PUT", box(), bytes(1), address)).status);
    expect(statuses.slice(0, 10)).toEqual(Array(10).fill(201));
    expect(statuses[10]).toBe(429);
  });
});
