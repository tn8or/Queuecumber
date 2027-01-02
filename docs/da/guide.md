---
layout: page
ref: guide
lang: da
title: Brugerguide
permalink: /da/guide.html
description: "Sådan bruger du Queuecumber: find og abonnér på podcastserier, importér fra Apple Podcasts eller OPML, sådan rangeres Næste, downloads, deling og synkronisering mellem enheder."
---
<!-- This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/. -->

## Find serier {#find-serier}

Tryk på **+** (Tilføj serier), og søg på navnet. Søgningen går til Podcast Index, eller til Apple, hvis du vælger det under **Profil › Søg**. Det er kun dine søgeord, der bliver sendt. Tryk på et resultat for at se beskrivelsen og de nyeste episoder og abonnere derfra, eller tryk på **+** ved siden af for at abonnere med det samme. Du kan også indsætte en series feed-adresse eller importere en OPML-fil fra en anden podcast-app.

## Tag dine serier med fra Apple Podcasts {#apple-podcasts}

Apple Podcasts kan ikke eksportere, så Queuecumber bruger en genvej:

1. Tryk på **+** i Queuecumber, og vælg **Importér fra Apple Podcasts**. Tilføj den genvej, den tilbyder (også [her](https://www.icloud.com/shortcuts/f341372a37d347f0bddfe3d73813dc7d)), eller lav den selv af tre handlinger, som skærmen viser: **Hent podcasts fra bibliotek**, **Hent oplysninger om podcasts** (Feed-URL) og til sidst Queuecumbers **Importér serier**.
2. Kør den. iOS spørger, om genvejen må dele dine podcasts med en anden app. Vælg **Tillad én gang** eller **Tillad altid**.
3. Queuecumber åbner med listen og abonnerer på alle serierne.

Det hele foregår på din iPhone. Listen går direkte fra Apple Podcasts til Queuecumber.

Du kan også importere eller eksportere en almindelig OPML-fil for at flytte til eller fra en hvilken som helst anden podcast-app: importér den under **+**, og eksportér den med **Eksportér serier som OPML** nederst i **Bibliotek**. Eksporten indeholder også private feed-adresser, så del den kun med apps, du stoler på.

## Sådan bliver køen bygget {#koen}

Din kø sorterer nye og ufærdige episoder efter nogle få, enkle regler:

- **Serier, du hører færdig**, rykker op. **Serier, du springer over** tidligt, rykker ned. Springer du over tæt på slutningen, eller skifter du til en anden episode halvvejs, tæller det ikke.
- **Noget andet:** 5. pladsen i Næste går til en serie, du ikke har lyttet til for nylig, så køen ikke bare fodrer sig selv.
- **Nyere episoder** kommer højere op. Daglige nyhedsserier falmer hurtigere end ugentlige.
- **Episoder, du er i gang med**, bliver tæt på toppen. I serier, der skal høres i rækkefølge, kommer næste episode efter den, du sidst hørte færdig.

Brug **Afspil næste**, **Afspil sidst**, **Spring over** eller **Mindre fra denne serie** til at ændre rækkefølgen selv. Dine ændringer bliver liggende og lærer også sorteringen noget.

**Afspil næste episode automatisk** (til eller fra) bestemmer, om næste episode starter af sig selv.

### Serier, Emner og Forslag

Næste har tre lister:

- **Serier** er din kø, som beskrevet ovenfor. Downloads, automatisk afspilning og CarPlay følger den.
- **Emner** har nye episoder om emner, du kan lide, fra alle serier. Hver episodes emner findes på din enhed ud fra titlen og shownoterne og står under episoden. Et emne tæller som et, du kan lide, når du har hørt episoder om det færdig fra mindst to serier.
- **Forslag** har den nyeste episode fra hver serie, du ikke har lyttet til for nylig.

Afspiller du fra Emner eller Forslag, tæller det, som om du selv har valgt episoden. Swipe til højre, eller hold fingeren på den for at lægge den i din kø.

## Profil {#profil}

Fanen **Profil** har alle indstillingerne og **Dine emner**: de emner, der går igen i mindst to episoder, du har afspillet, de nyeste først, med hvor mange episoder der havde hvert emne. **Alle emner** har også dem fra en enkelt episode. Tryk på et emne for at se dine seriers episoder om det, eller for at søge efter nye serier om det (kun emnet bliver sendt, til den søgetjeneste, du har valgt). Dine emner findes på din enhed. Med synkronisering slået til følger navnene på emner fra mindst to episoder med til dine andre enheder.

## Afspil med stemmen {#stemme}

"Podcasts" alene afspiller den øverste episode i Næste. Nævner du i stedet en af dine serier, afspilles den: dens første episode i Næste eller den nyeste, du ikke har hørt færdig.

**På iPhone, iPad og i CarPlay**

1. Giv Siri lov til at bruge appen: Tryk på **Lad Siri afspille Queuecumber** under **Profil**, eller sig *"Hej Siri, start Queuecumber"*, og sig ja, når Siri spørger. Indtil da kan Siri finde på at åbne en anden app, også selvom du siger Queuecumber.
2. Sig *"Hej Siri, afspil podcasts"*. Spørger Siri, hvilken app du mener, så vælg Queuecumber. Derefter går *"afspil podcasts"* som regel direkte i Queuecumber. Det er Siri, der bestemmer, ikke appen.
3. Vil du høre en bestemt serie, så sig *"Hej Siri, afspil [serie] i Queuecumber"*.

Vælger Siri ved med at tage en anden app, kan du lave din egen sætning: Tryk på **+** i Apples app **Genveje**, tilføj Queuecumbers handling **Afspil Næste**, og kald genvejen det, du vil sige, for eksempel *Podcasttid*.

**På en Android-telefon**

Sig *"Hey Google, åbn Queuecumber"*, og tryk på afspil. Gemini kan ikke selv starte dine podcasts i Queuecumber endnu: Den tilbyder kun nogle få store tjenester, for eksempel Spotify og YouTube Music, også selvom du siger Queuecumber. Det er Gemini, der bestemmer, ikke appen.

**I Android Auto**

Sig *"Hey Google, afspil podcasts på Queuecumber"* eller *"afspil [serie] på Queuecumber"*. Husk appens navn, ellers vælger assistenten en app for dig. Tager den alligevel en anden app, så åbn Queuecumber på bilens skærm.

## Downloads {#downloads}

- **Download Næste automatisk** (slået til fra start) holder top 5 i din kø downloadet.
- For hver serie kan du vælge **Følg køen**, **Altid** (med et maksimalt antal episoder, 3 fra start) eller **Aldrig**.
- En **Pladsgrænse** (5 GB fra start) begrænser det samlede forbrug. Når den er nået, downloades færre episoder. Intet i din top 5 bliver slettet for at gøre plads.
- **Kun på Wi-Fi** holder downloads væk fra mobildata. Mens du er på mobildata, viser et afsnit, der venter på Wi-Fi, et Wi-Fi-symbol i stedet for en spinner. Afsnit kan stadig streames.

Downloads rydder op efter sig selv:

| Download | Fjernes |
|---|---|
| Fra køen | 24 timer efter den er afspillet, sprunget over eller faldet ud af top 5 (den bliver, hvis den kommer tilbage inden for de 24 timer) |
| Manuel, eller fra en serie med "Altid" | 24 timer efter den er afspillet |
| Manuel eller "Altid", aldrig afspillet | Beholdes, medmindre **Behold egne downloads** er sat til et antal dage (7 dage fra start) |
| Fra en serie, du har afmeldt | 24 timer efter du afmeldte den, så du kan fortryde |

## Del serier og episoder {#deling}

Tryk på del-knappen på en series side eller i afspilleren, eller hold fingeren på en episode og vælg **Del episode**. Linket åbner en side på queuecumber.dk med knapper til Apple Podcasts, Overcast, Pocket Casts og Castro og med RSS-feedets adresse, som man kan kopiere ind i en hvilken som helst anden app. Har modtageren Queuecumber, åbner linket direkte i appen, klar til at følge serien. Seriens navn og feed-adresse står i den del af linket, der kommer efter `#`, og den sender en browser aldrig til websitet: siden læser dem på modtagerens enhed. Private feeds (betalte eller kun for medlemmer) bliver aldrig delt på den måde; højst deres hjemmeside eller episodens webside, så dit login eller din adgangsnøgle forbliver din.

## "Kan ikke hentes over en sikker forbindelse" {#ikke-sikker}

Queuecumber forbinder kun over krypterede forbindelser. Hvis en series feed kun tilbydes over almindelig `http://`, prøver Queuecumber den sikre adresse i stedet. Hvis værten ikke tilbyder en sikker forbindelse dér, bliver serien markeret som ikke tilgængelig over en sikker forbindelse og bliver ikke opdateret. Svarer den sikre adresse i stedet med en fejl, vises serien som i stykker, ligesom ethvert feed, der holder op med at virke. Spørg seriens vært, om de kan tilbyde et https-feed.

## Synkronisering mellem enheder {#synkronisering}

Synkronisering er valgfri, og der er to måder. Hver enhed bruger en af dem.

**iCloud** er det enkle valg, når alle dine enheder er fra Apple. Når den er slået til, følger dine abonnementer, lyttepositioner og lyttehistorik med mellem dine enheder. Den bruger din egen private iCloud, som udvikleren ikke kan læse.

**En kode** forbinder iPhone, iPad, Apple TV og Android uden konto. Alt krypteres på enheden, før det sendes til Queuecumbers synkroniseringsserver, som ikke kan læse det.

1. Åbn **Profil** på den første enhed, og tryk på **Start synkronisering** og derefter **Forbind en enhed mere**. Den viser en QR-kode og den samme kode som tekst.
2. Åbn **Profil** på den anden enhed, tryk på **Forbind til en anden enhed**, og scan QR-koden, eller skriv koden.

De to biblioteker lægges sammen, og ved uenighed vinder den nyeste ændring. Alle, der har koden, kan læse dine synkroniserede data, så hold den for dig selv. Mister du en enhed, så vælg **Slet synkroniserede data**, og begynd forfra med en ny kode. Mister du alle enheder og koden, kan ingen åbne de synkroniserede data.

**Apple TV** har intet kamera, så dér er det omvendt: Åbn **Profil** på tv'et, vælg **Forbind til din telefon**, og tryk så på **Forbind en enhed mere** og **Scan koden på Apple TV** på en telefon, der allerede synkroniserer.

**Del Næste mellem enheder** er ét valg for alle dine enheder:

- **Slået fra** (standard): hver enhed sorterer sin egen kø. Den lærer stadig af alt, hvad du hører på dine andre enheder.
- **Slået til:** alle dine enheder afspiller fra den samme kø, nemlig den på enheden, hvor du slår det til. Dine egne ændringer og fastgjorte episoder følger med.

Downloads og alle andre indstillinger bliver på hver enhed.
