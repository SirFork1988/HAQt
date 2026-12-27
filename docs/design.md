# HAQt architecture and compatibility policy

HAQt is a desktop-only, native Qt Widgets client. It reads the authenticated
dashboard registry, view configuration, and state stream directly from Home
Assistant. It neither changes the server frontend nor installs HA add-ons.
Music Assistant is optional and uses its own authenticated native API.

The supported mapping preserves dashboard/view order, group structure,
entity IDs, human-readable labels, state and explicit user-selected actions.
Web-only custom cards are not executable in a browser-free runtime. Unsupported
types are visibly reported with an explicit link to the original view; they are
never silently dropped, run as code, or approximated in a misleading way.
Some dashboard styles, templates and media require additional adapters.
A small non-persistent state cache supports live updates and an explicit
disconnected state; controls cannot queue actions while disconnected.

User-provided instance URLs never appear in the repository. Authentication
uses Home Assistant's OAuth flow with a loopback callback, random state, PKCE
and OS secure storage. Only the user-selected server is contacted, and only
explicit user interactions send service commands. No browser profile import,
credential logging, private dashboard exports, telemetry, or persistent raw
state dumps. The optional voice path captures only on explicit Start and stops
at the configured timeout, result, disconnect or close.

Linux first; responsive native touch targets at least 48 logical pixels where
space permits, scrollable 400×1280 and 320×1024 tests. Native app architecture
is independent of the server's web/mobile interface, which remains accessible.
