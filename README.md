# DeliverProof

**Offline forensic delivery-evidence capture for delivery drivers.**

DeliverProof runs on an independent "ride-along" phone (separate from the phone
running the delivery platform app). Every time a delivery is completed, the
driver snaps a photo and the app permanently binds that photo to:

- **Geolocation** (GPS latitude/longitude/altitude + accuracy + source provider)
- **Time** (wall-clock timestamp, timezone, plus monotonic clock readings for
  tamper detection)
- **Cryptographic integrity** (SHA-256 hash of every photo file)
- **Device context** (device model, manufacturer, OS version, app version)

If a delivery is ever questioned, the driver can export a hash-bound evidence
package (ZIP with photos + JSON/CSV manifest) that independently proves *what*
was photographed, *where*, and *exactly when* — with no cloud dependency, no
account, and no automatic network calls. All data lives on the device until the
driver chooses to export it.

## Why a separate app on a separate phone?

- The delivery platform's own app telemetry can't be used as *your* evidence.
- An independent device with its own camera, GPS, and clock creates a second,
  corroborating source of truth.
- Everything is stored locally (app-private storage) and exported only on
  demand. Nothing is uploaded automatically, ever.

## Features

### Capture (fully offline)
- One-tap evidence capture: CameraX preview → shutter → GPS fix → review → save
- **Visible forensic overlay**: date/time + GPS coordinates burned into the
  photo pixels themselves (bottom band), so the image is self-describing even
  stripped of metadata
- Automatic EXIF embedding: capture time + GPS coordinates written into the
  JPEG itself (survives copy/export)
- SHA-256 hash of every stored photo, recorded in a local SQLite database
- Monotonic clock capture (`elapsedRealtime`, `uptimeMillis`) alongside wall
  clock for time-tamper detection
- Optional note per delivery (e.g., order number, drop-off description)
- Attach a second photo per delivery (e.g., the customer/app screen on the
  working phone)

### Optional online features (explicit, on-demand only)
- **Address lookup**: tap "Look up address (online)" to resolve the record's
  GPS to a street address via OpenStreetMap Nominatim (free, no account). The
  address is stored *beside* the evidence as derived metadata — labeled with
  lookup time + provider — never inside the hashed photo.
- **Street map tiles** (daily map): tap "Load street map (online)" to download
  OpenStreetMap raster tiles for the day's route. Tiles are cached on-device,
  so the map keeps working with no connection afterwards.

### Review & evidence chain
- **Deferred overlay stamping with a full audit trail**: the photo is saved
  with its capture-time hash first; when an address lookup (or export) later
  adds the address to the pixel overlay, the re-stamp is recorded in the
  database — original capture hash kept as the anchor, plus the new overlay
  hash, stamp time, and reason (`address lookup` / `exported` / `shared`).
  Modifications are recorded, never silent.
- **Verify integrity** button: re-hashes the stored file and compares against
  the authoritative hash (overlay hash when stamped, else capture hash).
- Evidence list + detail view (full metadata, address, hash verification)
- **Daily map**: one schematic map per day with a pin at every logged location
  (works with zero connectivity — pins, grid, and scale bar are drawn
  locally); optional street tiles underneath once downloaded. Tap a pin for
  time/GPS/address/note and jump straight to the record. Day navigation
  (◀ / ▶) moves through logged days, newest first.
- ZIP export via Android share sheet: photos + `manifest.json` + `manifest.csv`
  (manifests include address fields and both photo hashes when present)

## Project layout

```
.
├── app/
│   ├── build.gradle.kts
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── java/com/deliverproof/app/
│       │   ├── MainActivity.kt          # evidence list + capture + map entry
│       │   ├── CaptureActivity.kt       # camera + GPS capture flow (also attach mode)
│       │   ├── DetailActivity.kt        # record review, lookup, verify, export
│       │   ├── DailyMapActivity.kt      # per-day pin map + tile loading
│       │   ├── MapView.kt               # custom offline-first map view (pins/grid/scale)
│       │   ├── EvidenceAdapter.kt
│       │   ├── data/
│       │   │   ├── EvidenceRecord.kt    # record model
│       │   │   └── EvidenceDatabase.kt  # SQLiteOpenHelper persistence (v3 schema)
│       │   ├── forensic/
│       │   │   ├── LocationHelper.kt    # GPS/network fix acquisition
│       │   │   ├── PhotoForensics.kt    # overlay stamping, EXIF, SHA-256
│       │   │   ├── AddressLookup.kt     # optional Nominatim reverse geocoding
│       │   │   └── TileFetcher.kt       # optional OSM street-tile downloader + cache
│       │   └── util/
│       │       └── ExportManager.kt     # ZIP + manifest builder, FileProvider share
│       └── res/                         # layouts, strings, themes, menu, file_paths.xml
├── build.gradle.kts
├── settings.gradle.kts
└── gradle/                              # wrapper (Gradle 9.2.0)
```

## Tech stack

| Piece            | Choice                                             |
|------------------|----------------------------------------------------|
| Language         | Kotlin 2.5                                         |
| Build            | AGP 8.13.2 / Gradle 9.2 (wrapper included)         |
| SDK              | compileSdk 37, build-tools 36.0.0, minSdk 26       |
| Camera           | CameraX 1.3.4                                      |
| Location         | Platform `LocationManager` (GPS + network) — no Google Play Services dependency |
| Storage          | App-private `filesDir/evidence/` + SQLite          |
| Metadata         | `androidx.exifinterface` 1.3.7 (EXIF GPS/time stamping) |
| UI               | Views + Material 3 (light footprint, no Compose)   |
| Map              | Custom `View` (equirectangular fit-to-screen projection); OSM raster tiles optional & cached |

> Dependency versions are pinned to AGP-8.13-compatible releases; newer
> AndroidX lines (core 1.20+) require AGP 9.1+ and Gradle 9.6+, which is not
> available on this build host.

## Building

Requirements: JDK 17+ (21 recommended), Android SDK with platform 37 and
build-tools 36.0.0 (pinned in `app/build.gradle.kts`).

```bash
# point the build at your SDK (or set ANDROID_HOME)
echo "sdk.dir=/home/kali/Android/Sdk" > local.properties

./gradlew :app:assembleDebug
# APK -> app/build/outputs/apk/debug/app-debug.apk
# (debug builds install as com.deliverproof.app.debug)
```

Install on the ride-along phone:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Permissions rationale

| Permission              | Why                                                        |
|-------------------------|------------------------------------------------------------|
| `CAMERA`                | Capture delivery photos                                     |
| `ACCESS_FINE_LOCATION`  | Precise GPS coordinates for the evidence record             |
| `ACCESS_COARSE_LOCATION`| Fallback fix when GPS has no lock                           |
| `INTERNET`              | **Only** the two explicit buttons: "Look up address" (Nominatim) and "Load street map" (OSM tiles). Never used during capture; nothing is uploaded automatically; tile downloads send no record data. |

Note: the capture/evidence pipeline makes no network calls at all. Also
**absent**: storage permissions (all writes go to app-private storage),
contacts, phone state, etc.

## Roadmap

- [x] v0.2 — visible date/GPS overlay burned into captured photos
- [x] v0.2 — online GPS→address lookup (optional, explicit, derived metadata)
- [x] v0.2 — CSV/JSON manifest export + share sheet
- [x] v0.3 — deferred overlay stamp with recorded re-stamp audit trail (v3 schema)
- [x] v0.3 — hash re-verification button on detail screen
- [x] v0.3 — daily map: per-day pins + offline schematic plot + optional cached street tiles
- [ ] v0.3 — tamper detection: flag records where monotonic clock vs wall clock drift
- [ ] v0.3 — barcode/QR scan of package label tied into the record
- [ ] v0.4 — optional encrypted evidence bundle (age-password) for safekeeping
- [ ] v0.5 — scheduled "proof of life" self-checks; evidence-chain audit log

## Disclaimer

This tool records observations made by the driver's own device. It is intended
to help drivers document their work honestly. Do not use it to fabricate or
misrepresent deliveries.