# Daycompass Android Client

Android client for [Daycompass](https://github.com/Daycompass/Daycompass), a
self-hosted, open-source screen time backend for students.

**Status: first complete flow, not yet tested on a real device.** Pairing,
usage collection and sync are built and covered by unit tests, but nothing
has run on a phone or against a real server yet. There is no release build.
Missions are in place: the local copy, its sync, the bottom bar and the
Today, Focus, Plan, Log, Missions and weekly review screens. The Device tab
shows the account's screen time per day and category.

## What it does

1. **Pair** the device with your server: enter the server URL and a pairing
   code from the Daycompass dashboard by hand, or scan the dashboard's QR
   code (or open its pairing link) to fill both in automatically. Either
   way, a device name (prefilled with the device model) and an explicit
   confirmation of the server are needed before pairing happens — scanning
   or opening a link never pairs the device by itself. Camera access is
   asked for only when you tap "Scan QR code", and is entirely optional:
   typing the server and code always works, with or without a camera.
2. **Allow usage access** in the Android settings. The app explains first what
   is collected and what is not.
3. **Collect** which app is in the foreground and for how long, from the
   moment of pairing onwards. One entry per app session; this app and the
   launcher are left out. Collection runs hourly and works offline.
4. **Sync** the collected entries to your server whenever it is reachable:
   right away when the app is opened, hourly in the background, and with
   backoff after a failure. There is no Wi-Fi detection, so the home network,
   a VPN such as Tailscale and public servers all work. Offline entries stay
   on the device until the server has confirmed them.
5. **Check the local buffer** from the connected screen (the Device tab): a list of the
   entries still waiting to be sent (package name, collected time, duration).
   This reads only the device's own buffer — the app never reads events back
   from the server.
6. **Missions**: after pairing, a bottom bar switches between
   Today, Plan, Log, Missions and Device. Device holds the connected screen.
   The app keeps a copy of your
   account's missions, tasks, tracked time and weekly reviews on the device,
   so they can be edited offline, and syncs it both ways with your server —
   when the app is opened, hourly in the background, and a few seconds after
   an edit here. When two devices edit the same thing, the later edit wins,
   as on the dashboard.
7. **Today**, as on the dashboard: the day's tasks, added with one line (a
   title and a mission, or "Other" for none). Mark a task done, start and
   stop its timer, move it to tomorrow or up and down the list, take over
   the open tasks of earlier days, and filter by mission. Below: a timeline
   of the time tracked today, and the mission hours of today and of this
   week against the weekly goal. **Focus** shows only the task to work on
   now (the one whose timer runs, else the first open one), with its notes;
   once it is done the next one follows. All of it works offline and syncs
   like every other edit.
8. **Plan**, as on the dashboard: the backlog (tasks planned for no day) and
   one week from Monday to Sunday, with buttons for the week before and
   after. Add a task to any day or to the backlog, move it up and down its
   day, or to the end of another day of the week or of the backlog. Filter
   by mission and hide done tasks. There is no drag and drop: buttons and a
   menu do the moving.
9. **Log**, as on the dashboard: one week of tracked time, a timeline and a
   total per day, with buttons for the week before and after. Add time
   without a timer to a task of the backlog, of the week, or one tracked in
   it: how many minutes (1 to 1440), ending just now unless you pick an
   end. Tap an entry to correct its task, start and end, or to delete it;
   a running one can only be stopped first. Times are picked to the minute.
10. **Missions**, as on the dashboard: every mission, active ones first, with
    its time this week (against its weekly goal, if it has one) and in
    total. A new mission needs only a title; its colour starts as one no
    active mission uses. The weekly goal (in hours), a description, why it
    matters to you and a start and end date wait under "More details". Edit
    a mission or archive it (and back); archiving keeps its history. Above
    three active missions the screen suggests archiving some.
11. **Weekly review**, from the Missions tab, as on the dashboard: pick a
    week (buttons for the week before and after, or an earlier review), and
    see its mission hours, their share of all tracked time, the mission
    hours per day, each mission against its weekly goal, and the tasks done.
    Answer what went well, what went badly and why, and what changes next
    week, and set next week's goals. The first save of a week's review keeps
    the goals it had, so changing them later does not change how that week
    reads. **Share as Markdown** hands the week to the Android share sheet,
    and only after asking: the app you pick gets the week's hours, the
    titles of its missions and tasks, and your answers.
12. **Screen time**, from the Device tab, like the dashboard's overview:
    one day's total and its time per category, and a bar per day of its
    week; tap a bar or step a day back and forth. It counts every device of
    your account, as far as they have synced, and is read from your server
    when the screen opens or shows another week, never in the background.
    Per-app totals stay on the dashboard: the server hands a device only
    totals per day and category.

The connected screen always says in words when the device last synced, how
many entries are waiting, and whether the device clock is off.

## What is sent

Per app session: the app's package name (for example `org.mozilla.firefox`),
the start time and the duration, and the app's display name (for example
"Firefox") when it can be resolved on the device. The package name is always
the definitive identifier; the display name is only ever a label for the
dashboard. Nothing else: no website domains, no content, no location, no
categories, nothing from before pairing.

Missions: the missions, tasks, time entries and weekly reviews edited on
this device, exactly as the dashboard stores them (titles, notes, the
review's answers, dates and times). The app also receives the account's
missions data from the server and stores it on the device. It is never
logged and, like all app data, excluded from backups. A deletion is sent as
a marker (a tombstone) that keeps only ids, numbers and times, never text.

Screen time: to show it, the app sends your server only the time range of
the week on screen and gets back a total per day and category name. It is
kept in memory while the screen is open and never stored on the device.

## Known limitations

- Days and weeks of missions (a task's day, a review's week) follow the
  phone's time zone, with ISO weeks from Monday to Sunday. The server uses
  the account's time zone, which a device cannot read; if the two differ,
  a task planned close to midnight can land on a different day than on the
  dashboard.
- Screen time days follow the account's time zone. The app places them on
  this phone's dates, which is right as long as the two zones are less than
  12 hours apart.
- Today has no screen time row under the timeline and no distraction per
  entry: the server hands a device only totals per day and category. It
  also shows no review-day reminder: the review day is an account setting
  a device cannot read. Log, for the same reason, shows no focus time per
  entry, and the weekly review no distraction time.
- Missions has no North Star: it is an account setting a device can neither
  read nor change. Set it on the dashboard.

## Principles

- No Google Play Services, no Firebase, no analytics, no crash reporting, no
  telemetry.
- The only network destination is the Daycompass server you configure
  yourself, over HTTPS. Only certificates trusted by the system are
  accepted; cleartext traffic is disabled, including for QR/link pairing: a
  pairing link pointing at an `http://` server is refused.
- QR scanning is done fully on-device (no cloud or Play Services barcode
  API); scanning or opening a pairing link never sends anything anywhere by
  itself, and never pairs without an explicit confirmation step.
- The device token is encrypted with an Android Keystore key and excluded
  from backups, like all other app data.
- Dependencies are free and open source (F-Droid friendly).

## Requirements

- Android 8.0 (API 26) or newer.
- A Daycompass server reachable over HTTPS with a certificate the device
  trusts (for example from Let's Encrypt). Self-signed certificates and
  user-installed CAs are not accepted.
- For the screen time screen, a server that has `GET /api/v1/device/stats`
  (Daycompass/Daycompass#110). An older server makes that screen show an
  error; everything else works.

## Backend

The API this client talks to is documented in the backend repository:
`docs/wire-format.md` (normative) and `docs/openapi-wire-v1.json`.

## License

[AGPL-3.0-only](LICENSE). Bundled fonts: Fredoka and Nunito (SIL Open Font
License 1.1). Icon: Phosphor Icons (MIT). The license texts ship in the app
under `assets/licenses/`.

## Development

Requirements: JDK 21 and an Android SDK (set `sdk.dir` in `local.properties`).

```
./gradlew ktlintCheck detekt lint testDebugUnitTest assembleDebug
```

See `CLAUDE.md` for conventions and for how to regenerate
`gradle/verification-metadata.xml` after changing dependencies.
