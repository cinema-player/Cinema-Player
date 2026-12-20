# Cinema Player Remote — Android

Native Kotlin / Jetpack Compose client. Initial development lives in this directory until a dedicated repository can be provisioned.

## Existing server contract
Scan the existing remote QR URL (http://host:port/?token=...&lang=de). Extract the origin and token; send X-Cinema-Token on API requests. Never log the QR URL or token. Disable redirects. Existing HTTP is unencrypted: use only on trusted LAN; TLS and individual device credentials are future server work.

Poll GET /api/status every 500 ms while foregrounded, without overlapping requests. Disable commands when offline or unauthorized. Do not retry mutating requests automatically.

Main screen: clip.filename, times.progress, times.elapsed, times.total, times.remaining, times.end; Start/Resume, Pause, Still, Stop; volume; dynamic lights.scenes (id/name), lights.enabled, lights.preset, lights.fading. Respect server actions flags and confirm_transport. Seek only if actions.seek, using POST /api/seek with position in seconds. PUT /api/volume with volume 0–100 on slider release.

Playlist screen: playlist rows (index, filename, duration_label, current, played, missing, loop, autoplay). Confirm pointer change via POST /api/program with index; only when actions.set_program and row is neither missing nor current.

POST /api/resume, /api/pause, /api/still, /api/stop; POST /api/lights with preset scene id. Stop ends current clip, not program. Projection warnings remain on booth PC.

## Acceptance
- Scan existing QR and authenticate; persist token using Android Keystore-backed encryption.
- No WebView; two native operator screens.
- Offline/401 disables controls; reconnect never replays commands.
- Pause, Still, Stop and playlist selection follow existing confirmation rules.
- DMX scene names and active/fading state come from server.
- Test on real player with video, still, missing clip, projection warning, and network loss.
