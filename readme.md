# AMP v2

**AMP** is a native Android music player built with Kotlin, designed to provide a complete music-listening experience with a clean interface, Spotify integration, playback controls, and customizable themes.

The project is designed primarily for Android tablets while supporting modern Android devices.

## Features

### Music Experience
- Home screen with music discovery and library shortcuts.
- Music library with album and artist browsing.
- Search interface.
- Now Playing screen.
- Playback queue management.
- Mini-player for quick playback controls.
- Lyrics interface.
- Downloads section.

### Spotify Integration
- Spotify account authentication.
- Spotify-related music discovery and search.
- Integration with supported Spotify API features.

Spotify functionality requires your own Spotify Developer application and credentials. See [Spotify Developer Setup](#spotify-developer-setup).

### Customization
- Light theme.
- Dark theme.
- AMOLED theme.
- Customizable application appearance.

### Planned Improvements
- Improved download provider configuration.
- Device and application volume controls.
- Interactive accent-colour picker with hexadecimal colour input.
- Further UI and playback improvements.

## Tech Stack

| Technology | Purpose |
|---|---|
| Kotlin | Primary programming language |
| Android SDK | Android application development |
| Android Views | Programmatic UI construction |
| Gradle Kotlin DSL | Build configuration |
| AndroidX | Android compatibility and libraries |
| AndroidX Media3 | Media playback |

## Compatibility

AMP is designed for Android devices, including tablets.

| Device / Platform | Status |
|---|---|
| Lenovo Tab 4 10 (TB-X304L) | Primary development device |
| Android 10 | Tested target |
| Modern Android versions | Compatibility target |
| Android 16 | Not yet verified |

The interface is designed to support both landscape and portrait orientations.

## Getting Started

### Requirements

- Android Studio.
- Android SDK.
- JDK compatible with the project's Gradle configuration.
- Git.

### Clone the Repository

```bash
git clone https://github.com/YOUR_USERNAME/AMP-Android.git
```

Open the cloned project in Android Studio and allow Gradle to sync.

### Build the Application

On Windows:

```bash
gradlew.bat assembleDebug
```

On Linux or macOS:

```bash
./gradlew assembleDebug
```

The debug APK will be generated at:

```text
app/build/outputs/apk/debug/app-debug.apk
```

## Spotify Developer Setup

AMP's Spotify integration requires a Spotify Developer application. Each developer should create and configure their own application rather than sharing private credentials.

### 1. Create a Spotify Developer Account

1. Visit the [Spotify Developer Dashboard](https://developer.spotify.com/dashboard).
2. Sign in using your Spotify account.
3. Open the Developer Dashboard.

### 2. Create a New Application

1. Select **Create app**.
2. Enter the application details:

   | Field | Suggested value |
   |---|---|
   | App name | AMP Android |
   | App description | Native Android music player with Spotify integration |
   | Website | Your project website, if available |
   | Redirect URI | The exact URI used by AMP's authentication implementation |

3. Accept the applicable terms.
4. Create the application.

### 3. Configure the Redirect URI

The redirect URI is used to return the user to AMP after Spotify authentication.

1. Open the newly created application in the Spotify Developer Dashboard.
2. Navigate to its settings.
3. Locate the **Redirect URIs** section.
4. Add the exact redirect URI configured in AMP's Android authentication code.
5. Save the changes.

**Important:** The redirect URI must match the value used by AMP exactly. Check the authentication implementation and Android manifest for the actual callback URI. Do not substitute a random example URI.

Spotify's redirect URI requirements are documented here:

https://developer.spotify.com/documentation/web-api/concepts/redirect_uri

### 4. Obtain Your Client ID

1. Open your Spotify application in the Developer Dashboard.
2. Locate the application's **Client ID**.
3. Copy it.
4. Configure it using the local configuration mechanism expected by AMP.

The Client ID identifies your Spotify application. It is not a password.

### 5. Configure Authentication

For a native Android application, use Spotify's **Authorization Code with PKCE** flow where supported.

The implementation should:

- Use the Spotify Client ID.
- Generate and retain a PKCE code verifier during authentication.
- Validate the OAuth `state` parameter.
- Handle the authentication callback using the configured redirect URI.
- Store tokens securely on the device.
- Refresh access tokens when required.
- Request only the permissions (scopes) needed by the implemented features.

**Do not put a Spotify Client Secret inside the Android application.** Credentials embedded in an APK can be extracted. A native application using PKCE should not need to embed a Client Secret.

### 6. Test Spotify Integration

After configuration:

1. Build and install AMP.
2. Open the Spotify integration.
3. Start the authentication process.
4. Sign in to Spotify.
5. Approve the requested permissions.
6. Confirm that Spotify redirects back to AMP.
7. Test the available Spotify features.

### Official Spotify Documentation

- [Spotify Developer Dashboard](https://developer.spotify.com/dashboard)
- [Creating and managing applications](https://developer.spotify.com/documentation/web-api/concepts/apps)
- [Authorization concepts](https://developer.spotify.com/documentation/web-api/concepts/authorization)
- [Authorization Code with PKCE](https://developer.spotify.com/documentation/web-api/tutorials/code-pkce-flow)
- [Redirect URI requirements](https://developer.spotify.com/documentation/web-api/concepts/redirect_uri)

## Project Structure

```text
AMP-Android/
│
├── app/
│   └── src/
│       └── main/
│           ├── java/
│           │   └── com/amp/kiosk/
│           ├── res/
│           └── AndroidManifest.xml
│
├── gradle/
├── gradlew
├── gradlew.bat
├── build.gradle.kts
├── settings.gradle.kts
├── gradle.properties
├── .gitignore
└── README.md
```

The exact package and resource structure may evolve as development continues.

## Development Status

AMP is actively being developed.

Existing functionality and interface components are being refined, while additional features are planned.

Some integrations may require external credentials or additional configuration. Not every planned feature is necessarily implemented or fully verified.

## Security

- Never commit API credentials, OAuth tokens, signing keys, or private configuration files.
- Keep local configuration files out of version control.
- Do not embed private OAuth Client Secrets in the Android application.
- Review changes before pushing them to GitHub.

## Contributing

Contributions, bug reports, and suggestions are welcome.

Before submitting changes:

1. Check existing issues.
2. Keep changes focused.
3. Test the application after modifying functionality.
4. Avoid committing generated build files or private configuration.

## Author

Made by [@usefulnpc](https://github.com/usefulnpc)

## License

License information will be added once the project license has been selected. Until then, do not assume that the repository is open for redistribution or reuse.
