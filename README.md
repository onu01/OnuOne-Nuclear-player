# OnuOne Nuclear Player

![Version](https://img.shields.io/badge/version-9.6.7-blueviolet)
![Kotlin](https://img.shields.io/badge/Kotlin-2.4.21-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)
![Media3](https://img.shields.io/badge/AndroidX%20Media3-1.11.1-3DDC84?logo=android&logoColor=white)
![Min SDK](https://img.shields.io/badge/minSdk-24-green)
![Target SDK](https://img.shields.io/badge/targetSdk-36-blue)

A multi-source Android music streaming and local audio player built with **Kotlin**, **Jetpack Compose (Material 3)**, and **AndroidX Media3 (ExoPlayer)**. Inspired by Nuclear, it unifies open streaming catalogs, live radio, podcasts, and on-device MP3/FLAC libraries behind a single studio-grade audio engine with cloud-synced playlists.

---

## Features

### Multi-Source Audio & Local Library
- **Unified Search & Discovery** across multiple audio providers in one interface:
  - **Audius** — Decentralized independent & electronic full-track streaming and trending feeds
  - **YouTube Music** — Piped, Invidious, and fallback audio stream resolution
  - **Spotify** — Catalog search matched to full open audio streams *(optional API credentials)*
  - **Internet Archive** — Open-license concerts, netlabels, and public domain recordings
  - **Radio Browser** — Live global, Bangladeshi, and Indian internet radio stations
  - **Podcasts** — Regional and global RSS podcast shows with episode browsing
  - **iTunes Catalog** — Mainstream metadata with 30-second AAC previews
- **Local Storage Scanner** — Indexes on-device **MP3** and **FLAC** music files via Android MediaStore and custom folder selection (Storage Access Framework), playable alongside streamed tracks in unified queues and search.

### Studio-Grade Audio Engine (Media3)
- **Background Playback Service** — Dedicated `PlaybackService` (`MediaSessionService`) with media notification controls and lock-screen artwork.
- **Built-in Audio Equalizer** — Hardware `Equalizer` audio effect integration with sound profile presets (Flat, Bass Boost, Rock, Jazz, Vocal, Studio, etc.), custom frequency sliders, and a real-time Bézier response curve.
- **ReplayGain Loudness Normalization** — Custom `ReplayGainAudioProcessor` parsing embedded ReplayGain tags and adapting stream gain levels toward a configurable target loudness (LUFS) with peak protection.
- **Phone Call & Audio Focus Management** — Configurable audio focus rules including **Duck Volume** during calls/navigation alerts, pause/resume behavior, becoming-noisy headphone disconnect protection, and an interactive duck-level preview.
- **Real-Time Audio Visualizer** — Live PCM waveform & FFT spectrum analyzer powered by `TeeAudioProcessor`, displayed in the Now Playing studio view and as a compact animated wave strip directly inside the bottom navigation bar.
- **Sleep Timer** — Countdown presets (5m–120m), custom duration slider, `+5 min` extension, smooth volume fade-out, and an **End of current track** mode that stops playback cleanly once the current song finishes.

### Listening Experience & Cloud Sync
- **Endless Radio Mode** — Automatically discovers and queues similar tracks based on the active song or artist.
- **Synchronized Lyrics** — Time-synced `.lrc` and plain lyrics lookup via LRCLIB with auto-scrolling active lines.
- **Gesture Mini-Player** — Swipe left/right to skip tracks, swipe down to dismiss playback, and tap to expand the Now Playing sheet.
- **Material You Dynamic Color** — Adapts UI accents dynamically from system wallpaper or the currently playing album artwork, paired with Obsidian Studio dark/light themes.
- **Firebase Cloud Library** — Google Sign-In via Jetpack Credential Manager (`GetSignInWithGoogleOption`) with Firestore-synced Favorites, Listening History, and custom multi-source Playlists.

---

## Tech Stack

| Layer | Technologies |
| --- | --- |
| **Language & Concurrency** | Kotlin, Kotlin Coroutines, StateFlow / Flow |
| **UI & Navigation** | Jetpack Compose (BOM `2024.09.00`), Material Design 3, Navigation Compose |
| **Media & DSP** | AndroidX Media3 (`ExoPlayer`, `HLS`, `MediaSession`), `AudioProcessor`, `android.media.audiofx.Equalizer` |
| **Networking & Media** | OkHttp, Kotlinx Serialization, Coil |
| **Persistence & Auth** | Cloud Firestore, Firebase Auth, Jetpack Credential Manager, DataStore Preferences |
| **Testing** | JUnit 4, Kotlinx Coroutines Test, Robolectric |

---

## Project Structure

```text
app/src/main/java/com/example/
├── MainActivity.kt                  # App shell, navigation bar, auth gate & sheets
├── data/
│   ├── firestore/                   # Cloud Firestore repository & user library models
│   ├── local/                       # MediaStore & SAF MP3/FLAC scanner
│   ├── preferences/                 # DataStore AppSettings persistence
│   └── source/                      # Multi-source API clients & YouTube stream resolver
├── model/                           # Track, Equalizer, ReplayGain, AudioFocus, SleepTimer, Visualizer models
├── player/                          # Media3 PlaybackService, PlayerManager, DSP processors & session contracts
└── ui/
    ├── NuclearViewModel.kt          # Shared state & business logic coordination
    ├── components/                  # MiniPlayer, Visualizer, Equalizer, SleepTimer, ReplayGain, AudioFocus, About
    ├── screens/                     # Discover, Search, Library, Sources & Settings, NowPlayingSheet
    └── theme/                       # Material 3 Obsidian Studio theme & Dynamic Color extraction
```

---

## Getting Started

### Prerequisites
- **Android Studio** (Narwhal / AGP `9.1.1` compatible)
- **JDK 11+**
- **Android SDK 36** (`minSdk 24`, `targetSdk 36`)
- A **Firebase project** with Authentication (Google provider) and Cloud Firestore enabled

### Setup & Configuration

1. **Clone the repository**
   ```bash
   git clone https://github.com/onu01/OnuOne-Nuclear-player.git
   cd OnuOne-Nuclear-player
   ```

2. **Configure Firebase**
   - Add your Android app (`com.aistudio.nuclearmusic.qvxkmp`) in the Firebase Console.
   - Download `google-services.json` into `app/google-services.json`.
   - Deploy `firestore.rules` to your Firebase project (`firebase deploy --only firestore:rules`).

3. **Configure Optional API Secrets**
   Copy `.env.example` to `.env` in the project root to enable Spotify catalog search:
   ```properties
   SPOTIFY_CLIENT_ID=your_spotify_client_id
   SPOTIFY_CLIENT_SECRET=your_spotify_client_secret
   ```
   *(Audius, YouTube Music, Internet Archive, Radio Browser, Podcasts, iTunes, LRCLIB, and Local Audio work out of the box without API keys.)*

4. **Build & Run**
   ```bash
   ./gradlew assembleDebug
   ```

---

## Running Tests

Run the local JVM unit test suite:

```bash
./gradlew :app:testDebugUnitTest \
  --tests "com.example.ExampleUnitTest" \
  --tests "com.example.EqualizerUnitTest" \
  --tests "com.example.AudioFocusPolicyUnitTest" \
  --tests "com.example.BottomNavWaveUnitTest" \
  --tests "com.example.DynamicColorUnitTest" \
  --tests "com.example.EndlessRadioUnitTest" \
  --tests "com.example.LocalMusicUnitTest" \
  --tests "com.example.LyricsSyncUnitTest" \
  --tests "com.example.MiniPlayerGestureUnitTest" \
  --tests "com.example.SleepTimerUnitTest" \
  --tests "com.example.VisualizerUnitTest" \
  --tests "com.example.YouTubeStreamResolverUnitTest"
```

---

## Build & Developer Info

- **App Build Version:** `9.6.7`
- **Developer:** MD Atikul Islam
- **Repository:** [github.com/onu01/OnuOne-Nuclear-player](https://github.com/onu01/OnuOne-Nuclear-player)
