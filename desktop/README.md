# Vyperia Phone Cloner for Windows 1.0.0

A standalone Windows 10/11 x64 desktop companion for the Android and Android TV app. No account or internet service is required for file transfer. No admin rights needed. Windows Firewall may request permission for local network traffic; allow private networks only.

## Use

- Connect the PC and other device to the same Wi-Fi, Ethernet LAN or an existing phone hotspot.
- To receive: select the correct network adapter and destination, click **Start receiving**, then show the QR code or copy the pairing code. Scan or paste it into Send on your other device. Inspect and approve the incoming file categories. The receiver writes verified files into a unique `Received-...` subfolder and never overwrites existing files.
- To send: paste the other device's fresh code, choose files or folders and click **Send selected files**. Confirm on the receiver. For an Android Direct Wi-Fi code, use **Join hotspot** to get the network name and password, manually join in Windows Wi-Fi settings, then click Send.
- APKs, contacts and exported application data are ordinary files only. No account credentials, private Android databases or Windows applications are installed, and no files are executed.
- Windows supports Wi-Fi/LAN/hotspot transport, not Bluetooth or resumable transfers in this initial desktop release. Use the same Android app for Bluetooth. Windows intentionally rejects unsupported NTFS device names and unsafe paths rather than changing them.

## Build

Install .NET 10 SDK. From this directory:

```powershell
.\publish.ps1
```

The self-contained single-file EXE is in `build/publish/VyperiaPhoneCloner.exe`. The runtime is bundled; users do not need .NET installed. The release executable is unsigned unless signed separately.

## Security and protocol

VPC1-compatible HMAC-SHA256 mutual pairing proof, per-direction AES-256-GCM keys with sequence-based nonces, and SHA-256 per-file digest verification. Pairing code and QR are generated locally; no pairing credentials leave the app except as explicitly shared by the user. TCP listens only on the chosen interface and closes after an accepted connection or cancellation. Invalid handshakes are bounded to eight attempts. Transfers use fresh UUIDs and the legacy non-resumable ready handshake for interoperability. File counts, record sizes, manifest pages, absolute/traversal paths, NTFS devices, reparse points, duplicate/prefix collisions and storage space are checked. The production executable cannot auto-accept transfers; QA-only switches are compiled out unless explicitly built with `DefineConstants=QA`.
