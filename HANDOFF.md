# Session handoff — DeliverProof

**Updated:** end of this session (daily-map session). Canonical status: `PROJECT_STATUS.md`.

## Where we are
- v0.2 pushed to GitHub (`dmcsvoices/DeliveryVerifier`, HEAD `141d5be`).
- **This session: deferred-overlay redesign + re-stamp audit trail (DB v3) +
  daily map — all built, and the daily map is device-verified except two small
  checks.** Everything is UNCOMMITTED.
- Verified on the OnePlus 6T this session: capture flow; deferred overlay
  (empty overlay columns at capture); all re-stamp paths record reason +
  new hash (lookup / exported); re-stamped hashes match DB; opaque band fully
  covers old text; EXIF survives; Verify-integrity works; ZIP export verified;
  daily map pins/grid/scale bar/pin-dialog/open-record; street tiles download
  (4 tiles, z12, Fontana) and render under the pins.
- **THE PHONE IS CURRENTLY UNREACHABLE**: Wi-Fi was turned off (`svc wifi
  disable`) to test offline tile rendering — that killed wireless adb. Someone
  must re-enable Wi-Fi on the phone, then:
  `adb mdns services` → `adb connect <ip:port>` (port changes every toggle).

## Immediate next steps (in order)
1. **Reconnect adb** (see above). Confirm with `adb shell am start -n
   com.deliverproof.app.debug/com.deliverproof.app.MainActivity`.
2. **Day-nav check** (2 min): open overflow (1017,170) → "Daily map" (650,195).
   Yesterday's synthetic record (id=9) exists → tap ◀ (left of the day label,
   ~y 2114) → map should show 1 pin for Dec 30; ▶ returns to Dec 31.
3. **Offline-cache sanity** (optional): tiles are already cached on device;
   relaunching the map with no network should still render them (fetchTile
   decodes from cache when the file exists). Do NOT disable Wi-Fi via adb
   again — it kills your connection. Use the phone's airplane mode if you must.
4. **Remove debug logs** (`Log.d("DeliverProof", ...)`) from
   `DailyMapActivity.kt` + `MapView.kt` (grep for "DeliverProof", "loadTiles",
   "neededTiles" traces), rebuild.
5. **Push the clean DB** (removes synthetic test records 5–9 so field testing
   starts clean): `/tmp/dp_clean.db` is prepared. Commands in
   `PROJECT_STATUS.md` → "Device state RIGHT NOW".
6. **Commit + push v0.3** (placeholder git identity configured).
7. Field-test with the driver; v0.3 roadmap: QR/barcode label scan,
   clock-tamper flagging.
8. Before any store submission: real release keystore (currently debug-signed).

## Gotchas learned this session (added to last session's)
- **`run-as` writes to `databases/` are SELinux-blocked on this OnePlus**, but
  this works: `adb push f /data/local/tmp/ && adb shell chmod 666 ... &&
  adb shell run-as com.deliverproof.app.debug cp /data/local/tmp/f /data/data/com.deliverproof.app.debug/databases/deliverproof.db`.
  Nested `sh -c` quoting through adb+run-as is mangled — avoid it.
- Overflow-menu popup renders at TOP-right (x 516–1074, y 102–288), overlapping
  the toolbar; the "Daily map" item is at ~(650,195). Locate popups by diffing
  before/after screenshots.
- `btnLoadTiles` on DailyMapActivity: tap **(540, 2114)** — button spans
  y 2060–2168; y 2170 misses.
- Tile math bugs cost a rebuild cycle each — the two invariants: tile count per
  axis is `2^z` (not `2*z`), and Web Mercator ty uses `tan(lat)+sec(lat)`;
  tile Y grows SOUTHWARD (top of screen = smaller ty).
- `svc wifi disable` over wireless adb = instant self-lockout. Don't.

## Commands
- `export PATH=$PATH:~/Android/Sdk/platform-tools`
- `adb mdns services` → `adb connect <ip:port>` → `adb devices`
- `./gradlew :app:assembleDebug` (~2–9 s)
- `adb install -r app/build/outputs/apk/debug/app-debug.apk`
- `adb shell am start -n com.deliverproof.app.debug/com.deliverproof.app.MainActivity`
- `adb logcat -d -s DeliverProof:*`