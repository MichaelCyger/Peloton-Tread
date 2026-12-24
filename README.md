# Peloton Tread

Experimental software for a Peloton Tread you already own. No warranty. Not affiliated with Peloton. Not legal advice. Details are in [Read this before you use it](#read-this-before-you-use-it).

## Bottom line

The Peloton Tread is an awesome treadmill, and it has the largest screen in the industry. That screen is a perfect place to watch a show while you walk or run. You can't use it that way by default. The tablet opens on a welcome page that is almost entirely a pitch to activate a membership and take Peloton classes.

This setup is for an owner who does not want those classes or that membership, and just wants to be entertained. You get a home screen called **Watch** that opens the streaming apps installed on the treadmill, and a bar along the bottom with incline, pace, time, miles, and speed while a show is playing. Minimized, that bar shows miles and sits in either bottom corner. While you are already moving, the open bar also offers quick buttons for pace (6:00 to 11:00 a mile) and incline (0 to 10%) that ease the belt or the deck there. Each set folds away when you don't need it. A small sleep button in the upper right of Watch starts a screensaver, and so does leaving Watch alone for five minutes, as long as the belt is still and no show or music is playing. The bar and the bottom controls hide, and a spinning Peloton mark bounces the full screen. If it lands in a corner, it bursts into confetti, then starts again from the center. Hold the sleep button to see that burst. Tap to bring the apps back.

The belt, the speed and incline knobs, and the red safety key stay Peloton's. The passcode pad, the sign-in nags, and that welcome screen come off. `app/revert.sh` puts those Peloton screens back.

You do not get Peloton classes, and this does not install a new operating system.

## Why

The steps are in this repository. The reason I wanted them is here: [I Bought a Peloton Tread. Then I Hung an iPad on the Massive Screen.](https://mi.ke/tread/)

That post is about buying what I thought was the best treadmill, the long belt, the screen that could not play a show, and the iPad I hung on it. This repository is the part you can hand to an assistant. Each one links to the other, so you can start with the story or start with the setup.

## The issue

You can use a Peloton treadmill you own without paying for Peloton's All-Access membership. Peloton's own screen says so. On a Tread that was never activated, or whose membership was canceled, the screen offers **Try a workout or Just Run**. That is Peloton's feature. It shows the belt can run without that subscription. It does not mean the machine is a normal offline tablet, and the welcome page is still a bad fit when the only goal is to watch something and run.

A passcode has to be entered, messages about signing in have to be dismissed, and almost the whole screen is a pitch for a service the owner does not want.

![Welcome to Peloton: Activate your Tread, with Try a workout or Just Run in the corner](images/Peloton_Activation.jpg)

*The welcome screen. The membership pitch takes the page. "Try a workout or Just Run" is Peloton's own button, tucked in the corner.*

## What this project puts on the screen

This project installs a separate app, makes that app the Home screen, and turns off the Peloton packages that draw the welcome screen, the passcode keypad, and a bar that was force-closing other apps. It does not replace the operating system, bypass a lock screen or encryption, copy Peloton's code, or change the belt controller. The hardware safety key is left alone. Person-present auto-stop stays in Peloton's controller. `app/revert.sh` turns the Peloton packages back on and restores the previous Home screen.

![Watch: a grid of streaming apps and a metrics bar](images/Peloton_Watch.png)

*Example of the Watch screen. The five numbers on the bar are the same size. Pause freezes time and distance and leaves the belt running. I'm sure stops the belt, then Close clears the bar.*

![A streaming app with the same metrics bar along the bottom](images/Peloton_Streaming.png)

*Example of a show with the bar still on screen. The knobs still change speed and incline. The safety key still stops the belt; confirm that once before you trust it.*

## What you need

- The treadmill's tablet, a computer, and a USB-C cable that carries data. A charge-only cable will not show up.
- USB debugging already available on the tablet, and the on-screen prompt accepted. This project has no way to turn debugging on if the tablet will not let you.
- [Android platform-tools](https://developer.android.com/tools/releases/platform-tools) so the `adb` command exists.
- To compile the app: a JDK, Android SDK platform `android-29`, and build-tools `34.0.0`.

The notes below are from one original Peloton Tread, 2021, Android 10, arm64, 1920×1080, model string `PLTN-TTR01`. A Tread+, a Bike, or a later Android version can behave differently. `app/apply.sh` stops immediately if the tablet does not have the Tread controller package, and it does not change anything in that case.

## Hand this to an assistant

This repository is public. If you have a computer, a data USB-C cable, and an assistant such as Cursor, point the assistant at [github.com/MichaelCyger/Peloton-Tread](https://github.com/MichaelCyger/Peloton-Tread). A Mac or a PC both work. The assistant can read the instructions from that address, or you can clone the folder and open it.

1. Plug the Tread into the computer with the data cable.
2. Tell the assistant to open this repository, or open the cloned folder yourself (File → Open Folder).
3. Paste this into the chat:

```
Read README.md and AGENTS.md. The Tread is plugged in over USB. Follow AGENTS.md exactly. Do not root the tablet, do not replace the operating system, and do not modify the belt controller or the safety key. If this tablet is not an original Peloton Tread running Android 10, stop and tell me before you change anything.
```

The assistant does the build and the install. You enter the Tread Lock PIN once, on the treadmill, if it asks. That PIN stays on the tablet. It is not saved in this repo.

To put Peloton's screens back, tell the assistant: "Run app/revert.sh and reboot the Tread."

## What held up, and what did not

These are notes from exercising this software on that one Android 10 Tread. They are not a promise about your machine.

**Held up**

- Watch lists the apps already installed on the tablet (on that machine: Apple TV, Disney+, Firefox, HBO Max, Netflix, Paramount+, Peacock, Prime Video, Settings, YouTube) and launches them.
- The metrics bar reads incline, pace, time, miles, and speed, in that order. Speed is on the right. All five numbers are the same size, and the labels are the same color. The bar is a fifth shorter than it first was, so it clears the bottom line of subtitles in Netflix. Minimized, the pill shows miles. Tap the arrow on its inner edge to move it to the other bottom corner. It stays there after a restart. Pause freezes time and distance and leaves the belt running. I'm sure stops the belt and shows a summary. Close clears the bar. The bar sits on top of a show and does not steal clicks from the show.
- The physical speed knob and incline knob still change the belt, in the same 0.1 mph and 0.5% steps as Just Run.
- The passcode is requested once. After that the app remembers it on the tablet and clears Tread Lock itself, including after a reboot. The safety key is a separate mechanism and is not part of that.
- Turning the three Peloton UI packages back on with `app/revert.sh`, then rebooting, restores Peloton's chrome.
- The tablet has Bluetooth. Pairing headphones is the ordinary Android Bluetooth screen (Settings → Connected devices). This project does not set that up. AirPods, if they connect, connect as ordinary Bluetooth headphones, without Apple-only features.

**Did not hold up**

- YouTube TV was installed and tried before the Play services settings below. It opened onto a spinner and never became usable. It has not been retried since.
- Replacing the operating system, unlocking the bootloader, or flashing a different system. This repo does not do that. The tablet above is a locked user build with no root. Projects that talk about doing that to a Peloton Bike are a different project.

**Behavior worth knowing**

- After the belt has moved once, TIME keeps counting while the belt is stopped. It freezes when you tap the pause button, or when you tap "I'm sure" to confirm on the stop modal. Miles count only while the belt is moving, and they freeze at the same time.
- The pause button leaves the belt running and pauses a show that is playing. Tap the play button on the bar and TIME starts again. Miles pick up only while the belt is moving. The show stays paused, and the belt stays as it is.
- "I'm sure" is the confirmation on the stop modal. It freezes those numbers, sets the belt to 0 mph, and shows the summary. Close clears the numbers and leaves the belt at 0 mph. The safety key still stops the belt on its own.
- If the belt stops on its own, your workout keeps going. That covers stepping off (the Tread's own step-off stop stays on), the stop button on the handle, pulling the safety key, and turning the speed knob down to 0. TIME keeps counting and miles stay. Turn the speed knob to start again, and the belt starts from 0. For now only "I'm sure" on the screen ends the workout and shows the summary, because the Tread tells the app that the belt stopped but not why. You tested this on Dec 24, 2026: stepping off, the handle's stop button, and the safety key each stopped the belt, and the workout kept going. The Tread's own log does say which one it was, and the key shows up there the same way as the handle button. Letting the app read that log would need your OK, because it's a new permission.
- The screensaver starts after five minutes on Watch with no touch, the belt still, and nothing playing, or when you tap the sleep button. A show or music playing, even in a small picture-in-picture window or behind Watch, keeps it off, and the five minutes start over when the belt or the show stops. Hold that button for the corner burst. While it is up, the metrics bar and the bottom row are hidden. TIME keeps counting, and the belt is unchanged. Tap the screen to bring the Watch view back.
- While the bar is open, a column of quick buttons on the left has two sections that fold like an accordion. Tap a heading to open it, which folds the other; tap it again and only the two headings remain. With the belt stopped, the column shows only on Watch and its buttons are greyed: a tap reminds you to start the belt with the speed knob. Once the belt is moving, the buttons light up and the column shows over a show too.
  - **PACE** offers 6:00, 7:00, 8:00, 9:00, 10:00, and 11:00 a mile (10.0, 8.6, 7.5, 6.7, 6.0, and 5.5 mph). A tap eases the belt to that speed, 0.5 mph every half second, the same rate as a stop.
  - **INCLINE** offers 10, 8, 6, 4, 2, and 0%. A tap moves the deck there 0.5% at a time, waiting for the deck to catch up before each step, like turning the incline knob one click at a time.
  - Neither one ever starts a stopped belt. Turning a knob, pressing stop, or pulling the safety key ends the easing at once, and the belt does what you or the key told it.
  - Not yet tried on a moving belt. Walk on it, tap 8:00, then open INCLINE and tap 4%. Confirm each one moves and that a knob turn stops it before you rely on it.
- Leave a few hundred megabytes free on `/data`. Filling the tablet makes installs fail.

## Google Play services

The Tread does not ship with Google Play services. On that machine, Play services, Google Services Framework, and the Play Store were sideloaded as ordinary apps. They expect to be system apps, and without the system permissions they crash. The worst case is Play services installed but not running. The main Play services process crashed at boot, the system kept treating it as alive, and any app that asked it for something waited on a process that was gone. HBO Max showed "isn't responding," Disney+ spun forever, and Peacock never got past its load screen. Apple TV, Netflix, and Prime Video do not depend on Play services and worked throughout.

Three adb settings fixed it on that machine. They need no root, they leave the system partition alone, and they survive a reboot:

```bash
adb shell pm grant com.google.android.gms android.permission.INTERACT_ACROSS_USERS
adb shell pm disable-user --user 0 com.google.android.gsf
adb shell pm disable-user --user 0 com.android.vending
```

- The grant lets the main Play services process start. `INTERACT_ACROSS_USERS` is the only permission it crashed on that adb is allowed to grant.
- Google Services Framework and the Play Store crash-loop on `MANAGE_USERS`, which adb cannot grant, and they made Play services hang. Every streaming app on that tablet except Netflix, which Peloton installed, was installed over adb, so nothing needs the Play Store. Today the Play Store isn't on the Tread at all.
- Play services stays on. YouTube quits at launch without it, and Peacock sends you to Settings to turn it back on.
- The Play Store has to stay on the Tread, switched off. YouTube and Peacock check that it is there and fail when it isn't. On Dec 24, 2026 it had gone missing, and both had stopped working. It went back on the same day, switched off, after Prime Video was removed to make room, and both open again.

After this, Disney+, HBO Max, Peacock, YouTube, Apple TV, Netflix, and Prime Video all open. Play services' location module still crashes in the background every few seconds, more often while Apple TV is open, because it needs `LOCATION_HARDWARE`. Only a system install can grant that. It has not caused a hang so far. If an app starts freezing at launch again, look there first.

To undo:

```bash
adb shell pm enable com.google.android.gsf
adb shell pm enable com.android.vending
adb shell pm revoke com.google.android.gms android.permission.INTERACT_ACROSS_USERS
```

## Paramount+, and making room for it

The tablet's data partition is about 4 GB, and with the apps above it was down to 407 MB free. Installs start failing when it gets that tight, so something had to go first.

**Lanebreak came off.** Lanebreak is Peloton's running game (package `com.onepeloton.odyssey`). It took about 219 MB, had never been opened on that machine, and is not part of the belt controller. Removing it freed about 250 MB. A copy of the APK was saved first, so it can go back on with `adb install`.

**Prime Video came off too (Dec 24, 2026).** You picked it to make room for the Play Store. It wasn't signed in on the Tread. A copy is saved in `peloton-tread-backup` in your Downloads, so it can go back on. Removing it freed less than expected, and with the Play Store back the Tread has about 450 MB free. That's below the 500 MB the setup steps ask for, so check before installing anything else. Apple TV, which isn't signed in, is the next candidate. You chose to leave it at that for now.

![Paramount+ on the Watch grid, next to Peacock and Prime Video](images/Peloton_Watch_Paramount.png)

**Paramount+ went on.** Paramount+ was installed from APKMirror. Every piece of the bundle was checked first and was signed by CBS Interactive.

| | |
|---|---|
| Package | `com.cbs.app` (the phone and tablet app) |
| Version | 17.6.0 (versionCode 420001075), updated from 17.3.0 on Dec 24, 2026 |
| Bundle | APKMirror "universal, 160–640dpi, Android 7.0+" |
| Pieces installed | base, `arm64_v8a`, `mdpi`, `xxhdpi` |
| Signer certificate SHA-256 | `a7520085336e50053de6b8b92e5ab89b6f62b5c22653e5684870586d02fb014e` |
| Space used | about 90 MB for 17.3.0, and about 36 MB more after the update to 17.6.0 |

It opens in about a second to the Paramount+ welcome screen, and Sign in offers email and password or a TV provider. The metrics bar stays on top. Unlike HBO Max and Peacock, it did not hang waiting on Play services. Playback has not been tested yet, because that needs a signed-in account. Afterward there was 574 MB free.

**Paramount+ updated to 17.6.0 (Dec 24, 2026).** 17.3.0 started opening to a screen that insisted on an update, and its Download button needs the Play Store, which is off on the Tread. The 17.6.0 bundle came from APKMirror the same way, and every piece was signed by CBS with the same certificate, so it went on as an update and the sign-in stayed. It opens to Who's Watching, and a trailer plays. The update screen comes from the app itself, so nothing on the tablet can switch it off. When it comes back, the newest bundle goes on the same way. Nothing updates the apps in the background, either: the Play Store isn't on the Tread, and the streaming apps were put on over USB. The exception is Netflix, which Peloton installed and may update.

The player has pause, rewind and forward buttons, and a scrub bar along the bottom, but on the Tread it ignores every tap: the controls never come up, and Skip Intro does nothing. It ignores remote-style keys too. That was true on 17.3.0 as well. The metrics bar doesn't look like the cause, though that hasn't been tested by hiding it. The likeliest cause is a layer Paramount+ puts on top of its player for promos (upgrade offers, payment notices), holding a promo that never appears on the Tread. That layer belongs to Paramount+, so nothing outside the app can remove it. The bar's pause button doesn't pause Paramount+ either, because the app doesn't accept media keys. If the controls ever work, the scrub bar sits where the open metrics bar is, so it can only be reached with the bar minimized.

Use the phone and tablet app. The other Paramount+ package, `com.cbs.ott`, is for Android TV and requires a TV feature the Tread does not have.

![Paramount+ sign-in screen on the Tread](images/Peloton_Paramount_SignIn.png)

## Put it back

```bash
app/revert.sh
adb reboot
```

That re-enables the Peloton UI packages and restores the Home screen that was in place before the first apply. Reboot once. The Watch app is still installed until you remove it:

```bash
adb uninstall com.treadcover
```

Uninstalling also deletes the PIN the app stored. Nothing in this repo contains that PIN.

## Read this before you use it

This is experimental software. It is published so it can be read and, if you choose, tried on equipment you own. There is no warranty of any kind. It might not work on your Tread. It might leave the screen in a state you have to undo with `app/revert.sh`. It can affect warranty coverage and Peloton's willingness to support or reactivate the machine. You use it at your own risk. The author is not responsible for damage, injury, a lost warranty, or a dispute with Peloton or anyone else.

This is not legal advice. Peloton's "Try a workout or Just Run" button is their feature. It is not a ruling about your contract. Your purchase terms, your membership terms, and the law where you live are yours to check. Nothing here tells you to break a law or a contract.

This project is not affiliated with, endorsed by, or supported by Peloton Interactive, Inc. "Peloton" is their trademark. This repository does not contain Peloton's software, Peloton's firmware, or a copy of their operating system.

The same caution the Bike projects use applies here, with one difference. Those projects often replace the operating system. This one does not. It is an app, a home-screen setting, and three disabled user-interface packages, all reversible. That difference does not make it safe, legal for you, or supported. Treat it as an experiment. If you are unsure, do not run it.

## Easter Egg Fun

There's an Easter egg in the sleep screensaver that is inspired by The Office.

You know the episode... everyone stops work, waiting for the screensaver logo to hit the corner because they don't know what to expect.

![The Peloton mark hits a corner, bursts, and starts again](downloads/the_office.gif)
