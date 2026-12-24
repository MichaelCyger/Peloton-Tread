# Assistant playbook

Read this whole file before you run `adb` against a treadmill. README.md is the human explanation. This file is the procedure.

The owner should be able to hand you this folder, a computer, and a USB-C data cable and have you reproduce the Watch home screen and the metrics bar. Stop and ask when a check below fails. Do not improvise past a failed check.

## Goal

On an original Peloton Tread running Android 10:

- Install `com.treadcover` (source in `app/`).
- Make `com.treadcover/.HomeActivity` the Home screen. It shows a "Watch" grid of launchable apps, with a faint Peloton mark in the upper right behind the tiles, and a small sleep button in that corner. After five minutes on Watch with no touch, the belt still, and no show or music playing, or on a tap of that button, a screensaver keeps the display on: the mark spins once every two seconds and bounces the full screen. The metrics bar and the bottom controls hide while it runs. A corner hit bursts it into confetti for five seconds, then it starts again from the center on a new heading. Holding the sleep button plays that burst immediately. A tap brings the grid back.
- Run `CoverService`, a bottom bar with INCLINE, PACE, TIME, MILES, and MPH at the same text size and the same label color, plus pause, stop, and a minimize chevron. Minimized, the pill shows miles, not speed, and an arrow on its inner edge moves it between the bottom-right and bottom-left corners. Pause freezes time and distance and does not stop the belt. Stop asks first. I'm sure sets the belt to 0 mph, then shows a summary. Close on that summary clears the numbers and does not change the belt. When the tread stops the belt itself (a step-off, the handle's stop button, the safety key, or the speed knob turned down to 0), the workout keeps going: time and miles carry on until the on-screen stop. While the bar is open, a column of quick buttons on the left has a PACE section (6:00 through 11:00 min/mile) and an INCLINE section (0 through 10%) that fold like an accordion. Once the belt is moving, a tap eases the belt or the deck to that preset, and the column shows over any app. While the belt is stopped, the column shows only on Watch, greyed, and a tap only reminds the runner to start with the speed knob.
- Leave the belt controller, person-present stop, and hardware safety key alone.
- Keep the speed and incline knobs working.
- Be able to undo it with `app/revert.sh`.

## Hard limits

Never do any of these, even if the owner asks for "the same thing the Bike people do" or a Google account starts to look possible:

- Do not root the tablet, unlock the bootloader, flash a ROM, or replace the operating system.
- Do not disable, uninstall, or replace `com.onepeloton.affernetservice`. That process is the belt controller. Person-present auto-stop and the hardware safety key live there.
- Do not change `ENABLE_PERSON_PRESENT`. The app calls it with `1` (on). Do not pass `0`.
- Do not add new binder transaction codes, and do not probe the controller by guessing codes. If the existing calls fail, stop and tell the owner. The belt is not a device to fuzz.
- Do not call `SET_SPEED` or `SET_INCLINE` except through the knob handler, `stopBelt()`, `takeExternalStop()`, `rampToSpeed()`, or `rampToIncline()` in `TreadController`. The wake sync in `ensureBeltReady()` writes back the controller's own incline target and a speed target capped at what the belt is already doing; it is not a way to change either. `stopBelt()` and `takeExternalStop()` may only lower speed to 0. `takeExternalStop()` runs only after the tread has stopped the belt itself, so the app's own speed target is 0 and the next knob click starts from 0, never from the speed before the stop.
  - `rampToSpeed()` is the one software speed increase, approved by the owner on Dec 24, 2026 for the PACE quick buttons. It takes only those fixed presets. It runs only while the belt is already moving and the controller's own target is above 0, so it never starts a stopped belt. It eases 0.5 mph every half second, the same rate as the stop, and re-reads the belt and the controller's target before every step. It quits without writing when the belt stops or slows, when the target changes outside the ramp, or when a knob turns, a stop is pressed, Tread Lock engages, or the screen goes off.
  - `rampToIncline()` is the one software incline change, approved by the owner on Dec 24, 2026 for the INCLINE quick buttons (0, 2, 4, 6, 8, and 10%), with the same limits as pace. It takes only those fixed presets and runs only while the belt is already moving and the controller's speed target is above 0. It moves the incline target one 0.5% step (the knob's step) at a time, at most every half second, and only after the deck has come within one step of the last target. It re-reads the belt, the deck, and the controller's incline target before every step. It quits without writing when the belt stops, when the incline target changes outside the ramp, when the deck stops following for 8 seconds, or when a knob turns, a stop is pressed, Tread Lock engages, or the screen goes off.
  - Do not loosen any of those conditions, and do not add any other way to raise speed or move the deck from software.
- Do not factory-reset the tablet.
- Do not commit `app/debug.keystore`, `app/build/`, `app/device-state/`, any APK, or a PIN. The PIN is entered on the tablet and stored only in the app's private prefs (or, if the owner sets it that way, the `treadcover_pin` global setting). Never copy a PIN into the repo, a commit, or a screenshot you add here.
- Do not put the tablet serial number in the repo.
- Do not download paid or subscription apps from random mirror sites. Install only an APK the owner already has the right to install.
- Do not disable packages other than the three named in `app/apply.sh`.

`app/apply.sh` already refuses to run when `adb` sees no device, and when `com.onepeloton.affernetservice` is missing. Do not delete those checks.

## Before you change the tablet

1. Confirm one device:

   ```bash
   adb devices
   ```

   You want `device`. `unauthorized` means the owner must tap Allow on the tablet. `no devices` means the cable is charge-only, debugging is off, or the tablet is asleep. Stop. Do not look for a way to force debugging on.

2. Confirm it is the Tread this project was exercised on, or close enough to ask:

   ```bash
   adb shell getprop ro.product.model
   adb shell getprop ro.product.name
   adb shell getprop ro.build.version.release
   adb shell getprop ro.build.version.sdk
   adb shell getprop ro.product.cpu.abi
   ```

   Expected on the reference tablet: model `PLTN-TTR01` or similar Tread name, Android `10`, SDK `29`, ABI `arm64-v8a`. If it is a Bike, a Tread+, Android other than 10, or you are unsure, stop and tell the owner. Do not run `apply.sh`.

3. Confirm the controller is present and that you will not touch it:

   ```bash
   adb shell pm path com.onepeloton.affernetservice
   ```

   Empty output means stop.

4. Check free space. The data partition is about 4 GB. Keep at least 500 MB free.

   ```bash
   adb shell df /data
   ```

5. Tell the owner, in one sentence, what you are about to change: Home screen, three Peloton UI packages disabled, a metrics bar. Tell them `app/revert.sh` plus a reboot puts the Peloton screens back. Wait for a yes.

## Do the setup

From this folder, with `adb` on `PATH` and `ANDROID_HOME` pointing at an SDK that has `platforms/android-29` and `build-tools/34.0.0`:

```bash
app/setup.sh
```

That builds `app/build/treadcover.apk`, installs it, and runs `app/apply.sh`.

`apply.sh` records the previous Home component in `app/device-state/home-activity.txt` the first time it runs. That folder is gitignored. If the owner later uses a different tablet, delete `app/device-state` first so the next apply records that tablet's own Home screen.

If the build tools are missing, install the Android command-line SDK pieces named above. Do not switch the app to a higher target SDK. The manifest is `minSdkVersion` 29 / `targetSdkVersion` 29 because the tablet is Android 10.

## Check your work

- `adb shell dumpsys activity activities` shows `com.treadcover/.HomeActivity` resumed after you send Home (`adb shell input keyevent KEYCODE_HOME`).
- A screenshot shows the Watch grid and the five metrics at the same size.
- `adb shell pm path com.onepeloton.affernetservice` still returns a path.
- These three packages are disabled for user 0: `com.onepeloton.systempluginui`, `com.onepeloton.sensorstateindicator`, `com.peloton.activity`.
- `com.treadcover/.CoverService` is running.
- The owner can still turn the speed and incline knobs, and the numbers follow.
- Ask the owner to pull the safety key with the belt moving slowly and confirm the belt stops. Do not declare success before that. If the belt does not stop, run `app/revert.sh` immediately and tell the owner.
- If quick-button code changed, check with the belt stopped that the column shows on Watch, greyed, and does not show over other apps, and that a tap on a greyed button shows the reminder and leaves the belt at 0 mph. Then ask the owner to walk on the belt and check four things:
  - Tap 8:00: the belt eases up, a knob turn partway stops the easing, and 11:00 eases back down.
  - Open INCLINE and tap 4%: the deck rises in steps, a knob turn partway stops it, and 0% brings it back down.
  - Folding and opening the PACE and INCLINE headings does not change the belt or the deck.
  - The safety key still stops the belt with the quick buttons on screen.
- If stop handling changed, ask the owner to stop a slow belt three ways while you run `adb logcat -v time | grep -E "STOPEVENT|CoverService|TreadController"`: step off, press the handle's stop button, and pull the safety key. The belt must stop every time. After a step-off, TIME keeps counting and no summary opens. For each stop, note the controller's `STOPEVENT: ... source=..., type=...` line (the source numbers are listed under Known behavior) and the app's `belt status`, `control event`, and `lock event` lines. They show whether anything the app receives tells the handle stop and the key apart from a step-off.

  You cannot test this yourself: the rail only works with the belt moving, and nothing here may start it.

The first launch may show "Enter Tread Lock PIN". The owner types the PIN they set on the Tread. The app stores it on the tablet and reuses it, including after reboot. If they have no PIN, say so and stop rather than guessing one.

## What the three disabled packages are

- `com.onepeloton.systempluginui` — kiosk-style UI that was force-closing Netflix, Prime, and similar apps, and drew Peloton's top status bar.
- `com.onepeloton.sensorstateindicator` — the Tread Lock passcode keypad. Disabling it is UI only. It does not remove the safety key.
- `com.peloton.activity` — the member app. It draws "Activate your Tread" and the subscription nag, which is a secure system overlay an app-op cannot block.

`settings put global lock_service 1` lets the controller honor a registered pin-lock owner. The app registers as that owner (`com.onepeloton.lockservice` cookie inside `TreadController`) so the belt does not re-lock a few seconds after a successful unlock. That is the existing mechanism in this code. Do not invent a second one.

## Apps, YouTube, and Google

The Watch grid is every launcher app that is not hidden by the prefixes in `HomeActivity.HIDE_PREFIXES`. Apps already on the tablet show up after install. New apps show up on the next resume of Home.

On the reference tablet, Netflix, Prime Video, Disney+, HBO Max, Peacock, and Apple TV were already installed and launched under the bar. On Dec 24, 2026, no app showed an update screen. Paramount+, HBO Max, and Netflix opened signed in; Disney+ opened to its Error Code 9 ("trouble connecting to your account. Please log in"), Prime Video to Amazon's sign-in page, and Apple TV to its free-trial offer. Peacock and YouTube failed for want of the Play Store (see below). Prime Video was removed that day to make room (see Making room on `/data`). Once the Play Store was back, Peacock opened signed in, YouTube opened, and Disney+ no longer showed the error dialog, though whether it plays was not checked. Paramount+ and Firefox were added later (see Paramount+ below). Prefer those. Apple TV, Netflix, and Prime Video do not need Google Play services. Disney+, HBO Max, and Peacock hang at launch if Play services is installed but its main process is dead (HBO Max ANR, Disney+ spinner, Peacock load screen; log: `Timeout waiting for provider com.google.android.gms.chimera`).

If Play services, Services Framework, and the Play Store are already installed, this is the state that made all of those apps open on the reference tablet:

```bash
adb shell pm grant com.google.android.gms android.permission.INTERACT_ACROSS_USERS
adb shell pm disable-user --user 0 com.google.android.gsf
adb shell pm disable-user --user 0 com.android.vending
```

`INTERACT_ACROSS_USERS` is a development permission, so `pm grant` works, and it fixes the `isSingleton` crash below. Services Framework and the Play Store then crash-loop on `MANAGE_USERS` (signature|privileged, not grantable), so they stay disabled. The Play Store must stay installed while disabled: Google's client check inside YouTube and Peacock looks for it. Without it, YouTube quits at launch and logs `requires the Google Play Store, but it is missing`, and Peacock says Play services is not supported by the device. On Dec 24, 2026 it was found uninstalled, not by that day's work, and both failed that way. The copy that was installed before is in the owner's Downloads: 53.5.48, versionCode 85354800, 110,774,931 bytes, SHA-256 `0bc9e6583236430c96ad2aa0cee5a3aa8b08bee298e421bab0bdac0a4bc53532`, signed by Google (certificate SHA-256 `f0fd6c5b410f25cb25c3b53346c8972fae30f8ee7411df910480ad6b2d60db83`). The same day, after Prime Video was removed to make room, that copy went back on and was disabled at once (`adb shell pm disable-user --user 0 com.android.vending`). It took 169 MB of `/data`. Peacock and YouTube each had to be force-stopped once before they noticed it; after that, Peacock opened signed in, and YouTube opened and logged only the usual `Requires 264210000 but found 264062013`. Keep Play services enabled: YouTube exits at launch and Peacock opens Play services' App info page when it is disabled. Play services' location module still crashes on `LOCATION_HARDWARE` every few seconds, more often while Apple TV is open. That is expected. Shell cannot disable components inside a non-system app on this build, so do not try `pm disable pkg/component`. Undo with `pm enable` on the two packages and `pm revoke` on the grant.

Do not install Google Play services, the Play Store, or YouTube TV unless the owner explicitly asks, and tell them the result first:

- Play services 26.40.62 (`com.google.android.gms`, versionCode 264062013, arm64-v8a + armeabi-v7a, Android 9+, nodpi) installs and then the process dies. Log: `am_crash` / `SecurityException` at `ActivityManagerService.isSingleton` while attaching the app. Cause: Play services is not a privileged system app, and this is a locked user build with no root. A reboot does not fix it. microG needs signature spoofing this build does not have.
- Play Store 53.5.48 (`com.android.vending`, universal, minSdk 24) installs and cannot sign in, because there is no working Play services and the Settings app has no Accounts section.
- YouTube TV 10.42.0 installs and stays on a loading spinner (`Timeout waiting for provider com.google.android.gms`). It needs an account. Uninstall it if it is present: `adb uninstall com.google.android.apps.youtube.unplugged`.
- YouTube 21.42.243 can play a public video while signed out, and only if `com.google.android.gsf` is installed first and YouTube is installed after it. Otherwise YouTube crashes with `READ_GSERVICES` permission denial. An update install can also fail with `INSTALL_FAILED_INSUFFICIENT_STORAGE`; uninstalling YouTube and installing it fresh granted the permission and fit. YouTube logs `Requires 264210000 but found 264062013` and still plays signed out. It cannot add a Google account. The first open after boot can sit on a white screen for about half a minute while it waits on the dead Play services process.
- Services Framework that matched this tablet: `com.google.android.gsf` 10-6494331, versionCode 29, Android 10+.

If the owner does not need signed-out YouTube, leave Google's packages off. They consume the small data partition and crash in the background.

Sideload a single APK with `adb install -r`. A bundle (`.apkm` / `.xapk`, which are zip files) needs `adb install-multiple -r` of the base APK plus the `arm64-v8a` split. Do not also install unused ABI splits if space is tight; the reference tablet is `arm64-v8a`.

Nothing on the reference tablet updates the streaming apps on its own. On Dec 24, 2026, the Play Store was not installed, and `adb shell pm list packages -3 -i` showed `installer=null` (installed with adb) for every streaming app except Netflix. Netflix showed `com.onepeloton.dm.android`, Peloton's device manager, so Peloton may update it. An "update required" screen comes from the app's own server check when it opens, so nothing on the tablet can turn it off without root. When one appears, install the newest bundle as an update (`-r`), which keeps the sign-in. Peloton's own updaters (`com.onepeloton.OTAService`, `com.onepeloton.bgupdater`, `com.onepeloton.dm.android`, `com.onepeloton.fwupdateservice`, and `com.peloton.updater`) stay enabled: they are not among the three packages `app/apply.sh` may disable.

### Paramount+

Installed on the reference tablet on Nov 8, 2026 (17.3.0), after the owner asked for it and had the agent fetch the bundle from APKMirror, the same source as the other streaming bundles. Updated to 17.6.0 on Dec 24, 2026, when 17.3.0 started opening to a forced-update screen whose Download button needs the disabled Play Store. That screen comes from the app itself, so nothing on the tablet turns it off: when it comes back, install the newest bundle the same way, as an update (`-r`), which keeps the sign-in. Before installing, check that every split is signed by CBS with `apksigner verify --print-certs`. `app/build.sh` points `JAVA_HOME` at `/usr/local/opt/openjdk`; `apksigner` needs the same.

- Package `com.cbs.app` (phone/tablet build), version 17.6.0, versionCode 420001075, minSdk 24, targetSdk 36. The Nov 8 install was 17.3.0, versionCode 420000982.
- Bundle: APKMirror "Paramount+ 17.6.0 (universal) (160-640dpi) (Android 7.0+)" by CBS Interactive, Inc., `com.cbs.app_17.6.0-420001075_4arch_3dpi_..._apkmirror.com.apkm`, 51,037,542 bytes, SHA-256 `7fb5d2acac718a1607c3c9529ef225f583388564094eb4fee8ef7ea5c47e6edf`. The 17.3.0 bundle was 49,861,190 bytes, SHA-256 `c9a673dce6aafa80f2ea4ddc11b1aa26df8e72c388aec06f0686fb4a40e4cd57`.
- Signer: `CN=CBS Interactive Mobile, O=CBS Interactive`. Certificate SHA-256 `a7520085336e50053de6b8b92e5ab89b6f62b5c22653e5684870586d02fb014e`, SHA-1 `f1c2d55f1759221a516f09766c59bc56b0b1e6e3`. Do not install a Paramount+ APK signed by anything else.
- Splits installed: `base.apk`, `split_config.arm64_v8a.apk`, `split_config.mdpi.apk`, `split_config.xxhdpi.apk`. The tablet is 240 dpi and the bundle has no hdpi split; mdpi plus xxhdpi lets Android pick. Skip the armeabi-v7a, x86, x86_64, and xxxhdpi splits. Both bundles had the same splits.

```bash
adb install-multiple -r base.apk split_config.arm64_v8a.apk split_config.mdpi.apk split_config.xxhdpi.apk
```

- Do not use `com.cbs.ott`. That is the Android TV build and requires `android.software.leanback`, which the Tread does not report. The arm64-only `com.cbs.app` variant is 480–640 dpi; the universal one above covers 160 dpi too. Skip variants marked Android 12L+.
- Result on 17.3.0, before sign-in: launches in about a second to the upsell screen with Get started and Sign in. Sign in shows email/password and Connect provider. Play services binds (clearcut, scheduler, trustedtime) and Paramount+ does not hang on it. No `com.cbs.app` crash.
- Result on 17.6.0, signed in: opens to Who's Watching, then the show pages. A 30-second trailer opened in the player and closed back to its show page when it ended. No `com.cbs.app` crash.
- Player controls: the 17.6.0 player has pause, quick rewind and forward (`contentQuickRewindButton`, `contentQuickForwardButton`), and a scrub bar (`contentProgressSeekBar`, about y 903-933 px, inside the open metrics bar's band, y 905-1008). In testing on Dec 24, 2026, taps on the video did not show them (`contentSkinRoot` stayed invisible), the owner's taps on Skip Intro did nothing, and the player also ignored adb's D-pad center and play/pause keys. The same happened on 17.3.0. It does not look like the metrics bar: Android 10's input window list shows nothing above the player where the taps land (the bar or pill sits at the bottom), and Paramount+ has no code that drops touches when another window overlaps it. Hiding the bar to prove it has not been tried. It never calls `setFilterTouchesWhenObscured` or overrides `onFilterTouchEventForSecurity`, its one `MotionEvent.getFlags()` read only copies an event, and the only layouts that set `filterTouchesWhenObscured` are Material menu dividers. The last child of the player's `videoPlayerMainRoot`, above all of the player's own views, is `redfast_container`: a Compose view for Paramount+'s Redfast promos (upgrade offers, payment notices). A Compose view takes every touch when anything touch-aware is composed in it, even something invisible. The same Redfast host runs on the home screens, where taps work, so the likeliest cause is a promo waiting in the player that never draws on the Tread. That is not proven: the player hides its views from `uiautomator`, and nothing outside Paramount+ can remove the layer. Paramount+ has no active media session, and a media pause key sent through Android's media system did not pause it, so the bar's pause button does not pause Paramount+ either. The player window blocks screenshots (screencap returns nothing while it is up); read its views with `adb shell dumpsys activity top`.
- On-disk cost of 17.3.0 was about 90 MB of `/data` (661 MB free before, 574 MB after). The 17.6.0 update took about 36 MB more: 545 MB free before, 565 MB after `adb shell pm trim-caches 4G` cleared app caches, and 529 MB after the install.
- APKMirror's Cloudflare check blocks `curl`, and Cursor's browser does not save downloads to disk. `open "<apkmirror download/?key=... URL>"` in the owner's default browser saved it to `~/Downloads`. On Dec 24, 2026 the Claude desktop app's built-in browser looped on the check, so the owner passed it in their own Chrome and downloaded the bundle there, into `~/Downloads`.

### Making room on `/data`

Lanebreak (`com.onepeloton.odyssey` 2.7.2926, versionCode 2072926, installed by `com.onepeloton.dm.android`) is Peloton's Unity running game. It is a non-system app, not the controller. It took about 219 MB (100 MB APK plus 119 MB native libraries), and uninstalling it took `/data` from 407 MB to 661 MB free. The owner had it removed on Nov 8, 2026, after a copy was pulled to the owner's Mac (outside this repo, in `~/Downloads/peloton-tread-backup/`; APKs are never committed):

```bash
adb pull "$(adb shell pm path com.onepeloton.odyssey | sed 's/^package://' | tr -d '\r')" com.onepeloton.odyssey-2.7.2926.apk
adb uninstall com.onepeloton.odyssey
```

Backup SHA-256: `ce8d512a66e6720d675ee15fac873c8f9c8dfc77e316bb3dbb6b2553bb12ccf3`. Restore with `adb install com.onepeloton.odyssey-2.7.2926.apk`.

Prime Video (`com.amazon.avod.thirdpartyclient` 3.0.477.557, versionCode 477000557) was removed on Dec 24, 2026, the owner's pick, to make room for the Play Store. It was not signed in on the Tread. A copy went to the same backup folder first: `com.amazon.avod.thirdpartyclient-3.0.477.557.apk`, 206,120,062 bytes, SHA-256 `a91f3679712e2b0597b5a4d77d5969a85fb5ee5075e3507bfeffeb5c3c689ed3`, signed by Amazon Services LLC (certificate SHA-256 `2f19adeb284eb36f7f07786152b9a1d14b21653203ad0b04ebbf9c73ab6d7625`). Restore with `adb install com.amazon.avod.thirdpartyclient-3.0.477.557.apk`. Removing it freed only 89 MB by `df` (528 to 617 MB), though the APK is 206 MB. `pm trim-caches 4G` then gave 634 MB, the Play Store install left 465 MB, and opening apps afterward brought it to 450 MB: below the 500 MB floor. The next removal candidate is Apple TV (108 MB of code; it showed only its free-trial offer, so it is not signed in). The owner chose to leave the Tread at 450 MB for now. Check free space before any install, and ask the owner before removing anything else.

Other large `/data` apps on the reference tablet, code only (APK plus native libraries): Firefox ~319 MB (the owner uses it to sign in to HBO Max through AT&T; keep it), YouTube ~270 MB, Play services ~268 MB (Max, Disney+, Peacock, and YouTube need it), Prime Video ~197 MB (removed Dec 24, 2026), Netflix ~122 MB. Peloton's updated system apps (`com.onepeloton.tts` ~121 MB, `com.android.webview` ~128 MB, the disabled `com.peloton.activity` ~105 MB) also sit in `/data`. Do not uninstall those updates; they are system packages and not part of this project.

## Bluetooth

The reference tablet reports `android.hardware.bluetooth` and `android.hardware.bluetooth_le`. It was off until someone opened Settings. Pairing is Settings → Connected devices → Bluetooth. AirPods are not the scale named `YUNMAI-IMX-WS`. AirPods 4 enter pairing with the lid open and a double-tap on the front of the case; AirPods Pro use the flush button on the back of the case. The iPhone will grab them first if its Bluetooth is on. This project does not automate pairing. Do not turn Bluetooth on or off unless the owner asks.

## Known behavior

- TIME keeps counting after the belt stops, until the workout summary is closed, unless Pause is on. Once `firstMoveMs` is set, elapsed is `now - firstMoveMs` even at 0 mph. Do not change that unless the owner asks. Pause and stop stay inactive until that clock is running. While a workout is paused, those buttons stay active: play resumes the clock, and stop still ends the workout. Pause freezes elapsed time and miles and does not change belt speed. That same press sends a media-pause key to a show that is playing. Play resumes the clock only, not the show. I'm sure calls `stopBelt()`, which sets the speed target to 0 and nothing else. Close on the summary (`resetSession`) clears miles and the timer only.
- A stop the tread makes itself does not pause the clock or open the summary (owner, Dec 24, 2026: a step-off must not end the workout). The controller broadcasts `onepeloton.intent.action.BELT_STATUS` with `onepeloton.intent.extra.BELT_MOVING` false for a step-off, the handle's stop button, the safety key, and the speed knob turned down to 0, and does not say which. `onPhysicalStop()` then calls `takeExternalStop()`, which sets the app's speed target to 0, and logs `belt stopped by the tread: workout continues`. The controller does work out the cause and logs it on a `STOPEVENT:` line, as numbers, but it does not send that to apps. In the controller's own name table, `source` 17 is `SAFETY_KEY`, 23 `SC_LONG_STOP_BUTTON`, 29 `TABLET_REQUEST_ZERO`, 30 `SC_STOP_BUTTON`, 31 `SC_KNOB_ZERO`, and 32 `MCB_PERSON_DETECT`. In the owner's stop test on Dec 24, 2026, step-offs at 5.5 and about 11.5 mph logged `source=32, type=5`, and the handle's stop button logged `source=30, type=4`. The safety-key pull, made last at a steady 1.7 mph, also logged `source=30, type=4`, and no `source=17` appeared, so on this Tread the key most likely reports as the stop button. A knob turned down to 0 logs `source=31`. Each tread stop was followed 15 to 100 ms later by `source=29, type=4`, the app's own `SET_SPEED` 0 from `takeExternalStop()`. For every stop the app received only `BELT_STATUS` false: no control event, no lock event, and the controller sent no other broadcast. So nothing the app receives tells a step-off from the handle or the key. Only the system log does, and reading it would take the `READ_LOGS` permission (a development permission `pm grant` can give). That is a permission change, so ask the owner first. Until then, only the on-screen stop opens the summary. Do not add a binder call to ask the controller for the cause. After the 11.5 mph step-off, the controller reported the belt moving again for about a second while it spun down, then logged a knob-zero stop; a PACE tap during that spin-down started and then quit at its next step with `belt slowing`. The `type` numbers (names such as `SC_ESTOP`, `TGT_ZERO`, and `CSTOP`) are not mapped yet.
- Labels are one color. Do not turn MPH green or make it larger. The numbers are all 24sp and the columns have equal weight. Order is INCLINE, PACE, TIME, MILES, MPH. The minimized pill shows miles.
- `TRAY_SCALE` in `CoverService` sizes the whole bar and pill: every number, label, gap, and button. It is 0.8 because the owner had the bar cut by a fifth (Dec 24, 2026) so it clears the last subtitle line in Netflix. The tray's sizes are written at full scale and pass through `tdp()` and `tsp()`. Dialogs (pause, stop, summary, PIN) are not part of the tray and keep their size. Tap targets stay at least 48dp even when the glyph shrinks.
- Minimized, the pill shows a ◀ or ▶ on its inner edge. A tap moves the pill to the other bottom corner. The side is saved in the app's `tray` preferences and survives reinstalls and reboots.
- The quick buttons sit in one column, in their own small overlay window just above the open bar on the left, so they never take taps meant for the show. The column shows while the bar is open, the board is unlocked, the screensaver is off, and no summary is up. While the belt is stopped it shows only on Watch (`HomeActivity.isInFront()`), so it never sits on a show's controls or a keyboard, and its buttons are greyed: a tap shows a reminder to start with the speed knob and does nothing else. The headings still fold. Once the belt moves, the buttons light up and the column shows over any app. On the Watch screen, the title and tiles start past the column's right edge (`CoverService.RAIL_RIGHT_DP`, 108dp), so it never covers a tile. Change the column's size through those constants and Watch follows.
  - It has two sections, PACE on top and INCLINE below, and they fold like an accordion. A tap on a heading opens that section and folds the other, and a tap on the open heading folds it, leaving just the two headings. The open section is saved in the app's `tray` preferences (`quick_open`). Folding only hides buttons: a preset already under way keeps going, and its folded heading turns teal until it arrives.
  - PACE runs from 6:00 at the top to 11:00. Speeds round to the knob's 0.1 mph: 6:00 is 10.0, 7:00 is 8.6, 8:00 is 7.5, 9:00 is 6.7, 10:00 is 6.0, and 11:00 is 5.5 mph.
  - INCLINE runs from 10% at the top down to 0%, in 2% steps.
  - A button is outlined in teal while the belt or deck moves toward it, and filled once the target is that value, including a value reached with a knob.
  - Belt-tested by the owner on Dec 24, 2026: PACE presets eased up to 5.5 and 10.0 mph, knob turns stopped three of them partway (`target changed outside the ramp`), and the 2% INCLINE preset rose and then returned to 0%. The safety key stopped the belt with the column on screen. Not yet seen on the belt: a PACE preset easing down, and a knob turn stopping an INCLINE preset.
- The bar is not focusable, so it does not take key events away from the app underneath. Keep it that way.
- The Watch screensaver starts after five minutes with no touch on Watch, the belt still, and no app playing media sound (`AudioManager.isMusicActive()`, which covers a show in picture-in-picture or a video left playing behind Watch). `HomeActivity` checks every 15 seconds and starts the wait over whenever the belt is moving or something is playing, so the screensaver comes on five minutes (plus up to 15 seconds) after the last of those, and never while a show is streaming. It also cannot run over another app, because the timer only runs while Watch is in front. The sleep button still starts it at once. Holding that button plays the corner burst. While it is up, the metrics bar is hidden and the Watch window is marked with Peloton's own window flag so the tablet hides the bottom row. The mark can travel that area. Clear the flag when the screensaver stops so the row comes back. It does not change the belt. A real corner is both edges in the same frame. The hold is the only shortcut.
- `app/build.sh` creates `app/debug.keystore` on first build (store password `android`, alias `androiddebugkey`). A later install onto the same tablet must be signed with that same key, or `adb install -r` fails with a signature mismatch. The reference Tread trusts the key whose certificate SHA-256 starts `84:DE:EB:CA:69:BD`. It came from the project's earlier folder, and it was copied into `app/debug.keystore` on Dec 24, 2026. Before you install, compare `apksigner verify --print-certs app/build/treadcover.apk` against the installed copy. If they differ, find the matching keystore rather than uninstalling: an uninstall also erases the saved PIN and the Home setting. Uninstall only if that key is truly gone. Do not commit the keystore.

## Undo

```bash
app/revert.sh
adb reboot
```

`revert.sh` stops the overlay, sets `lock_service` back to 0, re-enables the three packages, and restores the Home component saved in `app/device-state/home-activity.txt`. If that file is missing, it falls back to `com.peloton.launcher/.LauncherActivity`.

Remove the app only if the owner asks:

```bash
adb uninstall com.treadcover
```

If Google packages were installed and the owner wants them gone:

```bash
adb uninstall com.google.android.gms
adb uninstall com.google.android.gsf
adb uninstall com.android.vending
adb uninstall com.google.android.youtube
adb uninstall com.google.android.apps.youtube.unplugged
```

## If you are about to edit the code

Keep the safety comments in `TreadController` true. The overlay stays read-only except pause, stop, the minimize chevron, the pill's corner arrow, the quick-button headings, and the PACE and INCLINE presets. I'm sure and `takeExternalStop()` may only set belt speed to 0. Close on the summary clears the session numbers and does not change the belt. Knob steps stay 0.1 mph and 0.5% incline. Do not add a software button that starts the belt; the quick buttons stay greyed and inert while it is stopped. The PACE presets are the only control that raises speed from software, and the INCLINE presets the only control that moves the deck. They work only through `rampToSpeed()` and `rampToIncline()`, under the conditions in Hard limits.

After a UI change, build, `adb install -r`, and confirm with a screenshot of Watch and of one streaming app that the bar is visible and the show still receives taps. Then ask the owner to confirm the safety key still stops the belt.
