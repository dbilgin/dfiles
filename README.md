# dfiles - Android File Manager & Gallery

A local file manager and gallery with optional SFTP and Android document provider storage for Android built with Kotlin and Jetpack Compose.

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
- **SFTP**: Connect to multiple servers with a password or SSH private key. Local browsing and Gallery work offline.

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

## Connecting a folder from Nextcloud or another Android app

Open **Files → Select storage** or **Settings → Connected storage**. dfiles automatically lists
installed Android document provider apps, such as Nextcloud and Drive. Tap an app to choose a folder.
When Android already makes one Nextcloud account visible to dfiles, dfiles asks the system picker
to start there. If it opens elsewhere, choose the account from the picker's side menu.
Select a folder and tap **Use this folder → Allow**.
Android remembers the folder grant. The saved folder replaces the setup row and opens directly.

Android reports installed apps before it reveals their accounts. If an app is missing from the
picker, check that you are signed in and that the app supports folder selection. Use **Add folder**
to add another account or folder. It asks Android to start in the current connected folder or the
most recently authorized one. Android may ignore the starting location. dfiles never needs your
account password.

Reopen the folder under **Select storage**. Use **More options → Refresh** to reload it. The provider
controls thumbnails, write access and available operations. Copy or cut and paste between connected
folders, local storage and SFTP. Uploads and sync depend on the provider. An interrupted write may
leave a partial file. Opening or sharing uses a temporary copy. External edits to that copy do not sync
back. Use the disconnect icon in **Settings → Connected storage** to release
a folder grant without deleting files or signing out of the account.

For the optional integration test, grant access to **Internal storage → Documents → CloudDemo**
on a disposable emulator with both debug APKs installed, then run

```bash
adb shell am instrument -w -e treeFixture true -e class com.dbilgin.dfiles.ConnectedStorageTest com.dbilgin.dfiles.test/androidx.test.runner.AndroidJUnitRunner
```

## Connected Gallery

Tap **Choose folder** or the storage icon beside **Images** and **Videos**. Select internal
storage, an authorized Android folder (such as Nextcloud), or a saved SFTP server. Tap a
folder to browse deeper, use its check mark to select it directly, or tap **Use this folder**.
Internal Storage shows the chosen folder and its subalbums from Android's media index.
Connected storage shows only the chosen folder's direct children. Hidden files are skipped.

Normal launches open Files. Gallery remembers a separate folder per location across restarts.
Tap a location to reopen its saved folder or use the folder icon to change it.
Gallery starts on internal storage.
**All storage** combines your chosen phone folder with the folders enabled under
**Settings → Include in Gallery**. Turning a source off clears cached media and keeps the
folder choice. Disconnecting the source removes its choice.

Gallery counts images and videos in the background using metadata. A spinner replaces
the count until the total is known. Each tab can show its first 40 items
while counting continues. The tabs reveal additional batches of 40 independently
as you scroll, with newer items first within each batch. Only visible tiles request previews.
Offline folders label their cached item counts separately.

Gallery reuses Files sign-in and SFTP verification. A failed refresh leaves the cached listing
and previews available read-only. Reconnect your VPN if needed and tap **Retry**.
Android may reclaim app cache space.

Gallery loads previews for visible items. A provider may supply its own thumbnail. For SFTP,
dfiles reads a limited part of a video or image and uses an embedded preview when available.
Tiles without a preview show the filename. Opening an SFTP photo fetches a temporary copy.
SFTP videos support playback and seeking without first downloading the whole file. For Android
folders, the provider controls how much data it fetches. If streaming fails, **Download and play**
opens a temporary local copy. Sharing and opening in another app also use temporary copies.

## Using SFTP

Open **Settings → Remote storage → Add SFTP server** or tap **Select storage** in Files.
Enter a host, port (usually 22), username and password or choose a private key.
Set an absolute initial folder, such as `/` or `/home/alex`. This folder becomes Home for that profile.
Use **Test** or **Save** and compare the SHA-256 host key fingerprint with the server administrator's record
before trusting it. A changed key blocks the connection. Verify the change independently before removing
and re-adding the profile. No server, password or API key is bundled in the app.

If the server uses SSH keyboard-interactive verification, dfiles prompts for an authenticator
code after the password or SSH key. This includes SFTPGo's built-in two-factor prompts. Enter
the current code in the verification dialog. Codes are never saved. A cancelled or rejected
challenge stops the login. Try again with a fresh code.

dfiles reuses a verified SSH session while browsing and transferring files. A new login may
be required after five minutes of inactivity, a dropped connection or an app restart.
**Remember credentials** does not skip two-factor authentication.

Profiles are encrypted using Android Keystore and excluded from backups. **Remember credentials**
also saves the password or imported private key and passphrase in that encrypted file.
With this option off, sign in again when reopening the profile after a restart.
To remove a profile and its saved credentials, use the trash icon in Settings.

Use **Select storage** to switch between local and remote folders. To transfer files or folders,
long-press, choose **More → Copy** or **Cut**, switch to the destination and choose **More options → Paste**.
Transfers run while the app process is active. Existing names are skipped with an error.
Retry restarts the unfinished item. Cancellation or a network interruption can leave a partial
batch or a hidden staging file on a disconnected server. Opening and sharing download a temporary
copy into the private app cache. Video playback starts after download. Cache folders older than
one day are cleaned up on startup. External edits to a cached file do not sync back.
Remote search covers the current folder. The Android attachment picker uses local storage.
Symbolic links and special files are omitted from SFTP listings.

### Testing SFTP

On a disposable Android emulator, install the debug app and debug test APKs.
With Android platform-tools on PATH and Python 3.10+ with `asyncssh` and `bcrypt` installed,
run `python3 tools/test_sftp.py emulator-5554` using the emulator's serial.
The fixture binds to loopback only, generates new keys, and uses an isolated temporary directory.
The seven integration tests use this fixture to cover password and private-key login, both
two-factor flows, session reuse, expiry, cancellation, incorrect codes, Gallery paging, caching and video range reads. The separate optional SftpHandshakeTest accepts
instrumentation arguments `sftpHost`, `sftpPort` and `fingerprint` to verify host identity before authentication.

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

- **INTERNET** - Connect to user-configured SFTP servers
- **MANAGE_EXTERNAL_STORAGE** (Android 11+) - Full file system access
- **READ_EXTERNAL_STORAGE** (Android 10 and below)
- **WRITE_EXTERNAL_STORAGE** (Android 9 and below)
- **REQUEST_INSTALL_PACKAGES** - For APK installation
- **QUERY_ALL_PACKAGES** - To find apps for opening files
