<p align="center">
<img src="Screenshot/ic_veil_logo.svg" alt="Veil Logo" width="180" />
</p>
VeilVeil

Lightweight, minimalist Android web browser engineered for direct command-line compilation and native mobile execution without heavy Gradle build overhead.

## Overview

**Veil** (`com.nai.veil`) is a minimalist mobile web browser designed around low visual clutter, fluid tab lifecycle transitions, and fast native builds. Built for developers and power users working directly in terminal environments such as Termux, Veil keeps the toolchain transparent, fast, and predictable while providing responsive UI behavior and full hardware acceleration.

## Architecture & Key Features

### Tab Management & Flicker-Free Transitions
- **Scrollable Tab Strip:** Uses a `HorizontalScrollView` configured with a `44dp` fading edge and rubber-band overscroll feedback for smooth tab browsing.
- **Blur-Snapshot Lifecycle Guard:** Captures and displays a blurred-snapshot overlay across `createNewTab`, `switchToTab`, and `closeTab` operations to prevent black or white screen flashes during view swaps and tab state changes.

### Minimalist Navigation & UI
- **Unified Pill Bar:** Combines URL entry and search input into a clean pill-shaped bar defaulting to `lite.duckduckgo.com`.
- **Translucent & Glow Controls:** Pairs bottom glow navigation controls with a translucent floating menu to keep viewport focus on web content.

<p align="left">
  <img src="Screenshot/Veil-ui-1.jpg" alt="veil ui" width="200"/>
</p>

### Custom Vector Identity
- **Mist & Ring Motif (`res/drawable/ic_veil_logo.xml`):** Vector drawable featuring an outer ring and a centered rounded-zigzag mist line spaced clear of the inner ring boundary.

### Manifest & Runtime Configuration
- **GPU Acceleration:** Enables `android:hardwareAccelerated="true"` for responsive `WebView` rendering, visual effects, and animations.
- **Activity & Intent HandlingHandlingigures `MainActivity` with `android:launchMode="singleTask"`, `configChanges` handling for orientation/screen/layout updates, and `VIEW` intent filters supporting `http`, `https`, and `about` schemes.
- **Permissions:** Declares `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, `CAMERA`, `RECORD_AUDIO`, and `WRITE_EXTERNAL_STORAGE` (`android:maxSdkVersion="28"`).

## Project Structure

```text
Veil-browser/
├── AndroidManifest.xml
├── res/
│   └── drawable/
│       └── ic_veil_logo.xml
└── src/
    └── com/
        └── nai/
            └── veil/
                └── MainActivity.java
```

Versioning & Build Workflow (Termux / CLI)
Release builds track updates using android:versionCode (an integer that must increase on every new build so Android allows upgrading in place and blocks downgrades) and android:versionName (the human-readable version string).
1. Compile Resources & Link Package
mkdir -p res_compiled build
aapt2 compile --dir res -o res_compiled/
aapt2 link \
  --proto-format \
  -o build/linked.apk \
  -I "$PREFIX/share/aapt2/android.jar" \
  --manifest AndroidManifest.xml \
  --version-code 1 \
  --version-name "1.0.0" \
  -R res_compiled/*.flat

2. Compile Java, Convert to DEX, Package & Sign
Adjust source paths, android.jar path, and keystore details to match your local Termux setup:
javac -encoding UTF-8 \
  -cp "$PREFIX/share/aapt2/android.jar" \
  -d build/classes \
  $(find src -name "*.java")

d8 --dex --output build/classes.dex build/classes

# Package DEX into the APK and sign with apksigner before installing on device
apksigner sign --ks release.keystore --out build/veil-release.apk build/linked.apk

Git & GitHub Deployment
Initial push or force-syncing a fresh remote repository:
git init
git branch -M main
git remote add origin [https://github.com/](https://github.com/)<username>/Veil-browser.git
git add -A
git commit -m "Initial commit of Veil browser"
git push -u origin main

Subsequent updates after modifying code or resources:
git add -A
git commit -m "Update Veil browser"
git push

Roadmap & Future Improvements
 * Expand runtime permission handling (onRequestPermissionsResult and WebChromeClient.onPermissionRequest) for camera, microphone, and location prompts inside web pages.
 * Automate versionCode incrementing and APK assembly in a single Termux build script.
 * Add bookmarking, history management, and download handling refinements.
