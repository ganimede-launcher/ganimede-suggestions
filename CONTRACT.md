# Contract between Ganimede and Ganimede Suggestions (v1)

This file is the only source of the contract. Ganimede (`org.ganimede.launcher`) has no internet permission;
Ganimede Suggestions (`org.ganimede.suggestions`) is the only part that goes online. Both repositories keep the
vectors at the end of this file in a test.

## 1. Who may call

| Item | Value |
|---|---|
| Permission | `org.ganimede.suggestions.permission.USE`, `android:protectionLevel="signature"`, defined by the plugin |
| Where it is set | `android:permission` on the provider and on `PhotoActivity`; both are `exported="true"` |
| Caller | declares `<uses-permission android:name="org.ganimede.suggestions.permission.USE" />` and `<queries><package android:name="org.ganimede.suggestions" /></queries>` |
| Refusal | a caller without the permission gets `SecurityException` from Android, before any plugin code runs |
| Caller's own check | before every request the caller checks `PackageManager.checkSignatures(own package, "org.ganimede.suggestions") == SIGNATURE_MATCH`; the permission protects the plugin, this protects the caller from a fake plugin |

The plugin has no caller check in code and answers every app that holds the permission.

## 2. Suggestions: the provider

| Item | Value |
|---|---|
| Authority | `org.ganimede.suggestions` |
| Request | `ContentProviderClient.query` on `content://org.ganimede.suggestions/v1/suggest?engine=<name>&q=<text>`; values encoded as `URLEncoder.encode(…, "UTF-8")`, read with `Uri.getQueryParameter`. Projection, selection and sort order are ignored |
| Client | unstable (`acquireUnstableContentProviderClient`), with a `CancellationSignal` |
| `engine` | one of `DuckDuckGo`, `Brave Search`, `Startpage`, `Kagi`, `Ecosia`, `Qwant`, `Bing`, `Google`. The caller sends `DuckDuckGo` when its engine has no suggestion service (Perplexity). Unknown name: empty cursor, no network request |
| `q` | 2 to 100 UTF-16 units after `trim`; outside the limits: empty cursor, no network request |
| Missing `engine` or `q`, path other than `/v1/suggest` | `null` |
| Answer | a cursor with one column, `SearchManager.SUGGEST_COLUMN_TEXT_1` (`suggest_text_1`): the engine's rows in its order, at most 20, each at most 100 UTF-16 units. Rows are not cleaned, deduplicated or compared with `q`: the caller does that and keeps at most 8 |
| The engine answered no rows | empty cursor (the caller may cache it) |
| Network failure (status other than 200, timeout, body over 64 KiB, invalid JSON) | `null` (the caller does not cache it) |
| Refusal 429 on a dual-stack host | asked once more over the host's IPv4 address, within the same 3000 ms; any other status, or a host with one family only, is a network failure |
| Cancellation | the signal closes the HTTP connection; before answering (`null` or a cursor) the plugin calls `throwIfCanceled()`, so a cancelled request ends in `OperationCanceledException` |
| Exceptions | inside `query()` the plugin catches its own exceptions and answers `null`; only `OperationCanceledException` leaves its code |
| Times | plugin: 1500 ms to connect, 1500 ms per read, 3000 ms to read the whole answer; the caller cuts at 3000 ms anyway |
| Other provider methods | `getType` → `null`, `insert` → `null`, `update`/`delete` → 0, `call` and `openFile` as inherited: none does work or network |

### Icons for the caller's settings

Two `<meta-data>` on the `<provider>`, each with `android:resource` pointing at a drawable of the plugin (its icon in
colour on its tile):

| `android:name` | Drawable | Shown by the caller |
|---|---|---|
| `org.ganimede.suggestions.icon.light` | light tile (`src/main/res/drawable/ic_light.xml`) | on a dark theme |
| `org.ganimede.suggestions.icon.dark` | dark tile (`src/main/res/drawable/ic_dark.xml`) | on a light theme |

The caller reads them with `resolveContentProvider(…, GET_META_DATA)` and `PackageManager.getDrawable`, and shows them
untinted. A missing entry means no icon. The file names are not part of the contract; the meta-data names are.

## 3. Photo search: the activity

| Item | Value |
|---|---|
| Activity | `org.ganimede.suggestions/.PhotoActivity`, `exported="true"`, `android:permission` as in §1, no intent filter (started by component only) |
| Start | `startActivity` with an explicit Intent, without `FLAG_ACTIVITY_NEW_TASK`: the screen lives in the caller's task |
| Result | none: no result code, no result Intent. Bing and TinEye open with `ACTION_VIEW` and `FLAG_ACTIVITY_NEW_TASK`. Google Lens opens the non-exported `LensActivity` in the same task, carrying the upload response cookies. `PhotoActivity` then finishes |
| `engine` (String extra) | one of `Google Lens`, `Bing`, `TinEye`; anything else or absent: the activity finishes at once, drawing nothing |
| Photo (optional) | `setData(uri)` + a `ClipData` with the same `content://` URI + `FLAG_GRANT_READ_URI_PERMISSION`. Without a photo the plugin offers its own choice (gallery or file). The caller never opens the URI: it only passes on the grant it received |
| `style` (Bundle extra) | the closed list below |

### Google Lens session (internal)

`LensActivity` uses the system WebView. Each 303 `Set-Cookie` field is installed individually against the upload URL
(`https://lens.google.com/v3/upload`), before the validated Location is loaded. It is not a request cookie header:
Domain, Path, Secure, HttpOnly, SameSite and Expires remain intact. No cookies are copied to the user's browser. Lens
needs them: without them the results page never showed (`LiveLensCheck`, 12/12/2026).

`PhotoActivity` sends a photo to Google Lens only after checking that Lens can show the results: a WebView can be created
and runs document-start scripts and proxy override. Otherwise the photo never leaves and the plugin shows "Google Lens is
not available on this phone"; `LensActivity` makes the same check again.

What `LensClient` and `LensPolicy` let through, in `shouldOverrideUrlLoading` and `shouldInterceptRequest` alike: HTTPS
on port 443 (implicit or explicit), without userinfo, and only these hosts and paths (a prefix if it ends with `/`):

| Host | Paths | Purpose |
|---|---|---|
| `www.google.com` | `/search`, `/goto`, `/sorry/`, `/recaptcha/` | the results; a result's link (an opaque redirect to its site, which opens in the browser); Google's captcha when it suspects automation |
| `google.com`, `lens.google.com` | `/search` | results under another Google host |
| `consent.google.com` | all | Google's consent ("Reject all" posts to `/save`) |
| `www.gstatic.com`, `fonts.gstatic.com` | all, never as a document | cookieless static scripts, styles and icons |

Only the first three rows can be a document, of the page or of a frame (a navigation, or a request whose `Accept` asks
for `text/html` first): a document on a CDN would show anyone's HTML under the "Google Lens" title, so it is blocked. Every other request gets an empty 403, every other page does not load; a page on a site that is not Google's
opens in the user's browser. The paths come from recorded real searches (method, host and path of every request, with
`LiveLensCheck` showing results after each family was blocked, 12/12/2026; three more searches recorded on 12/12/2026
used no CDN host but these two, as the result thumbnails come inline). Blocked, each seen in those searches:
`/gen_204` and `/httpservice/retry/jserror` (telemetry, error reports), `/url` (a result's click ping), `/async/folsrch`
(the AI overview, which then stays "processing"), `/xjs/` and `/images/` (lazy scripts, styles, logos), `play.google.com/log`,
the OneGoogle RPC on `ogads-pa.clients6.google.com`, `lens.google.com/qfmetadata`, and `lens.usercontent.google.com`
(Lens's copy of the photo the user already has: the query image stays blank).

Before any page script, a document-start script (`androidx.webkit`) deletes what would bypass `shouldInterceptRequest`
or outlive the page: `WebSocket`, `WebSocketStream`, `WebTransport`, WebRTC (`RTCPeerConnection` and its kin), `Worker`,
`SharedWorker`, `fetchLater`; and `navigator.sendBeacon`. Lens shows its results without any of them. A WebView without
document-start scripts or proxy override does not open Lens, as one without WebView. A new blank frame gets no
document-start script, so a script can take these constructors from it: while Lens is open, the WebView's network
(`ProxyController`) sends every request but https on port 443 to the hosts above, loopback included, to a proxy that
refuses (`127.0.0.1:9`), so its WebSockets reach no host (`ws`/`wss` to Lens's hosts too, which would skip the path
allow-list) and its WebTransport only Lens's hosts; the override is cleared when Lens closes and never touches the
provider's HTTP, which does not use WebView. **Limits:** WebRTC's UDP does not go through the proxy: a script that takes
`RTCPeerConnection` from a blank frame can still send STUN packets to any host (seen on WebView 124), and WebView offers
an app no setting against it. `X-Requested-With` (the plugin's package name) stays on every request: WebView no longer lets an
app remove it (an empty `setRequestedWithHeaderOriginAllowList`, restricted and deprecated in androidx.webkit 1.18, still
sent it on WebView 124). `Accept-Language` carries all the phone's languages on every request
(`it-IT,it;q=0.9,en-US;q=0.8,…` on WebView 124): WebView builds it from the app's locale list, and an app can replace it
only on a page it loads itself (`loadUrl`'s headers), never on that page's own requests.

The User-Agent is Chrome's reduced one: `Linux; Android 10; K; wv` instead of the phone's model, build and Android
version, and Chrome's major version only (`Chrome/124.0.0.0`). The client hints carry no model, no Android version and no full Chrome version (an
overridden User-Agent empties them; `LensActivityFlow` checks it). WebView's usage metrics and Safe Browsing are off
(`android.webkit.WebView.MetricsOptOut`, `android.webkit.WebView.EnableSafeBrowsing` and the setting), and so are
attribution reports where WebView has them. Third-party cookies are off.
No JS bridge; file and content access, mixed content, multiple windows and pop-ups are off; geolocation, camera,
microphone and notification requests are denied; nothing downloads (no `DownloadListener`). Service-worker network
access is blocked. The photo is read only from a `content://` URI.

No cookie is kept: opening Lens deletes every WebView cookie, WebStorage and the cache before the upload's cookies are
installed, and closing it deletes them again, so Google asks for consent every time. A crashed renderer closes Lens,
which deletes the same way. If Android kills the process, the plugin's next start (`SuggestProvider.onCreate`) deletes
WebView's data directory (`app_webview`) and cache before any WebView exists. These stores belong only to the plugin, not
to the user's browser. Rotation and the dark theme keep the session (`configChanges`). Back steps back through the
page's history, a frame's included (a tap in Google's consent or captcha), before it closes Lens.

Manual check: `LIVE=1 tools/instrument.sh SERIAL -e class org.ganimede.suggestions.LiveLensCheck`.
It downloads the real [Fronalpstock photograph by Hannes Röst](https://commons.wikimedia.org/wiki/File:Fronalpstock_big.jpg)
([CC BY-SA 3.0](https://creativecommons.org/licenses/by-sa/3.0/)) into private cache; CleanPhoto resizes it and removes metadata.
No photograph binary is stored in the repository. Optional `-e lensPhoto URI` uses a different, already readable photo.
A screenshot is saved as `live-lens-results.png` in TestStorage for manual inspection.
The check presses "Reject all" when Google asks for consent, then wants at least two loaded result thumbnails on the
results page, then taps a result and wants its site to open in the browser (Google's `/goto` link redirects there);
changing Google markup or a captcha requires inspection.

Tests: on API 33 and later a WebView without document-start scripts fails Lens's tests. The CI's API 26 image
(`google_apis`) has a WebView without them, so there only the "not available" path runs.

### Keys of `style` (closed list)

| Key | Type | Use |
|---|---|---|
| `scrim` | int, ARGB | behind the screen |
| `sheet` | int, ARGB | page background, bottom bar |
| `card` | int, ARGB | cards |
| `text` | int, ARGB | text |
| `ripple` | int, ARGB | touch feedback |
| `accent` | int, ARGB | crop border, filled button |
| `accentText` | int, ARGB | glyphs, progress |
| `onAccent` | int, ARGB | text on the filled button |
| `lang` | String, language code (`en`, `it`, `fr`, `es`, `pt`) | language of the screen |
| `fontFamily` | String | system font family |
| `fontAsset` | String or absent | path of a font in the caller's assets |
| `fontAxes` | String | font variation settings for `fontAsset`; `""` for the default system font |
| `fontWeight` | int | weight for `fontAsset` |

- Missing key: the colour of the plugin's DeviceDefault theme (system light or dark), the system language, the system
  font. Unknown key: ignored. An empty or absent `style` still draws the screen.
- `fontAsset` is read from the assets of `org.ganimede.launcher`, and only after
  `checkSignatures(own package, "org.ganimede.launcher") == SIGNATURE_MATCH`; otherwise `fontFamily` is used.

## 4. Changes

An incompatible change is a new path (`/v2/…`) or an activity with another name, never a new meaning for an existing
path, key or extra. That is why no version number travels in the requests.

## 5. Vectors (kept in a test by both repositories)

| Vector | Expected |
|---|---|
| `content://org.ganimede.suggestions/v1/suggest?engine=Brave+Search&q=citt%C3%A0+pi%C3%B9` | valid: engine `Brave Search`, text `città più` |
| `content://org.ganimede.suggestions/v1/suggest?engine=DuckDuckGo&q=a%26b%3Dc` | valid: engine `DuckDuckGo`, text `a&b=c` |
| `content://org.ganimede.suggestions/v1/suggest?engine=DuckDuckGo&q=a` | empty cursor, no network request |
| photo engines | exactly `Google Lens`, `Bing`, `TinEye` |
| `style` keys | exactly the thirteen of §3 (`fontAsset` only when the font is an asset) |
