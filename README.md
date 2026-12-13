# Ganimede Suggestions

The non-free part of Ganimede, kept separate.

Ganimede is fully offline. This plugin adds web search suggestions and photo search, and it is the only part that goes online. Without it you get privacy with no compromise; with it, more features and less privacy. You choose.

It sends only what a search needs: the text you type to the engine you choose, the photo you pick to the photo engine you choose.

<details><summary>What was cut</summary>

Google Lens: cookies, storage and cache deleted every time it opens and closes, so Google asks for consent every time. The User-Agent hides the phone's model and build. Photos re-encoded without EXIF, at most 1600 px. Lens loads only Google's own pages and blocks telemetry addresses, WebSocket, beacons, location, camera, microphone, pop-ups and downloads. No analytics, no logs of what you search.

</details>

**Engines**: DuckDuckGo, Brave Search, Startpage, Kagi, Ecosia, Qwant, Bing, Google. Photo search: Bing, Google Lens, TinEye.

**Permissions**: `INTERNET` to ask the engines. A signature permission, so only a Ganimede signed with the same key can use it.

**Install** from F-Droid (marked *NonFreeNet*: it uses non-free network services) or from Releases. Then in Ganimede: Settings › Search › Web suggestions.
