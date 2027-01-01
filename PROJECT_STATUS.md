# DeliverProof — Project Status

**Last updated:** 2026-12-31 (late session — daily map built + mostly device-verified)
**Repo:** https://github.com/dmcsvoices/DeliveryVerifier (SSH push working, key auth as `dmcsvoices`)
**Local:** `/home/kali/VibeCoding/Android`, branch `main`. HEAD = `141d5be` (v0.2). **Working tree has uncommitted v0.3 work — see below.**

## What this is

Offline forensic delivery-evidence app for a delivery driver's **ride-along
phone** (separate from the phone running the delivery platform). Captures photo
+ GPS + timestamp + SHA-256 hash per delivery, stores everything locally,
exports ZIP evidence packages on demand. Two optional, explicitly-tapped
network features (address lookup, street-map tiles); capture itself never
touches the network. See `README.md` for full feature detail.

## Current state — v0.3 work COMPLETE except final device checks (uncommitted)

### Verified on device this session (OnePlus 6T A6013, Android 11, wireless adb)
- Full capture flow (GPS fix → shutter → review → save) — zero crashes.
- **Deferred overlay**: fresh captures save with empty overlay columns; the
  capture-time `photo_sha256` is the anchor. EXIF correct.
- **All three re-stamp paths work and are recorded** (v3 schema columns
  `overlay_photo_sha256` / `overlay_stamp_ms` / `overlay_stamp_reason`):
  - address lookup → reason `address lookup`
  - export with nothing stamped → reason `exported`
  - share → reason `shared` (code path verified; export path ZIP-verified)
- Re-stamped file hashes match DB exactly; opaque band fully covers prior text
  (verified on a black photo: all three band lines render); EXIF survives
  re-stamping; `sha256sum` of exported `photo_main.jpg` matches DB.
- **Verify integrity** button proven (earlier "nothing happens" was a test
  artifact — Snackbar is light bg (230,224,233) with dark text).
- ZIP export package verified end-to-end (manifest.json/csv + photo, both
  hashes, chain of trust).
- **Daily map** (new): launches from overflow menu; pins render at correct
  spread positions for 8 records across Fontana (4 clusters incl. one
  overlapping real-record cluster); grid + scale bar draw; pin tap → dialog
  (time/GPS/address/note) → "Open record" → DetailActivity; "Load street map"
  downloads 4 OSM tiles at z12 covering Fontana (711-712, 1634-1635) and they
  render under the pins (675 distinct colors, 0% plot background remaining).

### Bugs found & fixed this session (all in uncommitted tree)
1. **Silent re-stamp failure**: `Immutable bitmap passed to Canvas` —
   `stampPixels` now returns Boolean and copies immutable bitmaps;
   `DetailActivity.stampOverlaySync` catches Throwable + logs; export warns
   instead of exporting silently-unstamped photos as if stamped.
2. **Invisible GPS band line**: `0xE6E6E6` (alpha 0!) → `0xE6E6E6FF`.
   Rule learned: never use bare 24-bit color literals in Android drawing code.
3. **TileFetcher zoom math**: `n = 2.0 * z` → `n = (1 shl z)` (was fetching
   Arctic tiles).
4. **TileFetcher Mercator formula**: `sin(lat)+sec` → `tan(lat)+sec` (was
   fetching tiles ~330 km south).
5. **neededTiles Y-ordering**: tile Y grows southward; top-of-screen corner
   must supply the smaller ty (loop ran zero iterations otherwise).

### Device state RIGHT NOW
- **Phone is UNREACHABLE via adb**: its Wi-Fi was disabled (`svc wifi disable`)
  to test offline tile rendering, which killed the wireless-adb link. To
  recover: someone must re-enable Wi-Fi on the phone (Settings → Wi-Fi, or the
  quick-settings tile), then `adb mdns services` → `adb connect <ip:port>`
  (port changes each toggle; it was `192.168.1.82:39373`).
- Device DB holds **9 records**: ids 1–4 real captures (Fontana, same GPS),
  ids 5–8 synthetic map-test records (spread GPS, today), id 9 synthetic
  (yesterday — for day-nav testing). **A cleaned DB (real 4 records only) is
  prepared at `/tmp/dp_clean.db`** — push it before field testing so no fake
  evidence remains:
  ```
  adb push /tmp/dp_clean.db /data/local/tmp/dp_clean.db
  adb shell chmod 666 /data/local/tmp/dp_clean.db
  adb shell am force-stop com.deliverproof.app.debug
  adb shell run-as com.deliverproof.app.debug cp /data/local/tmp/dp_clean.db /data/data/com.deliverproof.app.debug/databases/deliverproof.db
  ```
  (Direct `run-as` writes to `databases/` are blocked by this OnePlus's SELinux
  policy — the push-to-/data/local/tmp + `run-as cp` route works.)

### Pending before commit
1. Remove debug `Log.d("DeliverProof", ...)` traces from `DailyMapActivity.kt`
   (`loadTiles`, tile result) and `MapView.kt` (`neededTiles`).
2. Finish device verification when the phone is reachable again:
   - offline cache-only render (kill Wi-Fi is NOT the way — it kills adb;
     instead: airplane-mode via quick settings someone can undo, or simply
     trust the code path: `fetchTile` decodes from the cache file when present,
     same decode path already proven);
   - day navigation ◀ (yesterday's synthetic record id=9 exists for this).
3. Push the clean DB (above) so field testing starts with real records only.
4. Commit + push (v0.3).

### Known loose ends (older)
- Demo watermark image on build host: `/tmp/dp_photo_watermarked.jpg`.

## Previous state — v0.2 COMPLETE & PUSHED (`141d5be`)

- v0.2 features: pixel overlay at capture, Nominatim address lookup (v2
  schema), share-sheet SecurityException fix, manifest address fields.
- v0.1: full scaffold, first device test, ZIP export.

## Toolchain constraints (important — don't undo these)

- **Gradle 9.2.0 only** (cached at `~/.gradle/wrapper/dists/gradle-9.2.0-bin/`).
  → **Stay on AGP 8.13.2** unless Gradle 9.6+ is actually downloaded.
- **AndroidX libs pinned to AGP-8-compatible versions** (core-ktx 1.13.0,
  appcompat 1.7.0, material 1.12.0, CameraX 1.3.4, exifinterface 1.3.7,
  coroutines 1.8.1). Newer lines (core 1.20+) require AGP 9.1+.
- `buildToolsVersion = "36.0.0"` pinned in app/build.gradle.kts.
- Gradle wrapper jar was hand-extracted; `gradlew`/`gradlew.bat` are minimal
  hand-written scripts.
- Build host: Kali VM (VirtualBox), OpenJDK 21, SDK at `~/Android/Sdk`
  (platform API 37, build-tools 36+37). Disk is tight — check `df -h /`.

## Device-testing reference (hard-won this session)

- `adb` is NOT on PATH: `export PATH=$PATH:~/Android/Sdk/platform-tools`.
- Launch: `adb shell am start -n com.deliverproof.app.debug/com.deliverproof.app.MainActivity`
  (class name has NO `.debug` suffix). Never launch DetailActivity/DailyMapActivity
  via adb (`exported=false` → SecurityException); tap into them.
- Screen 1080×2340. Top ~80 px = purple status bar. Known-good taps:
  - overflow menu icon **(1017, 170)**; the popup spans x 516–1074, y 102–288;
    "Daily map" item ≈ **(650, 195)**
  - FAB (842, 2080); CaptureActivity shutter (540, 2000)
  - DetailActivity: Verify (292, 1814), btnLookup (540, 1958), Export (292, 2090)
    — **btnDelete is adjacent, avoid**; review-dialog Save (756, 1435)
  - DailyMapActivity: pin dialog buttons ≈ y 1314 (left=Cancel x≈511,
    right=Open record x≈772); **btnLoadTiles (540, 2114)** — the button spans
    y 2060–2168; tapping y≥2170 misses.
- uiautomator dump is broken on this OnePlus; find buttons via
  `adb exec-out screencap -p` + PIL color analysis. Popup-menu location via
  before/after screenshot diff.
- Colors: bg surface (20,18,24); card (29,26,35); dialog (43,41,48);
  purple accent (208,188,255); dark-purple FAB/shutter (79,55,139);
  Snackbar light bg (230,224,233) + DARK text.
- Logcat: `adb logcat -d -s DeliverProof:*` (filter OnePlus noise: ramboost,
  OPFD, OpColor, Houston, OP_*, iop_, CamX).
- DB read: `adb shell run-as com.deliverproof.app.debug cat databases/deliverproof.db > /tmp/x.db`.
- Photos: `run-as … cat files/evidence/<file>.jpg > /tmp/x.jpg`.
- Export ZIPs land in `cache/exports/evidence_<id>_<ms>.zip`; dismiss the share
  chooser with KEYCODE_BACK (sometimes twice). `run-as` does not expand globs.

## Conventions

- Git identity placeholder: `DeliverProof Dev <dev@deliverproof.local>`.
- App package: `com.deliverproof.app` (debug suffix `.debug`).
- User communicates best with plain-language explanations; they are not a developer.
- `PROJECT_STATUS.md` is canonical status; `HANDOFF.md` is the session handoff.