# HAMC — Home Assistant Media Center

Open **HAMC** from HAQt's desktop controls or Music Assistant. It uses a dedicated full-screen theme presets, independent of the selected HAQt theme (Midnight Blue by default). HAMC presents the Music Assistant player's Now Playing artwork, track metadata, progress, transport, volume, shuffle/repeat, supported options, a searchable library, an advanced Search station, player selector and queue. It uses the existing native Music Assistant connection and models. Opening and exiting HAMC does not change playback. If the MA panel has not been initialized, it uses that panel's normal connection setup. The regular Music Assistant panel remains available to return to.

- Navigate with touch, mouse, Tab/Shift+Tab or arrow keys. Enter activates the focused button or chosen library/queue item; click once to select without playing. On sliders, Left/Right adjusts the level; the change is sent after a brief debounce. Escape or **Exit** returns to HAQt. Queue clearing requires confirmation.
- Gamepad use requires an existing OS or Steam Input mapping to keyboard navigation (D-pad to arrows, primary to Enter, back to Escape); no joystick driver or system-wide remapping is installed by HAMC.
- Native API availability determines which controls are enabled. A disconnected or unavailable player cannot receive playback or volume commands. HAMC does not expose options the existing panel cannot support.
- The same layout dynamically adapts to large landscape and narrow portrait displays; actual touch calibration and physical controller testing depend on local hardware.

## Verify

Run `QT_QPA_PLATFORM=offscreen python -m unittest music_native.test_big_picture -q` from the checkout. Tests use entirely synthetic server responses and validate full-screen entry/exit, focus navigation, supported playback actions using mock calls, and adaptive layouts.

The normal HAQt and Music Assistant stations remain in the same desktop process. HAMC has its own persisted preset theme selection and readable controls; the normal Music Assistant station's 75% density setting does not shrink the HAMC theme.

## Example resource measurement

On the same development workstation with both assistants connected, the warmed unified process measured 174.3 MiB proportional set size (PSS) in ordinary Music, 233.1 MiB in HAMC Now Playing, 233.5 MiB in HAMC Library and 185.3 MiB after closing HAMC. Each value is the median of three samples; the player queue identity and index stayed unchanged, and only one process existed. The earlier two-browser setup measured 965.8 MiB PSS. These are configuration-specific observations, not universal memory guarantees or GPU-memory measurements.

## Advanced Search and visual themes

The Search station has a large query field, source chooser (Library, Spotify, Library + Spotify, or All providers), result type chooser, and artwork tiles labeled with media type/provider. Select an artist, album, track or playlist source to narrow the results; genre and radio results use the local Music Assistant library and genres open their mapped tracks. Search navigation preserves filters, selection and scroll position when returning from a collection. Search does not start playback.

Choose a theme from the selector beside the player. The twelve presets are Midnight Blue, Crimson Glass, Obsidian, Aurora, Amethyst, Golden Dusk, Forest, Deep Ocean, Slate, Neon Violet, Copper and Rosewood. The choice is stored locally in HAMC settings only; selecting Midnight Blue restores the original look. No desktop compositor transparency, system DPI or ordinary HAQt styling is changed.

## Artist detail

Open an artist from search or a library result to see a responsive hero, server-provided biography and available artist photo gallery, album artwork grid, Tracks and Top tracks. Library and mapped Spotify catalog sources are explicit. Ranked top tracks use Music Assistant's actual top-track endpoint when available; unsupported Spotify artist track listings may use a bounded exact-credit matching search, labeled as a partial catalog result rather than a ranking. Back restores the prior collection/search context.
