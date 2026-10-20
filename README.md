# Vyperia Phone Cloner

An independent Android file migration and app sharing app by **[Vyperia](https://gitlab.com/ltseverydayyou)**. Built as a new project, with a UI inspired by the Android dashboard in [Roblox MCP Bridge](https://gitlab.com/ltseverydayyou/roblox-mcp-bridge).

## Download

Get the signed APK from [Releases](https://gitlab.com/ltseverydayyou/phone-cloner/-/releases). Install the same version on both Android phones. Android 8.0 or newer is required.

## Transfer options

| What | How it works |
| --- | --- |
| Selected files | Android's file picker; multiple selections supported |
| Whole folders | Folder picker, including nested folders |
| Shared storage | Adds readable photos, videos, music, downloads, documents and other shared files; requires file access |
| Installed apps | Packages the original base APK and every installed split into an `.apks` bundle |
| Contacts | Exports a vCard; open it in Received to use Android's contact importer |
| External app folders | Optional Shizuku access to supported `Android/data` and `Android/obb` folders |

Add multiple categories to one selection. To make a larger migration, add all shared storage, select the apps you want, and add contacts. Unreadable items are reported rather than silently claimed as copied. Source files are copied and kept on the old phone.

This is not an Android system image or an account-cloning tool. Standard Android and ADB/Shizuku cannot read every app's private `/data/user/0` data. App databases, saved account sessions, banking credentials, DRM, eSIMs, device encryption keys, SMS/call logs and protected system settings are not transferred. Use each app's migration/export feature or Android's setup transfer for those categories. Shizuku support varies by Android version and manufacturer.

## Send and receive

1. Connect both phones to the same Wi-Fi, or connect one to the other's hotspot. Internet access is not required.
2. On the new phone, tap **Receive files**.
3. On the old phone, choose files/apps, tap **Send**, and scan the receiver's QR code or paste its pairing code.
4. Review the request on the receiving phone, select the categories you want, and accept.
5. Open **Received** to open files, save copies, install apps or import contacts.

For Bluetooth, pair the phones in Android's Bluetooth settings, allow Nearby devices access, and then start Receive. The sender selects **Bluetooth**, scans/pastes the same pairing code, chooses the paired receiving phone and sends. Both phones need this app. The app uses Bluetooth Classic RFCOMM directly; it does not rely on Google Play Services or a cloud server. Wi-Fi is preferable for large copies.

Transfers run in a foreground service with a visible Stop action. There is no boot receiver or unattended receiver. Receiving codes are temporary and expire after an idle period. Changing Wi-Fi/hotspot while receiving requires restarting Receive.

## Integrity and recovery

- A fresh 256-bit pairing secret is shared through the QR/pairing code and is never sent across the transfer connection.
- An HMAC-SHA256 challenge/response authenticates both sides. HKDF-SHA256 derives separate directional keys from fresh nonces. AES-256-GCM authenticates and encrypts each bounded data record and its sequence.
- Only an explicitly accepted incoming request can write received files.
- Each file is streamed into a temporary file and checked against its SHA-256 checksum before finalization. Paths are confined to the transfer's destination folder.
- Retry the **same selection** to skip files already verified in a previous attempt. The interrupted file restarts from its beginning. Completed-file receipts survive app restarts. Export files in Android's cache can be removed by the OS; re-add an app/contact export if that happens.
- Existing destination data is preserved. If a received file was changed after transfer, a retry keeps the changed copy as `.previous-…` and writes a verified replacement.

With All files access, received files are in `Download/Vyperia Phone Cloner/<transfer-id>/`. Without it, the app uses its external app-specific Received folder. Use **Save** before uninstalling if you need files from that folder. No personal files, pairing secrets or APK signing keys belong in this repository.

## App installation and Shizuku

The receiving phone uses Android's PackageInstaller to install base/split APKs in one session, retaining their original signatures. Installation always requires the phone owner's confirmation. A device-specific split set may not work on a phone with a different CPU architecture, display configuration or Android version; an app may also require its store or licensing service. Sharing an APK does not share purchases or private app data. System apps are hidden by default and may not be installable on another phone.

Shizuku is optional and off by default. Start it, tap **Connect Shizuku**, and approve its permission dialog. The app binds a dedicated, non-daemon UserService with a narrow read/list/restore interface. It accepts shared-storage paths only and provides no generic shell interface. Restores target external `Android/data` and `Android/obb` files only, preserve existing files and remain subject to Android's permissions. Install the destination app and close it before restoring its external files.

## Build

Use JDK 17, Android SDK platform 36 and Build Tools 36.0.0. Gradle Wrapper is included.

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest
```

Development builds use `com.vyperia.phonecloner.debug` and a separate app label, so testing does not replace the signed release app.

To run the instrumented transfer tests on a connected Android device:

```sh
./gradlew :app:connectedDebugAndroidTest
```

Tests cover the encrypted channel, rejected keys, invalid records, path traversal, a real loopback file transfer, empty files, receive category selection, completed-file retries, corrupted-file recovery and rejection without writes. Physical Bluetooth and cross-device compatibility should also be tested on the intended phones.

For a signed release, create an untracked `signing.properties`:

```properties
storeFile=/absolute/path/to/phone-cloner.jks
storePassword=your-keystore-password
keyAlias=vyperia
keyPassword=your-key-password
```

```sh
./gradlew :app:assembleRelease
```

Keep the signing key and passwords outside git and preserve a private backup. Updates must use the same signing identity. Without signing settings, the release task produces an unsigned build; debug builds use a debug identity.

CI verifies source builds and tests. A pipeline started on `main` with `PUBLISH_RELEASE=1` and `RELEASE_TAG=v1.0.1` publishes the signed APK and its checksum as a GitLab Release and creates its version tag. Signing keys are not required by the runner. Binary wrapper/release files are retained as base64 text for connector compatibility; the wrapper decodes itself on first use, and publishing decodes and verifies the APK before uploading it to the package registry.

## References

- [Android Bluetooth RFCOMM connections](https://developer.android.com/develop/connectivity/bluetooth/connect-bluetooth-devices)
- [Android all-files access and its limits](https://developer.android.com/training/data-storage/manage-all-files)
- [Connected-device foreground service requirements](https://developer.android.com/develop/background-work/services/fgs/service-types#connected-device)
- [Shizuku API and UserService guide](https://github.com/RikkaApps/Shizuku-API#userservice)
- [Shizuku's ADB permission limits](https://shizuku.rikka.app/guide/setup/#start-via-wireless-debugging-start-by-connecting-to-a-computer-the-permission-of-adb-is-limited)
