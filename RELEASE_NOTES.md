## Android 1.4.1

- Fixed connection errors and transfer progress being hidden after scanning a QR code.
- Added immediate feedback beside the Send button, clear retry instructions and a fallback for ordinary LAN routing failures.
- Verified the actual Android Send action against the Windows receiver, including approval and matching file checksums.

Windows and Android TV versions are unchanged.

## Android 1.4.0, Android TV 1.0.0 and Windows 1.0.0

- Redesigned animated, responsive transfer UI with original device illustrations, clearer actions, focus indicators, reduced-motion support and Bulgarian/Greek/English localization.
- Simplified optional Google/microG account selection: Android's native chooser handles choosing or adding an account and returns directly to Phone Cloner. No automatic account sync or cloud file picker opens afterward.
- New Android TV 1.0.0 edition with its own package, launcher and D-pad navigation, local file-picker/export fallback, and hardware capability checks. Android 8.0+ remains supported.
- New standalone Windows 1.0.0 app for Windows 10/11 x64: local QR pairing, bidirectional encrypted file/folder transfer, preview/approval, progress, checksum verification and collision-safe destinations. Windows does not currently support Bluetooth or partial-file resume.
- Android direct Wi-Fi and Bluetooth improvements, authenticated resumable transfers and verified shared-folder restoration carried forward from 1.3.0.

No Google credentials, private app sign-in sessions, or system images are copied. Platform permissions and application-specific migration options still apply.

## Vyperia Phone Cloner 1.2.0

- Greek support for all 284 translated messages, alongside English and Bulgarian. Automatic phone-language selection and the language button support all three languages.
- Discovers registered Google and compatible microG account providers, including supported renamed forks. Add accounts, open account sync and open provider settings through Android. An unfiltered **All account types** chooser supports custom providers.
- Provider discovery reads authenticator metadata only. Passwords, account names and sign-in sessions are not copied. Account sign-in and contact/calendar sync depend on the installed provider; a microG helper or companion alone may not provide them.
- GitHub profile icons and highlighted creator, profile and source/release links.
- Cinematic page/title entrances, staggered card reveals, tap feedback and a smooth sliding navigation indicator. Motion stays responsive on narrow screens, respects reduced motion and the animation setting, and pauses decorative creator animations during transfers.
- Preserves the encrypted Wi-Fi/Bluetooth transfer, older-phone compatibility options, verified partial-file resume and cloud document picker from 1.1.0.

Android 8.0+ remains required. Install the update on both phones for the latest experience.

Verified with 21 local unit tests, Android lint, debug/release APK builds and compiled instrumentation tests. Browser checks cover all three languages, Greek screens at 320/393 pixels, provider actions, GitHub links, reduced motion and animation controls. Physical phone transfers and Google/microG sign-in were not exercised on a device in this release session.
