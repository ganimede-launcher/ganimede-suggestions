<p align="center"><img alt="Ganimede Suggestions" src="fastlane/metadata/android/en-US/images/icon.png" width="128"></p>

<h1 align="center">Ganimede Suggestions</h1>

<p align="center"><b>The non-free part of Ganimede, kept separate.</b><br>Web search suggestions and photo search for the Ganimede launcher.</p>

<p align="center"><a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22org.ganimede.suggestions%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fganimede-launcher%2Fganimede-suggestions%22%2C%22author%22%3A%22Revdep%22%2C%22name%22%3A%22Ganimede%20Suggestions%22%7D"><img alt="Get it on Obtainium" src="docs/brand/badge_obtainium.png" height="36"></a></p>

[Ganimede](https://github.com/ganimede-launcher/ganimede-launcher) is fully offline: it does not even have the
`INTERNET` permission. This plugin adds web search suggestions and photo search, and it is the only part that goes
online. Without it you get privacy with no compromise; with it, more features and less privacy. You choose.

It sends only what a search needs: the text you type to the engine you choose, the photo you pick to the photo engine
you choose.

## Features

- **Web suggestions as you type.** Suggestions appear in Ganimede's search while you write, from the engine you pick.
- **Photo search.** Tap the camera in Ganimede's search, pick a photo, crop it to what matters, and search it.
- **Works only with Ganimede.** Its content provider is protected by a signature permission: no other app can use it.
- **Nothing to set up.** No account, no settings of its own; Ganimede turns it on and chooses the engine.

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/01.png" alt="Web suggestions as you type" width="200">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/02.png" alt="Crop, then search by photo" width="200">
</p>

## Engines

| | Engines |
|---|---|
| Web suggestions | DuckDuckGo, Brave Search, Startpage, Kagi, Ecosia, Qwant, Bing, Google |
| Photo search | Bing, Google Lens, TinEye |

Results open in your browser, except Google Lens, which runs in a locked-down view inside the plugin.

## Privacy

What the engine you choose does with your query is up to that engine: pick one whose policy you trust.

<details><summary>What was cut</summary>

Google Lens: cookies, storage and cache deleted every time it opens and closes, so Google asks for consent every time. The User-Agent hides the phone's model and build. Photos re-encoded without EXIF, at most 1600 px. Lens loads only Google's own pages and blocks telemetry addresses, WebSocket, beacons, location, camera, microphone, pop-ups and downloads. No analytics, no logs of what you search.

</details>

The full list of what Lens may load, and its known limits, is in [CONTRACT.md](CONTRACT.md).

## Permissions

| Permission | Used for |
|---|---|
| Internet (`INTERNET`) | Asking the search engines |
| Use Ganimede Suggestions (`org.ganimede.suggestions.permission.USE`) | Declared by the plugin, with signature protection: Android grants it only to a Ganimede signed with the same key |

## Installation

Requirements: Android 8.0 or later and Ganimede 0.0.20 or later.

The recommended way to install and receive updates is [Obtainium](https://github.com/ImranR98/Obtainium):
[add Ganimede Suggestions to Obtainium][obtainium-add] with one tap, or add this repository's URL by hand. The APK is
also on [Releases](../../releases). On F-Droid it is listed with the *NonFreeNet* anti-feature, since it uses non-free
network services.

[obtainium-add]: https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22org.ganimede.suggestions%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fganimede-launcher%2Fganimede-suggestions%22%2C%22author%22%3A%22Revdep%22%2C%22name%22%3A%22Ganimede%20Suggestions%22%7D

GitHub and F-Droid ship the same APK, signed with the same key as Ganimede, so you can install from either and mix
sources between the two apps. Then, in Ganimede: *Settings › Search › Web suggestions*.

## How it works

Ganimede asks the plugin through a content provider; the plugin queries the engine and returns the rows. The interface
between the two apps is specified in [CONTRACT.md](CONTRACT.md), and both repositories test it against the same
vectors.

## Building from source

Requirements: Android SDK (compileSdk 35) and JDK 17.

```sh
./gradlew assembleDebug assembleRelease
```

APKs are written to `build/outputs/apk/`. Without a `keystore.properties` file, the release build is signed with the
debug key, and a Ganimede signed with another key cannot use it.

### Testing

- **Unit tests**: `./gradlew test` runs the tests for the engines, the crop, the photo encoding and the Lens policy.
- **Instrumented tests**: run in CI on Android 8.0 (API 26) and Android 15 (API 35) emulators, together with a test
  caller app that plays Ganimede's side of the contract.
- **F-Droid**: every push runs `fdroid lint`, the scanner and `fdroid build` in F-Droid's official build container;
  each release APK is compared byte for byte with F-Droid's build.

## Bundled assets

`docs/brand/badge_obtainium.png` is the "Get it on Obtainium" badge from
[ImranR98/Obtainium](https://github.com/ImranR98/Obtainium) (GPL-3.0), trimmed of its transparent border.

## License

Copyright © 2026 Revdep

Ganimede Suggestions is free software: you can redistribute it and/or modify it under the terms of the GNU General
Public License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any
later version (GPL-3.0-or-later). It is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY. See
[LICENSE](LICENSE) for the full text.

Ganimede Suggestions is not affiliated with or endorsed by any of the search engines it can use. Their names belong to
their owners.
