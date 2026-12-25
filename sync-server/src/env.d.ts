// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

/** What wrangler.jsonc binds. */
interface Env {
  JURISDICTION: "eu" | "none";
  GROUPS: DurableObjectNamespace<import("./group").Group>;
  GROUP_REQUESTS: RateLimit;
  NEW_GROUPS: RateLimit;
}

declare namespace Cloudflare {
  interface Env extends globalThis.Env {}
  interface GlobalProps {
    mainModule: typeof import("./index");
  }
}
