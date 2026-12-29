# HAQt

<img src="android-runtime/app/src/main/res/drawable-nodpi/haqt_icon.png" alt="HAQt project logo" width="144" height="144">

See [CHANGELOG.md](CHANGELOG.md) for versioned changes and known limitations.

[View the complete desktop, HAMC and Android screenshot gallery (12 images)](docs/screenshots.md).

**Your dashboards. Your devices. A lightweight native client.**

HAQt is an unofficial, native Qt Widgets desktop client for Home Assistant,
with an optional Music Assistant station in the same process. It uses the
server APIs directly rather than shipping Chromium, Electron, or a WebView.
The Home Assistant and Music Assistant web/mobile interfaces stay untouched.

> **Development alpha (0.1.0a0).** This is a public development preview,
> not a finished universal replacement for Lovelace. No affiliation with the
> Home Assistant or Music Assistant projects is implied.

## Why HAQt?

HAQt adapts to your existing setup rather than requiring you to redesign your
home around a predefined dashboard. It discovers the dashboards you can access,
translates their supported controls into native widgets, and keeps your
automations, integrations and media services on the original servers.

- A native, resizable interface built around your dashboard's views, cards,
  entities, labels and actions, with no required dashboard theme.
- One process can host Home Assistant and Music Assistant; media playback
  and lighting automation remain on their respective servers.
- Large buttons, native sliders, adaptive layout and scrolling for narrow
  touch panels, including 400 × 1280 portrait and 320 × 1024 scaled views.
- Existing dashboards are discovered via the authenticated Home Assistant
  API. Their view and group structure, labels, state and supported actions
  become native Qt controls.
- **Custom Card Inspector:** inspect a selected same-origin JavaScript
  resource without executing it, extract literal entity/service references,
  review native read-only mappings and action buttons, or export an unapproved
  adapter draft. Inferred actions are not automatically enabled or executed.

In one initial real-world prototype, two dedicated Chromium app windows used
about 966 MiB proportional RAM; the one-process native version used about
126 MiB after both servers were connected (87% lower). This is a
configuration-specific observation, not a universal memory guarantee. A later
prototype measurement on the same host was approximately 174 MiB for the native
Music station and 233 MiB with the fullscreen HAMC view open. These are summed
proportional set size (PSS) samples, not a comparison with the official mobile app.

## Feature overview

| Area | What's implemented in the development alpha |
| --- | --- |
| Dashboard discovery | Authenticated discovery of accessible dashboard definitions and authored views; ordered native navigation and a discovered-entity overview for frontend-generated dashboards. |
| Real-time information | Home Assistant state snapshots and subscribed state changes; connection status, reconnect handling, disabled command controls when disconnected. |
| Automation and controls | Native controls for lights, switches, booleans, selections, numeric and text inputs, timers/date-time inputs where supported, media players, covers and climate. Existing server automations remain authoritative. |
| Lighting | Power, brightness, RGB/hue, white temperature within device capabilities, and native effect selection where exposed by the integration. |
| Native layout | Adaptive column counts, stacked navigation on narrow windows, scrolling, touch gesture support, wrap-aware controls, and configurable typography and colors. |
| Theme integration | Follow dashboard/server theme where available, system palette, light/dark presets, custom palette import, consistent visual tokens across both HA and optional MA. |
| Compatibility | Per-dashboard mapping counts, explicit unsupported features and actions, and browser fallback; a malformed card does not have to take down the entire view. |
| Custom integrations | Inspect selected local custom-card resources, identify static entity/service references and review native adapter candidates. |
| Voice and text Assist | Native text conversation and an opt-in voice pipeline where available. Real microphone and audio output compatibility still require device testing. |
| Music Assistant | Optional direct-server native media browser, queue controls, output player selector, search, playback, and AI Radio controls where the server exposes them. |
| Troubleshooting | Local bounded diagnostics, verbose mode, rendering/layout snapshots, exception categories, compatibility counts, and an editable Send Bug Report workflow. |
| Private mobile packaging | Reviewed dashboard export, direct Android toolchain verification, local signing, and a native Android runtime with optional independent Music Assistant API support. |

### Architecture

```text
Existing Home Assistant server       Existing Music Assistant server
          | authenticated API                   | authenticated API
          |                                      |
          +----------- HAQt native client -------+
                           |
              dashboard model / widget renderer
                           |
           desktop window, touch panel, or APK export
```

HAQt is a **client**, not a replacement Home Assistant or Music Assistant server.
It does not move your scenes, automation schedules, playlists, media providers,
or device integrations to another host. Existing browser and mobile access
continues to work. Home Assistant and Music Assistant enforce their own account
permissions; HAQt does not bypass them.

## Install (Linux development preview)

Prerequisites: Python 3.11 or newer, a Linux desktop session (Wayland or X11),
and standard Qt runtime system dependencies. The installer checks for an
existing compatible PySide6 installation, then creates a user-level virtual
environment and installs missing Python dependencies. It does not use
administrator privileges, modify your HA server, or import browser credentials.

Clone and install the source:

```sh
git clone https://github.com/SirFork1988/HAQt.git
cd HAQt
./install.sh
"$HOME/.local/bin/haqt" --configure
```

Or use an existing Python virtual environment:

```sh
python -m pip install .
haqt --check
haqt --configure
```

For the following Android-builder commands, activate the installer-managed environment with
`source "$HOME/.local/share/haqt/venv/bin/activate"` (or use the existing virtual environment).

The first launch asks for your Home Assistant server origin, and optionally
a Music Assistant HTTPS origin. For Home Assistant, authorize through the
normal browser sign-in using OAuth and return to HAQt. Subsequent launches
reuse the OS credential wallet if it is available. We recommend HTTPS; HTTP
on a trusted local network requires an explicit warning acknowledgement.
If you change server addresses, run `haqt --configure` again.

For a narrow touch-panel preview:

```sh
haqt --size 400x1280
```

Actual monitor assignment, touchscreen calibration and OS scaling are handled
by the desktop compositor rather than the browser. HAQt works in ordinary
resizable windows; it does not take over the display, confine the system
pointer, or alter monitor configuration.

### Everyday use

1. Open HAQt and complete the server sign-in.
2. Select a dashboard and a view from the navigation selectors.
3. Use native controls to inspect device state and invoke supported actions.
4. Open **Tools & appearance → Compatibility** to see mapping totals.
5. Select **Appearance** to follow your Home Assistant theme, use the OS
   palette, choose a preset, or import a custom color/font/radius palette.
6. If configured, open Music Assistant within the same HAQt window. It
   inherits HAQt's selected appearance and adapts the library/player layout
   to the available space.
7. Return to Home Assistant by selecting its dashboard or view. Use
   **Open original web view** for unsupported or advanced settings.

## How HAQt adapts

| Your existing setup | Native client behavior |
| --- | --- |
| Multiple dashboards and views | Discovers accessible dashboards, preserves supported view and card ordering, and makes each view navigable. |
| Different device types | Chooses controls based on entity domain, state, and supported capabilities. |
| Desktop, tablet and narrow touchscreen | Resizes and reflows native controls with touch-sized targets and scrolling where needed. |
| Custom cards | Inspects explicitly chosen local resources, proposes mappings, and lets users review supported actions. |
| Music Assistant (optional) | Adds a music station within the same application without requiring a second browser process. |

HAQt follows the Home Assistant view or server-default palette when the API exposes supported theme tokens, falling back to your desktop’s own palette. Use **Tools & appearance →
Appearance** to select the system, light, dark, warm, an available Home Assistant theme,
**72** grouped and searchable native presets with a preview, or import your own JSON palette.
Preset selections persist by stable ID; HAMC retains its independent appearance. Home Assistant theme availability depends on
the server API; literal supported theme tokens are mapped to the native
interface. Both stations use the same palette. Changes are local to HAQt and
do not modify your server or execute dashboard CSS.

The layout adapts to the available logical width, from compact phone-sized
windows and portrait touch displays through ordinary desktop and ultrawide
displays. Narrow views use fewer columns and larger touch targets; wide views
use the available width for additional columns. Vertical scrolling preserves
access to controls when the available height is limited. Screen scaling
continues to be handled by Qt and the OS.

Import a JSON palette with literal color values, optional font size (10–24
pixels) and widget corner radius (0–32 pixels), and optional installed font family, for example:

```json
{
  "primary": "#146ea8",
  "accent": "#1f7a59",
  "background": "#15191f",
  "card": "#232a31",
  "text": "#f0f3f5",
  "muted": "#b8c3ce",
  "border": "#56636f",
  "control": "#303a44",
  "font_size": 14,
  "font_family": "Noto Sans",
  "radius": 10
}
```

Home Assistant's equivalent color keys, such as `primary-color`,
`primary-background-color`, `primary-text-color` and `card-background-color`,
and light/dark mode overrides are supported, as are bounded color variable
references and literal RGB colors. Arbitrary CSS, JavaScript, remote font downloads,
animation rules and exact browser-rendered styling are not automatically
converted. Unsupported styling remains available in the original web client.

## Dashboard compatibility

HAQt preserves supported card semantics, order and explicit actions, not the
pixel-perfect browser DOM. It includes native controls for common entities
and standard cards (buttons, entities, tiles, media controls, lights, numeric
and selection controls, markdown, conditional/group layouts, gauges and
thermostats). A compatibility report identifies unsupported cards, features,
alternate actions and frontend-generated dashboard strategies.

Some original visual details, dynamic custom JavaScript, card mods, charts,
cameras, map and energy views require additional native adapters. When a card
or view cannot safely be mapped, HAQt offers **Open original view** rather than
silently omitting it. The generated Overview can expose an ordinary entity
overview as a fallback; it is not represented as an exact clone of the HA
frontend strategy.

### Standard cards and control behavior

| Card or control | Native behavior |
| --- | --- |
| Button, tile, entity | Names and entity state, supported toggle/details actions and explicit configured service calls. |
| Entities, sensor, gauge, glance | Ordered entity rows, state/units, a native gauge or grouped summary. |
| Light | Power, brightness, RGB/hue, white temperature and device-reported effect choices. |
| Input boolean, switch, number, text, select | Controls appropriate for the exposed entity domain and constraints. |
| Thermostat / climate, media control, cover | Basic supported mode, temperature, transport, volume or open/stop/close actions. |
| Markdown | Native rich-text rendering; supported server templates are evaluated through the authenticated HA API. |
| Grid, horizontal/vertical stack, section | Nested adaptive native containers; child order preserved. |
| Conditional | Recognized state/numeric/logical conditions; unsupported semantics are reported. |
| Frontend-generated or unsupported custom card | Compatibility warning and original-view fallback rather than guessed behavior. |

Support depends on the card configuration and entity capabilities exposed by
Home Assistant. HAQt does not reproduce arbitrary browser DOM/CSS, advanced
chart, camera, map, picture, alarm or energy interactions automatically.
See [full compatibility details](docs/compatibility.md).

## Custom Card Inspector

1. Select the custom card or choose **Inspect custom**.
2. Select its registered same-origin JavaScript resource (or enter its local
   resource URL if the registry is unavailable).
3. Review the extracted literal entity IDs, service names and candidate labels.
   Dynamic calls remain unresolved.
4. Use a read-only native mapping, or explicitly review a service, exact target
   entity and JSON data before creating a button. A reviewed button requires
   confirmation when activated. The inspector does not execute the source.
5. Export an unapproved JSON draft for further development if desired.

The inspected source is not stored or shared; user-approved mappings are kept
locally, scoped to the chosen instance. JavaScript-to-Qt equivalence cannot be
proved from source inspection alone.

## Optional Music Assistant

Music Assistant is optional. Its native station runs inside HAQt's existing
QApplication, so there is no second web engine or independent desktop client.
It inherits the same Home Assistant-derived theme tokens, including colors,
typography, control borders, and corner radii. It uses its own authenticated
server connection; Home Assistant access does not automatically grant Music
Assistant access.

- Browse playlists, artists, albums, tracks, favorites, radio and recent plays.
- Search and filter media collections; open a collection to browse its contents.
- Select the output player, view its current track and artwork where available,
  adjust volume, seek, play/pause, skip and stop.
- Browse the queue and use play now, play next, add, reorder/remove, repeat,
  shuffle and available crossfade controls.
- Review the available AI Radio hosts, sections and stations; use supported
  DJ and show controls. Availability depends on your Music Assistant installation.
- Compact touch navigation rearranges library, queue and player controls for
  narrow displays; larger windows keep the library and queue side by side.
- Authentication uses the Music Assistant server directly; credentials remain
  scoped to the configured HTTPS origin. Playback is performed by that server
  on the selected player, not streamed through HAQt's UI.

Provider installation, advanced server administration and unsupported controls
remain in the original web interface. Initial API integration was tested with
Music Assistant 2.11.2/schema 133. See [Music Assistant setup and API details](music_native/README.md).

## HAMC — Home Assistant Media Center

Launch **HAMC** using the button in HAQt or Music Assistant for a native fullscreen, dark-blue media center with large cover art, library browsing, advanced Library/Spotify search with result categories, queue, player choice, Lyrics and supported playback controls. It uses the existing Music Assistant connection and a dedicated selection of twelve persistent HAMC themes independent of the ordinary dashboard; neither opening nor exiting starts or stops playback. Use arrow keys, Tab, Enter, mouse or touch; Escape returns to the ordinary HAQt window. See [HAMC usage and compatibility](docs/hamc.md).

## Private Android apps: HAQt APK Builder (development alpha)

The APK builder turns supported, reviewed dashboard structure into a private
Android application. The desktop renderer is Qt; the Android renderer uses
native Android widgets and the same type of declarative dashboard model,
rather than embedding a web browser or porting platform-specific desktop widget
binaries. The Android runtime includes separate Home Assistant and optional
Music Assistant connections, native device and player controls, responsive
navigation, and the portable color, typography scale and radius from the exported
desktop theme, with system/light/dark/warm-color appearance alternatives and **72** shared, categorized native presets (including 18 light palettes and dedicated high-contrast options). Both
mobile stations share the selected palette.

### From desktop to a personal APK

1. Select **Tools & appearance → Export Android dashboard** in the desktop
   app. Choose the app name and application ID, review compatible and omitted
   items, and save a private manifest. Explicit service actions remain disabled
   unless individually reviewed through the CLI workflow.
2. Install an Android SDK with platform 35 and recent build tools plus Java
   Development Kit 17. Use the official SDK and JDK downloads; HAQt never
   silently installs toolchains or accepts their agreements.
3. Check your toolchain, create a private signing key once, and build with
   the bundled native Android source template:

```sh
haqt-android doctor --sdk "$ANDROID_SDK_ROOT" --jdk "$JAVA_HOME"
haqt-android keygen --jdk "$JAVA_HOME" --keystore personal.jks
haqt-android build \
  --sdk "$ANDROID_SDK_ROOT" --jdk "$JAVA_HOME" \
  --template ./android-runtime --manifest haqt-dashboard.json \
  --keystore personal.jks --alias haqt --output my-haqt.apk
```

The build is local: compile native Java, package resources and manifest,
convert bytecode to DEX, align the APK, sign it, and verify the signing
certificate and alignment. Gradle is not required by the default build path.
The generated APK is an ordinary sideloadable Android package. Keep its original
application ID and signing key for later updates. Do not publish a personal APK,
dashboard manifest, or signing key to GitHub.

### Android capability boundaries

- Native read-only entity states and supported light, switch, climate, cover,
  and media controls depend on the exported manifest and runtime support.
- Optional direct Music Assistant WSS integration provides player selection,
  library browsing, search, queue viewing, play/next/add and transport/volume.
- The phone requests HTTPS server origins and per-device tokens during setup;
  tokens are encrypted with Android Keystore-backed storage and never baked
  into the build. The optional Sendspin variant additionally observes connectivity
  state and uses an opt-in foreground media service/notification in v7; music playback requires no microphone access. Optional reviewed voice Assist asks for microphone permission only when the user explicitly invokes it.
- Unsupported cards, dynamic JavaScript, arbitrary service payloads and
  unreviewed inferred actions are omitted/reported. This early export does
  not produce an indistinguishable pixel-perfect desktop clone, or copy
  arbitrary desktop theme CSS. Existing mobile/web UI remains the fallback.
- A complete native runtime was compiled, signed, and inspected using a
  synthetic dashboard and a privately built instance-specific alpha. Initial phone installation and Home Assistant login have been confirmed; the upgraded lighting controls, local playback and physical touch acceptance still require live testing.

For individually reviewing literal service actions, CLI inspection/export,
the manifest schema, alternative Gradle template support, and signing
instructions, see the detailed [Android APK Builder guide](docs/android-builder.md).

## Diagnostics, renderer troubleshooting, and bug reports

HAQt has a local, privacy-preserving diagnostics facility. It is designed to help
diagnose native Qt rendering, scaling, compositor, layout, login, and renderer
compatibility issues even when the application successfully starts but a screen
does not look as expected.

### Collecting a useful report

1. Launch HAQt normally. If the issue is intermittent, open the **Tools & appearance → Diagnostics /
   Send Bug Report** action and enable **Verbose local diagnostics** before
   reproducing it. You can turn verbose logging off after the issue is observed.
2. Reproduce the issue using the dashboard or native controls. Note which
   screen size or desktop/session was affected, the steps you performed, and
   what you expected versus what you actually saw.
3. Reopen the Diagnostics / Send Bug Report dialog and choose **Refresh
   snapshot**. The report captures the current window, display geometry,
   scaling and renderer-compatibility totals. A successful run can report
   a visual glitch; a crash is not required.
4. Edit the title and report preview. Replace the placeholder under “What
   happened?” with the reproduction steps. Please do not add credentials,
   device names, entity IDs, private server URLs, local file paths or
   developer-console dumps. Review the entire report.
5. **Copy report** or **Save report…** creates a local copy only. To share
   the reviewed report, choose **Send Bug Report…** and approve the explicit
   confirmation. This opens the HAQt GitHub issue form; it does not
   authenticate, create an issue, or submit a report on your behalf.

The issue is only created when **you** submit it on GitHub. If the report is
too large for a safe prefill link, HAQt copies the report locally and opens
an issue form with only the title. Paste the body yourself and review it
before submitting. If the browser cannot be opened, use Copy or Save and
navigate to https://github.com/SirFork1988/HAQt/issues/new manually.

### Local log locations and limits

- Linux: `$XDG_STATE_HOME/haqt/diagnostics.log`, or
  `~/.local/state/haqt/diagnostics.log` when XDG_STATE_HOME is not set.
- Windows: `%LOCALAPPDATA%/HAQt/diagnostics/diagnostics.log`.
- macOS: `~/Library/Logs/HAQt/diagnostics.log`.

The log rotates at 128 KiB and keeps two previous files (a maximum of about
384 KiB across three files). Each event has a fixed allowlist. On POSIX, new
logs are created with owner-only permissions. If local writing is unavailable,
HAQt retains a bounded in-memory event history for the running session.
Graphics-driver error storms are rate-limited. Verbose mode records additional
diagnostic events but does **not** enable raw network, payload, credential,
dashboard, source-code, or exception-message logging.

Typical useful diagnostic context includes:

| Context | Included | Deliberately excluded |
| --- | --- | --- |
| System | Python/Qt/PySide versions, numeric kernel version, platform type | Hostname, custom environment variables, process arguments |
| Display | Qt platform, broad session/desktop family, display count, resolution, scale, refresh, window size/state | Display model, serial, hardware IDs, EDID, window title |
| Renderer | Supported/unsupported counts, timing and failure counts, widget totals | Exact plugin/card names, HA configurations, source |
| Errors | Fixed-category error and component, line numbers when available, sanitized Qt cause categories | Exception message, full traceback path, arbitrary error text, credentials |
| Report | A bounded recent structured log and current successful/failing layout snapshot | Any automatic network upload |

Automatically generated reports exclude common identifying data by construction.
The editable text preview also filters recognizable URLs, entity IDs, email
addresses, tokens, IP addresses, and paths. It cannot automatically recognize
every possible personal detail you type; review the text before opening the
GitHub issue form. For a prefilled report, GitHub receives the title and body
in the prefill URL, and the browser may retain that URL in its history.

### Developer integration

Initialize local diagnostics before normal startup, then capture the Qt
runtime and window once available. Keep renderer/connection event fields
structured and allowlisted; never pass user data or full exception strings.
For a GUI report, call `report_dialog` with the current aggregate
compatibility summary. It takes a fresh snapshot and supports reports of
successful but misrendered layouts.

```python
from haqt.diagnostics import install
from haqt.report_dialog import report_dialog

diag = install(verbose=False)
diag.capture_startup(app, window)
diag.log_event("render", supported=12, unsupported=4, duration_ms=38)
diag.capture_layout(window, compatibility=aggregate_reports(configs))
report_dialog(window, diag, compatibility=aggregate_reports(configs))
```

The exception hooks record only safe local metadata and restore original hooks
when closed. The report dialog does not make API calls and requires no
GitHub token or extra telemetry dependency.

For launch failures or diagnostics without connecting a server:

```sh
haqt --verbose-diagnostics
haqt --bug-report
```

## Development and tests

```sh
QT_QPA_PLATFORM=offscreen python -m unittest discover -s tests
QT_QPA_PLATFORM=offscreen python -m tests.ui_check
QT_QPA_PLATFORM=offscreen python -m unittest music_native.test_native music_native.test_ui
```

The tests use artificial data and do not connect to a home or play music.
They cover authentication request state, discovery, card semantics, custom-card
inspection, theme validation, synthetic layout sizes (240×480 through
3840×2160), shared Music Assistant styling, fallback for malformed cards,
sanitized diagnostics and report consent, and Android manifest/build safety.
A separate real SDK smoke build verifies the Android compiler, packager,
signature, alignment and exported asset.
Add a normal-user and admin fresh-instance acceptance run before distributing
a production package. See [architecture and safety](docs/design.md) and
[compatibility details](docs/compatibility.md).

## Privacy, project status and credits

No personal dashboard, instance URL, media library, or token is shipped with
HAQt. The installer and app have no telemetry. Credentials are stored with
supported OS secure credential stores; if a store cannot save the session,
sign-in is session-only. The original HAQt client source is available under the [MIT license](LICENSE).
Optional upstream dependencies, including Qt/PySide6 and the separately fetched
Sendspin SDK, retain their respective licenses. This is an independent development
alpha and third-party logos, album artwork, and server content are not licensed by HAQt.

HAQt is an independent, unofficial client. Home Assistant, Music Assistant
and Qt are their respective projects. Primary documentation:
[Home Assistant WebSocket API](https://developers.home-assistant.io/docs/api/websocket/),
[authentication API](https://developers.home-assistant.io/docs/auth_api/),
[custom cards](https://developers.home-assistant.io/docs/frontend/custom-ui/custom-card/),
[Music Assistant contributors](https://contributors.music-assistant.io/),
[Qt for Python](https://doc.qt.io/qtforpython-6/).


### Compact lighting controls and portable dashboard styling (Android alpha)

Light cards now start as compact rows showing the name, current power, brightness when reported, and a color swatch. Tap the fixture name to expand a single set of capability-aware native controls. Color-capable lights have a touch color wheel, accessible hue and saturation sliders, color presets and a preview; temperature-capable lights have a warm-to-cool range and presets. Brightness and supported transition time have labeled sliders and one-step adjustment buttons. Controls send a deliberate Apply request, not a flood of commands while dragging. Supported devices also expose their reported native effects. Non-color, unavailable, and unsupported controls stay restricted. Refreshes preserve the expanded draft and update compact state readbacks.

The same imported palette and geometry apply across Home Assistant and the optional Music Assistant station. The mobile **Appearance** menu includes color-swatch previews; choose a preset or retain the imported dashboard. Preferences persist across app launches. Presets are literal local colors and native geometry, not executable themes; the optional APK manifest app field `default_mobile_theme` accepts a preset ID as a starting preference without overwriting existing choices. Choose ordinary rounded cards or a segmented native console style with an accent rail, contrasting title strips, and responsive station buttons. The portable appearance accepts `layout_style` (`standard` or `segmented`) and `secondary` (literal hex color), in addition to primary/accent, background, text, border, font and radius. The desktop's theme importer recognizes optional `haqt-layout-style` and `haqt-secondary-color` theme keys. The converter does not execute arbitrary custom-card JS or CSS, and exact pixel parity with unsupported web components is not promised.

For advanced installations with custom light ownership/rotation, an **explicitly reviewed** local script adapter can be supplied to the Android export. It is never inferred from untrusted dashboard source. See the Android builder documentation for its narrow typed contract. The APK must be rebuilt with the same package ID and signing key to update an installed personal build without losing its saved connection.

The Android music station has a dedicated large Now Playing view, album artwork from the connected server's bounded same-origin image proxy, selected-player picker, transport, seek, volume, mute, queue shuffle, repeat, crossfade and autoplay where supported. Browse library categories or search the library, Spotify, or both, with result-type filters for artists, albums, tracks, playlists, genres and radio stations; genre and station searches are library-only when the Spotify provider does not support those result types. Opening collections and mapped genre tracks retains the previous search results and Back restores the previous level. Artist pages include the server-provided artist artwork/description and separate album/track browsing; catalog requests are decoupled from player refresh. Playback actions only occur on explicit user input. The standard Java build controls remote MA players. The optional Gradle build compiles the official pinned Sendspin SDK for real **This Device** playback, with encrypted pairing and exact registered-player identity. Local playback is explicitly opt-in. Android v16 remembers that opt-in for the saved Music Assistant connection and reconnects the same encrypted Sendspin identity whenever HAQt opens in the foreground. Upgrading from earlier versions requires one final Enable. Disable Your Device Playback or the notification Stop / disable revokes it, as does changing or forgetting the saved connection. No boot receiver, background restart after process death, or automatic play command is introduced. If the previously selected output was the phone, HAQt waits for the exact registered phone before restoring that selection. Foreground audio was confirmed on one device in v6. In v7 the Android media playback service owns the session across minimization, with a persistent notification and Stop action; actual background/lock-screen validation is pending. Android v13 refreshes Now Playing immediately on resume, reuses a foreground-only state connection, reads the selected player/queue every two seconds and uses the server clock for the live numerical timeline and scrubber. No UI polling runs in the background; the playback service owns local streaming separately. Android v14 also supplies the native media session with verified track title, artist, album, known duration and timestamped millisecond position. While the explicitly enabled local phone player is selected, a bounded service-owned read connection updates car Bluetooth/lock-screen metadata when foreground samples stop; it does not send playback commands. Ordinary Now Playing changes replace only the affected controls instead of the entire library. Display behavior and uninterrupted playback depend on the Android device and Bluetooth head unit and require physical testing. Android v15 keeps the same foreground media notification and session token, updating its track and artist after metadata/state changes so Android can reload the lock-screen card. Position-only samples do not repost the notification; privacy and foreground controls are unchanged. Android v12 adds partial CPU and Wi-Fi locks only during actual local streaming/buffering; these release on pause, interruption, failure, disable or teardown (stalled buffering expires after 60 seconds). Android can still restrict network access during deep Doze; if needed, allow unrestricted background usage in system App battery usage settings. The v4 build includes the Android coroutine dispatcher and reports privacy-safe startup failures; v5 corrects the mobile-client registration category and canonical player mapping, uses bounded registration refreshes, and reduces scroll redraws and unnecessary catalog requests. V6 suppresses stale aliases when exactly one matching Sendspin output is actually available; multiple live identity matches are still rejected. V7 adds a warmed command-only connection, measured server acknowledgment and no unsafe mutation resend. Artist track lists use a strictly bounded exact-credit fallback when the Spotify provider does not implement artist tracks. Actual foreground local playback was confirmed on a Pixel 9 Pro XL; other devices and background playback remain unverified. Both desktop and Android show bounded same-origin cover art for Now Playing and library/queue items; clicking Lyrics displays the current track’s server-provided lyrics when available. On desktop, click the cover tile to open a larger responsive Now Playing player with the full supported playback controls.

Custom-deck conversion now preserves explicit declarative groups, sections and read-only entity/status paths; unsupported behavior is visibly labeled. User-reviewed direct named scripts with no arguments and exact internal navigation are carried through without arbitrary template execution. A separate reviewed Roku adapter exposes the native remote and live source choices in the configured view.

The reviewed room-wide adapter optionally exposes Set Static Color with the same wheel, white temperature and brightness, All On/Off, and Switch to Regular Mode. In ordinary installations no script or room controller is guessed from the dashboard.

#### Optional native phone playback

See [the Android builder guide](docs/android-builder.md) for the pinned official Sendspin SDK checkout, JDK 21, Gradle and Android SDK prerequisites. Use the optional `--method gradle --sendspin-source /path/to/source` path for this player; the Java-only direct path remains smaller and requires no Kotlin dependencies.

### Reviewed AI Assistant controls (Android v8+)

Time-only schedule entities can be edited with a native time picker. A reviewed adapter can provide typed literal script arguments or a limited form, preview/execute confirmation, server responses, reviewed text and foreground voice Assist, read-only insight snapshots, and same-origin system links. Voice capture is opt-in, stops on leaving the app, and lasts at most 15 seconds per invocation. Actual supported pipelines and script fields are determined by the reviewed configuration; no instance-specific scripts or identifiers are included. Real-device voice/audio and action acceptance remain to be tested.

### Native Home Tools (desktop and Android v9)

History, Activity/Logbook, Energy, Map, Media Browser and To-do are native screens rather than web links. Desktop offers them in Tools & appearance; Android exports recognized Home Tools routes. Query windows and result counts are bounded. Energy uses configured recorder statistics (reports unconfigured if none), and the Map is a local coordinate/zone schematic without external tiles. Media browsing follows server-returned sources; supported playback and to-do mutations require explicit confirmation and Android export review. Actual Settings can open the existing Home Assistant administrative interface. These are native workflows, not exact replicas of every feature in the original application.

### Music item actions (desktop/HAMC and Android v11)

Select the item More / three-dot menu (or right-click in the desktop library). These native menus expose playback and queue options, provider-supported Endless Mix, favorite/star and library actions, and AI Radio station or Music Quiz lobby creation when available. Stars and library membership are distinct. Creating a station or quiz uses the connected server's genuine features and requires confirmation; neither starts playback automatically. Such features can depend on configured providers, hosts, venue and AI services. Quiz creation is not a full quiz-play UI.
