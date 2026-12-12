# Ring Manager

Native Android app (Kotlin + Jetpack Compose) that switches the phone to **Silent** at a daily time and restores **Ring** at another daily time.

- Package: `com.ring.icc`
- Version: `1.0.5` (versionCode 6)
- minSdk 26 (Android 8.0), target/compile SDK 34
- No Firebase, no backend, no login, no internet permission.

Release APK: [`release/1.0.5/RingManager-1.0.5.apk`](release/1.0.5/RingManager-1.0.5.apk) · AAB: [`release/1.0.5/RingManager-1.0.5.aab`](release/1.0.5/RingManager-1.0.5.aab)

## Features

| # | Requirement | How it is done |
|---|---|---|
| 1 | Daily Silent time | "Silent start" row → Material 3 time picker |
| 2 | Daily Ring restore time | "Ring restore" row → time picker |
| 3 | One toggle | "Daily schedule" switch enables/disables both alarms |
| 4 | AlarmManager | `setExactAndAllowWhileIdle` (RTC_WAKEUP), rebooked for the next day each time it fires; falls back to `setAndAllowWhileIdle` if exact alarms are not allowed |
| 5 | Survives restart | `SystemEventReceiver` handles `BOOT_COMPLETED`, `QUICKBOOT_POWERON`, `MY_PACKAGE_REPLACED`, `TIME_SET`, `TIMEZONE_CHANGED`, exact-alarm permission change. It re-registers alarms and applies a change missed while the phone was off |
| 6 | DND access & permissions | `ACCESS_NOTIFICATION_POLICY` (Do Not Disturb access via Settings), `SCHEDULE_EXACT_ALARM` (Alarms & reminders on Android 12+), `RECEIVE_BOOT_COMPLETED`. Access is re-checked on every resume; Autostart hint on Xiaomi/Oppo/Vivo/Realme/OnePlus/Huawei |

Behaviour details:
- Windows crossing midnight work (e.g. Silent 22:00, Ring 07:00). Same Silent and Ring time is rejected.
- If the phone turns on Do Not Disturb together with Silent (some OEMs do), Ring restore turns that DND off again, but never a DND the user turned on themselves.
- Catch-up only happens when the phone is not already in the mode the schedule last set, so a manual Vibrate outside the window is not overridden.
- Turning the schedule off restores Ring if the schedule had silenced the phone.

## Project structure

```
app/src/main/java/com/ring/icc/
  MainActivity.kt                 edge-to-edge Compose host
  data/ScheduleStore.kt           SharedPreferences storage
  schedule/ScheduleMath.kt        pure time logic (DST-safe, midnight windows)
  schedule/RingerController.kt    AudioManager / NotificationManager changes
  schedule/AlarmScheduler.kt      AlarmManager registration + catch-up sync
  schedule/ScheduleAlarmReceiver.kt   fires at Silent/Ring time
  schedule/SystemEventReceiver.kt     boot / update / clock change recovery
  ui/Theme.kt                     design.md tokens, light + dark
  ui/RingManagerScreen.kt         single screen
app/src/test/...                  JUnit + Robolectric tests
```

## Design

Follows the supplied design.md (monochrome ChatGPT mobile system): canvas `#fcfcfc` / `#000000`, surface `#ffffff` / `#212121`, primary `#0d0d0d` / `#ffffff`, 1dp `#e8e8e8` borders, 16dp card radius, pill buttons 48dp tall, system sans-serif type scale, snackbar on `#212121`, semantic colours only for notices (always with icon + text). Responsive: content max width 600dp, scrolls in landscape, respects system bar insets, supports font scaling, TalkBack labels, headings and live status region.

## Build

Open the folder in Android Studio (Koala or newer, JDK 17) and run, or:

```
./gradlew assembleDebug
./gradlew testDebugUnitTest
./gradlew assembleRelease   # signs with keystore.properties if present, else the debug key
```

Release signing (`keystore.properties` in the project root, git-ignored):

```
storeFile=/path/to/ring-release.jks
storePassword=...
keyAlias=ringmanager
keyPassword=...
```

## Tests

Automated (`./gradlew testDebugUnitTest`):
- `ScheduleMathTest`: next trigger today/tomorrow, exact-minute edge, midnight windows, DST gap.
- `SchedulingRobolectricTest`: real ringer mode changes (Silent → Normal), no-access handling, two exact alarms at 10:00 and 16:45, receiver rebooks next day, boot restores alarms and catches up a missed Silent, no override when already in expected mode, inexact fallback.

Manual checks on a phone:
1. Install, tap the toggle, allow Do Not Disturb access, come back: schedule turns on.
2. Set Silent start 1–2 minutes ahead and Ring restore 1–2 minutes after that; lock the phone. The ringer switches to Silent, then back to Ring.
3. `adb shell dumpsys alarm | grep -A3 com.ring.icc` shows two pending alarms.
4. Set Silent a few minutes ahead, reboot the phone, unlock once: alarms are back (`dumpsys alarm`) and the mode changes on time. If the Silent time passed while the phone was off, Silent is applied after boot.
5. Doze: `adb shell dumpsys deviceidle force-idle` then wait for the time; the change still happens.
