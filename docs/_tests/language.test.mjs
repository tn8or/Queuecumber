// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

// Checks the automatic language choice in the built site:
//   SITE=_site node --test docs/_tests/language.test.mjs
// Jekyll leaves out folders starting with _, so this isn't published.

import assert from "node:assert/strict";
import { readFileSync, readdirSync } from "node:fs";
import { join } from "node:path";
import { test } from "node:test";
import vm from "node:vm";

const site = process.env.SITE ?? "_site";
const read = (page) => readFileSync(join(site, page), "utf8");
/** The language script in one of our own pages, or undefined. */
const script = (html) =>
  html
    .split("<script>")
    .slice(1)
    .map((rest) => rest.split("</script>")[0])
    .find((code) => code.includes("location.replace"));

/** Where the home page sends this browser, or null if it stays. */
function visit(navigator, { search = "", hash = "" } = {}) {
  let target = null;
  const location = { search, hash, replace: (url) => { target = url; } };
  vm.runInNewContext(script(read("index.html")), { navigator, location });
  return target;
}

test("a browser that prefers Danish gets the Danish home page", () => {
  assert.equal(visit({ languages: ["da-DK", "da", "en-US", "en"] }), "/da/");
  assert.equal(visit({ languages: ["da"] }), "/da/");
  assert.equal(visit({ languages: ["de-DE", "da", "en"] }), "/da/");
  assert.equal(visit({ language: "da-DK" }), "/da/");
});

test("everyone else stays on the English home page", () => {
  assert.equal(visit({ languages: ["en-US", "en"] }), null);
  assert.equal(visit({ languages: ["en-GB", "da"] }), null);
  assert.equal(visit({ languages: ["de-DE", "sv"] }), null);
  assert.equal(visit({ languages: ["dav"] }), null);
});

test("no language means English", () => {
  assert.equal(visit({}), null);
  assert.equal(visit({ languages: [], language: "" }), null);
});

test("English chosen by hand stays English", () => {
  assert.equal(visit({ languages: ["da"] }, { hash: "#en" }), null);
});

test("the rest of the address follows along", () => {
  assert.equal(visit({ languages: ["da"] }, { search: "?a=b", hash: "#c" }), "/da/?a=b#c");
});

test("only the English home page chooses", () => {
  const pages = readdirSync(site, { recursive: true }).filter((page) => page.endsWith(".html"));
  assert.ok(pages.includes("da/index.html") || pages.includes("da\\index.html"));
  assert.deepEqual(pages.filter((page) => script(read(page))), ["index.html"]);
});

test("links to the English home page say so", () => {
  const brand = (page) => read(page).match(/class="brand" href="([^"]*)"/)[1];
  const toggle = (page) => read(page).match(/class="lang-switch" href="([^"]*)"/)[1];
  assert.equal(toggle("da/index.html"), "/#en");
  assert.equal(toggle("index.html"), "/da/");
  assert.equal(toggle("da/guide.html"), "/guide.html");
  assert.equal(brand("index.html"), "/#en");
  assert.equal(brand("guide.html"), "/#en");
  assert.equal(brand("da/guide.html"), "/da/");
  // Shown to visitors in any language, so these let the home page choose.
  assert.equal(brand("404.html"), "/");
  assert.equal(brand("share/index.html"), "/");
});
