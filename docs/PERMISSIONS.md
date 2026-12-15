# NightSight Permissions Guide

NightSight follows Android **least-privilege** and **just-in-time** permission principles:

| Permission | Requirement | When Requested | Fallback if Denied |
|---|---|---|---|
| `CAMERA` | Core optical viewfinder | On opening Viewfinder with clear rationale card | Diagnostics / Device Capabilities screen remains fully usable |
| `ACCESS_COARSE_LOCATION` | Optional | Only when user enables Astronomical Location in Settings | Uses mid-latitude default + device clock for moon phase & twilight |
| `RECORD_AUDIO` | Optional | Only when user enables Ambient dB Monitor / Sound Trigger in Settings | Audio meter & sound trigger remain hidden/disabled |
| `ACTIVITY_RECOGNITION` | Optional | Only if hardware step detector requires runtime grant | Falls back to accelerometer variance walking detector |
| `HIGH_SAMPLING_RATE_SENSORS` | Install-time (Normal) | Automatic on Android 12+ | Enables >200 Hz gyro sampling for alignment priors |
| `WRITE_EXTERNAL_STORAGE` (`maxSdkVersion=28`) | Legacy API 26–28 only | Only on Android 8/9; zero storage permissions requested on Android 10+ | Uses scoped `MediaStore` on Android 10+ |

NightSight **never** requests `READ_EXTERNAL_STORAGE`, `READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO`, or `ACCESS_BACKGROUND_LOCATION`.
