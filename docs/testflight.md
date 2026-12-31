---
layout: page
title: TestFlight builds
permalink: /testflight.html
description: "How official Queuecumber builds are archived, signed and uploaded to TestFlight and the App Store from GitHub Actions."
---
<!-- This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/. -->

How the official builds get to TestFlight. This is for the maintainer; forks use their own team and key.

## How it works

The **TestFlight** workflow (`.github/workflows/testflight.yml`) is started by hand from the Actions tab. It runs only from `main` and only on the project's own Mac. It:

0. waits, on a GitHub-hosted Linux runner, until CI has finished for the same commit (`ci/wait-for-ci.sh`), and stops if CI did not pass. So it can be started while CI is still running;
1. builds a Release archive with the build number `100 + run number`, so each upload is higher than the last. It archives unsigned, so no development certificate or profile is needed on the Mac;
2. puts the app's entitlements (`Queuecumber/Queuecumber.entitlements`: CarPlay audio, Siri and iCloud) back with an ad-hoc signature, since an unsigned archive carries none;
3. exports it locally with Xcode's cloud signing, using an App Store Connect API key, and checks (`ci/check-entitlements.sh`) that the signed app has every entitlement and its profile allows each one. A capability missing from the App ID stops the run here, before anything is uploaded;
4. signs it again and uploads it to App Store Connect (`ci/ExportOptions.plist`).

Builds can go to internal and external testers, and the same build can be submitted for App Store review. (Builds before version 1 were marked internal testing only, so none of those can be submitted.)

## One-time setup

1. **API key.** In App Store Connect: *Users and Access › Integrations › App Store Connect API › Team Keys*, generate a key named `Queuecumber CI` with the **Admin** role. (xcodebuild's cloud signing only works with Admin keys.) Download the `.p8` file (it can only be downloaded once) and note the **Key ID** and the **Issuer ID** above the list.
2. **Environment.** In the GitHub repository: *Settings › Environments › New environment* `testflight`. Under *Deployment branches and tags*, allow only `main`. Optionally add yourself as a required reviewer, so every upload waits for a click.
3. **Secrets** in that environment (not repository secrets, so no other workflow can read them):
   - `ASC_KEY_ID`: the Key ID;
   - `ASC_ISSUER_ID`: the Issuer ID;
   - `ASC_KEY_P8`: the whole contents of the `.p8` file, including the `BEGIN`/`END` lines;
   - `PODCASTINDEX_API_KEY` and `PODCASTINDEX_API_SECRET`: the app's [Podcast Index](https://api.podcastindex.org) key, for search. The workflow writes them into the built app; they're never in the repository.
4. **Capabilities.** Every entitlement in `Queuecumber/Queuecumber.entitlements` must be enabled on the App ID `dk.queuecumber.app` (*Certificates, Identifiers & Profiles › Identifiers*). Siri is the capability called *SiriKit* there. CarPlay audio is a managed capability: Apple has to grant it to the account first, then it can be switched on there.
5. **Internal testers.** In App Store Connect › the app › *TestFlight › Internal Testing*, create a group (e.g. `Team`), add yourself, and turn on *Automatic distribution* so new builds arrive without a click.

## The Apple TV app

The Apple TV app (`QueuecumberTV`) has the same bundle ID, so it's the same App Store Connect app with a second platform (universal purchase). Choose **Apple TV** or **both** when running the workflow; each app is archived, checked and uploaded on its own, one after the other. The TV app's entitlements are `QueuecumberTV/QueuecumberTV.entitlements` (iCloud and push, no CarPlay).

One-time: in App Store Connect, open the app and add the **tvOS** platform (*Add Platform* next to the iOS version), then add TV screenshots before any review. TestFlight builds don't need the screenshots. Its icon and Top Shelf images are made from the iPhone icon by `design/tv-icon.py`.

## Uploading a build

*Actions › TestFlight › Run workflow* on `main`. Choose the platform, and optionally write what's new or what to test. It may be started while CI on `main` is still running: it waits and then builds the commit CI tested. If CI fails or is cancelled (a newer commit reached `main`), the run stops without uploading. After the run, App Store Connect takes 10–30 minutes to process the build; then it appears in the TestFlight app.

Export compliance is answered in the app itself (`ITSAppUsesNonExemptEncryption = NO`: it only uses https), so builds don't stop at that question.

## Making a release

The same workflow makes a release in one go. Under **New version**, choose `patch` (1.0 → 1.0.1), `minor` (→ 1.1.0) or `major` (→ 2.0.0), or type an exact version. The run then:

1. works out the version from the `v*` tags (`ci/release-version.py`) and stops straight away if a typed version is lower than the current one;
2. builds and uploads it as above, with that version (`CFBundleShortVersionString`) and the usual build number;
3. once every upload has passed, tags the commit `v1.0.1` and publishes a GitHub release, *Queuecumber 1.0.1*: your notes, the build number, and the pull requests merged since the last version, Renovate's dependency updates left out (`ci/publish-release.sh`). If that step fails, *Re-run failed jobs* runs it again without uploading again; a release that's already there is left as it is.

With `none` (the default) it uploads a test build of the next patch version (1.0.2 after 1.0.1), with no tag or release. It can't use the current version, because Apple refuses more builds of a version once it's approved. A later `patch` release gets the same version with a higher build number.

For another build of the current version, for example to fix something Apple rejected, type that version. That makes a test build too, and works until Apple approves the version.

The version lives in the tags, not in the code: `MARKETING_VERSION` in `project.yml` is only for local builds, so nothing has to be committed to `main` for a new version. Version 1.0 (build 120, commit `76fe2f9`) predates the tags, so the first release counts its changes from that commit.

The workflow's token can only tag a commit whose workflow files are the same as `main`'s: tagging an older one would need the *workflows* permission, which a workflow token never has. So if a workflow file changed on `main` during the run, the release step fails with *Resource not accessible by integration*. Then make the release by hand: *Releases › Draft a new release*, tag `v1.0.2` on the built commit (in the run's summary).

Left to do by hand in App Store Connect: create the new version (iOS and tvOS), write its *What's New* text (the release notes are a start), choose the build and submit it for review.

## Signing on the Mac

The runner is a background service, so it can't unlock the login keychain or answer its prompts. The workflow uses a keychain of its own (`ci/signing-keychain.sh`): `~/Library/Keychains/queuecumber-ci.keychain-db`. It is created on the first run, with a random password in `~/.queuecumber-ci/keychain-password` that only the runner's user can read.

Xcode stores the certificates it creates in the default keychain. So while xcodebuild exports, this keychain is made the default; the user's own default and search list are saved to `~/.queuecumber-ci/original-keychains` first and put back straight after. If a run is interrupted before that, the next run puts them back before doing anything else. To put them back by hand, run `ci/signing-keychain.sh restore`. To start over, delete the keychain and the `~/.queuecumber-ci` folder.

## If a run fails
- **"Your account already has an Apple Development signing certificate for this machine, but its private key is not installed"**: an older version of the workflow archived with a development certificate. The archive no longer needs one; it is unsigned. A leftover certificate can be revoked under *Certificates, Identifiers & Profiles › Certificates* if it isn't the one your own Xcode uses.
- **"The provisioning profile doesn't allow com.apple.developer.carplay-audio"**: the capability isn't enabled on the App ID yet (see *Capabilities* above), or the profile was made before it was. Enable it and run again.
- **"User interaction is not allowed"**: a keychain needed a prompt. Check that `ci/signing-keychain.sh use` in the *Upload to TestFlight* step succeeded.

- **"No signing certificate" / "requires an Admin key"**: the key isn't Admin, or the secret is cut short. Re-create it as above.
- **"Cloud signing permission error"**: in *Users and Access*, check the key's role is Admin and that it's a Team key, not an individual key.
- **"Invalid Pre-Release Train" / "must contain a higher version"**: Apple has already approved the version being uploaded. Run again with `none`, a bump or a higher version.
- **Build number already used**: re-run the workflow; each run has a new number.

## Texts for TestFlight

Only needed for external testing (internal testers need none). Drafts:

**Beta app description**

> Queuecumber is a podcast player that builds your listening queue for you, on your iPhone, from what you actually listen to. No account, no analytics, no tracking.

**What to test** (first builds)

> Add your shows (paste feed addresses, or import an OPML file), let the queue fill up, and listen as you normally would. Things to watch:
> - Does Up Next put the episodes you'd want first?
> - Do episodes download in the background, on Wi-Fi, and play offline?
> - Lock screen, headphone and car controls.
> - Anything that feels slow, confusing or wrong.

**Feedback email:** t@tommyeriksen.dk
