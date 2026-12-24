# Samay — Google Play Store Listing (`io.github.jaswantk917.samay`)

- **Play Console App ID:** `4973353234552844742` (Developer ID `7232934454066293659`, https://play.google.com/console/u/0/developers/7232934454066293659/app/4973353234552844742/app-dashboard)
- **App name (29/30 chars):** `Samay: Clock, Alarms & Timers`
- **Short description (76/80 chars):** `Material 3 Expressive clock, alarms & timers. Ad-free, offline, open source.`
- **Category:** Tools
- **Pricing & Monetization:** Free · No ads · No in-app purchases · Open source (MIT)
- **Privacy policy:** `https://jaswantk917.github.io/samay/privacy.html` (also in [`PRIVACY_POLICY.md`](PRIVACY_POLICY.md))
- **Source code:** `https://github.com/jaswantk917/samay`
- **Developer contact:** `jaswantk917@gmail.com`
- **Graphics (`play-store-assets/` & `fastlane/metadata/android/en-US/images/`):**
  - App icon (512×512 PNG): `play-store-assets/icon-512x512.png`
  - Feature graphic (1024×500 PNG): `play-store-assets/feature-graphic-1024x500.png`
  - Phone screenshots (1080×1920 PNG): `play-store-assets/screenshot-01.png` through `screenshot-06.png`

## Full Description
```
Samay is a calm, expressive Material 3 clock for Android — built for daily utility with zero ads, zero tracking, and zero network permissions.

Alarms you can read at a glance
• Interactive 24-hour Solar Horizon plotting every armed alarm across day and night — drag along the curve to see when each alarm rings
• Smart staggered alarm grid that keeps active alarms bold and readable
• Swipe directly over hour or minute numbers to adjust time fast, or use the tactile dial
• One-tap skip for tomorrow, gentle fade-in wake volume, custom snooze, and tap or slide-to-dismiss
• Weekend skip prompts plus strictly optional local calendar checks for holidays and early events (off by default, never leaves your phone)

Timers shaped for muscle memory
• Set durations with the keypad, tactile Winder wheel, or by swiping across the digits
• Run multiple named timers together with expressive wavy progress rings and live Android notifications
• Automatically surfaces quick preset chips for durations you run repeatedly

World Clock & Precision Stopwatch
• Multi-city analog clock face with clear solar day/night context and instant city comparison
• Clean lap stopwatch with crisp, tight haptics tuned to every physical interaction

5 Expressive Home-Screen Widgets
• Stacked Cookie Digital Clock, 24h Alarm Horizon, Next Alarm, Live Timer, and Expressive Analog Clock — preview and pin them directly from Settings

Private & Open Source
• Signature Samay palette plus curated Material 3 Expressive themes, Material You wallpaper colors, Light/Dark/System mode, and pure black AMOLED Dark
• No INTERNET permission in the manifest — everything stays strictly on your device
• Free, ad-free, and MIT open source at github.com/jaswantk917/samay
```

## Google Play Data Safety & Permissions Checklist
- **Does your app collect or share any of the required user data types?** **No.**
- **`INTERNET` permission:** None (verified absent from merged release manifest).
- **`USE_EXACT_ALARM`:** Core alarm-clock functionality (auto-eligible for alarm/clock apps).
- **`USE_FULL_SCREEN_INTENT`:** Core alarm-clock functionality (lock-screen dismiss screen when an alarm rings).
- **`READ_CALENDAR`:** Strictly optional, off by default, never requested on launch; only checked locally in memory when the user opts into Calendar Suggestions in Settings.

## One-Time Play Console Setup & Subsequent CLI Releases
Google Play's Developer API cannot create a brand-new app entry — the first entry and first release-keystore-signed `.aab` must be uploaded once in Play Console (Developer ID `7232934454066293659`).

1. **Build a release-signed `.aab` on your Mac** (with your private upload keystore configured in `~/.gradle/gradle.properties`: `clockStoreFile`, `clockStorePassword`, `clockKeyAlias`, `clockKeyPassword`):
   ```bash
   ./gradlew bundleRelease
   ```
   Output: `app/build/outputs/bundle/release/app-release.aab`

2. **Create the app once in Google Play Console (completed — App ID `4973353234552844742`):**
   - Package name: `io.github.jaswantk917.samay`
   - Play Console App ID: `4973353234552844742`
   - Free · App · Category: Tools · No ads
   - Privacy policy URL: `https://jaswantk917.github.io/samay/privacy.html`
   - Upload `app/build/outputs/bundle/release/app-release.aab` once to Internal Testing or Production (initial `0.1.0 (1)` bundle uploaded and saved as draft).

3. **Push all metadata, screenshots, icon, feature graphic, and all future `.aab` updates via `fastlane supply`:**
   ```bash
   fastlane supply \
     --json_key /Users/jaswantk917/Development-personal/.secrets/play-deployer-jaswantk917.json \
     --package_name io.github.jaswantk917.samay \
     --metadata_path fastlane/metadata/android \
     --aab app/build/outputs/bundle/release/app-release.aab \
     --track production
   ```

## Regenerating Framed Store Assets
Drop fresh phone screenshots (any 9:19–9:21 Android aspect ratio) and run:
```bash
python3 tools/frame_store_assets.py --inputs shot1.png shot2.png shot3.png shot4.png shot5.png shot6.png
```
