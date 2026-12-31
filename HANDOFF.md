# Session handoff — DeliverProof

**Updated:** end of this session. Canonical status: `PROJECT_STATUS.md`.

## Where we are
- v0.1.0 pushed to GitHub (`dmcsvoices/DeliveryVerifier`).
- **This session: first device test + v0.2 features, all verified on a real
  phone** (OnePlus 6T, Android 11, wireless adb `192.168.1.82:38253`):
  - Photo overlay: date/time + GPS burned into pixels at save (orientation
    aware, runs before EXIF stamp + hash so the hash covers final pixels).
  - Address lookup: "Look up address (online)" button → Nominatim reverse
    geocode → stored as derived DB metadata (v2 schema) with lookup time +
    provider; shown in detail screen, list (📍), and export manifests.
  - Bug fix: share-sheet SecurityException (FileProvider grant must be on the
    chooser intent + clipData).
  - Verified: capture→save→hash chain, EXIF intact, lookup doesn't touch the
    photo hash, export ZIP manifests contain address fields, share sheet clean.
- **Changes are NOT committed yet** — commit when user is happy.

## Gotchas learned this session
- Wireless adb: `adb connect 192.168.1.82:38253` (port changes per toggle);
  adb lives at `~/Android/Sdk/platform-tools` (not on PATH).
- Activity launch name: `com.deliverproof.app.debug/com.deliverproof.app.MainActivity`
  (applicationIdSuffix does NOT change the class package).
- uiautomator dump bounds are BROKEN on this OnePlus (full-screen bounds);
  use `dumpsys activity top` for view coords — but those are scroll-content
  relative; verify with a uiautomator dump of the specific node before tapping.
- Detail-screen buttons sit near/below the fold — scroll before tapping;
  the Delete button is adjacent to Export/Lookup (one stray tap destroyed
  records 1–2 during testing — record id=3 remains, with Fontana address).
- Nominatim works from the phone's Wi-Fi; host curl test:
  `curl -A "DeliverProof-test/0.2" "https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat=..&lon=..&zoom=18"`
- DB inspection: `adb shell run-as com.deliverproof.app.debug cat databases/deliverproof.db > /tmp/x.db && sqlite3 /tmp/x.db ...`

## Next steps
1. Commit the v0.2 changes (placeholder git identity is configured).
2. Review "Verify integrity" button — it re-stamps EXIF before re-hashing,
   which can cause false mismatches (see PROJECT_STATUS loose ends).
3. Field-test with the driver; v0.3 roadmap: QR/barcode label scan,
   clock-tamper flagging.
4. Before any store submission: real release keystore (currently debug-signed).

## Commands
- `export PATH=$PATH:~/Android/Sdk/platform-tools`
- `adb connect 192.168.1.82:38253 && adb devices`
- `./gradlew :app:assembleDebug`
- `adb install -r app/build/outputs/apk/debug/app-debug.apk`
- `adb shell am start -n com.deliverproof.app.debug/com.deliverproof.app.MainActivity`