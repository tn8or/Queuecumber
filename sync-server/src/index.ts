// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import type { Group } from "./group";
import { MAX_FILE_BYTES, MAX_PAIRING_BYTES } from "./limits";
import type { Pairing } from "./pairing";

export { Group } from "./group";
export { Pairing } from "./pairing";

/** `k-…` marks a group, `c-…` holds changes and `s-…` a full copy. The server only cares about the marker. */
const FILE_NAME = /^[a-z]-[0-9a-f-]{1,80}\.qcsync$/;
const MARKER = /^k-/;
const FILES = "/v1/files";
const PAIRINGS = "/v1/pairings/";

/**
 * The sync server: folders of encrypted files, one for each group of
 * devices (README.md). There are no accounts. A device shows an access
 * token made from the group's secret, and the group's id is the hash of
 * that token, so the server stores nothing that would let anyone in.
 */
export default {
  async fetch(request, env): Promise<Response> {
    try {
      return await handle(request, env);
    } catch {
      // Without details: neither the app nor a log should get any.
      return answer(500, "error");
    }
  },
} satisfies ExportedHandler<Env>;

async function handle(request: Request, env: Env): Promise<Response> {
  const url = new URL(request.url);
  if (url.pathname.startsWith(PAIRINGS)) return pair(url.pathname.slice(PAIRINGS.length), request, env);
  if (url.pathname !== FILES && !url.pathname.startsWith(`${FILES}/`)) return answer(404, "notFound");

  const id = await groupId(request);
  if (!id) return answer(401, "token");
  if (!(await env.GROUP_REQUESTS.limit({ key: id })).success) return answer(429, "slowDown");
  const group = groups(env).getByName(id);

  if (url.pathname === FILES) {
    switch (request.method) {
      case "GET":
        return list(group, url);
      case "DELETE":
        await group.removeAll();
        return new Response(null, { status: 204 });
      default:
        return answer(405, "method");
    }
  }

  const name = url.pathname.slice(FILES.length + 1);
  if (!FILE_NAME.test(name)) return answer(400, "name");
  switch (request.method) {
    case "GET": {
      const data = await group.get(name);
      return data ? new Response(data, { headers: BINARY }) : answer(404, "notFound");
    }
    case "PUT":
      return put(group, name, request, env);
    case "DELETE":
      await group.remove(name);
      return new Response(null, { status: 204 });
    default:
      return answer(405, "method");
  }
}

/** The groups, kept in the EU. The local runtime has no such places: "none" is for tests and `npm run dev`. */
export function groups(env: Env): DurableObjectNamespace<Group> {
  return env.JURISDICTION === "none" ? env.GROUPS : env.GROUPS.jurisdiction(env.JURISDICTION);
}

export function pairings(env: Env): DurableObjectNamespace<Pairing> {
  return env.JURISDICTION === "none" ? env.PAIRINGS : env.PAIRINGS.jurisdiction(env.JURISDICTION);
}

/**
 * A device without a camera (Apple TV) shows a one-time public key and
 * waits here for the group's secret, sealed to that key. There is no
 * token: the id is a hash of the key, so only who saw the screen knows it,
 * and only the device itself can open the message.
 */
async function pair(id: string, request: Request, env: Env): Promise<Response> {
  if (!/^[0-9a-f]{64}$/.test(id)) return answer(400, "id");
  const pairing = pairings(env).getByName(id);
  switch (request.method) {
    case "GET": {
      if (!(await env.GROUP_REQUESTS.limit({ key: id })).success) return answer(429, "slowDown");
      const message = await pairing.read();
      return message ? new Response(message, { headers: BINARY }) : answer(404, "notFound");
    }
    case "PUT": {
      if (!(await env.NEW_PAIRINGS.limit({ key: network(request) })).success) return answer(429, "slowDown");
      const message = await body(request, MAX_PAIRING_BYTES);
      if (!message) return answer(413, "tooBig");
      if (message.byteLength === 0) return answer(400, "empty");
      const result = await pairing.leave(message);
      if (result === "exists") return answer(409, "exists");
      return new Response(null, { status: result === "created" ? 201 : 200, headers: PRIVATE });
    }
    default:
      return answer(405, "method");
  }
}

async function list(group: DurableObjectStub<Group>, url: URL): Promise<Response> {
  const after = Number(url.searchParams.get("after") ?? "0");
  if (!Number.isSafeInteger(after) || after < 0) return answer(400, "after");
  const { files, cursor } = await group.list(after);
  return Response.json(
    { cursor, files: files.map(({ name, size, data }) => ({ name, size, data: data && base64(data) })) },
    { headers: PRIVATE },
  );
}

async function put(group: DurableObjectStub<Group>, name: string, request: Request, env: Env): Promise<Response> {
  const data = await body(request, MAX_FILE_BYTES);
  if (!data) return answer(413, "tooBig");
  if (data.byteLength === 0) return answer(400, "empty");

  let result = await group.put(name, data, false);
  if (result === "noGroup") {
    // Only a marker starts a group. A device still writing to one that was
    // just deleted would otherwise bring it back.
    if (!MARKER.test(name)) return answer(410, "gone");
    if (!(await env.NEW_GROUPS.limit({ key: network(request) })).success) return answer(429, "slowDown");
    result = await group.put(name, data, true);
  }
  switch (result) {
    case "created":
      return new Response(null, { status: 201, headers: PRIVATE });
    case "same":
      return new Response(null, { status: 200, headers: PRIVATE });
    case "exists":
      return answer(409, "exists");
    default:
      return answer(507, "full");
  }
}

/** The body, or null once it's bigger than `max`; stops reading there. */
async function body(request: Request, max: number): Promise<Uint8Array | null> {
  if (Number(request.headers.get("Content-Length") ?? "0") > max) return null;
  const parts: Uint8Array[] = [];
  let size = 0;
  for await (const part of request.body ?? []) {
    size += part.byteLength;
    if (size > max) return null;
    parts.push(part);
  }
  const all = new Uint8Array(size);
  let at = 0;
  for (const part of parts) {
    all.set(part, at);
    at += part.byteLength;
  }
  return all;
}

/** SHA-256 of the access token as hex, or null without a well-formed token (32 bytes as hex). */
async function groupId(request: Request): Promise<string | null> {
  const token = /^Bearer ([0-9a-f]{64})$/.exec(request.headers.get("Authorization") ?? "")?.[1];
  if (!token) return null;
  const hash = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(token));
  return Array.from(new Uint8Array(hash), (byte) => byte.toString(16).padStart(2, "0")).join("");
}

/** Who makes new groups, for the rate limit only: the IPv4 address, or the IPv6 network (a home has a whole /64). */
export function network(request: Request): string {
  const address = request.headers.get("CF-Connecting-IP") ?? "unknown";
  if (!address.includes(":")) return address;
  const [head = "", tail] = address.split("::");
  const groups = head.split(":").filter(Boolean);
  if (tail !== undefined) {
    const rest = tail.split(":").filter(Boolean);
    while (groups.length + rest.length < 8) groups.push("0");
    groups.push(...rest);
  }
  return groups.slice(0, 4).join(":");
}

function base64(data: Uint8Array): string {
  let text = "";
  for (let i = 0; i < data.length; i += 0x8000) text += String.fromCharCode(...data.subarray(i, i + 0x8000));
  return btoa(text);
}

const PRIVATE = { "Cache-Control": "no-store" };
const BINARY = { ...PRIVATE, "Content-Type": "application/octet-stream" };

function answer(status: number, error: string): Response {
  return Response.json({ error }, { status, headers: PRIVATE });
}
