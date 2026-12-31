# DeliverProof

**Offline forensic evidence capture for delivery drivers.**

DeliverProof runs on an independent "ride-along" phone (separate from the phone
running the delivery platform app). Every time a delivery is completed, the
driver snaps a photo and the app permanently binds that photo to:

- **Geolocation** (GPS latitude/longitude/altitude + accuracy + source provider)
- **Time** (wall-clock timestamp, timezone, plus monotonic clock readings for
  tamper detection)
- **Cryptographic integrity** (SHA-256 hash of every photo file)
- **Device context** (device model, manufacturer, OS version, app version)

If a delivery is ever questioned, the driver can export a signed-by-hash
evidence package (ZIP with photos + JSON/CSV manifest) that independently
proves *what* was photographed, *where*, and *exactly when* — with no cloud
dependency, no account, and no network calls. All data lives on the device
until the driver chooses to export it.

## Why a separate app on a separate phone?

- The delivery platform's own app telemetry can't be used as *your* evidence.
- An independent device with its own camera, GPS, and clock creates a second,
  corroborating source of truth.
- Everything is stored locally (app-private storage) and exported only on
  demand. Nothing is uploaded automatically, ever — the only network call the
  app can make is the address lookup you explicitly tap (and it sends just the
  coordinates for that one record).

## Features (v0.1)

- One-tap evidence capture: CameraX preview → shutter → GPS fix → review → save
- **Visible forensic overlay**: capture date/time + GPS coordinates burned into
  the photo pixels themselves (bottom band), so the image is self-describing
  even stripped of metadata
- Automatic EXIF embedding: capture time + GPS coordinates written into the
  JPEG itself (survives copy/export)
- **Optional online address lookup**: tap "Look up address (online)" to resolve
  the record's GPS to a street address via OpenStreetMap Nominatim (free, no
  account). The address is stored *beside* the evidence as derived metadata —
  labeled with lookup time + provider, never inside the hashed photo — so the
  tamper-proof hash still covers only the original capture. Capture itself
  remains 100% offline.
- SHA-256 hash of every stored photo, recorded in a local SQLite database
- Monotonic clock capture (`elapsedRealtime`, `uptimeMillis`) alongside wall
  clock for time-tamper detection
- Optional note per delivery (e.g., order number, drop-off description)
- Attach a second photo per delivery (e.g., the customer/app screen on the
  working phone) to tie metadata together
- Evidence list with detail view (full metadata + hash verification)
- ZIP export via Android share sheet: photos + `manifest.json` + `manifest.csv`
  (manifests include the address lookup fields when present)
- Offline by design: the capture/evidence pipeline never touches the network.
  The single exception is the explicit, on-demand address lookup (see below).

## Project layout

```
.
├── app/
│   ├── build.gradle.kts
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── java/com/deliverproof/app/
│       │   ├── MainActivity.kt          # evidence list + capture entry point
│       │   ├── CaptureActivity.kt       # camera + GPS capture flow (also attach mode)
│       │   ├── DetailActivity.kt        # record review, hash verify, export
│       │   ├── EvidenceAdapter.kt
│       │   ├── data/
│       │   │   ├── EvidenceRecord.kt    # record model
│       │   │   └── EvidenceDatabase.kt  # SQLiteOpenHelper persistence
│       │   ├── forensic/
│       │   │   ├── LocationHelper.kt    # GPS/network fix acquisition
│       │   │   └── PhotoForensics.kt    # EXIF stamping + SHA-256 hashing
│       │   └── util/
│       │       └── ExportManager.kt     # ZIP + manifest builder, FileProvider share
│       └── res/                         # layouts, strings, themes, file_paths.xml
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

> Dependency versions are pinned to AGP-8.13-compatible releases; newer
> AndroidX lines (core 1.20+) require AGP 9.1+ and Gradle 9.6+, which is not
> available on this build host (Gradle downloads are network-restricted).
| UI               | Views + Material 3 (light footprint, no Compose)   |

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
| `INTERNET`              | **Only** the explicit "Look up address" button (OpenStreetMap Nominatim). Never used during capture; nothing is uploaded automatically. |

Note: `INTERNET` is declared solely for the explicit address-lookup button —
the capture pipeline makes no network calls. Also **absent**: storage
permissions
(all writes go to app-private storage), contacts, phone state, etc.

## Roadmap

- [x] v0.2 — visible date/GPS overlay burned into captured photos
- [x] v0.2 — online GPS→address lookup (optional, explicit, derived metadata)
- [ ] v0.2 — hash re-verification badge on detail screen (re-hash file, compare to DB)
- [x] v0.2 — CSV/JSON manifest export + share sheet (share-URI permission bug fixed)
- [ ] v0.3 — tamper detection: flag records where monotonic clock vs wall clock drift
- [ ] v0.3 — barcode/QR scan of package label tied into the record
- [ ] v0.4 — optional encrypted evidence bundle (age-password) for safekeeping
- [ ] v0.5 — scheduled "proof of life" self-checks; evidence-chain audit log

## Disclaimer

This tool records observations made by the driver's own device. It is intended
to help drivers document their work honestly. Do not use it to fabricate or
misrepresent deliveries.
