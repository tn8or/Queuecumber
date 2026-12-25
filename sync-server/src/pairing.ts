// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import { DurableObject } from "cloudflare:workers";
import { equal } from "./group";
import { PAIRING_MS } from "./limits";

/** One message for one waiting device, which only that device can open (README.md). */
export class Pairing extends DurableObject<Env> {
  async read(): Promise<Uint8Array | null> {
    return (await this.ctx.storage.get<Uint8Array>("message")) ?? null;
  }

  /** The first message stays: a later one could only be from someone else. */
  async leave(message: Uint8Array): Promise<"created" | "same" | "exists"> {
    const existing = await this.read();
    if (existing) return equal(existing, message) ? "same" : "exists";
    // The date first, so a message can't stay without one.
    await this.ctx.storage.setAlarm(Date.now() + PAIRING_MS);
    await this.ctx.storage.put("message", message);
    return "created";
  }

  override async alarm(): Promise<void> {
    await this.ctx.storage.deleteAll();
  }
}
