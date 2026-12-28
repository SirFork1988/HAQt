# Private HAQt Android APK Builder (alpha)

The builder turns a reviewed, supported subset of Home Assistant dashboard configuration into a local Android runtime APK. It does not publish to Google Play, communicate with a signing service, modify your Home Assistant server, execute custom JavaScript, or bundle a browser. The Android runtime is a platform-native implementation of the shared dashboard model. The native Android runtime template is included at `android-runtime/` in the repository checkout. No endpoint, server session token, password, private signing key, or personal dashboard is shipped in this source tree.

## Local workflow

1. Save the authored dashboard JSON from your own authorized HAQt/Home Assistant configuration. A single Lovelace dashboard object with `views` or a wrapper `{"dashboards":[...]}` is accepted.
2. From the repository checkout or installed command environment inspect it:

   ```sh
   python -m haqt_android inspect dashboard.json --name "My Home" --package org.example.myhome --report inspect.json
   ```

3. Inspect the report locally. Compatible cards are counted, unsupported items are explicitly reported, and service actions are listed with review IDs; service actions are disabled by default. If you approve specific literal operations, create an `approved.json` array containing only those review-ID strings. No arbitrary service payload, dynamic target, alternate tap action, unreviewed custom script, frontend strategy, URL, or website is translated. If unsupported content is important, keep the original mobile web UI.
4. Export only after reviewing:

   ```sh
   python -m haqt_android export dashboard.json --name "My Home" --package org.example.myhome \
     --reviewed --report final-report.json --manifest dashboard-manifest.json
   ```

   Optional flags: `--appearance palette.json` to carry validated portable theme tokens; `--approved-actions approved.json`; `--music-assistant` enables the runtime's optional MA capability when that runtime actually implements it. Both output files are private (0600 on Linux), contain personal entity identifiers/layout where required, and must remain local. Existing outputs are never overwritten.
5. Check preinstalled toolchain:

   ```sh
   python -m haqt_android doctor --sdk /path/to/android-sdk --jdk /path/to/jdk17
   ```

   Direct build requires JDK17, Android SDK platform 35 and recent build tools (aapt2, d8, zipalign, apksigner). No Gradle is required. SDK/JDK roots may also come from ANDROID_SDK_ROOT/ANDROID_HOME/JAVA_HOME. The builder never installs or downloads a toolchain.
6. Create a private signing key with an interactive terminal once:

   ```sh
   python -m haqt_android keygen --jdk /path/to/jdk17 --keystore personal.jks
   ```

   Keep this key and password safe (and backed up privately). Updates to an installed app need the same package ID and signing key; do not distribute them. The keystore password is prompted in the terminal, not included in argv or a text file.
7. Build with your trusted Android runtime source template:

   ```sh
   python -m haqt_android build --sdk /path/to/android-sdk --jdk /path/to/jdk17 \
     --template ./android-runtime --manifest dashboard-manifest.json \
     --keystore personal.jks --alias haqt --output my-home.apk
   ```

   The template is copied into a temporary workspace. The default direct pipeline creates the Android manifest with the validated application label/package, links resources/assets (asset `haqt-dashboard.json`), compiles Java, generates DEX, aligns to 16 KiB pages, signs with the local keystore, and verifies signature and alignment. The output is new and private. It is not installed, uploaded, or published. `--method gradle` is an alternate for trusted Gradle templates that honor `haqtApplicationId` and `haqtAppName`; offline by default, with explicit `--allow-downloads` if needed.

## Runtime contract

The version-1 JSON manifest keys are `schema`, `app:{name,package}`, `capabilities:{music_assistant}`, `dashboards:[{id,title,views:[{id,title,cards}]}]`, and `compatibility:{exported_cards,omitted}`. The optional `appearance` object accepts validated literal color, bounded font-size, optional font-family name, radius and layout-style tokens; the native Android runtime applies portable colors, scale and radius to both stations. A card contains `type`, and only supported literal entity IDs, display fields, nested cards/conditions, and explicit actions. The optional `lighting_adapter` object is separately authored and validated against the exported dashboard (see below). The separate report contains counts and reviewed action records. Entity references are not credentials but can expose household layout; never publish actual manifests/APKs.

The direct runtime is a dependency-free native Java Android project with `app/src/main/AndroidManifest.xml` (or `src/main/AndroidManifest.xml`), `java/`, optional `res/` and `assets/`. Activity class names must be fully-qualified. Minimum Android API 26; target API 35. The template should not hardcode the final APK package ID; Java class packages may remain constant and code should not assume generated R Java package naming. Only the validated manifest metadata determines the application's installed package and label.

Runtime setup must obtain server origin and credentials **on the phone**, never from this manifest. Runtime must treat content as untrusted, use authenticated TLS, never execute commands at startup/render, avoid arbitrary webview/JS, and respect every disabled action and confirmation. Explicit service actions must also be checked against its own operation allowlist and the configured server's authorization. Compatibility of individual features depends on the installed runtime's implemented controls, not desktop card names alone.

## Verification and provenance

Run `python -m unittest discover -s tests`. Fixtures are synthetic. Source is original HAQt project code; Android SDK/JDK are separately installed prerequisites with their respective licenses. No Android SDK binaries, Gradle dependencies, keystores, APKs, or private generated manifests belong in version control. Root project license governs this implementation.

### Optional manually reviewed lighting ownership/rotation adapter

For an installation with a custom lighting renderer, a domain-specific HA script can accept an explicit static override and release command. Create a local JSON file (do not commit private entity names) like:

```json
{
  "contract": "haqt-static-v1",
  "script": "script.example_static_control",
  "entities": ["light.example"]
}
```

Use `haqt-android export ... --lighting-adapter adapter.json --reviewed` after reviewing both the script and the export. Targets must be light entities actually present in the exported dashboard; no template actions or arbitrary services are allowed. The selected script must implement this exact input contract: apply receives `command: apply`, `fixture_entity`, `static_rgb` (three 0–255 integers), `static_kelvin` (0 for RGB or 2000–9000 in 100 K steps), and `static_brightness` (1–100). Return receives only `command: return` and `fixture_entity`. The server script must own validation and any master-mode priority, manual holds and restoration semantics. No other custom scripts are enabled by this adapter. Without an adapter a compatible light uses direct Home Assistant controls and reports its supported native color modes/effects.

### Portable appearance

In the portable palette, `layout_style` can be `standard` or `segmented`, and `secondary` can be a literal #RRGGBB decoration color. Existing exports remain compatible. Native screen geometry varies by width, with compact expandable fixtures and shared palette for home and music. No custom JS/CSS is executed.

#### Optional whole-room contract

To display the reviewed room panel, add a `room` object to the explicitly supplied lighting adapter. Example:

```json
{
  "dashboard": "dashboard-0",
  "view": "bridge",
  "apply_script": "script.example_room_static",
  "return_script": "script.example_room_resume",
  "state": "switch.example_room_static_active",
  "selection": "input_text.example_room_selection",
  "all_on_script": "script.example_room_on",
  "all_off_script": "script.example_room_off"
}
```

Dashboard and view IDs must exist in the translated export. The four scripts must be distinct from one another and the fixture script. Room apply sends the same bounded color, Kelvin and percentage fields as the fixture script, with `command: white_on` and without a fixture target; resume and all-on/off have empty payloads. All Off asks for confirmation. The state entity is read-only; selection is read-only optional display data in JSON form (`rgb`, `kelvin`, `brightness`). These scripts are installation-specific and explicitly configured, never inferred or distributed with personal entity IDs.

### Optional real This Device player

The dependency-free default Java pipeline remains available for remote control. The Gradle local-player variant requires Java 21, Gradle 9.7.1 and Android SDK platform/build tools 37 (as requested by the pinned upstream SDK). Check out the official [Music Assistant mobile-app repository](https://github.com/music-assistant/mobile-app) at the reviewed Sendspin release:

```sh
git clone --depth 1 --branch sendspin-v0.2.0 https://github.com/music-assistant/mobile-app.git sendspin-source
git -C sendspin-source rev-parse HEAD
# Expected b490f94a9e167da1a6ca12724cf0bfd55785a8f0
haqt-android build --method gradle --sendspin-source ./sendspin-source   --sdk "$ANDROID_SDK_ROOT" --jdk "$JAVA_HOME" --template ./android-runtime   --manifest haqt-dashboard.json --keystore personal.jks --output haqt-local.apk --allow-downloads
```

Gradle must be on PATH. Omitting `--allow-downloads` reuses an existing verified build cache offline; the builder rejects a modified or wrong-revision SDK source tree. The upstream SDK is Apache-2.0 and is built from source rather than needing a GitHub package token. Choose Music Assistant → player selector → Enable Your Device for Playback, wait for the real server-assigned player to become available, then select it. The native client uses the configured server's trusted HTTPS/WSS origin and token, the official encrypted Sendspin pairing path, device-specific Android Keystore identity, device audio decoding and AudioTrack. No other phone's private player is substituted, and enabling does not start music. In v7 the explicitly enabled foreground mediaPlayback service retains the SDK registration if HAQt is minimized. Grant the notification permission when requested; the ongoing playback notification includes Stop / disable. The service is not auto-started after process death, force stop or boot, and connection replacement or Forget stops it. If registration is lost, the app clears its selected local player rather than silently redirecting to another speaker. Local foreground audio was confirmed in v6 on one device; physical background and lock-screen testing of v7 remain outstanding. No platform permission for room microphone capture is required.


### Reviewed native Roku and custom-control conversion

A Roku remote can be added explicitly with `haqt-android export ... --roku-adapter roku.json --reviewed`. The adapter references a real media-control card and exact remote/media player entities in an existing view; for example:

```json
{"contract":"haqt-roku-v1","dashboard":"dashboard-0","view":"tv","remote":"remote.example","media_player":"media_player.example"}
```

The runtime allows the finite supported Roku key/power/volume commands for that target and only a source from the current reported source list. It does not invent unsupported volume sliders or arbitrary command arguments. A missing/unavailable endpoint remains indicated as such.

The converter also recognizes literal declarative custom deck groups, section anchors and typed status rows. Unknown custom-card behavior is preserved as a visible compatibility notice, with safe read-only literal entity states when available. It never executes custom JavaScript, Jinja, raw CSS or arbitrary dynamic service data. An entity-less button with a reviewed exact named no-argument `script.example` can be enabled using its literal action review digest; the app validates the current view and asks before invoking it. Reserved bulk script services and guessed targets are excluded. Status lookups contain only bounded literal label maps, not executable expressions.

### Reviewed AI Assistant controls (v8)

The Android exporter supports time-only `input_datetime` controls, explicitly
reviewed script arguments, typed forms and Assist pipeline buttons. Use the
same inspect/export review-ID workflow above. No specific user's scripts or
pipeline identifiers are shipped. A script needs to exist on your own server,
and should validate its own arguments and permissions. For example:

```json
{"type":"button","name":"Preview example",
 "tap_action":{"action":"perform-action","perform_action":"script.example",
               "data":{"preview_only":true}}}
```

A locally authored form can use a `haqt-script-form` action with a defined
service and bounded text, boolean or choice fields:

```json
{"type":"button","name":"Example options",
 "tap_action":{"action":"haqt-script-form","service":"script.example",
               "fields":[
                 {"name":"question","kind":"text","label":"Question","required":true,"default":""},
                 {"name":"preview_only","kind":"boolean","label":"Preview","required":false,"default":true}
               ]}}
```

An explicit `assist` action needs an exact existing pipeline identifier and
a boolean `start_listening`. Text Assist uses the selected HA pipeline;
voice Assist requires a deliberate invocation and Android microphone
permission, with a maximum 15-second foreground capture. Leaving the app stops
capture. Response audio can be requested from the same trusted HA origin.
No audio is captured for Music Assistant playback or at ordinary startup.

A reviewed `assistant-insights` card can identify a single existing
`ai_task.*` entity and an explicit bounded list of read-only entity labels
and identifiers; executing an insight sends only that selected snapshot and
requested question to the configured Home Assistant AI task. The server's
AI provider and its privacy policy govern subsequent processing. No automatic
snapshot submission, guessed target or arbitrary service payload is allowed.
The six recognized Home Tools routes open native pages in v9; only /config opens the configured server in the external browser without transferring the app token.

Test your own server-backed forms, scheduled times, microphone and output
before relying on the development alpha for wake-up alarms or announcements.

### Native Home Tools (v9)

Recognized `navigate` actions targeting `/history`, `/logbook`, `/energy`, `/map`, `/media-browser` and `/todo` map to native screens. History and activity query one selected entity in a bounded window; Energy honors configured statistics; Map renders local reported coordinates without external tiles. The Media and To-do action review IDs explicitly authorize their native workflow, not arbitrary services. Every playback or task mutation requires a new confirmation. Unreviewed media and to-do views remain read-only. Older manifests redirect the six legacy links into the native read-only tools. The only external system-page route is `/config`.

### Bluetooth and car media controls (v10)

The optional Sendspin build creates a normal Android MediaSession for the enabled and selected local player, publishes its actual audio-pipeline state and supported transport callbacks, and uses Android's ordinary media audio attributes. Its notification includes the session. Playback still uses the operating system's selected output; HAQt does not force a Bluetooth device or change Bluetooth profiles. The local-player screen distinguishes audio-pipeline state from server queue progress, and indicates whether Bluetooth media output is available (not proof of the active routed device). If the car remains silent, verify the Android media output picker and report the displayed audio state. Specific vehicles and Android Auto browsing require separate physical validation.
