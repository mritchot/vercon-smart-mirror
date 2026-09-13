# SMART-MIRROR

An Android launcher for the Vercon intercom mirror in my rented apartment: clock, weather, two calendars, and a lobby intercom that still works.

The app replaces the mirror's stock launcher without flashing anything. Two shell commands put it in place and two take it out.

Last update: 13/09/26

Read the story in [fun things with my smart mirror](https://ritchot.me/writing/fun-things-with-my-smart-mirror/).

## THE HARDWARE

The mirror is a [Vercon Smart Intercom Mirror](https://verconsmartmirror.com/product/smart-intercom-mirror/): a Rockchip RK3568 board running Android 11, a 1920 by 1080 panel behind two-way glass, a USB touch panel, two LED strips behind the glass, a speaker, and a microphone. The building's intercom app is sideloaded beside the launcher and takes over the glass when the lobby calls.

Most of the app runs on any Android 11 or later device with a landscape 1080p screen. Three parts are specific to this unit: the lamp, which writes two PWM channels the firmware leaves open; the launcher swap, which names the Vercon packages; and the intercom watcher, which names the building's app.

## WHAT IT SHOWS

The left column holds the clock with seconds, the date, the weather from [Open-Meteo](https://open-meteo.com/), and today's and tomorrow's events. The right half stays empty for the intercom's call screen. After the configured evening hour everything turns deep red.

A tap on the events opens the next fourteen days, seven per page. A tap on a day opens that day in full. A swipe on the main screen cycles through the cities in `Weather.kt`; the clock, date, and weather follow.

Two calendars feed the display, `PERSONAL` and `WORK`, from any iCal address. The work calendar hides itself on a weekly schedule and during a holiday.

## INSTALLATION

Everything below goes over ADB with wireless debugging, which Android 11 offers under Developer options. The app runs debug-signed; there is no release signing.

### Build

Needs JDK 17 and the Android SDK with platform 34.

```
./gradlew :app:assembleDebug
```

The APK lands in `app/build/outputs/apk/debug/`.

### Pair and install

On the mirror, tap the build number seven times, open Developer options, turn on Wireless debugging, and choose *Pair device with pairing code*. Leave that dialog open until the pairing completes.

```
adb pair <ip>:<pairing-port>
adb connect <ip>:<connect-port>
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Wireless debugging switches itself off after a reboot and the pairing is forgotten. Each new session after a reboot needs a fresh code.

### Feeds and presence

The calendar addresses and the phone's address are never typed on the glass. They go in once over a broadcast that only the ADB shell can send:

```
adb shell am broadcast -a me.ritchot.mirror.SET_FEEDS -n me.ritchot.mirror/.FeedsReceiver \
  --es personal <https-url> --es work <https-url> --es phone <ip>
```

Feed addresses must start with `https://`. The phone address is the reserved LAN address of the iPhone the presence check looks for. An empty value clears any of the three. The app stores them in its private preferences and never logs them.

### Grants

Five one-time grants, each from the shell. They survive reboots.

```
adb shell appops set me.ritchot.mirror WRITE_SETTINGS allow
adb shell appops set me.ritchot.mirror GET_USAGE_STATS allow
adb shell appops set me.ritchot.mirror SYSTEM_ALERT_WINDOW allow
adb shell pm grant me.ritchot.mirror android.permission.RECORD_AUDIO
adb shell dumpsys deviceidle whitelist +me.ritchot.mirror
```

`WRITE_SETTINGS` lets the app switch the display off at the sleep step. `GET_USAGE_STATS` lets the intercom watcher see which app is in front. `SYSTEM_ALERT_WINDOW` lets the watcher bring the mirror back and draws the hot spot. `RECORD_AUDIO` is for the microphone test on the config panel. The Doze whitelist keeps the network open while the display is dark.

The `GRANTS` row on the config panel reports the first, second, and fourth as `SLEEP`, `WATCHER`, and `MIC`.

### Make it the launcher

```
adb shell cmd package set-home-activity me.ritchot.mirror/.MainActivity
```

On the Vercon unit, also disable the stock launcher and the two update services, or an update restores the stock launcher:

```
adb shell pm disable-user --user 0 com.vercon.keuimirror
adb shell pm disable-user --user 0 com.abupdate.fota_demo_iot
adb shell pm disable-user --user 0 android.rockchip.update.service
```

### Revert

```
adb shell pm enable com.vercon.keuimirror
adb shell pm enable com.abupdate.fota_demo_iot
adb shell pm enable android.rockchip.update.service
adb shell cmd package set-home-activity com.vercon.keuimirror/.MainActivity
adb shell input keyevent KEYCODE_HOME
adb shell pm uninstall me.ritchot.mirror
```

Uninstalling removes the app-ops and the permission with it. The Doze whitelist entry comes out with `dumpsys deviceidle whitelist -me.ritchot.mirror`. The app restores the system screen timeout it found whenever it wakes; if it is removed while the display is dark, set the timeout back by hand in Settings.

## CONFIGURATION

The config panel opens from `CONFIG · 設定` at the bottom right of the fourteen-day view. Every control is a stepper or a toggle, and every change saves as it is made. Below is the reference for every row.

**WORK CALENDAR HIDDEN · 仕事カレンダー非表示**

`FROM` and `UNTIL` set the weekly window in which work events are hidden. Each row steps the day and the time, in half hours. The default is Friday 16:00 to Sunday 19:00.

**HOLIDAY · 休暇**

`UNTIL` hides the work calendar through the day before the date shown. The steppers move the date by a day, `+7` by a week, and `OFF` clears it.

**MAIN SCREEN · メイン画面**

One toggle per city other than home, which is always shown. `HOME IN` is how long a swiped-to city stays before the screen returns home, from 15 seconds to 5 minutes; `STAYS` leaves it. `SECONDS` shows or hides the seconds beside the clock.

**FEEDS · カレンダー**

The state of each feed: event count and the time of the last good fetch, or the error and the last good fetch before it.

**SYSTEM · システム**

`GRANTS` reports the three grants named above. The two lines under it list the gestures the glass does not otherwise show.

**NIGHT RED · 夜間モード**

`FROM` and `UNTIL` set the hours in which the palette turns red, in quarter hours. `PANEL` is the display brightness while awake in those hours.

**DISPLAY · 画面**

`DIM` and `SLEEP` are minutes without a touch before the panel dims and before it switches off. `NEVER` disables either.

**DIMMED TO · 減光**

`DAY` and `NIGHT` are the brightness the panel dims to, in each palette. Below ten percent the steps are single points.

**SOUND · 音**

`VOLUME` sets the media, ring, call, and notification streams together, in tenths; `MUTE` at zero. `MIC` is the system microphone mute, applied to every app; with the intercom this decides whether a caller hears the room. `TEST · 音声` plays a one-second tone, then reports the peak level heard through the microphone and through the call source.

**PRESENCE · 在宅 · GUEST LOCK**

`USER` shows whether the phone answered and when it was last seen. `PRESENCE` turns the check on and off. `AWAY IN` is how many minutes without an answer count as away; the calendar then leaves the glass until the phone is back. `LOCK` enables the guest lock: a hold of 1.5 seconds anywhere hides the calendar, and a corner pattern set in `MirrorScreen.kt` brings it back.

**BACK TO THE MIRROR · 戻る**

`INTERCOM` is how long after a call goes quiet the mirror comes back in front of the intercom app's screen; `OFF` leaves that to the hot spot. `SETTINGS` does the same for Android Settings, in minutes. `TOP EDGE` is how long a hold on the top edge of the glass takes to open the hot spot's strip while another app is in front; `OFF` removes the spot.

**LAMP · 照明**

`LAMP` switches the light behind the glass. `LEVEL` is its brightness and `WARMTH` its mix from the white strip to the warm one. `TAP` enables the triple-tap on the right side of the glass that toggles it.

**The bottom line**

`REFRESH · 更新` fetches both feeds now. `INTERCOM · インターホン` opens the building's app. `SETTINGS · 設定` opens Android Settings. `BACK · 戻る` returns to the fourteen-day view.

## GESTURES

| Gesture | Where | Does |
|---|---|---|
| Tap the events | Main screen | Opens the fourteen-day view |
| Tap `+N MORE` | Main screen | Opens the day with the overflow |
| Tap a day | Fourteen-day view | Opens that day |
| Swipe left or right | Main screen | Next or previous city |
| Swipe left or right | Fourteen-day view | The other seven days |
| Swipe left or right | Day view | Next or previous day |
| Tap the clock | Any view | Back to the view before |
| Hold 1.5 seconds | Anywhere | Guest lock, with `LOCK` on |
| Corner pattern | Main screen, locked | Unlock |
| Triple-tap | Right half of the glass | Lamp on or off, with `TAP` on |
| Thirteen quick taps on the clock | Main screen | Android Settings |
| Hold the top edge | While another app is in front | A strip with `HOME`, `INTERCOM`, `SETTINGS` |

Any touch wakes a dark panel. So does the phone coming home, and so does a lobby call.

## THE INTERCOM

The building's app draws its own full-screen call activity over the mirror when the lobby rings. The watcher wakes the display for it, and once no ring, voice, or recording has been heard for the `INTERCOM` interval it brings the mirror back. Android hides third-party overlays over its own Settings, so Settings comes back on the `SETTINGS` timer instead.

## SLEEP

Awake, the app holds the display on. At the sleep step it releases that hold and sets the system screen timeout to ten seconds, and Android switches the panel off. On wake it restores the hold and the timeout it found. The app re-asserts that on every start, so a process that died asleep cannot leave the mirror on a short timeout.

Without the `WRITE_SETTINGS` grant a black shroud stands in and the backlight stays on.

## DEVELOPMENT

Unit tests cover the calendar expansion and the config windows:

```
./gradlew :app:testDebugUnitTest
```

The debug build allows plain-HTTP feeds from `10.0.2.2` only, the emulator's alias for the host machine, so a local `python3 -m http.server` can serve test calendars to an AVD. A 1920 by 1080 AVD at 225 dpi matches the panel; one dp is one pixel in the layout.

## PRIVACY

The app talks to Open-Meteo, to the two calendar addresses, and to the phone's port on the local network. Nothing else, and nothing to me.

## AI DILIGENCE

I built this with AI assistance. The design started in Claude Design, and Anthropic's Claude wrote most of the code under my direction. I decided how it should behave, reviewed what went in, and tested it on the glass.

The app is provided as is, with no warranty. The whole of it is in this repository if you want to check any of the code yourself.

## LICENSE

MIT. See [LICENSE](LICENSE).
