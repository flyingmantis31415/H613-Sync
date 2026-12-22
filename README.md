# H613 Sync

H613 Sync is a native Android app (Android 12+) for downloading offline heart rate recordings directly from the Magene H613 chest strap over Bluetooth LE and exporting them as FIT files.

No OneLapFit account or cloud service is required for workout syncing, FIT export or strap settings. The app does not request internet access. There are no bundled third-party libraries. The app is written in Java using Android Views. FIT files can be imported manually into Garmin Connect; direct upload is not supported.

## Getting started

1. Install the signed APK from Releases. Android may ask for permission to install apps from that source.
2. Enable Bluetooth. Close OnelapFit and disconnect nRF Connect.
3. In H613 Sync, open **Device → Scan for devices → H613 → Connect**. Grant Nearby devices permission. You can also enter the strap's Bluetooth address manually.
4. The app enables notifications on CC05/CC06, negotiates the MTU and requests the workout list.
5. Download a workout. Test a single file before using **Download all** or automatic downloading. Original files are saved locally. Use **Delete from phone** to remove a saved workout from the app. A deleted workout is excluded from automatic downloading, but can be downloaded again manually while it remains on the strap.
6. Optionally complete your **Profile**. Select **Export FIT** on a workout, choose an activity type and save the file. Import it into Garmin Connect using its website. Judo is exported as a generic activity with Judo in the filename; you can change the activity type in Garmin Connect.
7. Use **Open FIT file** to test conversion without connecting the strap.

Enable offline recording under **Device → Strap settings**. Disconnect and close H613 Sync before starting an offline workout.

## Features

- Automatic connection to the last connected strap and automatic downloading of new workouts (both optional).
- Local workout storage, heart rate chart, minimum/average/maximum heart rate and duration.
- Duplicate detection, preservation of original FIT files and export status.
- Battery level when available, configurable default activity type and a copyable Bluetooth log.
- Device settings: offline recording, LED indicator, alert and its threshold, auto-sleep delay; configured HRmax is read-only.
- FIT import and export without an internet connection.

## Protocol and data safety

- The app sends file-list and file-read requests and standard BLE operations for notifications, MTU and device information. Strap settings are read automatically when idle; writes are sent only on explicit user action and verified by reading the value back. It does not delete files from the strap.
- No file completion acknowledgement with an unknown deletion effect is sent.
- Files are saved only after all packets arrive, the byte count matches and the FIT CRC is valid. Incomplete files are rejected.
- Multiple files and consecutive transfers still need testing on physical H613 hardware. If a transfer appears to stall, disconnect and reconnect.
- A list request timeout is not evidence that strap storage is empty.

## Firmware (development only)

Firmware updates are not available in this release. The experimental OneLapFit login, availability checks and package download code is retained for future development but is not exposed in the app. Neither manifest requests Internet permission. OTA installation has not been verified or implemented. The offline workout and strap settings features remain available.

For future development, the firmware update card can be restored in `MainActivity.devicePage()` and Internet permission in both Android manifests, once the full update procedure has been verified. See [onelap-fit-export](https://github.com/just-nobody/onelap-fit-export) (MIT; notice in `licenses/`) for the interoperability reference. No credentials or firmware packages are included.

## Calories

When the original FIT file contains a valid session calorie value, H613 Sync preserves it. Otherwise, an optional adult profile enables an estimate of total energy expenditure using Keytel equations (with optional VO₂max) and a gradual transition to estimated resting expenditure (Mifflin–St Jeor) at low heart rates.

Long gaps between samples are excluded. Workout minimum and maximum heart rate are not treated as physiological resting and maximum heart rates. Estimates are not measurements, are not validated for judo, and may differ from Garmin or OnelapFit. Without a valid profile or recorded calories, the calorie field is omitted rather than set to zero.

## Building

Open the project in Android Studio with Android SDK 35, Android Gradle Plugin 8.7.3 and JDK 17 or newer. Select Build APK.

Alternatively, run `build-local.sh` with Android API 35's `android.jar`, build-tools 35, Eclipse ECJ and your own signing keystore. The script documents the required environment variables.

GitHub Actions also builds an unsigned release APK on pushes to the main branch and on manual workflow runs. The build artifact includes an aligned APK and the SDK signing tool. Release signing is performed separately with the existing private key; the unsigned APK is not an installable release.

The original release signing key is not included in this repository. An APK signed with a different key cannot update an existing installation. Export and back up your workouts before uninstalling any existing app.

## Testing

The v0.1.4 APK was built and signature-verified. On firmware 0.104, the six settings reads and the LED on/off write/read-back sequence were verified in nRF Connect. The new APK and other settings writes still require physical-device testing. Storage capacity did not return usable data and is not included.

The JVM tests in `tests/FirmwareIdentityTest.java` and `tests/FirmwareApiTest.java` validate the identity parser and read-only requests, firmware eligibility and rejection of restricted/older releases, HTTPS-only URLs and checksum metadata (the API test uses org.json on the JVM). They do not authenticate or contact the server.

The JVM test in `tests/StrapSettingsTest.java` checks the six observed reads, LED write and verification responses, little-endian sleep encoding, and invalid packets.

The JVM test in `tests/ProtocolTest.java` checks transfer packet assembly against an original FIT file, byte equality, CRC rejection, missing-packet rejection, heart rate sample preservation on export, duplicate detection and calorie handling. It requires a matching nRF Connect transfer log and original FIT file; personal test recordings are not included.

## Changelog

### 0.1.6

- Refined Android UI with consistent spacing, typography, button sizing and grouped settings.
- Persistent navigation and per-tab scroll position with section-based restoration after BLE updates; workout-list responses no longer change the active tab.
- Experimental firmware update module disabled; its source is retained for future development. Internet permission removed.
- Existing offline functions are unchanged.

### 0.1.5

- Device settings with automatic read, user-initiated writes and read-back verification.
- Firmware version in Device settings.
- Delete local workouts with confirmation; auto-download skips removed files, manual re-download remains possible.

### 0.1.4

- English interface, activity labels, Bluetooth status messages, diagnostics and error messages.
- English documentation. Previously saved Polish activity names are mapped to their English equivalents; stored workouts, profile settings and FIT export behaviour remain unchanged.

### 0.1.3

- Optional auto-connect to the last known H613 and automatic downloading of new files after the list is received.
- Device/filename associations track downloaded files. Migration matches earlier local files to the last known device by session-derived filename. This assumes the strap does not reuse the same filename for a different recording.
- SHA-256 fingerprints of timestamps and heart rate samples prevent duplicate local copies. Different workouts with the same filename receive distinct filenames.
- Battery level, default activity type, heart rate chart and FIT export marker (not a Garmin import marker).
- The idle strap is disconnected when the app moves to the background; ongoing transfers may finish while the process remains alive.
- Multiple-file transfers, battery and the complete UI still require physical-device testing.

### 0.1.2

- Removed manual resting and maximum heart rate fields. Workout minimum, average and maximum are calculated from original FIT samples.
- Preserve recorded session calories instead of estimating them when present.
- No device configuration or heart rate zone writes.

### 0.1.1

- Material-inspired navigation, visible BLE status, distinct empty and unread lists, and copyable diagnostics.
- Connection sequence: service discovery, CC05/CC06 notifications, MTU negotiation and file list with one retry. Transfer and FIT conversion unchanged.

## License

H613 Sync is distributed under the GNU General Public License, version 3 only (SPDX: GPL-3.0-only). See [LICENSE](LICENSE).

H613 Sync is an independent, unofficial project. It is not affiliated with, endorsed by, or sponsored by Magene, OnelapFit or Garmin. Product names are used to describe compatibility.
