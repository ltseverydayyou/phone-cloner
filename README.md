# Vyperia Phone Cloner

Move files, contacts and apps between Android devices, and exchange files with Windows using **[Vyperia Phone Cloner](https://github.com/ltseverydayyou)**. Choose a few items or add all the files Android lets you access. Your originals stay on the old phone.

## Download

| Platform | Release | Requirements |
| --- | --- | --- |
| Android phones and tablets | [v1.4.1](https://github.com/ltseverydayyou/phone-cloner/releases/tag/v1.4.1) | Android 8.0+ |
| Android TV | [v1.0.0](https://github.com/ltseverydayyou/phone-cloner/releases/tag/tv-v1.0.0) | Android TV 8.0+, remote-friendly launcher |
| Windows | [v1.0.0](https://github.com/ltseverydayyou/phone-cloner/releases/tag/windows-v1.0.0) | Windows 10/11 x64, standalone EXE |

Each platform has independent version numbering. The phone APK updates existing installations without changing the app ID; the TV APK uses a separate package so TV and phone versions cannot overwrite one another. All editions share the same encrypted transfer protocol. The Windows executable is portable and does not require .NET to be installed.

## Android TV and Windows

On Android TV, use the remote's direction buttons and OK to select controls. The app appears in the TV launcher. Receive on the TV over the shared network, show the QR code, and scan it on your phone. No camera is required on the TV. If Android has no system file picker, Phone Cloner offers a built-in local-file picker and local Downloads export. Hardware-dependent options are shown only when supported.

The Windows companion supports secure file/folder transfers across Wi-Fi, Ethernet and hotspot, local QR pairing, incoming preview and confirmation, checksums and safe file destinations. Bluetooth and partial-file resume on Windows are not supported in this initial desktop build. Windows treats received APKs and exported Android data as ordinary files, not installable Windows programs. See the [desktop guide](desktop/README.md).

## Make it yours

- **English, Bulgarian or Greek:** starts in your phone's language when supported, with English as the fallback. Tap the language button at the top to cycle through the three languages, choose a language in Settings, or choose **Device language** for automatic selection.
- **Keep the screen on:** optional while sending or receiving with Phone Cloner open. The screen returns to normal when you stop.
- **Animations:** cinematic page entrances, staggered card reveals, tap feedback and a sliding navigation indicator. GitHub profile and project links use the project icon and a highlighted creator card. Turn animations off in Settings; your phone's reduced motion setting is respected. Decorative creator animations pause during transfers.
- **Find things faster:** real app icons, app sorting by name or size, and searches for selected and received files.
- **Add from another app:** select files in your gallery or file manager, tap **Share**, then choose **Vyperia Phone Cloner**. They join your selection; sharing alone never sends them. Shared files are copied into the app until you remove them or clear the selection.
- **Share received files:** use **Share** in Received to send a file to another Android app.

## Restoring shared folders

After a transfer finishes, stop receiving and open **Received → Restore shared folders**. With shared-storage access enabled, this copies verified files from the transferred Storage folder into original locations such as DCIM, Pictures, Music, Download and Documents. Existing files are never overwritten, identical files are skipped, and the received copies are kept. Extra free space is required; protected Android/data and Android/obb are excluded from this operation.

## Optional Google account setup

Open **Settings → Google account → Choose Google account** to open Android's native account chooser (including compatible microG accounts). Select an existing account or add one in that system screen. After returning, Phone Cloner shows a simple completion message and stays in the app. **Continue without an account** takes you straight back to transfers. No extra sign-in, sync screen or cloud picker opens after selection.

This is optional device account setup, not an OAuth login or Google device-backup restore. No Google password, account name or sign-in token is read, retained or transferred. Only the provider type is checked. Compatible microG devices need an actual working account provider. On the new device, sign in through the installed account provider to restore synced contacts, or import contact files from Received.

**Cloud files** or **Account sync**. The document provider manages its own login and account selection; choose the same account there if asked. This is not a Google OAuth login or Google device-backup restore. No Google password, account name or sign-in token is read, retained or transferred. Only the selected provider type is checked. **Add Google / microG account** and **All account types** remain available for adding a new account through Android.

microG must include working account sign-in support. A helper, companion or other microG-related app alone may not provide Google accounts, contacts or calendar sync. These features depend on the installed provider and its configuration. Wait for contacts to finish syncing on the old phone before exporting them. On the new phone, sign in to sync them, or import received contact files into the account you choose in the Contacts app.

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

Update the app on both phones to use direct mode. For a router-free connection, tap **Direct Wi-Fi (fast)** on the receiving phone. Android creates a temporary local-only hotspot and the QR code includes its one-time connection details. Scan it on the sending phone and approve Android's Wi-Fi prompt; then send the files as normal. On older phones, use **Join direct hotspot manually** to open Wi-Fi settings and join using the details shown in the receiver. Android may temporarily switch the Wi-Fi network. The app binds only the transfer socket to the selected local network and releases the hotspot or request on Stop. Wi-Fi and Bluetooth continue to use authenticated encrypted transfers. If an OEM disallows local-only hotspot mode or another hotspot is running, shared Wi-Fi remains available.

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
./gradlew :app:testPhoneDebugUnitTest :app:testTvDebugUnitTest :app:lintPhoneDebug :app:lintTvDebug :app:assembleDebug :app:assembleDebugAndroidTest
```

There are two Android editions, sharing the same transfer engine: phone (`com.vyperia.phonecloner`, 1.4.0, version code 7) and Android TV (`com.vyperia.phonecloner.tv`, 1.0.0, version code 1). The TV edition has a Leanback launcher and its own received-file directory. The phone edition retains its existing signing identity, app ID, data and download location.

Development editions use `com.vyperia.phonecloner.debug` and `com.vyperia.phonecloner.tv.debug` with separate app labels, so testing does not replace a signed release app.

To run the instrumented transfer tests on a connected Android device:

```sh
./gradlew :app:connectedPhoneDebugAndroidTest # connected phone
./gradlew :app:connectedTvDebugAndroidTest    # connected Android TV
```

Local protocol tests cover encrypted records, rejected keys, invalid records, path traversal, interrupted-file resume, corrupt partial-prefix recovery, old/new protocol compatibility, empty files, verified completed-file skips, checksum failures, preserving changed files, partial cleanup, connection fallbacks, stalled-socket deadlines, provider classification and complete Greek translation/placeholder coverage. Instrumented tests also cover the foreground receiver, category selection, shared-file imports, real app icons, three-language switching, Greek phone locales, Google/microG settings intents, compatibility preferences and the screen-awake setting. Physical Bluetooth and cross-device compatibility should also be tested on the intended phones.

For a signed release, create an untracked `signing.properties`:

```properties
storeFile=/absolute/path/to/phone-cloner.jks
storePassword=your-keystore-password
keyAlias=vyperia
keyPassword=your-key-password
```

```sh
./gradlew :app:assemblePhoneRelease :app:assembleTvRelease
```

Keep the signing key and passwords outside git and preserve a private backup. Updates must use the same signing identity. Without signing settings, the release task produces an unsigned build; debug builds use a debug identity.

Use scripts/publish-release.py with RELEASE_TAG set to `v1.4.0` for the phone or `tv-v1.0.0` for Android TV. It verifies the APK checksum and publishes to GitHub Releases without marking the TV edition as the latest phone release. The wrapper and signed builds are stored as base64 text.

## References

- [Android account authenticator discovery](https://developer.android.com/reference/android/accounts/AccountManager#getAuthenticatorTypes())
- [microG GmsCore](https://github.com/microg/GmsCore)
- [GitHub mark (Primer Octicons)](https://github.com/primer/octicons/blob/main/icons/mark-github-24.svg)

- [Android Bluetooth RFCOMM connections](https://developer.android.com/develop/connectivity/bluetooth/connect-bluetooth-devices)
- [Android all-files access and its limits](https://developer.android.com/training/data-storage/manage-all-files)
- [Connected-device foreground service requirements](https://developer.android.com/develop/background-work/services/fgs/service-types#connected-device)
- [Shizuku API and UserService guide](https://github.com/RikkaApps/Shizuku-API#userservice)
- [Shizuku's ADB permission limits](https://shizuku.rikka.app/guide/setup/#start-via-wireless-debugging-start-by-connecting-to-a-computer-the-permission-of-adb-is-limited)
