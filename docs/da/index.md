---
layout: default
ref: home
lang: da
title: Queuecumber
permalink: /da/
seo_title: "Queuecumber: podcast-app'en, der gætter, hvad du vil høre næste gang"
---
<!-- This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/. -->
{%- assign shots = '/assets/shots/da-' | relative_url -%}

<section class="hero">
  <div class="wrapper hero-row">
    <div class="hero-copy">
      <span class="status">Gratis i App Store · iPhone, iPad og Apple TV</span>
      <h1>Podcast-app'en, der gætter, hvad du vil høre næste gang.</h1>
      <p class="tagline">Den lærer af det, du hører færdig og springer over, og stiller de næste episoder klar for dig. Uden at sælge dig som produkt.</p>
      <ul class="hero-points">
        <li>Lærer, mens du lytter</li>
        <li>Emner på tværs af serier</li>
        <li>Klar i CarPlay</li>
        <li>Bliver på din enhed</li>
      </ul>
      <div class="hero-actions">
        <a class="store-badge" href="https://apps.apple.com/dk/app/id6842800112"><img src="{{ '/assets/badges/app-store-da.svg' | relative_url }}" alt="Hent i App Store" width="144" height="48"></a>
        <a class="button ghost" href="{{ '/da/guide.html' | relative_url }}">Læs guiden</a>
        <a class="button ghost" href="https://github.com/tn8or/QueueCumber">Se koden</a>
      </div>
      <p class="hero-note">Har du Android? <a href="#android">Hjælp mig med at teste</a></p>
    </div>
    <!-- The back phone is hidden on small screens, so they get an empty image instead of the download. -->
    <div class="hero-shots">
      <span class="phone front" aria-hidden="true"><img src="{{ shots }}iphone-01-up-next.jpg" alt="" fetchpriority="high" width="322" height="700"></span>
      <span class="phone back" aria-hidden="true"><picture><source media="(max-width: 860px)" srcset="data:image/gif;base64,R0lGODlhAQABAAAAACH5BAEKAAEALAAAAAABAAEAAAICTAEAOw=="><img src="{{ shots }}iphone-03-now-playing.jpg" alt="" fetchpriority="high" width="322" height="700"></picture></span>
      <a class="hero-sticker" href="#android"><small>Har du Android?</small> <strong>Hjælp mig</strong> <strong>med at teste</strong></a>
    </div>
  </div>
</section>

<div class="wrapper">
  <p class="lead">Du behøver ikke selv sætte en kø sammen. Queuecumber lægger mærke til, hvad du hører færdig, og hvad du springer over, finder ud af, hvad hver episode handler om, og har de næste hentet, før du sætter dig ind i bilen. Det hele sker på din enhed.</p>

  <section class="rules">
    <span class="kicker">Næste</span>
    <h2>En kø, der lærer</h2>
    <div class="rule-grid">
      <div><span class="rule-mark up" aria-hidden="true">↑</span><h3>Lyt færdig, få mere</h3><p>Serier, du hører færdig, rykker op. Nyere episoder kommer højere op, og dem, du er i gang med, bliver tæt på toppen.</p></div>
      <div><span class="rule-mark down" aria-hidden="true">↓</span><h3>Spring over, få mindre</h3><p>Serier, du springer over tidligt, rykker ned. Springer du over tæt på slutningen, tæller det ikke.</p></div>
      <div><span class="rule-mark" aria-hidden="true">✦</span><h3>Noget andet</h3><p>Én plads holdes til en serie, du ikke har hørt for nylig, så køen ikke bare fodrer sig selv.</p></div>
      <div><span class="rule-mark" aria-hidden="true">✋</span><h3>Du har det sidste ord</h3><p>Flyt rundt med Afspil næste, Afspil sidst eller Spring over. Dine ændringer bliver liggende, og køen lærer også af dem.</p></div>
    </div>
  </section>

  <section class="feature">
    <div class="feature-copy">
      <span class="kicker">Emner</span>
      <h2>Episoder om det, du kan lide, fra alle serier</h2>
      <p>Hver episodes emner findes på din enhed ud fra titlen og shownoterne. Hører du episoder om et emne færdig fra to serier, dukker nye episoder om det op under Emner.</p>
      <p>Der bruges ikke lyd, og intet bliver sendt nogen steder hen for at gøre det.</p>
    </div>
    <div class="feature-media">
      <span class="phone"><img src="{{ shots }}iphone-02-topics.jpg" alt="Emner-listen med episoder om emner, lytteren kan lide" width="322" height="700" loading="lazy"></span>
    </div>
  </section>

  <section class="feature flip">
    <div class="feature-copy">
      <span class="kicker">Lytning</span>
      <h2>Klar, før du sætter dig ind i bilen</h2>
      <p>Toppen af din kø bliver hentet af sig selv, så CarPlay har den klar, også uden dækning. For hver serie vælger du, om episoderne følger køen, altid downloades eller aldrig downloades, og hvor hurtigt den spiller.</p>
      <ul>
        <li>Lyd- og videopodcasts og en sleep-timer</li>
        <li>Downloads, der rydder op efter sig selv</li>
        <li>Tag dine serier med fra Apple Podcasts på én gang, eller brug en almindelig OPML-fil</li>
      </ul>
    </div>
    <div class="feature-media">
      <span class="phone"><img src="{{ shots }}iphone-06-series.jpg" alt="En serieside med indstillinger for download og hastighed og en liste med episoder" width="322" height="700" loading="lazy"></span>
    </div>
  </section>
</div>

<section class="privacy-band">
  <div class="wrapper">
    <span class="kicker">Privat fra starten</span>
    <h2>Smart, uden at sælge dig som produkt</h2>
    <div class="privacy-row">
    <div class="cards">
      <div>
        <span class="glyph" aria-hidden="true">◎</span>
        <h3>Ingen sporing</h3>
        <p>Ingen analyse, ingen sporing og ingen konto. Din historik bliver på dine enheder, medmindre du slår synkronisering til, og så kan kun du læse den.</p>
      </div>
      <div>
        <span class="glyph" aria-hidden="true">⌂</span>
        <h3>Lærer på din enhed</h3>
        <p>Køen sorteres ud fra din egen lyttehistorik, på din enhed. Intet om det, du hører, bliver sendt nogen steder hen for at gøre det.</p>
      </div>
      <div>
        <span class="glyph" aria-hidden="true">☁</span>
        <h3>Synkronisering, kun du kan læse</h3>
        <p>Synkronisering mellem dine enheder er valgfri og bruger din egen private iCloud, som udvikleren ikke kan læse. Har du også en Android-telefon, forbinder du i stedet enhederne med en kode: alt krypteres, før det forlader dem. Synkronisering er slået fra, indtil du slår den til.</p>
      </div>
      <div>
        <span class="glyph" aria-hidden="true">{ }</span>
        <h3>Open source</h3>
        <p>Hver eneste linje ligger <a href="https://github.com/tn8or/QueueCumber">på GitHub</a> under Mozilla Public License 2.0, så du selv kan tjekke alt det ovenstående.</p>
      </div>
    </div>
    <div class="feature-media">
      <span class="phone"><img src="{{ shots }}iphone-08-settings.jpg" alt="Indstillinger, der forklarer, hvad hvert valg sender, og til hvem" width="322" height="700" loading="lazy"></span>
    </div>
    </div>
  </div>
</section>

<div class="wrapper">
  <section class="devices">
    <span class="kicker">iPad og Apple TV</span>
    <h2>Fortsæt, hvor du slap</h2>
    <p>Queuecumber kører også på iPad og Apple TV. Med synkronisering slået til kan du sætte på pause på telefonen og fortsætte på tv'et, samme sted. Lad dem alle dele én kø, eller lad hver have sin egen.</p>
    <div class="device-row">
      <figure>
        <div class="tablet"><img src="{{ shots }}ipad-01-up-next.jpg" alt="Næste på iPad" width="525" height="700" loading="lazy"></div>
        <figcaption>iPad</figcaption>
      </figure>
      <figure>
        <div class="tv"><img src="{{ shots }}tv-01-up-next.jpg" alt="Næste på Apple TV" width="700" height="393" loading="lazy"></div>
        <figcaption>Apple TV</figcaption>
      </figure>
    </div>
  </section>

  <section class="free">
    <span class="kicker">Gratis</span>
    <h2>Hvis den er gratis, er jeg så produktet?</h2>
    <p>Nej. Det er bare god, gammeldags open source.</p>
    <p>Jeg byggede den podcast-app, jeg selv gerne ville have, og håber, at den kan være nyttig for andre også. Der er ingen reklamer, og da ingen andre kan læse, hvad du lytter til, er der heller ikke noget at sælge. Koden ligger <a href="https://github.com/tn8or/QueueCumber">på GitHub</a> under Mozilla Public License 2.0.</p>
  </section>

  <section class="free" id="android">
    <span class="kicker">Android</span>
    <h2>Har du en Android-telefon? Så hjælp mig med at teste</h2>
    <p>Queuecumber er på vej til Android, og jeg kunne rigtig godt bruge nogle testere.</p>
    <p>Google kræver, at mindst 12 personer tester i 14 dage i træk, før appen kan komme på Google Play. Du skal bare have en telefon med Android 10 eller nyere og et par podcasts, du godt kan lide.</p>
    <p>Meld dig ind i testgruppen med den Google-konto, du bruger på telefonen. Du kan ikke installere appen helt endnu, men jeg sender et link til gruppen på mail, så snart Google har godkendt testen.</p>
    <p><a class="button" href="https://groups.google.com/g/queuecumber-test/about">Gå med i testgruppen</a></p>
  </section>

  <section class="v1">
    <div class="v1-box">
      <div>
        <span class="kicker">Version 1</span>
        <h2>Ude nu</h2>
        <p>Hent den gratis <a href="https://apps.apple.com/dk/app/id6842800112">i App Store</a>.</p>
        <p>Læs <a href="{{ '/da/guide.html' | relative_url }}">brugerguiden</a> eller <a href="{{ '/da/privacy.html' | relative_url }}">privatlivspolitikken</a>, eller <a href="{{ '/da/support.html' | relative_url }}">skriv til mig</a>.</p>
      </div>
      <ul>
        <li>iPhone, iPad og Apple TV</li>
        <li>Lyd- og videopodcasts med afspilningshastighed for hver serie og en sleep-timer</li>
        <li>Importér dine serier fra Apple Podcasts på én gang</li>
        <li>Valgfri synkronisering mellem dine enheder, via iCloud eller med en kode, med én fælles kø eller en kø til hver enhed</li>
        <li>Downloads, der rydder op efter sig selv, og en kontakt til kun at downloade på Wi-Fi</li>
      </ul>
    </div>
  </section>
</div>
