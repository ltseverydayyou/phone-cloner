# Vyperia Phone Cloner

Move files, contacts and apps between Android phones with **[Vyperia Phone Cloner](https://gitlab.com/ltseverydayyou)**. Choose a few items or add all the files Android lets you access. Your originals stay on the old phone.

## Download

Get the signed APK from [Releases](https://gitlab.com/ltseverydayyou/phone-cloner/-/releases). Install the same version on both Android phones. Android 8.0 or newer is required.

## Make it yours

- **English or Bulgarian:** starts in your phone's language (Bulgarian for BG, English for other languages). Tap the language button at the top to switch, or choose **Phone language** in Settings.
- **Keep the screen on:** optional while sending or receiving with Phone Cloner open. The screen returns to normal when you stop.
- **Animations:** subtle transitions; turn them off in Settings. Your phone's reduced motion setting is respected.
- **Find things faster:** real app icons, app sorting by name or size, and searches for selected and received files.
- **Add from another app:** select files in your gallery or file manager, tap **Share**, then choose **Vyperia Phone Cloner**. They join your selection; sharing alone never sends them. Shared files are copied into the app until you remove them or clear the selection.
- **Share received files:** use **Share** in Received to send a file to another Android app.

## Google accounts and cloud files

Open **Settings → Google & cloud** to add a Google account through Android or open account sync. Google contacts and calendars return through the account's own sync settings; wait for contacts to finish syncing on the old phone before exporting them. Received contact files can still be imported into the account you choose in the Contacts app.

**Cloud files** opens Android's file picker. Choose Drive or another installed documents provider from its menu. **Save** on a received file can save a copy to that provider. Cloud files may need internet access; direct phone-to-phone transfers still work offline. The app does not collect a Google password, copy sign-in tokens, or restore a Google device backup itself. Phones without Google services can keep using local transfers.

## Bluetooth on older phones

Bluetooth automatically tries a standard paired connection, then compatibility fallbacks. In **Settings → Connections**, enable **Try compatibility mode first** to prioritize the older-device connection. Update both phones and restart Receive to use the dedicated compatibility service. Pairing-code authentication and file encryption apply to every connection mode.

Connection and handshake attempts have deadlines, Bluetooth uses smaller transfer records, and an idle connection is closed rather than waiting indefinitely. Keep the phones nearby. A Wi-Fi hotspot is usually faster and more reliable for large copies.

## Transfer options

| What | How it works |
| --- | --- |
| Selected files | Android's file picker; multiple selections supported |
| Whole folders | Folder picker, including nested folders |
| Shared storage | Adds readable photos, videos, music, downloads, documents and other shared files; requires file access |
| Installed apps | Choose apps in Apps; install them from Received on the new phone |
| Contacts | Add contacts, then import them from Received on the new phone |
| External app folders | Optional Shizuku access to supported `Android/data` and `Android/obb` folders |

Add multiple categories to one selection. To make a larger migration, use **All photos and files**, select the apps you want, and add contacts. Files that cannot be opened are counted and skipped. Source files are copied and kept on the old phone.

This is not an Android system image or an account-cloning tool. Standard Android and ADB/Shizuku cannot read every app's private `/data/user/0` data. App saved data, sign-ins, purchases, eSIMs, messages, call history and protected phone settings are not transferred. Use each app's migration/export feature or Android's setup transfer for those categories. Shizuku support varies by Android version and manufacturer.

## Send and receive

1. Connect both phones to the same Wi-Fi, or connect one to the other's hotspot. Internet access is not required.
2. On the new phone, tap **Receive files**.
3. On the old phone, choose files/apps, tap **Send**, and scan the receiver's QR code or paste its pairing code.
4. Review the request on the receiving phone, select the categories you want, and accept.
5. Open **Received** to open files, save copies, install apps or import contacts.

For Bluetooth, pair the phones in Android's Bluetooth settings, allow Nearby devices access, and then start Receive. The sender selects **Bluetooth**, scans/pastes the same pairing code, chooses the paired receiving phone and sends. Both phones need this app. The app uses Bluetooth Classic RFCOMM directly; it does not rely on Google Play Services or a cloud server. Wi-Fi is preferable for large copies.

Transfers run in a foreground service with a visible Stop action. There is no boot receiver or unattended receiver. Receiving codes are temporary and expire after an idle period. Changing Wi-Fi/hotspot while receiving requires restarting Receive.

## If a transfer stops

- Send the same saved selection again. Completed files are checked and skipped. With version 1.1 or newer on both phones, an unfinished file continues from its saved position after both phones compare the partial file's checksum. A mismatched partial copy starts again safely; older app versions restart the unfinished file.
- The receiving phone checks each file before marking it complete.
- Files are encrypted while moving between your phones. Only accept requests you expect.
- Existing files are kept. If you changed a received file, a retry keeps that changed copy and adds the received version.
- Progress shows transfer speed, estimated time remaining, and reused bytes. Use **Settings → Unfinished transfers** to remove partial copies and free space; this leaves completed files and originals intact.

With file access allowed, received files are in **Downloads → Vyperia Phone Cloner**. Otherwise they stay in the app's own folder. Use **Save** in Received to keep a separate copy before uninstalling.

## Apps and Shizuku

Sharing an app does not copy its sign-in, purchases or private saved data. Some apps may not work on a different phone. Android asks you to confirm each installation.

Shizuku is optional and off by default. Start Shizuku, open Settings in Phone Cloner, and tap **Connect** in the Shizuku section. This can add supported extra app files, such as game downloads. What is available depends on your Android version and phone.

To restore these files, install the matching app on the new phone, close it, then use **Restore** in Received. Existing destination files are kept.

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

Local protocol tests cover encrypted records, rejected keys, invalid records, path traversal, interrupted-file resume, corrupt partial-prefix recovery, old/new protocol compatibility, empty files, verified completed-file skips, checksum failures, preserving changed files, partial cleanup, connection fallbacks and stalled-socket deadlines. Instrumented tests also cover the foreground receiver, category selection, shared-file imports, real app icons, language switching, Google/settings intents, compatibility preferences and the screen-awake setting. Physical Bluetooth and cross-device compatibility should also be tested on the intended phones.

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

CI verifies source builds and tests. A pipeline started on `main` with `PUBLISH_RELEASE=1` and `RELEASE_TAG=v1.1.0` publishes the signed APK and its checksum as a GitLab Release and creates its version tag. Signing keys are not required by the runner. Binary wrapper/release files are retained as base64 text for connector compatibility; the wrapper decodes itself on first use, and publishing decodes and verifies the APK before uploading it to the package registry.

## References

- [Android Bluetooth RFCOMM connections](https://developer.android.com/develop/connectivity/bluetooth/connect-bluetooth-devices)
- [Android all-files access and its limits](https://developer.android.com/training/data-storage/manage-all-files)
- [Connected-device foreground service requirements](https://developer.android.com/develop/background-work/services/fgs/service-types#connected-device)
- [Shizuku API and UserService guide](https://github.com/RikkaApps/Shizuku-API#userservice)
- [Shizuku's ADB permission limits](https://shizuku.rikka.app/guide/setup/#start-via-wireless-debugging-start-by-connecting-to-a-computer-the-permission-of-adb-is-limited)
