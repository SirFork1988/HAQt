# HAQt

**Your dashboards. Your devices. A lightweight native client.**

HAQt is an unofficial, native Qt Widgets desktop client for Home Assistant,
with an optional Music Assistant station in the same process. It uses the
server APIs directly rather than shipping Chromium, Electron, or a WebView.
The Home Assistant and Music Assistant web/mobile interfaces stay untouched.

> **Development alpha (0.1.0a0).** This is a private development repository,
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
configuration-specific observation, not a universal memory guarantee.

## Install (Linux development preview)

Prerequisites: Python 3.11 or newer, a Linux desktop session (Wayland or X11),
and standard Qt runtime system dependencies. The installer checks for an
existing compatible PySide6 installation, then creates a user-level virtual
environment and installs missing Python dependencies. It does not use
administrator privileges, modify your HA server, or import browser credentials.

Clone this repository after you have access, then:

```sh
cd HAQt
./install.sh
haqt --configure
```

Or use an existing Python virtual environment:

```sh
python -m pip install .
haqt --check
haqt --configure
```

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
by the desktop compositor rather than the browser.

## How HAQt adapts

| Your existing setup | Native client behavior |
| --- | --- |
| Multiple dashboards and views | Discovers accessible dashboards, preserves supported view and card ordering, and makes each view navigable. |
| Different device types | Chooses controls based on entity domain, state, and supported capabilities. |
| Desktop, tablet and narrow touchscreen | Resizes and reflows native controls with touch-sized targets and scrolling where needed. |
| Custom cards | Inspects explicitly chosen local resources, proposes mappings, and lets users review supported actions. |
| Music Assistant (optional) | Adds a music station within the same application without requiring a second browser process. |

HAQt defaults to your desktop's own color palette. Use **Tools & appearance →
Appearance** to select system, light, dark, an available Home Assistant theme,
or import your own JSON palette. Home Assistant theme availability depends on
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

The native station can browse playlists, artists, albums, tracks, favorites
and radio; select a player, manage its queue, playback, volume, shuffle and
repeat, and use available AI Radio controls. The MA server remains responsible
for playback. Advanced or unsupported provider administration stays in the
original web UI. See [the optional module's documentation](music_native/README.md).

## Roadmap: private Android apps

The planned HAQt APK Builder will export a reviewed, versioned dashboard model
to a native Android interface, optionally including Music Assistant. The goal
is for each user to build and sign an APK locally for their own setup, with
phone-friendly navigation and controls rather than a desktop window squeezed
onto a small screen.

- Export supported views, entity mappings, supported actions and user-approved
  adapters; report anything that cannot be converted safely.
- Keep Home Assistant and optional Music Assistant sign-in on the device;
  never embed passwords, tokens or private signing keys in exported apps.
- Check build prerequisites and provide a local signing and packaging workflow.
- Keep generated APKs and personal dashboard exports private by default.

Android packaging is in development and is not included in the current desktop
alpha. The existing mobile web interfaces remain available.

## Development and tests

```sh
python -m unittest discover -s tests
QT_QPA_PLATFORM=offscreen python -m tests.ui_check
QT_QPA_PLATFORM=offscreen python -m unittest music_native.test_native music_native.test_ui
```

The tests use artificial data and do not connect to a home or play music.
Add a normal-user and admin fresh-instance acceptance run before distributing
a production package. See [architecture and safety](docs/design.md) and
[compatibility details](docs/compatibility.md).

## Privacy, project status and credits

No personal dashboard, instance URL, media library, or token is shipped with
HAQt. The installer and app have no telemetry. Credentials are stored with
supported OS secure credential stores; if a store cannot save the session,
sign-in is session-only. Public release and license selection are pending
review; this private development repository contains an original client
implementation and uses public APIs.

HAQt is an independent, unofficial client. Home Assistant, Music Assistant
and Qt are their respective projects. Primary documentation:
[Home Assistant WebSocket API](https://developers.home-assistant.io/docs/api/websocket/),
[authentication API](https://developers.home-assistant.io/docs/auth_api/),
[custom cards](https://developers.home-assistant.io/docs/frontend/custom-ui/custom-card/),
[Music Assistant contributors](https://contributors.music-assistant.io/),
[Qt for Python](https://doc.qt.io/qtforpython-6/).
