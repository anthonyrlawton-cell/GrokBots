# GrassYogi

**Know thy turf.** Offline-first, Android-first field screening PWA for New England cool-season turf.

All GrassYogi files live in this directory only.

## What it does

- Guided offline diagnostic screening with qualitative High / Moderate / Low plausibility bands
- Disease, insect, stress, and weed/turf atlases (42 entries) with inline SVG diagrams labeled `Diagram (not a photo)`
- Common field checks and global offline search
- Liquid / granular calibration, unit conversions, and saved equipment profiles
- Light Outdoor (default) and Dark themes

GrassYogi never fabricates confidence percentages, pesticide prescriptions, product rates, or state regulations.

## Web / PWA

```bash
cd grassyogi
npm install
npm run dev          # local dev server
npm run build        # static offline build in dist/
npm run preview      # serve the production build
npm test             # unit + Playwright UI tests
```

Open the preview URL in Chrome on Android and use **Add to Home Screen** to install the PWA. After the first load, the service worker precaches the app shell, reference data, diagrams, calibration engine, and splash art.

## Android debug APK

Requirements: JDK 17+, Android SDK with `platforms;android-34` and `build-tools;34.0.0`.

```bash
cd grassyogi
npm install
npm run android:apk
```

This builds the static web app, copies it into `android/app/src/main/assets/www/`, and runs `./gradlew assembleDebug`. The debug APK is written to:

`android/app/build/outputs/apk/debug/app-debug.apk`

The APK bundles the offline web assets, splash art, and WebView shell. It does not need a network connection at runtime. The WebView loads those assets through `WebViewAssetLoader` at `https://appassets.androidplatform.net/assets/www/index.html` so ES modules boot offline. The native splash dismisses on tap, when the page is ready, or after a short fallback timeout.

Install on a phone with USB debugging:

```bash
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
```

## Architecture

- Static Vite + TypeScript PWA, hash routing, no backend
- `src/config.ts` holds every `(proposal)` default from the spec
- `src/diagnostic.ts` scores 25 causes from the 8-question rules table
- `src/calibration.ts` implements tank coverage, finished spray volume, granular math, and unit conversions
- `src/data/` holds the 42 reference entries and 65 verified sources
- `src/diagrams.ts` holds the 42 inline SVG schematics
- `branding/splash-grasshopper-yogi.png` is launch branding only
- Versioned `localStorage` keys: `grassyogi_profiles_v1`, `grassyogi_theme_v1`, `grassyogi_recent_searches_v1`

## Known limitations

- Field screening only — never a confirmed diagnosis
- No pesticide product recommendations or label rates
- Turf content, diagnostic weights, and IPM notes require Anthony Lawton's review before commercial release
- Android wrapper is a debug WebView shell for offline testing, not a Play Store release
- The APK serves bundled files locally and does not register a service worker inside Android WebView
- Calibration math uses the technician's measured inputs; it does not replace a current product label
