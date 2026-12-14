# AMP v2

**A native Android music player built with Kotlin.**

AMP is an Android music application focused on providing a modern, customizable and intuitive music-listening experience. Built with native Android technologies, AMP aims to combine a clean interface, flexible playback controls and music-library management in one application.

---

## Overview

AMP is designed to be more than just another music player. Its goal is to provide a cohesive music experience with a customizable interface, convenient navigation and integrated music services.

The project is being developed natively for Android using Kotlin, with an emphasis on maintainability, performance and compatibility across different Android devices.

## Features

### Music Experience
- Home screen for accessing music and library content.
- Music library browsing.
- Album and artist detail screens.
- Search interface.
- Now Playing screen.
- Playback queue management.
- Lyrics interface.
- Mini-player for convenient playback control.

### Music Services
- Spotify integration.
- Music service connection interface.
- Download management interface.

*Availability of individual service features depends on their implementation, configuration and third-party API requirements.*

### Interface and Customization
- Modern native Android interface.
- Light theme.
- Dark theme.
- AMOLED theme.
- Custom navigation and playback components.
- Adaptive layouts for different screen sizes and orientations.

### Additional Development
The project is actively evolving. Planned improvements include:
- Expanded download-provider support.
- Improved in-app audio controls.
- Interactive accent-colour customization.
- Further UI refinements and accessibility improvements.

---

## Screenshots

Screenshots of the application will be added here as the interface develops.

| Screen | Preview |
|---|---|
| Home | Coming soon |
| Library | Coming soon |
| Search | Coming soon |
| Now Playing | Coming soon |
| Downloads | Coming soon |
| Settings | Coming soon |

---

## Tech Stack

| Technology | Purpose |
|---|---|
| Kotlin | Primary programming language |
| Android SDK | Native Android development |
| Android Views | Programmatic UI construction |
| Gradle | Build system |
| AndroidX | Android development libraries |
| AndroidX Media3 | Media playback infrastructure |

Additional libraries and integrations are documented in the project source and third-party notices.

---

## Compatibility

AMP is developed for Android devices with different screen sizes and configurations.

The Lenovo Tab 4 10 (TB-X304L) is one of the primary reference devices used during development.

The project also targets compatibility with modern Android versions.

Actual compatibility depends on the Android version, hardware capabilities and individual feature requirements.

---

## Getting Started

### Requirements

Before building AMP, make sure you have:

- Android Studio.
- Android SDK.
- JDK compatible with the project's Gradle configuration.
- Git.
- An Android emulator or physical Android device.

### Clone the repository

```bash
git clone https://github.com/YOUR_USERNAME/AMP-Android.git
```

Navigate into the project:

```bash
cd AMP-Android
```

### Open in Android Studio

1. Launch Android Studio.
2. Select **Open**.
3. Choose the cloned `AMP-Android` directory.
4. Allow Gradle Sync to complete.
5. Select the `app` run configuration.
6. Connect an Android device or start an emulator.
7. Click **Run**.

### Build from the command line

On Windows:

```bash
gradlew.bat assembleDebug
```

On Linux or macOS:

```bash
./gradlew assembleDebug
```

The generated debug APK can be found at:

```text
app/build/outputs/apk/debug/app-debug.apk
```

---

## Project Structure

```text
AMP-Android/
│
├── app/
│   └── src/
│       ├── main/
│       │   ├── java/
│       │   ├── res/
│       │   └── AndroidManifest.xml
│       │
│       └── test/
│
├── gradle/
│
├── .gitignore
├── build.gradle.kts
├── gradle.properties
├── gradlew
├── gradlew.bat
└── settings.gradle.kts
```

The application UI is primarily constructed programmatically using native Kotlin Views.

---

## Development Status

AMP v2 is under active development.

Features, interface elements and integrations may change as development progresses.

Not every planned feature is necessarily available in the current build.

Contributions, bug reports and suggestions are welcome.

---

## Contributing

Contributions are welcome!

If you would like to contribute:

1. Fork the repository.
2. Create a new branch for your changes.
3. Make your changes.
4. Test your implementation.
5. Submit a pull request with a description of your changes.

Please keep changes consistent with the existing architecture and visual design.

---

## Issues and Feedback

If you encounter a bug or have a feature suggestion, please open an issue in the GitHub repository.

When reporting a bug, include:

- Android version.
- Device model.
- Steps to reproduce the issue.
- Expected behaviour.
- Actual behaviour.
- Screenshots or logs, when relevant.

---

## License

The project's licensing terms will be specified in the repository's `LICENSE` file.

Third-party libraries and their respective licensing information should be reviewed in `THIRD_PARTY_NOTICES.md`.

---

**AMP v2**

*Your music. Your interface. Your experience.*