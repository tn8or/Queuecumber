---
layout: page
title: Translating Queuecumber
permalink: /localization.html
description: "How to add or change texts in Queuecumber and translate the app, which is in English and Danish."
---
<!-- This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/. -->

The app is written in English and translated into Danish. All texts of the
iPhone, iPad, CarPlay and Apple TV apps are in one String Catalog,
`Queuecumber/Resources/Localizable.xcstrings`, shared by both app targets.

## Adding or changing a text

- In SwiftUI, a string literal (`Text("Up Next")`, `Button("Play")`) is
  localizable as it is. Anywhere else, use `String(localized:)` or a
  `LocalizedStringResource`, and for a computed label return
  `LocalizedStringKey`, not `String`.
- Open the catalog in Xcode after building: new texts show up there. Give each
  one a Danish translation. Where a number can be 1, add plural variants
  ("Vary by Plural").
- Names stay as they are: Queuecumber, Apple Podcasts, Podcast Index, iCloud.

## How it is checked

- CI (`ci/check-localizations.py`) reads the strings the build extracted and
  fails when one has no Danish translation, or when a translation's
  placeholders (`%@`, `%lld`) don't match.
- `DanishUITests` runs the app in Danish and saves screenshots of the main
  screens in the CI log.

## Words used in Danish

| English | Danish |
| --- | --- |
| Up Next | Næste |
| Latest | Nyeste |
| Library | Bibliotek |
| Profile | Profil |
| topic | emne |
| series (a podcast you subscribe to) | serie |
| episode | episode |
| Play Next / Play Last | Afspil næste / Afspil sidst |
| Unsubscribe | Afmeld |
| sleep timer | sleep-timer |
| Sync with iCloud | Synkroniser med iCloud |
| Topics / Suggestions | Emner / Forslag |
