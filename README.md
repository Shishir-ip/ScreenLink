<p align="center">
  <img src="assets/banner.png" alt="ScreenLink — Your screen, on any screen" width="100%">
</p>

<p align="center">
  <a href="https://github.com/Shishir-ip/ScreenLink/releases/latest"><img src="https://img.shields.io/github/v/release/Shishir-ip/ScreenLink?style=flat-square&label=release&color=white" alt="Latest release"></a>
  <img src="https://img.shields.io/badge/Android-10%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 10+">
  <img src="https://img.shields.io/badge/Kotlin%20%2B%20Compose-7F52FF?style=flat-square&logo=jetpackcompose&logoColor=white" alt="Kotlin + Compose">
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-blue?style=flat-square" alt="MIT license"></a>
</p>

<p align="center">
  <b>Turn any Android phone or tablet into a wireless second display.</b><br>
  One app, two modes — send your screen or receive one. No cables, no root, no special firmware.
</p>

---

## What is ScreenLink?

ScreenLink mirrors one Android device's screen to another over Wi-Fi — like Samsung's *Second Screen*, but for **every** Android device. Open the app on both devices, pick opposite modes, and your screen appears live on the other one: sharp, low-latency, and encrypted.

- **Sender mode** captures the screen with Android's MediaProjection API and streams H.264 video + audio.
- **Receiver mode** decodes and renders the stream fullscreen, with display modes that actually fit your screen.

## Screenshots

<p align="center">
  <img src="assets/screenshots/01.png" width="250" alt="Home — your screen on any screen">
  <img src="assets/screenshots/02.png" width="250" alt="Liquid Glass UI, light and dark">
  <img src="assets/screenshots/03.png" width="250" alt="Quality presets and game mode">
</p>
<p align="center">
  <img src="assets/screenshots/04.png" width="250" alt="PIN pairing">
  <img src="assets/screenshots/05.png" width="250" alt="Settings">
  <img src="assets/screenshots/06.png" width="250" alt="Phones and tablets">
</p>

## Features

**Streaming**
- Real-time H.264 screen mirroring with hardware encoding/decoding (MediaCodec)
- Audio forwarding (Android 10+ playback capture)
- Quality presets — Smooth, Balanced, Sharp — plus manual bitrate/resolution control
- Adaptive bitrate that reacts to Wi-Fi conditions instead of freezing
- 60 fps game mode with low-latency encoder tuning
- Aspect-ratio negotiation: the sender captures at a size matched to the receiver

**Display modes** (switchable live, remembered per device)
- **Fit** — full screen, zero distortion
- **Fill** — fills the display, correct proportions, minimal crop
- **Stretch** — fills everything
- **Smart** — adaptive blend of mild stretch + minimal crop, with a safe fallback on extreme aspect mismatches

**Control & sharing**
- Remote touch — tap, swipe and type on the sender from the receiver (Accessibility service)
- Back / Home / Recents back-channel buttons
- Clipboard sync between devices
- Rotation sync — rotate the sender, the receiver follows
- Notification peek — sender notifications surface on the receiver

**Connection** (three paths, same encrypted stream)
1. **Same Wi-Fi** — automatic nearby discovery (NSD/mDNS)
2. **Wi-Fi Direct** — device-to-device, no router needed
3. **Hotspot + QR** — universal fallback, scan to join and connect

**Security & convenience**
- 4-digit PIN pairing
- End-to-end encrypted control and media channels (AES-GCM / AES-CTR with per-session keys)
- Auto-reconnect with remembered devices
- Fake-off screen — pure black overlay for AMOLED power saving; double-tap to wake
- In-app update checker with download progress and system installer hand-off

**Design**
- iOS-style **Liquid Glass** interface built on real AGSL refraction (not fake blur)
- Black & white premium theme with **light / dark / auto** modes
- Smooth spring animations and transitions across pages, modes, toggles and switches
- Adaptive layouts for phones and tablets

## Download

Grab the latest signed APK from **[Releases](https://github.com/Shishir-ip/ScreenLink/releases/latest)** and install it on both devices (Android 10+).

> Enable "Install unknown apps" for your browser or file manager when prompted. The APK is signed with the project's release key.

## How to use

1. Install ScreenLink on both devices.
2. On the display device: **Receive** → note the 4-digit PIN.
3. On the source device: **Send** → pick the receiver from *Nearby* (or use Wi-Fi Direct / QR / manual IP).
4. Enter the PIN, accept the screen-capture prompt, done.
5. On the receiver, tap the video to show controls: display modes, remote touch, fake-off, stats, stop.

## Build from source

Requirements: JDK 21, Android SDK (compileSdk 36).

```bash
git clone https://github.com/Shishir-ip/ScreenLink.git
cd ScreenLink
# create keystore.properties + screenlink.jks for release signing,
# or just build the debug variant:
./gradlew :app:assembleDebug
```

The debug APK lands in `app/build/outputs/apk/debug/`.

## Tech stack

| Layer | Choice |
|---|---|
| Language | Kotlin |
| UI | Jetpack Compose + Material 3 |
| Glass engine | [Kyant Backdrop](https://github.com/Kyant0/backdrop) (AGSL runtime shaders) |
| Video | MediaProjection + MediaCodec (H.264), in-band SPS/PPS on keyframes |
| Audio | AudioPlaybackCapture + AAC |
| Transport | TCP control channel + media channel, NSD discovery, Wi-Fi Direct |
| Crypto | Per-session keys, AES-GCM control, AES-CTR media with atomic IV sequencing |
| Input | AccessibilityService gesture dispatch (remote touch) |
| Min / target | Android 10 (API 29) / API 36 |

## Privacy

ScreenLink works entirely on your local network. No accounts, no analytics, no cloud relay — the stream goes directly from one device to the other, encrypted with keys negotiated during PIN pairing.

## About

Developed by **Shishir** — [github.com/Shishir-ip](https://github.com/Shishir-ip)

Project repository: [github.com/Shishir-ip/ScreenLink](https://github.com/Shishir-ip/ScreenLink)

## License

[MIT](LICENSE) © Shishir