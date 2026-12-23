# Kizzy Continued

An Android app for sharing what you're doing through Discord Rich Presence. Kizzy Continued builds on [Kizzy](https://github.com/dead8309/Kizzy), with Discord Social SDK account linking and activity updates.

[![Android 8.1+](https://img.shields.io/badge/Android-8.1%2B-5b5ef7?logo=android&logoColor=white)](https://developer.android.com/about/versions/oreo)
[![GitHub release](https://img.shields.io/github/v/release/Gay-Furries/Kizzy-Continued?color=5b5ef7)](https://github.com/Gay-Furries/Kizzy-Continued/releases)
[![Discord](https://img.shields.io/badge/Discord-Join%20the%20community-5865F2?logo=discord&logoColor=white)](https://discord.gg/24gfnr6X8C)

## Features

- **Media presence:** show supported media titles, artists, artwork, and playback information.
- **App presence:** display the app you're currently using.
- **Experimental presence:** combine supported app and media information with configurable templates.
- **Custom presence:** set your own activity details, images, buttons, and timestamps; save configurations for later.
- **More options:** console presence, customizable appearance, translations, and background operation.

What appears on Discord depends on the information provided by the source app and the activity fields supported by Discord. Media and app detection require the corresponding Android permissions.

## Requirements

- Android 8.1 (API 27) or newer.
- An internet connection and a Discord account.
- Notification access for media detection, and usage access for app detection when using those features.

## Install and set up

1. Download an APK from [GitHub Releases](https://github.com/Gay-Furries/Kizzy-Continued/releases) when a release is available, and install it on your Android device.
2. Open Kizzy Continued. On first launch, the app downloads the Discord Social SDK library for the device's architecture.
3. Sign in to Discord through the browser authorization flow.
4. Grant the permissions needed for the presence modes you want to use, then start an activity from the app.

The app checks this repository for published releases. If no release has been published yet, there will be no update to download.

## Build from source

The project uses Kotlin, Jetpack Compose, Gradle, and native Android tooling for the Discord SDK bridge. Install Android Studio with the Android SDK, NDK, and CMake, and use JDK 17.

```sh
git clone https://github.com/Gay-Furries/Kizzy-Continued.git
cd Kizzy-Continued
./gradlew :app:assembleDebug
```

The debug APK is generated under `app/build/outputs/apk/debug/`. The repository's **Build Debug Apk** GitHub Actions workflow can also produce a debug APK artifact.

## Community and contributions

- Join the [Discord server](https://discord.gg/24gfnr6X8C).
- Report bugs or suggest changes through [GitHub Issues](https://github.com/Gay-Furries/Kizzy-Continued/issues).
- Translations are stored in the Android resource folders under `common/resources/src/main/res/`.

## Credits

Kizzy Continued is based on [Kizzy](https://github.com/dead8309/Kizzy). Thanks to its original developers and contributors, and to the projects credited by Kizzy:

- [Read You](https://github.com/Ashinch/ReadYou) and [Seal](https://github.com/JunkFood02/Seal), for UI components.
- [Material Color Utilities](https://github.com/material-foundation/material-color-utilities) and [Monet](https://github.com/Kyant0/Monet), for color and theming utilities.
- [Rich-Presence-U](https://github.com/ninstar/Rich-Presence-U) and [Xbox-Rich-Presence-Discord](https://github.com/MrCoolAndroid/Xbox-Rich-Presence-Discord), for game data.
- [Logra](https://github.com/wingio/Logra), for the logs UI.

## License

See the [GNU General Public License v3.0](License) and the project's [Terms of Service](TERMS_OF_SERVICE.md).
