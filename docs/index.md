---
layout: default
ref: home
title: Queuecumber
seo_title: "Queuecumber: the podcast app that guesses what you want to hear next"
---
<!-- This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/. -->
{%- assign shots = '/assets/shots/' | relative_url -%}

<section class="hero">
  <div class="wrapper hero-row">
    <div class="hero-copy">
      <span class="status">Free on the App Store · iPhone, iPad and Apple TV</span>
      <h1>The podcast app that guesses what you want to hear next.</h1>
      <p class="tagline">It learns from what you finish and skip, and lines up the next episodes for you. Without selling you as the product.</p>
      <ul class="hero-points">
        <li>Learns as you listen</li>
        <li>Topics across series</li>
        <li>Ready in CarPlay</li>
        <li>Stays on your device</li>
      </ul>
      <div class="hero-actions">
        <a class="store-badge" href="https://apps.apple.com/app/id6842800112"><img src="{{ '/assets/badges/app-store-en.svg' | relative_url }}" alt="Download on the App Store" width="144" height="48"></a>
        <a class="button ghost" href="{{ '/guide.html' | relative_url }}">Read the guide</a>
        <a class="button ghost" href="https://github.com/tn8or/QueueCumber">View the code</a>
      </div>
      <p class="hero-note">On Android? <a href="#android">Help me test the app</a></p>
    </div>
    <!-- The back phone is hidden on small screens, so they get an empty image instead of the download. -->
    <div class="hero-shots">
      <span class="phone front" aria-hidden="true"><img src="{{ shots }}iphone-01-up-next.jpg" alt="" fetchpriority="high" width="322" height="700"></span>
      <span class="phone back" aria-hidden="true"><picture><source media="(max-width: 860px)" srcset="data:image/gif;base64,R0lGODlhAQABAAAAACH5BAEKAAEALAAAAAABAAEAAAICTAEAOw=="><img src="{{ shots }}iphone-03-now-playing.jpg" alt="" fetchpriority="high" width="322" height="700"></picture></span>
      <a class="hero-sticker" href="#android"><small>On Android?</small> <strong>Help me test</strong> <strong>the app</strong></a>
    </div>
  </div>
</section>

<div class="wrapper">
  <p class="lead">You don't have to build a queue. Queuecumber notices what you finish and what you skip, works out what each episode is about, and has the next ones downloaded before you get in the car. All of it happens on your device.</p>

  <section class="rules">
    <span class="kicker">Up Next</span>
    <h2>A queue that learns</h2>
    <div class="rule-grid">
      <div><span class="rule-mark up" aria-hidden="true">↑</span><h3>Finish it, see more</h3><p>Series you finish move up. Newer episodes rank higher, and the ones you've started stay near the top.</p></div>
      <div><span class="rule-mark down" aria-hidden="true">↓</span><h3>Skip it, see less</h3><p>Series you skip early move down. Skipping near the end counts for nothing.</p></div>
      <div><span class="rule-mark" aria-hidden="true">✦</span><h3>Something different</h3><p>One spot is kept for a series you haven't heard lately, so the queue doesn't only feed itself.</p></div>
      <div><span class="rule-mark" aria-hidden="true">✋</span><h3>You have the last word</h3><p>Reorder anything with Play Next, Play Last or Skip. Your changes stay put, and it learns from them too.</p></div>
    </div>
  </section>

  <section class="feature">
    <div class="feature-copy">
      <span class="kicker">Topics</span>
      <h2>Episodes about what you like, from any series</h2>
      <p>Each episode's topics are found on your device from its title and show notes. Finish episodes about a topic from two series, and new episodes about it show up under Topics.</p>
      <p>No audio is used and nothing is sent anywhere to do it.</p>
    </div>
    <div class="feature-media">
      <span class="phone"><img src="{{ shots }}iphone-02-topics.jpg" alt="The Topics list, showing episodes matched to topics the listener likes" width="322" height="700" loading="lazy"></span>
    </div>
  </section>

  <section class="feature flip">
    <div class="feature-copy">
      <span class="kicker">Listening</span>
      <h2>Ready before you get in the car</h2>
      <p>The top of your queue downloads by itself, so CarPlay has it waiting, signal or not. Choose per series whether its episodes follow the queue, always download or never download, and how fast it plays.</p>
      <ul>
        <li>Audio and video podcasts, and a sleep timer</li>
        <li>Downloads that clean up after themselves</li>
        <li>Bring your series from Apple Podcasts in one go, or use a standard OPML file</li>
      </ul>
    </div>
    <div class="feature-media">
      <span class="phone"><img src="{{ shots }}iphone-06-series.jpg" alt="A series page with download and speed settings and a list of episodes" width="322" height="700" loading="lazy"></span>
    </div>
  </section>
</div>

<section class="privacy-band">
  <div class="wrapper">
    <span class="kicker">Private by design</span>
    <h2>Smart, without selling you as the product</h2>
    <div class="privacy-row">
    <div class="cards">
      <div>
        <span class="glyph" aria-hidden="true">◎</span>
        <h3>No tracking</h3>
        <p>No analytics, no tracking and no account. Your history stays on your devices unless you turn on sync, and then nobody but you can read it.</p>
      </div>
      <div>
        <span class="glyph" aria-hidden="true">⌂</span>
        <h3>Learns on your device</h3>
        <p>The queue is ranked from your own listening history, on your device. Nothing about what you hear is sent anywhere to do it.</p>
      </div>
      <div>
        <span class="glyph" aria-hidden="true">☁</span>
        <h3>Sync only you can read</h3>
        <p>Optional sync between your devices uses your own private iCloud storage, which the developer cannot read. With an Android phone too, connect the devices with a code instead: everything is encrypted before it leaves them. Sync is off until you turn it on.</p>
      </div>
      <div>
        <span class="glyph" aria-hidden="true">{ }</span>
        <h3>Open source</h3>
        <p>Every line is <a href="https://github.com/tn8or/QueueCumber">on GitHub</a> under the Mozilla Public License 2.0, so you can check all of the above.</p>
      </div>
    </div>
    <div class="feature-media">
      <span class="phone"><img src="{{ shots }}iphone-08-settings.jpg" alt="Settings that explain what each choice sends, and to whom" width="322" height="700" loading="lazy"></span>
    </div>
    </div>
  </div>
</section>

<div class="wrapper">
  <section class="devices">
    <span class="kicker">iPad and Apple TV</span>
    <h2>Pick up where you left off</h2>
    <p>Queuecumber runs on iPad and Apple TV too. With sync on, pause on your phone and carry on on the TV, from the same spot. Share one queue between them all, or let each keep its own.</p>
    <div class="device-row">
      <figure>
        <div class="tablet"><img src="{{ shots }}ipad-01-up-next.jpg" alt="Up Next on iPad" width="525" height="700" loading="lazy"></div>
        <figcaption>iPad</figcaption>
      </figure>
      <figure>
        <div class="tv"><img src="{{ shots }}tv-01-up-next.jpg" alt="Up Next on Apple TV" width="700" height="393" loading="lazy"></div>
        <figcaption>Apple TV</figcaption>
      </figure>
    </div>
  </section>

  <section class="free">
    <span class="kicker">Free</span>
    <h2>If it's free, am I the product?</h2>
    <p>No. It's just good old-fashioned open source.</p>
    <p>I built the podcast app I wanted for myself, and I hope it's useful to others too. There are no ads, and since nobody else can read what you listen to, there's nothing to sell either. The code is <a href="https://github.com/tn8or/QueueCumber">on GitHub</a> under the Mozilla Public License 2.0.</p>
  </section>

  <section class="free" id="android">
    <span class="kicker">Android</span>
    <h2>Got an Android phone? Help me test</h2>
    <p>Queuecumber is on its way to Android, and I could really use some testers.</p>
    <p>Google wants at least 12 people testing for 14 days in a row before the app can go on Google Play. All you need is a phone with Android 10 or newer and a few podcasts you like.</p>
    <p>Join the test group with the Google account you use on your phone. You can't install the app just yet, but I'll email the group a link as soon as Google has approved the test.</p>
    <p><a class="button" href="https://groups.google.com/g/queuecumber-test/about">Join the test group</a></p>
  </section>

  <section class="v1">
    <div class="v1-box">
      <div>
        <span class="kicker">Version 1</span>
        <h2>Out now</h2>
        <p>Get it <a href="https://apps.apple.com/app/id6842800112">on the App Store</a>, free.</p>
        <p>Read the <a href="{{ '/guide.html' | relative_url }}">user guide</a> or the <a href="{{ '/privacy.html' | relative_url }}">privacy policy</a>, or <a href="{{ '/support.html' | relative_url }}">get in touch</a>.</p>
      </div>
      <ul>
        <li>iPhone, iPad and Apple TV</li>
        <li>Audio and video podcasts, with playback speed per series and a sleep timer</li>
        <li>Import your series from Apple Podcasts in one go</li>
        <li>Optional sync between your devices, through iCloud or with a code, with one shared queue or one for each device</li>
        <li>Downloads that clean up after themselves, and a Wi-Fi-only switch</li>
      </ul>
    </div>
  </section>
</div>
