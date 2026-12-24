# Queuecumber sync server

Lets devices follow each other without an account: an iPhone and an Android phone, for example. It stores files it can't read. **It isn't in use yet**: no released app talks to it.

- A device makes a random secret and shows it as a QR code or a code to type. Every device that has it belongs to the group.
- Apps encrypt everything with a key made from that secret. The key never leaves the devices.
- The server sees a group id, file names (which hold random device ids and a sequence number), sizes and times.

It's a [Cloudflare Worker](https://developers.cloudflare.com/workers/) with one [Durable Object](https://developers.cloudflare.com/durable-objects/) per group, stored in the EU.

## Keys

From the group's 32-byte secret, with HKDF-SHA256, an empty salt and 32 bytes out:

| Info | Used for |
|---|---|
| `queuecumber-sync/1/encryption` | AES-256-GCM key for every file. Never sent. |
| `queuecumber-sync/1/access` | The access token, sent as 64 lower-case hex digits. |

The group's id is the SHA-256 of the token's hex text. The server works it out for each request and never stores the token, so what it stores lets nobody in.

## API

Every request carries `Authorization: Bearer <access token>`. Errors are `{"error": "<word>"}`.

| Request | Answer |
|---|---|
| `GET /v1/files?after=<cursor>` | `{"cursor": 12, "files": [{"name", "size", "data"?}]}`, oldest first. `data` (base64) comes along for small files newer than `after`. A group that doesn't exist has no files. |
| `GET /v1/files/<name>` | The contents, or 404. |
| `PUT /v1/files/<name>` | 201 when stored, 200 when the same file was already there, 409 when another one was. |
| `DELETE /v1/files/<name>` | 204, also when there was none. |
| `DELETE /v1/files` | 204. Deletes the group for every device. |

Names look like `c-<device>-<sequence>.qcsync`. A group starts with its marker, `k-<id>.qcsync`. Any other file for a group that doesn't exist gets 410, so a device that was still writing can't bring a deleted group back.

Limits ([`src/limits.ts`](src/limits.ts), `wrangler.jsonc`): 1 MB a file (413), 50 MB and 2000 files a group (507), 300 requests a minute for a group and 10 new groups a minute from one network (429). A group nobody uses for a year is deleted.

## What is kept about people

Request logs and traces are off in `wrangler.jsonc`. The IP address is only used as the key of Cloudflare's in-memory rate limit for new groups; the code never stores it.

## Working on it

```sh
npm ci
npm test
npm run typecheck
npm run dev      # a local server, with local storage
```

Tests run in Cloudflare's own runtime, on your machine. The local runtime can't keep data in a chosen region, so tests and `npm run dev` set `JURISDICTION` to `none`.

## Deploying

Only by the maintainer, and not done yet. `npx wrangler deploy` needs a Cloudflare login and an address: add `"routes": [{ "pattern": "sync.queuecumber.dk", "custom_domain": true }]` to `wrangler.jsonc`. The privacy policy has to describe the server before an app that uses it is released.
