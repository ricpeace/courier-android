# Courier — Android companion for Parcel

An unofficial Android app that shows your [Parcel](https://parcelapp.net) deliveries, using Parcel's
official API (Premium). Same account as Parcel on your Mac and iPhone, so everything stays in sync.

> **Courier is not made by, or affiliated with, Parcel or its developer.** Parcel is created by
> [Ivan Pavlov](https://parcelapp.net/help/about-parcel.html). All the tracking data comes from Parcel's
> service, so you need a Parcel Premium subscription and your own API key. If you like Courier, please
> support the original app.

## What it does
- Lists active and delivered packages with status, latest update and days to go
- Full tracking history per package
- Add a delivery (tracking number + carrier, postcode/email where the carrier needs it); the carrier is
  guessed from the tracking number's format, and you can pick a different one
- Scan a label's barcode to fill in the tracking number (the "Scan barcode" button under the tracking number field).
  Uses Google's code scanner, so Courier needs no camera permission; the scanner downloads through
  Google Play services the first time if it isn't on the phone yet. Label barcodes that hold more
  than the number (USPS's ZIP prefix, FedEx's 34-digit barcode, DPD's routing data, Royal Mail's
  Mailmark) are cut down to it; a QR code with a link or message is read like a shared email
- Long-press the app icon for "Add delivery" and "Scan barcode" shortcuts (only while connected to Parcel)
- Notifications when a delivery changes: choose every update, status changes or key moments only;
  separate sound settings for key moments, problems and other updates; quiet hours (no background
  checks until they end); mute a delivery
- A silent notification when Parcel moves a delivery's expected day ("Now expected Thu 10 Dec"), unless
  you've chosen key moments only
- A morning summary (Settings, on by default): one silent notification listing the parcels due that
  day, at 07:00 or when quiet hours end. It uses the normal background check, so no extra Parcel reads
- If Parcel stops accepting the API key, Courier says so once (a notification and the widget) and
  stops background checks until a refresh in the app works again
- Scan times show the carrier's time zone ("09:58 GMT") when it's known and isn't the phone's own,
  for example while travelling
- Only out for delivery, delivered and problems reach a Wear OS watch
- Android 16+: a Live Update (status-bar chip, lock screen card with a journey bar) while a parcel
  is out for delivery, with a "Track live" button that opens the carrier's own tracking page or app.
  When Parcel has a time for today, the van on the bar creeps towards the end as that time nears,
  past a dot where the delivery window opens
- Choose how often to check (15 min to daily at a set time), with an optional smart mode that
  switches to every 15 minutes while a delivery is out for delivery or due within 3 hours
- A "Deliveries" home-screen widget (2×2 up to 4×4): the next delivery, or the next few with when
  they're due, plus an add button and a summary line at 4×4. Tap a delivery to open it. It only shows
  what the app already has, so it never uses up Parcel's hourly limit, and it follows your wallpaper
  colours and dark mode
- While a widget is on a home screen, background checks keep running even with notifications off, so
  the widget stays up to date
- Optional on-device AI (Settings, off by default): on phones with Gemini Nano, it fills in the
  description and postcode from a shared dispatch email, shortens long delivery names and updates
  that would otherwise be cut off, writes the widget's one-line summary, and places depot names the
  map can't find. It only runs while the app is open. Nothing leaves the device, and on devices without
  it the switch is greyed out and the app behaves exactly the same

Editing, renaming and deleting aren't in Parcel's API: use the Mac app or web.parcelapp.net.

## Privacy: barcode scanning
Barcode scanning uses Google's code scanner, which runs in Google Play services. Google says all of
the scanner's image processing happens on the phone and that Google doesn't store the images or the
results; Courier only gets back the code that was scanned
([code scanner docs](https://developers.google.com/ml-kit/vision/barcode-scanning/code-scanner)).
The scanner is part of Google's ML Kit, as is the optional on-device AI. ML Kit's terms say its
features process their input on the phone and don't send that input or their results to Google,
but they do send Google metrics about how the features perform and are used (to measure
performance, debug, maintain and improve them), and they may contact Google's servers for things
like bug fixes and updated models ([ML Kit terms](https://developers.google.com/ml-kit/terms)).

## Parcel's limits (built into the app)
- 20 refreshes an hour — the app stops itself before going over and keeps some spare for pull-to-refresh
- 20 new deliveries a day
- Data is whatever Parcel's server last fetched from the carrier

## Get Courier
1. On your Android phone or tablet (Android 8 or later, 64-bit ARM, as nearly all are), open the
   [latest release](https://github.com/ricpeace/courier-android/releases/latest) and download the `.apk` file.
2. Open it. The first time, Android asks you to allow installs from your browser.
3. Open **Courier**, tap **Add API key**, and paste the key from web.parcelapp.net → API → Create a Key
   (this needs your own Parcel Premium subscription).

Courier tells you when a newer version is out: it asks GitHub at most once a day, when you open it, and
sends nothing about you or your deliveries. Updates aren't automatic: install the newer `.apk` over the
old one, which keeps your settings.
Settings → About shows the version you have.

## Build and install from a Mac
1. On the phone: Settings → About phone → tap **Build number** 7 times (turns on Developer options).
2. Settings → System → Developer options → turn on **USB debugging**.
3. Plug the phone into the Mac and accept the "Allow USB debugging?" prompt.
4. In this folder run:

   ```
   export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
   ./gradlew installRelease
   ```

   (Or open the folder in Android Studio and press Run.)

   Before installing a new build, check its libraries for known vulnerabilities:
   `python3 tools/dependency_audit.py` (see "Updating dependencies").
5. Open **Courier**, tap **Add API key**, paste the key from web.parcelapp.net → API → Create a Key.

## Signing
Release builds are signed with Courier's own key, which isn't in this repository. The key is
`~/.android/courier-release.p12` and `~/.android/courier-signing.properties` says where it is and has its
password. **Keep a backup of both files**: without them no build can update an installed Courier.
Without them (in someone else's clone) release builds use that computer's debug key instead.

Settings → About shows which commit a device's build came from.

## Making a release
Raise `versionName`, commit and push. Then, with nothing uncommitted:

```
python3 tools/dependency_audit.py && ./gradlew testDebugUnitTest lintDebug assembleRelease
cp app/build/outputs/apk/release/app-release.apk courier-1.1.apk
gh release create v1.1 courier-1.1.apk --draft --target "$(git rev-parse HEAD)" --title "Courier 1.1" --notes "What changed"
```

Check the draft on GitHub, then publish it.

## Updating dependencies
Every file Gradle downloads is checked against a sha256 in `gradle/verification-metadata.xml`, and
`app/gradle.lockfile` lists exactly what goes into the release APK. After changing any version in
`build.gradle.kts`, `app/build.gradle.kts` or `gradle/wrapper/gradle-wrapper.properties`, run

```
tools/update_dependency_locks.sh
```

and commit both files with the change. Read the diff first: a new checksum for a version that didn't
change means the file on the server changed. A Gradle upgrade also needs the new
`distributionSha256Sum` from `https://services.gradle.org/distributions/gradle-X.Y.Z-bin.zip.sha256`.

`python3 tools/dependency_audit.py` scans both files with [OSV-Scanner](https://google.github.io/osv-scanner/)
(a pinned release, checked against its sha256). It fails only on a library that ships in the APK
with a high or critical vulnerability that has a fix; everything else with a fix is listed, including
the build tools'. Take the fix where you can. If one really can't reach Courier, accept it in
`tools/dependency_audit_ignore.toml` with a reason and an expiry at most six months ahead. Its
rules have offline tests: `python3 -m unittest discover -s tools -p "test_*.py"`.

GitHub Actions runs the same audit every Monday and whenever the lock or checksum file changes
(`.github/workflows/dependency-audit.yml`), so an advisory published after an install still shows up.
GitHub emails a failed run. Actions in any workflow are pinned to a commit SHA, and a test checks that.

`.github/workflows/app-tests.yml` runs the unit tests, lint and a release build on every push that changes
the app, and on pull requests. Check it's green before making a release.

## Project layout
- `data/` — Parcel API client, JSON parsing, cache and rate limiting
- `work/` — background check and notifications
- `widget/` — the home-screen widget (Jetpack Glance); reads the app's saved data only
- `ui/` — screens (list, detail, add, settings) and theme. On tablets and unfolded foldables the list
  stays on the left and everything else opens beside it, split at the fold when half open (`Panes.kt`)

## Testing notifications without Parcel

Debug builds include a hook that replays two delivery lists through the notifier:

```
adb shell "run-as com.ricmakepeace.courier sh -c 'cat > files/before.json'" < before.json
adb shell "run-as com.ricmakepeace.courier sh -c 'cat > files/after.json'" < after.json
adb shell am broadcast -n com.ricmakepeace.courier/.DebugNotifyReceiver            # post
adb shell am broadcast -n com.ricmakepeace.courier/.DebugNotifyReceiver --ez clear true  # clear
```

## Credits
- **[Parcel](https://parcelapp.net)** by **Ivan Pavlov**: the delivery tracking app and service this companion
  is built on. Courier uses [Parcel's public API](https://parcelapp.net/help/api.html) and does nothing Parcel
  itself doesn't offer. "Parcel" is the name of Ivan Pavlov's app and is used here only to say what Courier works with.
- **[MapLibre Android](https://maplibre.org)** draws the delivery map.
- **[OpenFreeMap](https://openfreemap.org)** provides the map tiles, using data from
  **[© OpenStreetMap contributors](https://www.openstreetmap.org/copyright)**.

## Licence
[MIT](LICENSE). This covers Courier's code only, not Parcel, its API or its data.
