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

## Devices without a camera

An Apple TV can't scan a code, so it shows one, and a phone that is in the group scans it. The code holds a one-time public key, not the group's secret, so a photo of the screen lets nobody read the group.

1. The TV makes a P-256 key pair, shows the public key as a QR code, and asks for `/v1/pairings/<id>` every few seconds. The id is 32 bytes from HKDF-SHA256 of the public key (64 bytes, x and y), info `queuecumber-sync/1/pairing/id`, as hex.
2. The phone makes its own one-time key pair and seals the group's secret with AES-256-GCM. The key is HKDF-SHA256 of the ECDH shared secret, with the TV's and then the phone's public key as salt, info `queuecumber-sync/1/pairing/key`. It leaves its public key followed by the sealed secret (nonce, ciphertext, tag).
3. The TV opens it and is in the group.

The server sees neither the secret nor the TV's public key, so it can't open a message or make one up. A message is deleted after 10 minutes. Someone who sees the screen meanwhile could put the TV in a group of their own, so only show the code while connecting.

## API

Every request to `/v1/files` carries `Authorization: Bearer <access token>`. Errors are `{"error": "<word>"}`.

| Request | Answer |
|---|---|
| `GET /v1/files?after=<cursor>` | `{"cursor": 12, "files": [{"name", "size", "data"?}]}`, oldest first. `data` (base64) comes along for small files newer than `after`. A group that doesn't exist has no files. |
| `GET /v1/files/<name>` | The contents, or 404. |
| `PUT /v1/files/<name>` | 201 when stored, 200 when the same file was already there, 409 when another one was. |
| `DELETE /v1/files/<name>` | 204, also when there was none. |
| `DELETE /v1/files` | 204. Deletes the group for every device. |
| `PUT /v1/pairings/<id>` | 201 when left, 200 when the same message was already there, 409 when another one was. No token. |
| `GET /v1/pairings/<id>` | The message, or 404. No token. |

Names look like `c-<device>-<sequence>.qcsync`. A group starts with its marker, `k-<id>.qcsync`. Any other file for a group that doesn't exist gets 410, so a device that was still writing can't bring a deleted group back.

Limits ([`src/limits.ts`](src/limits.ts), `wrangler.jsonc`): 1 MB a file (413), 50 MB and 2000 files a group (507), 300 requests a minute for a group and 10 new groups and 10 pairings a minute from one network (429). A pairing message is at most 512 bytes (413). A group nobody uses for a year is deleted.

## What is kept about people

Request logs and traces are off in `wrangler.jsonc`. The IP address is only used as the key of Cloudflare's in-memory rate limit for new groups and pairings; the code never stores it.

## Working on it

```sh
npm ci
npm test
npm run typecheck
npm run dev      # a local server, with local storage
```

Tests run in Cloudflare's own runtime, on your machine. The local runtime can't keep data in a chosen region, so tests and `npm run dev` set `JURISDICTION` to `none`.

## Deploying

Only by the maintainer, and not done yet: `npm ci`, then `npx wrangler deploy`, which asks for a Cloudflare login. It makes the address `sync.queuecumber.dk` itself. The privacy policy has to describe the server before an app that uses it is released.
