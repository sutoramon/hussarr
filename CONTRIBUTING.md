# Contributing to Hussarr

For help testing the app, use the [beta contact](https://hussarr.app/#get).
For security reports use the [private contact](SECURITY.md). Follow the [community guidelines](CODE_OF_CONDUCT.md).

## Before writing code

Reproduce the problem with **Try the demo** or a disposable test server. Note the app, Android and server versions.
For a new integration, describe the task, API version, minimum permissions and whether it changes server data.
Remove tokens, server names, personal media and document metadata from reports and screenshots.

## Build and test

Install JDK 17 or later and Android SDK platform 36. Set ANDROID_HOME or configure sdk.dir in local.properties.
Use the checked-in wrapper from the repository root.

```sh
./gradlew testDebugUnitTest assembleDebug
./gradlew lintDebug assembleRelease
```

Debug installs as `app.arr360.debug` alongside `app.hussarr`. A local release build without signing credentials is for verification only.
Keep keys and keystore.properties out of Git. The manual Play workflow is for maintainers.

## Where changes belong

Under `app/src/main/java/app/hussarr/`:

- Put service API calls in `net/`, persisted settings in `data/` and sample replies in `demo/`.
- Keep screens and view models in `ui/`, background checks in `background/` and widgets in `widget/`.
- Put regression tests in `app/src/test/java/app/hussarr/`. Use FakeServer for client tests. Exercise denied access,
  missing fields and network failure. Check destructive actions against disposable data only.

For a translation, copy `app/src/main/res/values/strings.xml` to the appropriate locale directory.
Preserve format arguments and plurals. Register the language in `data/AppSettings.kt` and check the language picker.

## Pull request

Explain the user-visible change, how to reproduce it and which checks you ran. Include redacted screenshots for UI changes.
Test with a small screen, both themes and the affected language. For releases, follow [the checklist](ROADMAP.md).
Update both READMEs when changing service support. Their service lists feed the [website](site/README.md).
