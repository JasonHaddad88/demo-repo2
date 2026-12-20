# Civic Companion

Tools for a 2020 Honda Civic 2.0 CVT (Canadian market, Display Audio / HondaLink).

## Step 1: Head Unit Probe

The head unit has an **Install App** option. Before building a full app we need to
know what that installer accepts and what Honda's software lets an app see.
`HeadUnitProbe.apk` is a small, **read-only** app that collects that information and
saves it as a text file on the USB stick. It changes nothing on the car.

### How to use it

1. Format a USB stick as **FAT32** (most sticks already are).
2. Copy [`dist/HeadUnitProbe.apk`](dist/HeadUnitProbe.apk) to the **root** of the stick
   (not inside a folder).
3. In the car, plug the stick into the infotainment USB port and choose **Install App**.
   Pick `HeadUnitProbe.apk` if it asks.
4. Open **Head Unit Probe**. It scans for a few seconds and automatically saves
   `civic_headunit_report.txt` to the stick. The yellow line says where it was saved.
5. Bring the stick back and share `civic_headunit_report.txt`.

If **Install App** rejects the file, note the exact message (or take a photo of the
screen): it tells us what format Honda's installer expects.

### What the report contains

- Android version and hardware of the head unit
- Installed Honda/vendor apps, and the services, content providers and permissions
  they publish (the likely places vehicle data could be read from)
- System services, sensors, GPS providers, USB devices, storage mounts
- System properties (firmware versions)

No personal data (contacts, phone, location) is collected.

## Building

Requires JDK 17+ and the Android SDK (platform 34).

```bash
./gradlew :probe:assembleRelease
```

Output: `probe/build/outputs/apk/release/probe-release.apk`
