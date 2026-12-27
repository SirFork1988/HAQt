# Optional native Music Assistant panel

The HAQt Music Assistant panel is a Qt Widgets frontend, not a webview, local audio player, or replacement server. It uses Music Assistant's direct JSON WebSocket API. The existing Music Assistant server and mobile/browser frontend remain unchanged.

## Requirements and setup

- Python 3.11+ and PySide6 with Qt Widgets, Qt Network and Qt WebSockets.
- An existing Music Assistant server reachable using an HTTPS origin with a trusted TLS certificate. Enter the address in the panel's server setup dialog; no address is shipped with the package. Reverse proxies should expose the normal Music Assistant WebSocket endpoint at `/ws`. Versions/API capabilities vary; the command set was originally tested against API schema 133, server 2.11.2.
- Enter your Music Assistant username/password directly in the panel or supply your own Music Assistant token. Passwords are never persisted. With the optional `keyring` Python package and an available OS credential store (Secret Service/KWallet on Linux), remembered sessions are stored in that store, scoped by a hash of the exact configured HTTPS origin. Only known OS backends are selected; plaintext and arbitrary third-party fallback backends are not used. If no suitable store is accessible, the session remains in memory only and sign-in will be required after closing the application. Non-secret preferences are stored under `$XDG_CONFIG_HOME/haqt/music_native` (or `~/.config/haqt/music_native`) with directory mode 0700 and file mode 0600. Uncheck “Remember this device” for session-only authentication.
- Choose your desired output using the player selector. HAQt saves the selection for that server only. Nothing plays automatically on startup; playback is performed by your Music Assistant server on the selected player.

## Embed in HAQt

```python
from music_native import create_embedded

# Within the application's existing QApplication:
panel = create_embedded(parent=station_container, server=None)
station_layout.addWidget(panel)
# On final shutdown (not on a station change):
panel.shutdown()
```

An optional `server="https://music.example.invalid"` constructor argument is useful when the host already provides a configured endpoint. `config_dir` permits an isolated configuration directory. The panel connects lazily when constructed and optionally prompts for a server; only instantiate the optional station when enabled. The widget uses the host's QApplication, and does not start another process or register local music output.

For standalone diagnostics use `python -m music_native` from the repository root. The desktop layout and 400×1280/320×1024 touch-oriented portrait layouts are supported.

## Tests

```sh
QT_QPA_PLATFORM=offscreen python -m unittest music_native.test_native music_native.test_ui
```

All tests use synthetic fixtures and reserved example domains; they never contact a real server.

## Provenance

Original HAQt implementation written for this project. Interface and command identifiers are compatible with the public Music Assistant JSON WebSocket API; no Music Assistant frontend code, third-party visual assets, private server configuration or user data are included. Music Assistant is a separate project: https://github.com/music-assistant/server . PySide6/Qt are external dependencies with their own licenses. Root repository license governs the original HAQt frontend code.
