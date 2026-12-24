---
layout: page
ref: privacy
lang: da
title: Privatlivspolitik
nav_title: Privatliv
permalink: /da/privacy.html
description: "Queuecumber indsamler ingen data om dig: ingen konto, ingen analyse, ingen sporing og ingen Queuecumber-server. Hvad bliver på din enhed, og hvad sendes hvorhen."
---
<!-- This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/. -->

*Senest opdateret 7. december 2026. Gælder Queuecumber version 1 og senere. Ved uoverensstemmelse gælder den [engelske udgave]({{ '/privacy.html' | relative_url }}).*

**Kort fortalt:** Queuecumber indsamler ingen data om dig. Der er ingen konto, ingen analyse, ingen sporing og ingen Queuecumber-server.

## Det, der bliver på din enhed

Dine abonnementer, lyttehistorik, afspilningspositioner, kø, downloads og indstillinger gemmes på din enhed. Udvikleren modtager dem aldrig.

Køen sorteres på din enhed ud fra din egen lyttehistorik. Intet om det, du lytter til, bliver sendt nogen steder hen for at gøre det. Historikken noterer, hvad du gjorde med hver episode, og i hvilken sammenhæng, fx hvor langt du var nået, tidspunktet på dagen, og om du lyttede på højttaleren, i hovedtelefoner eller i bilen, så sorteringen kan lære af det på din enhed.

**Episodernes emner** findes på din enhed ud fra hver episodes titel og shownoter, som seriens feed allerede har sendt. På enheder med Apple Intelligence gør Apples model på enheden det, ellers systemets indbyggede sproganalyse. Der bruges ikke lyd, og intet bliver sendt nogen steder hen for at finde dem. Slår du synkronisering til, deles navnene på emner, der går igen i mindst to episoder, du har afspillet, krypteret mellem dine egne enheder. Hvilke emner den enkelte episode har, bliver på enheden.

**På Apple TV** virker appen på samme måde, men streamer episoderne i stedet for at downloade dem. tvOS kan rydde en apps gemte data, når der mangler plads. Med iCloud-synkronisering slået til kommer dit bibliotek tilbage fra din egen iCloud.

**Import fra Apple Podcasts** kører en genvej på din enhed, som læser dine abonnementer i Apple Podcasts og giver feed-adresserne videre til Queuecumber. iOS beder om din tilladelse først. Intet bliver sendt nogen steder hen undervejs.

## Det, der forlader din enhed, og til hvem

Queuecumber forbinder kun til følgende, og kun for at gøre det, du har bedt om:

1. **Podcastværter.** For at tjekke for nye episoder, downloade dem og vise deres billeder kontakter din enhed de servere, der udgiver de serier, du abonnerer på, og de servere, hvor de har deres billeder. Ligesom ethvert website ser de din IP-adresse, og hvilket feed, hvilken episode eller hvilket billede der hentes, sammen med appens navn og version (`Queuecumber/1.0`). Der sendes ingen cookies eller identifikatorer. Deres egne privatlivspolitikker gælder.

   **Betalte feeds**, som du tilføjer via adresse (fx fra Patreon eller Supporting Cast), virker på samme måde. Deres private adresse, og et eventuelt login i den, sendes kun til det feeds egen vært.
2. **Podcastsøgning.** Når du søger efter en serie, sendes dine søgeord til den søgetjeneste, du har valgt i indstillingerne:
   - **Podcast Index** (standard): modtager søgeordene og din IP-adresse og gemmer dem i sine logs i op til 90 dage. Se [Podcast Index' privatlivspolitik](https://github.com/Podcastindex-org/legal/blob/main/PrivacyPolicy.md).
   - **Apple:** Apples privatlivspolitik gælder.

   En søgning sendes først, når du trykker søg, ikke mens du skriver. Der sendes ingen identifikator, cookie eller konto med: Podcast Index modtager også Queuecumbers API-nøgle, som er den samme i alle kopier af appen og ikke siger noget om dig. Søgeresultaterne viser ingen billeder, så ingen anden server bliver kontaktet, før du trykker på et resultat eller abonnerer på det. Trykker du på et resultat, hentes seriens feed og billeder fra udgiveren, ligesom når du abonnerer, for at vise beskrivelsen og de nyeste episoder. Private feed-adresser bliver aldrig søgt efter eller sendt til en søgetjeneste.
3. **iCloud (valgfrit).** Slår du synkronisering til, gemmes dit bibliotek i din egen private iCloud-database. Apples privatlivspolitik gælder. Udvikleren kan ikke læse den.

**Deling.** Et link, du deler, peger på delesiden på queuecumber.dk. Seriens navn og feed-adresse står i den del af linket, der kommer efter `#`, og den sender en browser aldrig til websitet: siden læser dem på modtagerens enhed. Sitet ligger hos GitHub Pages bag Cloudflare. Ligesom ved ethvert website kan de se, at siden blev åbnet og fra hvilken IP-adresse, men ikke hvad der blev delt. Private feed-adresser bliver aldrig delt.

Alle forbindelser er krypterede (https). Feeds, der kun findes ukrypteret (http), bliver ikke hentet. Queuecumber indeholder ingen tredjeparts-SDK'er.

**Nedbrudsrapporter.** Hvis du i iOS' indstillinger har valgt at dele analysedata med app-udviklere, kan Apple sende udvikleren anonyme nedbrudsrapporter og brugsstatistik. Det er Apples tilvalg, som du styrer under **Indstillinger › Anonymitet & sikkerhed › Analyse & forbedringer**. Queuecumber lægger ikke noget til.

## Din kontrol

- Slå synkronisering fra når som helst, og fjern dine iCloud-data med **Fjern iCloud-data** i indstillingerne. Du kan også slette dem i iOS under **Indstillinger › [dit navn] › iCloud › Administrer lagerplads**.
- Sletter du appen, fjernes alt, hvad der er gemt på enheden.

Fordi udvikleren ikke har nogen data om dig, er der ikke noget at anmode om, eksportere eller slette hos udvikleren.

## Børn

Queuecumber indsamler ikke data fra nogen, heller ikke fra børn.

## Ændringer

Hvis politikken ændres, offentliggøres den nye udgave her med en ny dato, og historikken er offentlig i [Queuecumbers repository](https://github.com/tn8or/QueueCumber/commits/main/docs/privacy.md).

## Kontakt

Queuecumber er lavet af Tommy Eriksen, Danmark. Spørgsmål til politikken: [t@tommyeriksen.dk](mailto:t@tommyeriksen.dk).
