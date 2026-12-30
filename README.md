# dfiles - Android File Manager & Gallery

A simple, offline file manager and gallery app for Android built with Kotlin and Jetpack Compose.

## Features

- **File Management**: Browse, copy, cut, paste, rename, delete, and share files and folders
- **Open with**: Tap a document for suggested apps, or long-press any file and choose **Open with**. Search by app name or package to try other installed apps. The selected app must support opening the file.
- **Batch Operations**: Multi-select files for bulk operations (delete, share, move)
- **Gallery**: Categorized view of images and videos grouped by folder with expandable sections
- **Media Viewing**:
  - Full-screen image viewer with swipe navigation and zoom
  - In-app video player with swipe between videos
  - Video thumbnail support
- **APK Installation**: Direct APK installation support
- **Deep Links**: Open files and folders from other apps
- **Offline Only**: No internet permissions - completely offline functionality

<img width="300" alt="Screenshot_20260128_172244" src="https://github.com/user-attachments/assets/476d7473-f91f-4921-bf52-552ef61ba745" />

## Tech Stack

- **Kotlin** - Primary language
- **Jetpack Compose** - Modern UI framework
- **Material 3** - Material Design components
- **MVVM Architecture** - ViewModel pattern with Repository
- **Coil** - Image loading and video thumbnails
- **Navigation Component** - Compose Navigation for routing

## Requirements

- Android 8.0 (API 26) or higher
- Storage permissions (MANAGE_EXTERNAL_STORAGE for Android 11+)

## Building

1. Clone the repository:

```bash
git clone https://github.com/dbilgin/dfiles.git
cd dfiles
```

2. Open in Android Studio or build from command line:

```bash
./gradlew assembleDebug
```

## Publishing an APK

Publish a GitHub release or prerelease from a new tag containing the
[release workflow](.github/workflows/release-apk.yml). The tag supplies
`versionName`. The workflow run number plus 21 supplies `versionCode` so
updates advance beyond the last manual build. A manual **Run workflow**
builds and tests without publishing or deleting anything. On `master`, it
also checks signing with the production key.

Configure these [Actions secrets](https://github.com/dbilgin/dfiles/settings/secrets/actions)
using the keystore that signed 2.1.

- `ANDROID_KEYSTORE_BASE64` holds the base64-encoded keystore file.
- `ANDROID_KEYSTORE_PASSWORD` unlocks the keystore.
- `ANDROID_KEY_ALIAS` selects the signing key.
- `ANDROID_KEY_PASSWORD` unlocks that key.

The workflow checks the signing certificate before changing any assets.
It selects the most recently published release by publication time, removes
old APKs from published releases, uploads `app-release.apk`, and verifies
the uploaded size and SHA-256 digest. Drafts, other files, tags and release
notes are preserved. If upload fails after cleanup, rerun the failed release
job to restore the download. Reruns of older releases skip publication.

## Permissions

The app requires storage access to function as a file manager:

- **MANAGE_EXTERNAL_STORAGE** (Android 11+) - Full file system access
- **READ_EXTERNAL_STORAGE** (Android 10 and below)
- **WRITE_EXTERNAL_STORAGE** (Android 9 and below)
- **REQUEST_INSTALL_PACKAGES** - For APK installation
- **QUERY_ALL_PACKAGES** - To find apps for opening files
