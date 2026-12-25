<img src="assets/icon.svg" width="64" height="64" alt="">

# Plain (working name)

A text-only Android home screen: a clock with a battery ring, your apps as words, and a
"How long?" before the ones that eat your time.

- **Private by construction.** No internet permission, no screen reading, no accounts.
- **Fast.** The app list is cached, so the first frame is complete. No polling anywhere.
- **Small.** Kotlin and Compose foundation only; no Material, no icons to load.

<p>
<img src="app/src/test/screenshots/home.png" width="200" alt="Home screen: a clock ring and app names as text">
<img src="app/src/test/screenshots/list.png" width="200" alt="App list with search and an A to Z strip">
<img src="app/src/test/screenshots/gestures.png" width="200" alt="Gesture settings">
<img src="app/src/test/screenshots/style-paper.png" width="200" alt="Paper theme with a serif font">
</p>

Early version: tested automatically, not yet on many real phones.

## Layout

| Path (under `app/src/main/java/app/plain`) | What it does |
|---|---|
| `core/` | Pure logic: search, ordering, time sessions, dates. No Android types in the decisions. |
| `data/` | The app list, preferences, crash-safe JSON files |
| `ui/` | All screens |
| `service/PlainService.kt` | Accessibility service: which app is in front, and lock screen |
| `PauseActivity.kt` | "How long?" / "Time's up" over an app opened from elsewhere |

## Commands

```sh
./gradlew :app:testDebugUnitTest       # all tests, no device needed
./gradlew :app:recordRoborazziDebug    # tests, and refresh app/src/test/screenshots
./gradlew :app:lintDebug
./gradlew :app:assembleRelease         # signed if keystore.properties exists
```

## Before a store release

- Choose the real name and `plain.applicationId` in `gradle.properties`. The id is permanent after the first upload.
- Back up the signing key named in `keystore.properties`. Neither is in git.
- Google Play asks for an accessibility declaration and a short video of the disclosure screen (`AccessPage`).

## License

Copyright © 2026 Diego S. ([@diegosg-dev](https://github.com/diegosg-dev)).

The source is public to read, but this is **not open source**. It is under the
[PolyForm Strict License 1.0.0](LICENSE.md). In short (the license itself is what counts):

- **You may** read it, and build and run it for yourself, for noncommercial purposes.
- **You may not** change it, build new work from it, redistribute it, publish it to an app store, or use it commercially.
- GitHub's terms let anyone view and fork a public repository on GitHub. A fork gives you no rights beyond those above.

For any other use, open an issue to ask for permission. Code contributions are not being accepted for now.

Not covered by this license: the fonts in `app/src/main/res/font` (SIL Open Font License, texts in
`app/src/main/assets/licenses`) and the Gradle wrapper (Apache License 2.0).
