<img src="assets/icon.svg" width="64" height="64" alt="">

# Plain (working name)

A text-only Android home screen that helps you use your phone on purpose: a clock, a battery
gauge, a vertical list of favourite apps, and a say in when apps and notifications may interrupt you.

- **All apps.** Swipe left for a single alphabetical list. Swipe up to search. Both bring up the keyboard; the list can do without. Settings → Gestures changes any of them, for example to Google Search or your browser. Swipe right does nothing until you give it something, such as an app.
- **Bottom bar.** Tap today’s screen time for the app breakdown. Hold any shortcut to change it, or use Settings → Gestures → Bottom bar.
- **Distracting apps.** One tap on a level sets it up for the usual time-wasters. *Light* is a 10 second pause, shown as a bar that runs out, then one time to say yes to. *Medium* adds up to 30 minutes per visit and an hour a day per app. *Strict* pauses for 20 seconds, allows 15 minutes per visit and 30 a day, and blocks the app for 30 minutes after each visit. *Custom* takes any numbers of your own, and an app can have a pause and a limit of its own. After a long session the next offer is about half as long. Off by default.
- **Time left.** While a chosen time runs, a thin line at the top of the app closes in on its middle. Custom can turn it off, or have the app close by itself at the end.
- **Block for…** Hold an app or a folder to shut it for an hour, four hours, a day or a week. Distracting apps → Block all for… does it for all of them at once. Unblocking takes a 30 second wait, or a day with “Wait a day to loosen limits”.
- **Calls get through.** While an app rings or has a call going on, nothing stands in front of it, even if it is blocked.
- **Daily limits.** Give any app a number of minutes a day. When time is up, five more take a pause that grows each time, or turn on “Block the app” in Distracting apps → Custom. With that on, a daily limit holds until tomorrow.
- **The week.** On Sundays one line under the clock says how the last seven days compare with the seven before. Tap it for the days and the apps that changed most.
- **Floating video.** Distracting apps → Custom leads to Android’s picture-in-picture switches. When time runs out in front of you, Plain leaves the app in a way that does not make its video float. With notification access it also pauses a video that was floating already, including one from a limited website, Shorts or Reels, and pauses it again if it is resumed. A player that ignores pause requests keeps going.
- **Blocked hours.** Chosen apps won’t open at certain times, such as at night or while you work. Three suggestions start with your distracting apps. Each set of hours can have a name.
- **Websites.** A website can have a pause, a limit and a block like an app. One that a browser installed as an app works without any further access: Plain knows its site from the app itself. For normal tabs, an optional switch lets Plain see the address bar of Chrome, Samsung Internet, Edge, Brave, Vivaldi, Opera and DuckDuckGo.
- **Short videos.** YouTube Shorts and Instagram Reels count as apps of their own, with their own limits, while the rest of YouTube and Instagram stays open.
- **Grouped notifications.** They can wait and arrive together, a few times a day. Calls, alarms, navigation and sign-in codes always get through.
- **Folders.** A few apps behind one word on home. They open as a small card.
- **Leaving is the easy part.** The bright button always closes; more time is small and dim.
- **Private by construction.** No internet permission, no accounts. Only two optional switches can look inside an app: one for short videos, in YouTube and Instagram alone, and one for websites, at the address bar of browsers alone. The build fails if a library adds a permission.
- **Fast and small.** The app list is cached, so the first frame is complete. No polling anywhere. Kotlin and Compose foundation only.

Runs on Android 8 and later, on phones, tablets and foldables, in English and Spanish.

<p>
<img src="app/src/test/screenshots/home.png" width="200" alt="Home screen: a stacked digital clock and a single column of app names">
<img src="app/src/test/screenshots/ask-again.png" width="200" alt="Asking how long, with time spent today and this week">
<img src="app/src/test/screenshots/today.png" width="200" alt="Time spent today and this week">
</p>

Early version: tested automatically, not yet on many real phones.

## Layout

| Path (under `app/src/main/java/app/plain`) | What it does |
|---|---|
| `core/` | Every decision, free of Android types: limits, which notifications wait, time spent, search |
| `data/` | The app list, preferences, crash-safe JSON files |
| `ui/` | All screens |
| `service/PlainService.kt` | Accessibility service: which app is in front, and lock screen |
| `service/ShortsService.kt` | A second, optional accessibility service: whether the short video player is open |
| `service/SiteService.kt` | A third, optional one: whether a limited website is in the address bar |
| `service/Calls.kt` | Whether an app is ringing or in a call, so that no limit covers it |
| `service/TimeLine.kt` | The line that shows how much time is left |
| `service/QuietService.kt` | Notification listener: holds notifications with Android's own snooze, so nothing is copied |
| `PauseActivity.kt` | "How long?" / "Time's up" over an app opened from elsewhere |

## Commands

```sh
./gradlew :app:testDebugUnitTest       # all tests, no device needed
./gradlew :app:recordRoborazziDebug    # tests, and refresh app/src/test/screenshots
./gradlew :app:lintDebug
./gradlew :app:assembleRelease         # signed if keystore.properties exists; also checks permissions
```

See [ROADMAP.md](ROADMAP.md) for what comes next.

## Before a store release

- Choose the real name and `plain.applicationId` in `gradle.properties`. The id is permanent after the first upload.
- Back up the signing key named in `keystore.properties`. Neither is in git.
- Google Play asks for an accessibility declaration and a short video of the disclosure screen (`AccessPage`).
  Texts for the store, the declaration and the privacy policy are in [`docs/`](docs).

## License

Copyright © 2026 Diego S. ([@diegosg-dev](https://github.com/diegosg-dev)).

The source is public to read, but this is **not open source**. It is under the
[PolyForm Strict License 1.0.0](LICENSE.md). In short (the license itself is what counts):

- **You may** read it, and build and run it for yourself, for noncommercial purposes.
- **You may not** change it, build new work from it, redistribute it, publish it to an app store, or use it commercially.
- GitHub's terms let anyone view and fork a public repository on GitHub. A fork gives you no rights beyond those above.

For any other use, open an issue to ask for permission. Code contributions are not being accepted for now.

Not covered by this license: the Figtree typeface ([SIL Open Font License 1.1](app/src/main/assets/licenses/figtree-OFL.txt)) and the Gradle wrapper (Apache License 2.0).
