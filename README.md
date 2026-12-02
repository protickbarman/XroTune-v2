<div align="center">

# 🎧 XroTune

**A YouTube Music client that feels like it shipped with your phone.**

Kotlin · Jetpack Compose · Material 3 · Media3 ExoPlayer · Room

[![Latest release](https://img.shields.io/github/v/release/protickbarman/XroTune-v2?label=download&color=00FA7D&style=for-the-badge)](https://github.com/protickbarman/XroTune-v2/releases/latest)
[![Android](https://img.shields.io/badge/Android-7.0%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white)](#-install)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.x-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white)](https://developer.android.com/jetpack/compose)

[**Download APK**](https://github.com/protickbarman/XroTune-v2/releases/latest) · [Features](#-features) · [Build from source](#-build-from-source) · [Roadmap](#-roadmap)

</div>

---

## ✨ Why XroTune

Most music apps feel like a web page in a wrapper. XroTune is built the other way
around: a **native Compose UI** with real motion, a **playback engine that survives**
notification control, screen-off and network drops, and an **updater that just works**
straight from GitHub releases.

- 🚀 **Instant start** — queue stays topped up, next track never buffers from zero
- 🎨 **Studio UI** — borderless tinted surfaces, soft shadows, spring motion only
- 📶 **Offline first** — verified downloads play without a network hop
- 🔄 **Self-updating** — checks GitHub releases, installs in place
- 🌑 **AMOLED mode** — true black, built for OLED panels

---

## 📱 Install

1. Grab the APK from [**Releases**](https://github.com/protickbarman/XroTune-v2/releases/latest)
2. Open it → allow *Install unknown apps* for your browser/file manager
3. Launch. That's it — no account, no setup wizard

| | |
|---|---|
| **Android** | 7.0 (API 24) and newer |
| **Target** | Android 16 (API 36) |
| **Package** | `com.xrotune.app` |
| **Size** | ~3.4 MB |
| **Arch** | universal (arm64-v8a, armeabi-v7a, x86_64) |

> After the first install, updates arrive **in-app**: *Home → ⋮ → Check for updates*.

---

## 🎛 Features

### Playback
| | |
|---|---|
| Background playback | Media3 `MediaSessionService`, notification + lock screen + Bluetooth controls |
| Queue engine | 3-track look-ahead, stream cache on disk, bounded auto-skip (no skip loops) |
| Smart autoplay | Radio seeded from the queue anchor, continues by artist history |
| Player | Swipe down to minimize, drag handle, lyrics tab, radio & queue tab |
| Artwork tint | Player background gradient extracted from the current cover |

### Library
| | |
|---|---|
| YouTube Music feed | Personalized shelves + Trending charts, pull-to-refresh |
| Search | Songs, videos, albums, artists, playlists — with continuation paging |
| Detail sheets | Artist, album, playlist with full track lists |
| Playlists & favorites | Local, instant, no sync required |
| Offline downloads | Quality tiers (High / Medium / Data Saver), verified `videoId` streams |
| Format inspector | Codec / bitrate breakdown per track |

### Experience
| | |
|---|---|
| Pro splash | Hand-drawn drop → burst → badge → **XROTUNE** lockup → iris reveal |
| Collapsing header | Brand scrolls into a frosted pill |
| Motion | Spring sheets, hero cover, animated nav, shimmer skeletons |
| AMOLED black | True-black palette toggle in *Settings → Appearance* |
| Appearance | Dark / light following the system |
| Backup | Export / import a `.xrotune` file with your profile and preferences |

### Maintenance
| | |
|---|---|
| Self-update | Reads `releases/latest`, downloads, hands off to the system installer |
| Skip version | Silence a release until a newer one exists |
| Health & logs | Live `/health` telemetry and in-app API/playback logs |
| CI | Tag-push release workflow, skips gracefully without signing secrets |

---

## 📸 Screenshots

| Splash | Home | Player |
|:--:|:--:|:--:|
| *hand-drawn XROTUNE reveal* | *shelves + collapsed pill header* | *artwork-tinted, hero cover* |

> Drop your own captures in `docs/screenshots/` and reference them here.

---

## 🧱 Build from source

```bash
git clone https://github.com/protickbarman/XroTune-v2.git
cd XroTune-v2

# JDK 17 + Android SDK 36
./gradlew :app:assembleDebug          # debug
./gradlew :app:assembleRelease        # release (needs signing config)
```

**Signed release:**

```bash
keytool -genkeypair -v -keystore upload.jks -alias upload \
  -keyalg RSA -keysize 2048 -validity 10000

KEYSTORE_PATH=$PWD/upload.jks STORE_PASSWORD=*** KEY_PASSWORD=*** \
  ./gradlew :app:assembleRelease
```

> Android only installs an update over an existing app when both APKs share the
> **same signing key**. Pick one key and keep it.

**Stack:** Kotlin · Compose (Material 3) · Media3 ExoPlayer · Room · Retrofit + Moshi · Coil · DataStore
**Backend:** `https://xro-yt-api.onrender.com` (explore `/api/doc`)

---

## 🗂 Project structure

```
app/src/main/java/com/xrotune/app
├── data/            repository, preferences (DataStore), downloads, updater
├── player/          MediaSessionService, queue engine, stream cache
├── ui/
│   ├── components/  design system: EncoreCards, iOS-style buttons, shimmer, icons
│   ├── screens/     Home, Search, Playlists, Downloads, Settings, NowPlaying
│   ├── splash/      hand-drawn launch animation (Canvas, no assets)
│   └── theme/       Encore palette (dark / light / AMOLED), type, shapes
└── MainActivity.kt  nav host, player host, mini player
```

---

## 🛠 Releases & self-update

Every tag `v*` matches a published release with one APK asset:

```
v1.0.7  ── version bump over 1.0.6 (playback stability, updater, downloads)
v1.0.6  ── pro splash, motion pass, collapsing header, shimmer, AMOLED, hero
v1.0.5  ── ...
v1.0.2  ── playback engine rewrite + in-app updater
```

The updater polls `api.github.com/repos/protickbarman/XroTune-v2/releases/latest`,
compares the tag with the installed `versionName`, then downloads the first `.apk`
asset. Publishing a new version is three steps: bump `versionCode`, tag, upload.

---

## 🗺 Roadmap

- [x] Background playback + notification controls
- [x] Offline downloads with quality tiers
- [x] In-app updater
- [x] Pro splash, collapsing header, hero transitions, shimmer
- [x] AMOLED black mode
- [ ] Shared-element art morph (mini → full player)
- [ ] Search history & suggestions
- [ ] Drag-to-reorder queue with haptics
- [ ] Sleep timer
- [ ] Wear OS / Android Auto surface

---

## ⚖️ Disclaimer

XroTune is an unofficial client and is **not affiliated with, endorsed by, or
sponsored by YouTube or Google**. It plays media through a third-party API and is
intended for personal, educational use. Respect the terms of service of any content
you access.

<div align="center">

**Built with Compose, caffeine and a very loud pair of headphones.** 🎧

</div>
