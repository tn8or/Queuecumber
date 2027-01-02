---
layout: page
ref: privacy
lang: da
title: Privatlivspolitik
nav_title: Privatliv
permalink: /da/privacy.html
description: "Queuecumber indsamler ingen data om dig: ingen konto, ingen analyse og ingen sporing. Hvad bliver på din enhed, og hvad sendes hvorhen."
---
<!-- This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/. -->

*Senest opdateret 31. december 2026. Gælder Queuecumber version 1 og senere og testversionen til Android. Ved uoverensstemmelse gælder den [engelske udgave]({{ '/privacy.html' | relative_url }}).*

**Kort fortalt:** Queuecumber indsamler ingen data om dig. Der er ingen konto, ingen analyse og ingen sporing. Dit bibliotek bliver på dine enheder, medmindre du slår synkronisering til. Forbinder du enheder med en kode, går det gennem en Queuecumber-server, som ikke kan læse det.

## Det, der bliver på din enhed

Dine abonnementer, lyttehistorik, afspilningspositioner, kø, downloads og indstillinger gemmes på din enhed. Udvikleren kan aldrig læse dem.

Køen sorteres på din enhed ud fra din egen lyttehistorik. Intet om det, du lytter til, bliver sendt nogen steder hen for at gøre det. Historikken noterer, hvad du gjorde med hver episode, og i hvilken sammenhæng, fx hvor langt du var nået, tidspunktet på dagen, og om du lyttede på højttaleren, i hovedtelefoner eller i bilen, så sorteringen kan lære af det på din enhed.

**Episodernes emner** findes på din enhed ud fra hver episodes titel og shownoter, som seriens feed allerede har sendt. På enheder med Apple Intelligence gør Apples model på enheden det, ellers systemets indbyggede sproganalyse. Der bruges ikke lyd, og intet bliver sendt nogen steder hen for at finde dem. Slår du synkronisering til, deles navnene på emner, der går igen i mindst to episoder, du har afspillet, krypteret mellem dine egne enheder. Hvilke emner den enkelte episode har, bliver på enheden.

**På Apple TV** virker appen på samme måde, men streamer episoderne i stedet for at downloade dem. tvOS kan rydde en apps gemte data, når der mangler plads. Med synkronisering slået til kommer dit bibliotek tilbage fra din egen iCloud eller fra dine forbundne enheders krypterede data.

**Import fra Apple Podcasts** kører en genvej på din enhed, som læser dine abonnementer i Apple Podcasts og giver feed-adresserne videre til Queuecumber. iOS beder om din tilladelse først. Intet bliver sendt nogen steder hen undervejs.

**Siri (valgfrit).** Lader du Siri afspille Queuecumber, fortæller appen iOS, hvor mange serier du har, og at du har brugt appen til at afspille, så Siri kan vælge den rigtige app. Når du beder Siri om at afspille noget i den, får Siri titlen på episoden og dens serie. Apples privatlivspolitik gælder for Siri. Intet bliver sendt til udvikleren.

## Det, der forlader din enhed, og til hvem

Queuecumber forbinder kun til følgende, og kun for at gøre det, du har bedt om:

1. **Podcastværter.** For at tjekke for nye episoder, downloade dem og vise deres billeder kontakter din enhed de servere, der udgiver de serier, du abonnerer på, og de servere, hvor de har deres billeder. Ligesom ethvert website ser de din IP-adresse, og hvilket feed, hvilken episode eller hvilket billede der hentes, sammen med appens navn og version (fx `Queuecumber/1.0`). Der sendes ingen cookies eller identifikatorer. Deres egne privatlivspolitikker gælder.

   **Betalte feeds**, som du tilføjer via adresse (fx fra Patreon eller Supporting Cast), virker på samme måde. Deres private adresse, og et eventuelt login i den, sendes kun til det feeds egen vært.
2. **Podcastsøgning.** Når du søger efter en serie, sendes dine søgeord til den søgetjeneste, du har valgt i indstillingerne:
   - **Podcast Index** (standard): modtager søgeordene og din IP-adresse og gemmer dem i sine logs i op til 90 dage. Se [Podcast Index' privatlivspolitik](https://github.com/Podcastindex-org/legal/blob/main/PrivacyPolicy.md).
   - **Apple:** Apples privatlivspolitik gælder.

   En søgning sendes først, når du trykker søg, ikke mens du skriver. Der sendes ingen identifikator, cookie eller konto med: Podcast Index modtager også Queuecumbers API-nøgle, som er den samme i alle kopier af appen og ikke siger noget om dig. Søgeresultaterne viser ingen billeder, så ingen anden server bliver kontaktet, før du trykker på et resultat eller abonnerer på det. Trykker du på et resultat, hentes seriens feed og billeder fra udgiveren, ligesom når du abonnerer, for at vise beskrivelsen og de nyeste episoder. Private feed-adresser bliver aldrig søgt efter eller sendt til en søgetjeneste.
3. **iCloud (valgfrit).** Slår du synkronisering til, gemmes dit bibliotek i din egen private iCloud-database. Apples privatlivspolitik gælder. Udvikleren kan ikke læse den.
4. **Forbundne enheder (valgfrit).** Forbinder du enheder med en kode, krypteres dit bibliotek på din enhed og gemmes på en Queuecumber-server, der kører hos Cloudflare i EU. Nøglen ligger i koden og sendes aldrig til serveren, så hverken udvikleren eller Cloudflare kan læse indholdet. Serveren gemmer et tilfældigt gruppe-id, tilfældige enheds-id'er, filstørrelser og tidspunkter. Cloudflare behandler din IP-adresse for at besvare kaldet og begrænse misbrug, men Queuecumber gemmer den ikke. Data slettes, når du vælger **Slet synkroniserede data**, eller efter 12 måneder uden brug.

   Kameraet bruges kun til at scanne koden fra din anden enhed. Intet billede gemmes eller sendes, og du kan skrive koden i stedet.

**Deling.** Et link, du deler, peger på delesiden på queuecumber.dk. Seriens navn og feed-adresse står i den del af linket, der kommer efter `#`, og den sender en browser aldrig til websitet: siden læser dem på modtagerens enhed. Sitet ligger hos GitHub Pages bag Cloudflare. Ligesom ved ethvert website kan de se, at siden blev åbnet og fra hvilken IP-adresse, men ikke hvad der blev delt. Private feed-adresser bliver aldrig delt.

Alle forbindelser er krypterede (https). Feeds, der kun findes ukrypteret (http), bliver ikke hentet. Queuecumber indeholder ingen SDK'er til analyse, reklamer eller sporing.

**Nedbrudsrapporter.** Hvis du i iOS' indstillinger har valgt at dele analysedata med app-udviklere, kan Apple sende udvikleren anonyme nedbrudsrapporter og brugsstatistik. Det er Apples tilvalg, som du styrer under **Indstillinger › Anonymitet & sikkerhed › Analyse & forbedringer**. Queuecumber lægger ikke noget til.

**På Android** virker appen på samme måde, med disse forskelle:

- **Synkronisering.** iCloud findes ikke på Android. Forbind i stedet dine enheder med en kode, som beskrevet ovenfor.
- **Episodernes emner** findes med ordanalyse på telefonen eller af Googles model Gemini Nano, hvis telefonen har den. Modellen kører på telefonen. Er den der ikke endnu, beder Queuecumber Android om at hente den fra Google. Intet om dine episoder eller emner bliver sendt for at gøre det.
- **Googles biblioteker.** Appen bruger Googles egne Android-biblioteker. Biblioteket til Gemini Nano rapporterer normalt sin brug til Google, men Queuecumber har udeladt den del, der sender rapporterne.
- **Backup.** Bruger du Androids backup, kommer dit bibliotek og dine indstillinger kun med, når backuppen er krypteret med din skærmlås, så Google ikke kan læse den. Downloads kommer aldrig med.
- **Bedømmelser.** Queuecumber kan bede Google Play om at vise sit vindue til bedømmelser. Google Play viser det og modtager din bedømmelse, og Googles privatlivspolitik gælder.
- **Nedbrudsrapporter.** Har du i Android valgt at dele brugs- og diagnosticeringsdata med Google, kan Google vise udvikleren anonyme nedbrudsrapporter. Queuecumber lægger ikke noget til.
- **Import fra Apple Podcasts** findes ikke på Android.

## Din kontrol

- Slå synkronisering fra når som helst, og fjern dine iCloud-data med **Fjern iCloud-data** i indstillingerne. Du kan også slette dem i iOS under **Indstillinger › [dit navn] › iCloud › Administrer lagerplads**.
- Har du forbundet enheder med en kode, sletter **Slet synkroniserede data** under **Profil** dataene fra serveren og stopper synkroniseringen på dem alle. Dit bibliotek bliver på hver enhed.
- Sletter du appen, fjernes dit bibliotek fra enheden. Det sletter ikke data på synkroniseringsserveren: vælg **Slet synkroniserede data** først, ellers slettes de efter 12 måneder uden brug.

Udvikleren har ingen data, der kan knyttes til dig. Synkroniserede data på serveren er krypterede og har hverken navn eller adresse på, så kun dine egne enheder kan læse eller slette dem.

## Børn

Queuecumber indsamler ikke data fra nogen, heller ikke fra børn.

## Ændringer

Hvis politikken ændres, offentliggøres den nye udgave her med en ny dato, og historikken er offentlig i [Queuecumbers repository](https://github.com/tn8or/QueueCumber/commits/main/docs/privacy.md).

## Kontakt

Queuecumber er lavet af Tommy Eriksen, Danmark. Spørgsmål til politikken: [t@tommyeriksen.dk](mailto:t@tommyeriksen.dk).
