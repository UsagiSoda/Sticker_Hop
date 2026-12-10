# Sticker Hop

**Sticker Hop** (`com.UsagiSoda.StickerHop`) is an Android application built with Jetpack Compose and Material 3 that imports Telegram sticker packs—**static (`.webp`)**, **animated Lottie (`.tgs`)**, and **video (`.webm` VP9 + Alpha)**—converts them locally on-device to meet every WhatsApp specification, and exports them directly into **WhatsApp** and **WhatsApp Business**.

---

## Features

- **All Telegram Sticker Formats Supported**
  - **Static (`.webp`)**: Fast-pass copy when already `512×512` single-frame WebP under the WhatsApp size limit, or centered `ARGB_8888` transparent re-encoding otherwise.
  - **Animated Lottie (`.tgs`)**: GZIP decompression + on-device Lottie frame rendering into looping animated WebP.
  - **Video (`.webm`)**: Custom Matroska/EBML parser (`WebmParser`) and dual-pass `MediaCodec` VP9 color + alpha decoder (`WebmAlphaDecoder`) that preserves full `AlphaMode=1` (`BlockAdditions`) transparency and builds valid animated WebP containers (`AnimatedWebpMuxer`).
- **Live Format-Aware Previews**
  - Paste any `t.me/addstickers/...`, `telegram.me/addstickers/...`, or `tg://addstickers?set=...` link to preview the first 3 stickers before importing.
  - Dedicated `StickerPreviewThumbnail` composable renders `.tgs` animations in an infinite loop via `lottie-compose`, `.webm` first-frame previews via `coil-video`, and static `.webp` via Coil—all preserving transparent backgrounds.
- **Smart Multi-Part Splitting & Unified Library**
  - WhatsApp limits packs to **3–30 stickers**. Larger Telegram packs (e.g., 50 or 90+ stickers) are automatically split into valid `3..30` parts (rebalancing trailing parts like `31 → 28 + 3` so no invalid 1–2 sticker part is ever produced).
  - All parts stay grouped under a **single pack card** in **My Packs**, with per-part breakdowns, sticker filtering, and one-tap sequential or per-part export on **Pack Details**.
- **Optimized Concurrent Pipeline**
  - Parallel downloads bounded by `Semaphore(10)` (matching OkHttp `maxRequestsPerHost = 10`) overlapped with multi-core CPU conversion (`Dispatchers.Default`).
  - Fast animated WebP size fitting using 2-frame quality/stride probing and early mid-pass bail-out.
- **Cloudflare Workers Proxy (No Bot Token in APK)**
  - Never connects directly to `api.telegram.org` and contains **zero** Telegram Bot tokens in code, resources, or `BuildConfig`.
  - Communicates through a Cloudflare Workers proxy (`GET /pack` and `GET /file`).
- **WhatsApp & WhatsApp Business Integration**
  - Exposes local packs via `StickerContentProvider` (`${applicationId}.stickercontentprovider`) and checks real-time whitelist status across `com.whatsapp` and `com.whatsapp.w4b`.
  - Supports checking for Telegram pack updates and re-syncing stored packs.
- **Modern Android 15–17 UX**
  - Material 3 Light & Dark themes, Edge-to-Edge layout, and custom **Android 15–17 Predictive Back** gesture transitions (`predictivePopEnterTransition` / `predictivePopExitTransition` respecting `EDGE_LEFT` / `EDGE_RIGHT` + `android:enableOnBackInvokedCallback="true"`).

---

## Architecture & Project Structure

```text
app/src/main/java/com/UsagiSoda/StickerHop/
├── MainActivity.kt                        # ComponentActivity entry point with Edge-to-Edge
├── StickerCrateApplication.kt             # Global Coil ImageLoader (GIF/WebP + VideoFrameDecoder)
├── network/
│   ├── TelegramApiService.kt              # Retrofit contract for GET /pack & GET /file
│   └── TelegramRepository.kt              # Proxy client, URL parser, HTTP/JSON error handling
├── utils/
│   ├── StickerConverter.kt                # Static, .tgs, .webm -> WhatsApp WebP + 96x96 tray PNG
│   ├── WebmParser.kt                      # Pure-Kotlin EBML/Matroska parser for VP9 color + alpha blocks
│   ├── WebmAlphaDecoder.kt                # Dual-pass MediaCodec VP9 color+alpha YUV->ARGB_8888 decoder
│   └── AnimatedWebpMuxer.kt               # RIFF / VP8X / ANIM / ANMF animated WebP container muxer
├── whatsapp/
│   ├── StickerImportManager.kt            # Concurrent download/convert orchestrator & 3..30 part splitter
│   ├── StickerPackStorage.kt              # Local JSON index & per-part asset storage
│   ├── StickerContentProvider.kt          # ContentProvider implementing WhatsApp's sticker protocol
│   └── WhatsAppHelper.kt                  # ENABLE_STICKER_PACK intent & whitelist queries
└── ui/
    ├── StickerCrateApp.kt                 # NavHost, Material 3 & Predictive Back transitions, Scaffold
    ├── StickerCrateViewModel.kt           # StateFlow UI state, preview loading, import & export queue
    ├── model/StickerModels.kt             # UI models and multi-part pack grouping logic
    ├── components/
    │   ├── StickerCrateComponents.kt      # Top bars, bottom navigation bar, cards, pills, dialogs
    │   └── StickerPreviewThumbnail.kt     # Format-aware preview (.tgs Lottie, .webm Video, static WebP)
    ├── screens/
    │   ├── ImportPackScreen.kt            # Paste link, live 3-sticker preview, conversion progress
    │   ├── MyStickerPacksScreen.kt        # Searchable/filterable library of saved packs
    │   └── PackDetailsScreen.kt           # Multi-part selector, sticker grid, inspector & WhatsApp export
    └── theme/                             # Material 3 Color, Typography (Rubik), Shape, and Theme
```

---

## WhatsApp Specification Enforcement

`StickerConverter` enforces WhatsApp's strict sticker pack constraints during local conversion:

| Requirement | Enforced Rule in Sticker Hop |
| :--- | :--- |
| **Image Format** | Static & animated WebP (`RIFF` / `WEBP`, `VP8X` + `ANIM` + `ANMF`) |
| **Dimensions** | Exact `512 × 512 px`, aspect-ratio preserved & centered |
| **Transparency** | `Bitmap.Config.ARGB_8888` with `Color.TRANSPARENT` clear (never filled white) |
| **Static Size Limit** | `≤ 95 KB` target (WhatsApp limit: `100 KB`) |
| **Animated Size Limit** | `≤ 480 KB` target (WhatsApp limit: `500 KB`), total duration `≤ 9.5 s` (limit: `10 s`) |
| **Stickers per Pack** | `3` to `30` stickers per WhatsApp part (auto-padded if `< 3`, auto-split if `> 30`) |
| **Tray Icon** | `96 × 96 px` transparent PNG (`≤ 48 KB`, WhatsApp limit: `50 KB`) |

---

## Cloudflare Workers Proxy API Contract

Sticker Hop communicates with the proxy URL configured in `TelegramRepository.PROXY_BASE_URL`:

```text
https://stickerhop-proxy.rafael-sebas-ald.workers.dev/
```

If you self-host your own proxy worker, implement these two endpoints:

### 1. Fetch Pack Metadata — `GET /pack?name={packShortName}`

Returns pack metadata and all sticker `file_id` entries:

```json
{
  "ok": true,
  "name": "ExamplePack",
  "title": "Example Sticker Pack",
  "is_animated": false,
  "is_video": false,
  "stickers": [
    {
      "file_id": "CAACAgIAAxkBAAIB_123",
      "emoji": "😀",
      "is_animated": false,
      "is_video": false
    }
  ]
}
```

On errors, return HTTP `400`/`404` or `"ok": false` with an optional `"error"`, `"description"`, or `"message"` string to display in the app UI.

### 2. Download Sticker Binary — `GET /file?file_id={sticker.file_id}`

Resolves the Telegram `file_id` server-side using the Bot token stored securely as a Cloudflare Worker secret, and streams back the raw `.webp`, `.tgs`, or `.webm` binary bytes.

---

## Tech Stack

| Layer | Libraries / Tools |
| :--- | :--- |
| **Language & Build** | Kotlin `2.2.10`, Android Gradle Plugin `9.5.3`, Java `11` |
| **Android SDK** | `minSdk 24`, `compileSdk 37`, `targetSdk 37` |
| **UI** | Jetpack Compose (BOM `2026.02.01`), Material 3, Navigation Compose `2.10.2`, Activity Compose `1.13.0` |
| **Networking** | Retrofit `2.11.0`, Gson Converter, OkHttp `4.12.0`, Kotlin Coroutines `1.9.0` |
| **Media & Previews** | Coil `2.7.0` (`coil-compose`, `coil-gif`, `coil-video`), Lottie `6.7.1` (`lottie`, `lottie-compose`) |
| **Testing** | JUnit 4, AndroidX JUnit, Espresso, Compose UI Test |

---

## Getting Started

### Prerequisites

- **Android Studio** (supporting AGP `9.5.3` & Android SDK `37`)
- **JDK 11+**
- A running Cloudflare Workers proxy matching the [API contract above](#cloudflare-workers-proxy-api-contract) (update `TelegramRepository.PROXY_BASE_URL` in `app/src/main/java/com/UsagiSoda/StickerHop/network/TelegramRepository.kt` if using your own deployment).

### Build & Run

1. Clone the repository and open it in Android Studio.
2. Sync Gradle (`File > Sync Project with Gradle Files`).
3. Build the debug APK:
   ```bash
   ./gradlew :app:assembleDebug
   ```
4. Run on an Android device or emulator (`minSdk 24+`) with WhatsApp or WhatsApp Business installed to test direct sticker export.

### Running Tests

- **Local Unit Tests** (link parsing, 3..30 part splitting, multi-part grouping, proxy JSON/URL contract, RIFF/VP8X animated WebP muxer, WebM EBML VP9+Alpha parser):
  ```bash
  ./gradlew :app:testDebugUnitTest
  ```
- **Instrumented Tests** (end-to-end live `.webm` download, VP9+Alpha decoding, transparency & animated WebP verification on a connected Android device):
  ```bash
  ./gradlew :app:connectedDebugAndroidTest
  ```
