<img src="assets/icon.svg" width="64" height="64" alt="">

# Plain (working name)

A text-only Android home screen that helps you use your phone on purpose: a clock, a battery
gauge, a vertical list of favourite apps, and a say in when apps and notifications may interrupt you.

- **All apps.** Swipe right to browse a single alphabetical list. Swipe up to search. Change either gesture in Settings → Gestures.
- **Bottom bar.** Tap today’s screen time for the app breakdown. Hold any shortcut to change it, or use Settings → Gestures → Bottom bar.
- **Time limits.** "How long?" before the apps that eat your time, and minutes a day for each of them.
- **Quiet deliveries.** Notifications can wait and arrive together. Calls, alarms, navigation and sign-in codes always get through.
- **Folders.** A few apps behind one word on home. They open as a small card.
- **Leaving is the easy part.** The bright button always closes; more time is small and dim.
- **Private by construction.** No internet permission, no screen reading, no accounts. The build fails if a library adds a permission.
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
