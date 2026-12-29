# BandGo

**Turn-by-turn directions on the Xiaomi Smart Band 9 Pro**, with a map, street names and turn arrows. Mi Fitness keeps working.

[Website](https://baohien1504.github.io/BandGo/) · [Tiếng Việt](README.md) · [Download](../../releases/latest) · [Privacy](PRIVACY.md#privacy) · [Report a bug](../../issues/new/choose)

![Three BandGo screens: home, navigating and settings](docs/man-hinh.png)

*Illustration of the interface; it may differ slightly on a real phone.*

> [!WARNING]
> BandGo is a personal project, not affiliated with Xiaomi or Google. It has only been tested on **one global Band 9 Pro, firmware 2.1.59**. Speed limits and camera alerts are for reference only: **always follow road signs**, and don't operate the app while riding or driving.

## Features

- Search and navigate in the app by motorbike or car, or open places shared from Google Maps
- Save Home, Work and favourite places, and export them to a file to move to another phone
- Map on the band, or a compact HUD with an arrow or junction diagram (including roundabouts and 5 to 7-way junctions)
- Vibrates before a turn, timed to your speed, with 1–3 pulses
- Speed limit signs and camera alerts with the distance left (Ho Chi Minh City, Hanoi, Hai Phong, Da Nang, National Route 51 from Phu My to Vung Tau)
- Simulation mode to try a route first
- Light and dark themes, Vietnamese and English

Search, motorbike routing and road rules are built for **Vietnam**.

## Requirements

- Xiaomi Smart Band 9 Pro paired with **Mi Fitness**
- Android 8.0 or later
- Optional: a [Vietmap](https://maps.vietmap.vn/) or [Goong](https://goong.io) API key for better motorbike routes (may cost money)

### Other bands

| Band | Status |
|---|---|
| Band 9 Pro, global | Tested, works |
| Band 9 Pro, China | Untested, likely to work (same device type) |
| Band 10 Pro, Band 8 Pro | Untested. Same 336×480 screen and Lua watchface support |
| Band 7 Pro and pill-shaped bands (8, 9, 10) | Not supported |

If you try another band, please [tell us how it went](../../issues/new/choose).

## Install

1. Download `BandGo-x.y.z.apk` from [Releases](../../releases/latest) and open it.
2. Play Protect may block it because the app asks for notification access. If so, install from a computer: `adb install -r BandGo-x.y.z.apk`
3. Follow the four setup steps: permissions, band, band key, map service.

Stuck on a step? See the [first-time setup guide with pictures](https://baohien1504.github.io/BandGo/huong-dan.html).

The **band key** (auth key) is unique to your band. The app finds it in a Mi Fitness log file and includes an illustrated guide: toggle Bluetooth off and on, then in Mi Fitness go to Profile → About this app → tap the logo 10 times → OK. The file is in `Download/wearablelog`.

> [!CAUTION]
> Never share your band key or Mi Fitness log. The log also contains your health data.

## Mi Fitness won't sync?

The band talks to one app at a time. BandGo connects for a few seconds to send an image, then disconnects, but Mi Fitness sometimes fails to reconnect. See Settings → Band → "Mi Fitness not syncing?".

## How it works

The global firmware reboots when a third-party band app opens, but Lua watchfaces run fine. BandGo packs each instruction as a watchface, sends it over Bluetooth and selects it. On arrival it restores your previous watchface.

## Build

JDK 17 and Android SDK 35, then `./gradlew assembleRelease`. Local builds use the debug key, so uninstall the released app first. See [CONTRIBUTING.md](CONTRIBUTING.md).

## License

Copyright © 2026 BaoHien1504

[AGPL-3.0-or-later](LICENSE), provided as is, without warranty. The band protocol is based on [Gadgetbridge](https://codeberg.org/Freeyourgadget/Gadgetbridge). Map data © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright). See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

### Name and logo

The license covers the source code. It does not grant rights to the **BandGo** name or logo (AGPL-3.0 section 7(e)).

- **Modified versions must use a different name and logo**, a different `applicationId`, and point the "Source code" link to your own repository.
- You may still say "based on BandGo" and share the official APK unmodified.
