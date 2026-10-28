## Vyperia Phone Cloner 1.1.0

- Bluetooth automatically tries compatibility connections for older devices. Settings can prioritize compatibility mode. Pairing-code authentication and encrypted file transfer remain enabled.
- Smaller Bluetooth records, bounded connection/handshake attempts and stalled-connection recovery.
- Interrupted files resume from a verified partial copy when both phones use version 1.1 or newer. A mismatched prefix restarts safely, completed files are checked before skipping, and changed destination files are preserved.
- Transfer speed, estimated time remaining and reused-byte progress. Remove unfinished copies from Settings without removing completed files.
- Google account sign-in and account-sync shortcuts open Android's own settings. Google passwords and sign-in sessions are not copied.
- Choose Drive or another installed cloud provider in the Android file picker, and save received files there. Google contacts must be synced onto the old phone before exporting them, or synced after signing in on the new phone.
- Older-WebView JavaScript fixes, a fallback for phones without the document picker, lower preparation-space requirements for small exports, Android 10 storage permission handling, and an internal-storage fallback when external app storage is unavailable.
- English and Bulgarian for the new controls and messages.

Android 8.0+ remains required. Install the update on both phones for partial-file resume and the dedicated Bluetooth compatibility service. Wi-Fi or a hotspot is recommended for large copies.

Verified with local protocol/fallback tests, Android lint, and APK builds. Physical Bluetooth interoperability still depends on both phones' hardware and firmware and should be checked on the intended devices.
