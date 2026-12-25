// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

const DAY = 24 * 60 * 60 * 1000;

/** One file. Apps split bigger copies; Cloudflare's own limit is 8 MB a row (2 MB in older runtimes). */
export const MAX_FILE_BYTES = 1024 * 1024;

/** Everything a group stores, so the server isn't free storage. */
export const MAX_GROUP_BYTES = 50 * 1024 * 1024;

export const MAX_GROUP_FILES = 2000;

/** New files up to this size come along in the list, which saves a request for each. */
export const INLINE_FILE_BYTES = 32 * 1024;

/** All the contents in one list. */
export const INLINE_TOTAL_BYTES = 512 * 1024;

/** What one device hands another to let it into the group: a key and a sealed secret, well under this. */
export const MAX_PAIRING_BYTES = 512;

/** How long it waits to be picked up. */
export const PAIRING_MS = 10 * 60 * 1000;

/** A group nobody has used for this long is deleted. */
export const UNUSED_AFTER_MS = 365 * DAY;

/** How far the deletion date may lag behind, so that not every request writes to storage. */
export const EXPIRY_SLACK_MS = DAY;
