# NightSight Privacy Policy

**Effective Date**: 2026-12-15

NightSight is designed from the ground up as an **offline, privacy-first computational photography tool**:

1. **100% On-Device Processing**: All camera frames, sensor streams, neural network inferences (LiteRT), and classical computer vision operations (OpenCV/AGSL) run strictly locally on your device.
2. **Zero Cloud Uploads**: NightSight contains no remote telemetry servers, no cloud image upload endpoints, and no third-party advertising or analytics SDKs.
3. **Local Media Storage**: Captured Night Shot photos (`Pictures/NightSight`), recorded videos (`Movies/NightSight`), and optional JSON sidecar files are saved exclusively to your device's local storage via Android `MediaStore`.
4. **Optional Sensors Stay Local**: Coarse location (for astronomical sunrise/sunset and moon phase calculation) and microphone dB monitoring (for sound-triggered recording) are never transmitted off-device and never persisted beyond transient `SceneContext` state (unless you explicitly enable sidecar metadata export).
5. **Diagnostics Sharing Is User-Initiated**: Device Capabilities JSON/Markdown reports are only shared when you explicitly tap **Export JSON** or **Export MD** via the Android system share sheet.
