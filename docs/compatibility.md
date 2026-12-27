# HAQt compatibility matrix (alpha)

| Feature | Native status |
| --- | --- |
| Dashboard registry and authored views | Read-only discovery, original view order and label mapping |
| Sections, grids, horizontal/vertical stacks | Adaptive Qt layout; exact web CSS is not imported |
| Buttons and service actions | Explicit perform-action/call-service, toggle, navigate, more-info (selected domains), URL, Assist; configured confirmation |
| Lights | Native brightness, RGB/hue, white temperature, supported effect selection; power |
| Entities and tiles | Standard input/select/text/number/time/boolean, read-only sensor and entity rows |
| Climate and media players | Basic set temperature/HVAC, playback and volume, with remaining controls in web UI |
| Markdown | Server-side template rendering through the authenticated API; native Qt rich text |
| Gauges / glance / conditional | Standard semantics; limited condition kinds |
| Generated Overview, Areas, Map and Energy | Strategy explicitly reported; original view fallback, optional simple discovered-entity overview |
| Custom cards | Static Inspector, explicit read-only and confirmed reviewed-action adapter; unsupported/dynamic portions remain linked to original view |
| Hold/double-tap actions, advanced features | Reported explicitly, use original web view |
| Picture/camera/map/graphs/alarm and arbitrary JavaScript/CSS | Not cloned; use original view until a dedicated adapter exists |
| Assist | Native text and opt-in voice pipeline; physical microphone/TTS verification required |
| Music Assistant | Optional native station through separate server API; setup and credentials independent |
| Server administration and mobile web | Unchanged and accessible on demand |

## Acceptance gates before public release

- Verify actual fresh HA generated Overview and authored dashboard on user and admin accounts,
  including unavailable entities, disconnected/reconnect, and restored sign-in.
- Test a config-driven custom card missing literals and a dynamic custom card that must remain unresolved.
  Inferred service calls must never run during inspection or rendering.
- Check physical touch input and scaling across actual displays; simulated viewports are not calibration.
- Validate clean installs across supported Linux distributions and Python versions. Keep original
  web access available if native controls cannot be mapped.
- Audit tracked files, history, configurations, docs, screenshots, release assets and logs; none
  may contain personal server URLs, auth, private media, or device-specific IDs.
- Review project name/branding and select a license before publication.
