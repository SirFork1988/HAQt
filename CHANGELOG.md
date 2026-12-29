# Changelog

Notable changes to HAQt are recorded here. Development alphas are not stable releases. Android version codes are tracked separately from the desktop Python package version; a private APK upgrade must retain its package identifier and signing key.

## Public development preview — 2026-12-27

- Publish the original HAQt source under MIT; document installation, measurements and alpha limitations. Private dashboards, signing keys and personal APKs remain excluded.

## Unreleased — desktop

- Remove the non-interactive HAQt shell title tile/label and give actual dashboard, view and action controls larger touch targets.

### Added
- The same 72 native presets as Android, in nine categories, with a searchable Qt preview and persistent stable IDs. Home Assistant/system, light/dark/warm and saved imported palettes remain available. Existing embedded Music Assistant inherits the selected palette without rebuilding its models or queue; fullscreen HAMC maintains its independent theme.

### Verification
- Added a full host-to-Music/HAMC smoke test using the real embedded widget with a synthetic API, in addition to standalone tests. Verifies fullscreen navigation without playback commands.

### Added
- Artist detail pages in ordinary desktop and HAMC with server-provided photo gallery, biography/metadata, image-backed albums, tracks, and real top-tracks endpoint where available. Saved Library and Spotify artist sources are explicit; bounded exact-credit fallback is not labeled ranked. Back preserves artist and search context.

### Added
- Dedicated HAMC advanced search station with Library/Spotify/Both or all-provider source and media-type filters, mapped genre tracks, source-labeled artwork tiles and preserved Back state.
- Twelve locally persisted, independent HAMC presets, including Crimson Glass; Midnight Blue restores the initial theme.

### Added
- HAMC (Home Assistant Media Center), a native fullscreen TV-style interface with a fixed independent navy/blue theme, shared Music Assistant session, large artwork, library, queue, player and playback controls, keyboard navigation, and Escape/Exit. No new server session or autoplay.

### Changed
- Adaptive expanded Now Playing fits both wide and portrait displays; album art scales against both actual width and height.
- Conventional desktop starts maximized (not fullscreen); explicit size and portrait starts stay windowed. Music station uses 75% logical styling without changing desktop DPI or other stations.

### Added
- Click the Now Playing cover-art tile to open a responsive expanded player, with larger album art, live current track, seek, volume, mute, transport, supported shuffle/repeat/crossfade/autoplay and Lyrics controls. Closes back to the existing Music Assistant station without opening another server session.

## Android v17 (0.1.16-alpha-local) — 2026-12-29

- Adds a shared catalog of 72 native presets in nine categories: Signature, Cosmic, Cyber & neon, Earth & water, Retro & consoles, Metals & materials, Nightlife, Daylight, and High contrast. Each is a literal local palette; 18 are light themes. Existing system, light, dark, warm amber, and imported Home Assistant appearance remain selectable.
- Grouped appearance picker shows five-color swatches and the selected preset; selections persist by stable ID. Native Home Assistant and Music Assistant controls, dialogs, sliders, typography, and geometry inherit the chosen preset. The LCARS Console preset remains available, independent of the imported dashboard appearance.
- Switching themes updates the existing Activity in place without a playback-service restart, reconnection or new playback command. The optional literal `app.default_mobile_theme` export metadata chooses a starting preset only when the user has not previously saved an appearance. Home Assistant import stays the generic default.
- Automated checks verify both clients receive identical catalog data, WCAG 4.5:1 text contrast across card/control/page surfaces, legacy preference migration, Activity state and selection persistence. Real-device visual acceptance is still pending.

## Android v16 (0.1.15-alpha-local) — 2026-12-29

- Remember the explicit This Device opt-in for the saved Music Assistant connection and reconnect its existing encrypted Sendspin identity when HAQt opens in the foreground. A previously selected phone is restored only after its exact local player identity is verified; selecting a remote output does not force phone selection later.
- One final enable is required on upgrade from earlier versions, which did not persist consent. Disable Your Device Playback or Stop / disable revokes the saved preference. Replacing or forgetting the Music Assistant connection clears it. A saved preference does not grant notification permission, start the service at boot, revive an OS-killed service without opening HAQt, or issue automatic playback commands.
- Reuse the existing service without duplicate registrations; failed automatic startup remains manually recoverable. Synthetic lifecycle tests cover first opt-in, fresh process reconnect, remote selection, explicit disable, and forgetting the connection. Real-device acceptance remains pending.

## Android v15 (0.1.14-alpha-local) — 2026-12-28

- Refresh the existing Android foreground media notification after writing current track identity, title, artist, duration or playback-state changes to the same MediaSession. SystemUI can reload the current lock-screen media card on notification updates instead of retaining its original placeholder or previous track.
- Preserve the existing notification ID, session token, private visibility, and Stop / disable action. Mere position ticks do not repost notifications; late samples from an obsolete player cannot replace current metadata. No new playback commands, audio routing, extra polling or permissions.
- Regression test reproduces V14's unchanged notification and verifies track transitions, unchanged progress-only notifications, target invalidation and same-token delivery. Actual lock-screen rendering still needs device acceptance.

## Android v14 (0.1.13-alpha-local) — 2026-12-28

- Supply the native local MediaSession with the actual player track title, artist and album, known duration in milliseconds, and a monotonic playback position/speed, including pause and stale-timing handling. The same verified phone identity is used throughout; old player metadata cannot label a different queue item.
- Keep Bluetooth/lock-screen metadata refreshed while the explicitly enabled local player is selected and the Activity is minimized. Reuse foreground samples when present; otherwise the service uses a bounded read-only connection. No media commands, re-registration, forced routing, extra playback locks or automatic playback.
- Refresh only the Now Playing controls on ordinary playback changes, keeping library views and artwork intact. Avoid opening a speculative command connection while local audio is streaming and avoid unnecessary catalog reads in expanded Now Playing. Intended to reduce reported brief audio interruptions on resume; physical Bluetooth head-unit rendering and uninterrupted playback require device/car testing.

## Android v13 (0.1.12-alpha-local) — 2026-12-28

- Immediately refresh the selected player on Activity resume using a new foreground-scoped read session; discard replies from the previous lifecycle. Read the selected player and active queue every two seconds while the music station is visible, with the full player roster refreshed at the existing 20-second cadence. No hidden UI polling while minimized; the v12 audio service and power management remain unchanged.
- Use Music Assistant's server clock and elapsed-time timestamp with a monotonic Android time anchor for both compact and expanded numerical progress and scrubber. Stop extrapolating when paused/stopped, clamp to track duration, and indicate stale/unconfirmed positions rather than inventing playback progress.
- Preserve an explicit scrub draft across a same-track redraw, reject a stale track seek, and never restore playback by issuing a mutation automatically. Preserve the expanded view on Activity recreation. Real phone resume and background playback still need acceptance testing.

## Android v12 (0.1.11-alpha-local) — 2026-12-28

- Keep the foreground Sendspin streaming pipeline awake using playback-scoped partial CPU and Wi-Fi locks; release on idle, focus interruption, failure, disable and service teardown. A stalled buffering phase releases after 60 seconds.
- Record privacy-safe SDK stop causes and stream power phase for debugging. Does not pin the UI, force the display awake, bypass battery policy, or restart playback after a forced stop/process death.
- Android idle/Doze behavior still requires a physical locked-screen cellular and Wi-Fi test. If the OS restricts background access, use the app battery settings.

## Native Music item actions — desktop/HAMC and Android v11 (0.1.10-alpha-local) — 2026-12-27

- Expanded item menus on Android, desktop and fullscreen HAMC with play now, play next, queue additions, shuffle where relevant, and native provider-gated Endless Mix.
- Star/unstar supported items using Music Assistant favorites, distinct add-to-library action and native library management where supported. Library-only actions do not require a selected playback target.
- Save a real AI Radio station using an eligible playlist, selected configured host and available player; create a real Music Quiz lobby with supported types and options. Neither automatically starts playback; availability and future AI processing depend on the server.
- Exact current player and source identities checked; confirmation guards meaningful queue replacement and creation/removal actions. No invented API, automatic AI execution, hidden playback or custom playlist synthesis.
- Generic desktop and personal-host integration tests passed; Android tests and APK build verified. Real server mutations and quiz play UI require separate user testing.

## Android 0.1.9-alpha-local (version code 10) — 2026-12-27

- Register an Android local-media MediaSession for the selected, verified Sendspin phone player; expose actual SDK playback phase and current track metadata. This addresses a missing media-session integration observed during ordinary Bluetooth car testing.
- Media-session Play, Pause, Skip and Stop resolve the exact authenticated local player again before sending a command; never retarget to a room speaker or retry an uncertain mutation.
- Show local audio pipeline state and available Bluetooth media output independently of the server queue's progress. No forced Bluetooth routing, auto-start, added Bluetooth permissions or claims of Android Auto browsing support.
- Android unit tests pass; actual vehicle audio and media controls need a physical retest.

## Native Home Tools — desktop and Android v9 (0.1.8-alpha-local) — 2026-12-27

- Native History and Activity/logbook with selected entity and bounded date window, recorded state rows and numeric history plots.
- Native Energy using configured recorder statistics; accurately reports when unconfigured.
- Local-only Map plots reported device/zone coordinates without external tile services.
- Native Media Browser lists server-returned sources/folders; playing on a supported player requires explicit confirmation.
- Native To-do lists with add, rename/edit, complete/reopen and remove where supported; reviewed Android actions and explicit confirmation required.
- Actual Home Assistant Settings remains an external administrative handoff; six ordinary Home Tools no longer open a browser.
- Integrated host and portrait tests passed; actual server read-only capabilities confirmed. Live media playback and task mutations remain user-tested.

## Android 0.1.7-alpha-local (version code 8) — 2026-12-27

### Added
- Native time-only schedule inputs, reviewed assistant script controls with typed options, preview/execute confirmation and displayed server responses.
- Explicitly reviewed text and voice Assist pipelines, bounded 15-second foreground microphone capture with Android permission, optional same-origin TTS response playback.
- Reviewed read-only entity snapshot insights and same-origin Home Assistant system-page navigation. No arbitrary custom JavaScript or guessed service targets.
- Public desktop, HAMC and Android screenshot gallery.

### Verification
- Synthetic policy/manifest tests and Android Java compilation; real microphone, TTS, alarm and service actions require user-device testing.

## Android 0.1.6-alpha-local (version code 7) — 2026-12-27

### Added
- Opt-in Android foreground media playback service owns one Sendspin registration across Activity minimization, with persistent notification and explicit Stop action. No restart after process death or autoplay; device minimization/lock-screen still needs physical validation.
- Dedicated authenticated control lane with warm connection, observed command acknowledgment time, and no retry of an uncertain mutation.
- Native reviewed Roku remote adapter, scoped to a single view and exact remote/media entity: power, navigation, playback, volume steps/mute and live source choices.
- Reviewed direct no-argument script actions on converted entity-less buttons, typed internal section navigation, status rows with literal attributes/freshness/membership/lookups, and explicit compatibility notices for unsupported custom card behavior.

### Fixed
- Spotify artists may not implement the direct artist-tracks API. If empty, use bounded Spotify catalog search with exact credited artist identity; never represent that partial list as a complete or ranked discography.
- Preserve supported declarative custom-deck groups and literal read-only state rather than silently discarding them. No arbitrary JS, Jinja, shell, or guessed action execution.

### Verification
- Signed private v7 upgrade and synthetic direct Android build verified; combined Java and Python tests passed. Physical background playback, command timing, Roku commands, and converted custom actions require real-world test.

## Android 0.1.5-alpha-local (version code 6) — 2026-12-27

### Fixed
- Match a uniquely available verified Sendspin identity even when an older unavailable public alias has the same protocol ID. Reject two live matches and suppress stale aliases, never redirect to another speaker.
- Move library searches and collection loading onto independent bounded browse workers; do not wait on player/queue refresh before showing search results. Cache and generation-guard results.

### Added
- Artist detail pages with server-provided metadata, description, artwork, genre, album/track sections and mapped Spotify catalog browsing. Back restores the previous artist/search state.

### Verification
- Actual Music Assistant server confirmed a unique live private player alongside the stale alias and returned the expected artist details, albums and tracks. Android signed package and regression checks passed; foreground playback was confirmed by the user on a real Pixel 9 Pro XL. Search latency and background playback remain unverified.

## Android 0.1.4-alpha-local (version code 5) — 2026-12-27

### Fixed
- Advertise the truthful supported Mobile Application category for Sendspin registration and retain the local app manufacturer/device name. Resolve the actual SDK protocol ID against canonical Music Assistant player ID and require authoritative availability, rejecting duplicate or mismatched identities.
- Bounded registration refreshes and non-playing foreground reconnection after the user explicitly enables the local device. Never route a disappeared local selection to an unrelated speaker.
- Keep the Android scroll container stable, coalesce passive refreshes during touch/scroll, update status/progress without full rebuilds, keep recent library pages in a bounded cache and avoid redundant player/queue requests on fresh library browsing.

### Known limitations
- Phone registration is now confirmed available on the server, but the app selector can remain at waiting for registration. Its identity/session resolution is still being investigated; no background or actual audio playback claim.
- Scroll/load improvements are compiled and unit-checked but real-device performance feedback is pending.

## Android 0.1.3-alpha-local (version code 4) — 2026-12-27

### Added
- Search by result type: all music, tracks, albums, artists, playlists, library genres, and library radio stations, with Library/Spotify/Both where supported.
- Open library genres to browse mapped tracks; search category, source, results, and scroll position are preserved when returning to the previous level.

- Lyrics viewer on desktop and Android using selected-track metadata or the Music Assistant lyrics API on explicit request; plain and timestamped lyrics, unavailable state, and safe dismissal.
- Now Playing artwork and library/queue thumbnails on both desktop and Android using bounded same-origin requests.

### Fixed
- The previous local-playback APK omitted the required Android coroutine dispatcher. Include the dispatcher, check it at startup, contain asynchronous failures, and show privacy-safe diagnostic codes rather than abrupt exits. Physical playback still requires retest.
- Use Music Assistant's supported 80/160/256/512px artwork sizes instead of invalid 192px requests; confirmed successful actual server responses for album and track artwork.

### Changed
- Rename local playback activation to Enable Your Device for Playback and disable to Disable Your Device Playback.
- Larger, more readable red embossed serif HAQt launcher icon on a transparent background, arranged in stacked lettering for small circular and rounded launcher masks.

## Android 0.1.2-alpha-local (version code 3) — 2026-12-27

### Added
- Native touch color wheel for fixtures and optional reviewed whole-room static override, with hue/saturation, white temperature, brightness, and rotation restoration.
- Explicitly reviewed room adapter for Set Static Color, Switch to Regular Mode, All On and confirmed All Off; no instance-specific scripts inferred from untrusted dashboards.
- Dedicated Now Playing screen with transport, seek, mute, volume and supported queue shuffle, repeat, crossfade and autoplay.
- Library and Spotify search, collection drill-down and Back navigation preserving previous results.
- Optional source-pinned official Sendspin Gradle build for foreground local playback; encrypted pairing and exact server-assigned identity, no autoplay. Dependency-free Java build remains available for remote control.

### Known limitations
- Foreground phone playback and actual controls require physical-device validation. Background playback not yet implemented.
- Dashboard conversion preserves supported native controls, not arbitrary custom web rendering or scripts.

## Android 0.1.1-alpha (version code 2) — 2026-12-27

### Added
- Compact expandable fixture cards with brightness, RGB, white temperature, reported effects and supported transition settings.
- Portable segmented visual style, secondary accent token and adaptive station navigation across Home Assistant and Music Assistant.
- Optional reviewed fixture static/rotation adapter, native Music player and library deck, and phone-connected media key handling when the Music station is foregrounded.
- Red embossed launcher artwork.

## Desktop 0.1.0a0 and Android 0.1.0-alpha (version code 1) — 2026-12-27

### Added
- Initial native Qt Widgets desktop app with authenticated Home Assistant and optional Music Assistant integration.
- Responsive dashboard layout, imported theme colors, font and radius, standard native cards and explicit custom-card compatibility reporting.
- Safe, review-based custom card inspection without executing arbitrary JavaScript.
- Diagnostics, bounded verbose logs, compositing/compatibility report preview and user-controlled bug reporting.
- Android exporter and private signed APK builder, validated manifests and portable native theme with optional Music Assistant.
- Back navigation for desktop music search and collections that preserves results instead of resetting search.
- Separate private device connection data and local signing keys; no personal manifests, credentials or APKs committed.
