# Civic Companion

Tools for a 2020 Honda Civic 2.0 CVT (Canadian market, Display Audio / HondaLink).

## DriveDeck

A dark, glowing dashboard app for an Android phone, also built to run on the Civic's
head unit if its **Install App** option accepts it (it supports Android 4.1 and later).

| Head unit (800×480) | Phone |
| --- | --- |
| ![Drive](docs/screenshots/headunit-drive.png) | ![Drive](docs/screenshots/phone-drive.png) |
| ![G-Force](docs/screenshots/headunit-gforce.png) | ![Engine](docs/screenshots/phone-engine.png) |

**DRIVE:** animated speedometer and rev counter, plus a trip computer (distance, drive
time, average and top speed, heading, altitude, fuel economy, coolant temperature).
Speed comes from GPS, or from the car itself when an OBD adapter is connected.
Long-press TRIP to reset it.

**G-FORCE:** a live acceleration/braking/cornering meter with a trail and peak values,
using the phone's motion sensor. Mount the phone firmly, stop, and tap ZERO SENSOR.

**ENGINE:** live engine data (RPM, coolant and intake temperature, load, throttle,
battery voltage, fuel level, fuel rate and L/100 km, outside temperature) and
check-engine codes (read and clear) through a Bluetooth **ELM327 OBD-II adapter**
(about $15–25). **DEMO MODE** simulates a drive so you can try everything without one.

### What works without any extra hardware

On your phone: the speedometer, trip computer, heading and altitude (GPS) and the
G-meter (motion sensor). Engine data and trouble codes need the OBD-II adapter.

### Install on your Android phone

1. Download [`dist/DriveDeck.apk`](dist/DriveDeck.apk) on the phone.
2. Open it. Android asks to allow installs from your browser or Files app; allow it.
3. Open **DriveDeck** and allow location access (for the GPS speedometer).

### Using an OBD-II adapter (optional)

1. Plug a Bluetooth (classic, not BLE-only) ELM327 adapter into the OBD-II port under
   the dashboard on the driver's side, and turn the ignition ON.
2. Pair it in Android Settings > Bluetooth (often named "OBDII", PIN 1234 or 0000).
3. In DriveDeck, go to ENGINE > CONNECT ADAPTER and pick it.

Clearing codes turns off the check-engine light and resets the emissions readiness
checks; if the problem isn't fixed, the light comes back.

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
./gradlew :app:assembleRelease :probe:assembleRelease
```

Outputs: `app/build/outputs/apk/release/app-release.apk` (DriveDeck) and
`probe/build/outputs/apk/release/probe-release.apk` (Head Unit Probe).

Tests (OBD parsing, a full simulated adapter session, and screen renders written to
`app/build/screenshots`):

```bash
./gradlew :app:testDebugUnitTest
```

The APKs are signed with a local debug key. An APK built on a different machine has a
different key, so Android will ask you to uninstall the old one before installing it.
