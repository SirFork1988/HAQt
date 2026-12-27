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

The version-1 JSON manifest keys are `schema`, `app:{name,package}`, `capabilities:{music_assistant}`, `dashboards:[{id,title,views:[{id,title,cards}]}]`, and `compatibility:{exported_cards,omitted}`. The optional `appearance` object accepts only validated literal color, font-size, optional font-family name and radius tokens; the native Android runtime applies portable colors, scale and radius to both stations. A card contains `type`, and only supported literal entity IDs, display fields, nested cards/conditions, and explicit actions. The separate report contains counts and reviewed action records. Entity references are not credentials but can expose household layout; never publish actual manifests/APKs.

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
