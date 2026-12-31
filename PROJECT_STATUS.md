# DeliverProof — Project Status

**Last updated:** 2026-12-31 (end of session, before VM reboot)
**Repo:** https://github.com/dmcsvoices/DeliveryVerifier (SSH push working, key auth as `dmcsvoices`)
**Local:** `/home/kali/VibeCoding/Android`, branch `main`, in sync with `origin/main`

## What this is

Offline forensic delivery-evidence app for a delivery driver's **ride-along
phone** (separate from the phone running the delivery platform). Captures photo
+ GPS + timestamp + SHA-256 hash per delivery, stores everything locally
(no INTERNET permission at all), exports ZIP evidence packages on demand.
See `README.md` for full feature/roadmap detail.

## Current state — v0.2 features COMPLETE, DEVICE-TESTED (uncommitted)

### Device testing done (2026-12-31, this session)
- OnePlus 6T (A6013, Android 11) connected via **wireless adb** at
  `192.168.1.82:38253` (port changes when wireless debugging toggles —
  re-`adb connect`).
- Full flow verified on device: launch → capture (camera + GPS fix) → review
  → save → list → detail → export ZIP → share sheet.
- DB migration v1→v2 tested in place (address columns added, records intact).
- Address lookup verified live: GPS → "16213, Upland Avenue, Fontana, CA" via
  Nominatim; photo hash unchanged by lookup; manifests include address fields.
- Photo overlay verified: pixel band + EXIF + hash all consistent on a real
  capture.

### What changed since v0.1.0 (needs commit)
- `PhotoForensics.stampPixels()` — date/GPS band burned into photos at save
  (before EXIF stamp + hash; orientation-aware, OOM fallback).
- `AddressLookup.kt` — optional Nominatim reverse geocoding; INTERNET
  permission added (manifest comment explains the limited use).
- DB v2: `address_text` / `address_lookup_ms` / `address_provider` columns.
- Detail screen: "Look up address (online)" button + address display with
  lookup-time/provider disclaimer; list shows 📍 address when no note.
- Export manifests include address fields.
- **Bug fix**: share-sheet SecurityException — FileProvider URI grant must be
  on the chooser intent (+ clipData), not just the inner intent.

### Known loose ends
- Detail screen "Verify integrity" button re-stamps EXIF before re-hashing —
  suspicious (rewriting EXIF can change file bytes → false mismatch). Review.
- Demo watermark image on build host: `/tmp/dp_photo_watermarked.jpg`.
- Test record id=3 on the phone has the Fontana address; ids 1–2 were
  accidentally deleted during adb tap-testing.

## Previous state — v0.1.0 COMPLETE & PUSHED

- ✅ Full app scaffold written (Kotlin, Views + Material 3, CameraX, SQLite,
  EXIF stamping, SHA-256 hashing, ZIP export via FileProvider)
- ✅ **Build verified on this host**: `./gradlew :app:assembleDebug` →
  `app/build/outputs/apk/debug/app-debug.apk` (6.9 MB, `com.deliverproof.app.debug`)
- ✅ Git repo initialized, everything committed (`124bb0c`), pushed to GitHub
- ✅ Junk caches cleaned (disk: 3.2 GB free as of cleanup)
- ⏳ **NOT yet run on any device** — next session goal

## Toolchain constraints (important — don't undo these)

- **Gradle 9.2.0 only** (cached at `~/.gradle/wrapper/dists/gradle-9.2.0-bin/`).
  GitHub was blocked during initial setup; user has since fixed connectivity,
  but AGP 9.5.x still requires Gradle 9.6+ which is NOT installed.
  → **Stay on AGP 8.13.2** unless Gradle 9.6+ is actually downloaded.
- **AndroidX libs pinned to AGP-8-compatible versions** (core-ktx 1.13.0,
  appcompat 1.7.0, material 1.12.0, CameraX 1.3.4, exifinterface 1.3.7,
  coroutines 1.8.1). Newer lines (core 1.20+) require AGP 9.1+.
- `buildToolsVersion = "36.0.0"` pinned in app/build.gradle.kts (35.0.0 is AGP's
  default but not installed; 36.0.0 and 37.0.0 are).
- Gradle wrapper jar was hand-extracted from the distribution
  (`gradle-wrapper-main-9.2.0.jar` contains it); `gradlew`/`gradlew.bat` are
  minimal hand-written scripts (the `gradle wrapper` task fails its URL check
  offline — works fine otherwise).
- Build host: Kali VM (VirtualBox), OpenJDK 21, SDK at `~/Android/Sdk`
  (platform API 37, build-tools 36+37). Disk is tight — check `df -h /`
  before big operations; Android Studio (3.6G) and SDK system-images (2.8G)
  are the big consumers if more space is ever needed.

## Pending tasks (next session)

1. **VM reboot pending** — user was enabling:
   - Nested virtualization (VT-x) so `/dev/kvm` exists → Android emulator
     (`Medium_Phone_API_37.0` AVD already exists at `~/.android/avd/`) becomes usable
   - USB passthrough so the physical ride-along phone can be attached
2. **After reboot:**
   - Verify `/dev/kvm` present (`ls -la /dev/kvm`, `emulator -accel-check`)
   - `adb devices` — install APK on physical phone if attached
     (Kali may need udev rules for adb USB access — handle if it fails)
   - Or launch emulator headless: `~/Android/Sdk/emulator/emulator -avd Medium_Phone_API_37.0 -no-window -no-audio -gpu swiftshader_indirect &`
     then `adb install -r app/build/outputs/apk/debug/app-debug.apk` and
     `adb shell am start -n com.deliverproof.app.debug/.MainActivity`
     (NOTE: AVD has `disk.dataPartition.size=10G` — shrink it if disk gets tight)
3. **Roadmap (user doesn't know jargon — explain in plain English):**
   - v0.2: hash-verification badge (plain-language: "make the tamper-check
     button obvious"), release-signed build (needs signing key — ask user to
     keep it safe)
   - v0.3: QR/barcode package-label scanning, clock-tamper flagging
   - Field-test feedback will drive priorities

## Conventions

- Git identity is a placeholder: `DeliverProof Dev <dev@deliverproof.local>`
  (local repo config). Ask user for real name/email before more commits if desired.
- App package: `com.deliverproof.app` (debug suffix `.debug`).
- User communicates best with plain-language explanations; they are not a developer.
