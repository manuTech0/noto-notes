# Repository Guidelines

## Platform and Architecture

Build this project as a native Android app using pure Java, Android Views, and XML. Use minSdk 29 and the latest installed stable Android SDK for compileSdk and targetSdk, updating them to satisfy release requirements. Keep navigation and state in Activity, Fragment, and Android platform components. Avoid Compose and additional frameworks.

Use SQLiteOpenHelper for the database, SharedPreferences for preferences, and the Storage Access Framework (ACTION_OPEN_DOCUMENT and ACTION_CREATE_DOCUMENT) for user-selected files. Use Markwon for Markdown rendering and an internal parser and evaluator for calculation templates. Use AlarmManager and BroadcastReceiver for reminders as product requirements and Android restrictions allow.

## Performance and Release

Prioritize a release APK under 26 MB, low memory, CPU, battery and storage use, and comfortable, responsive UI interactions. Aim for responses within a few milliseconds where practical and measure on representative devices. Keep work off the main thread when it can block rendering. Enable R8 minification and resource shrinking for releases and use per-ABI APKs or an AAB when appropriate.

## Project Structure and Commands

The Android application is in `app/`. Java sources live in `app/src/main/java/`, XML resources in `app/src/main/res/`, and local JUnit tests in `app/src/test/java/`. Use JDK 17 or newer and install the SDK configured in `app/build.gradle`.

- `./gradlew assembleDebug` builds a debug APK.
- `./gradlew testDebugUnitTest` runs local JUnit tests.
- `./gradlew assembleRelease` builds a minimized release APK for signing.
- `./gradlew bundleRelease` builds a release AAB for signing.

## Device Installation

After each completed change, build the debug APK and install it on the connected Android device with `adb install -r app/build/outputs/apk/debug/app-debug.apk`. If no device is connected, report that installation is pending and install as soon as ADB detects it.

## Style and Tests

Use four spaces for indentation, lowercase package names, `UpperCamelCase` for types, and `lowerCamelCase` for methods and variables. Match packages to directories. Keep test dependencies in test configurations, mirror production packages in tests, and name test classes like `NoteParserTest`. Add regression coverage for observable bug fixes.

## Commits and Pull Requests

Use a short imperative commit subject. Explain the change and checks run in each pull request, link relevant issues, and include screenshots for visible UI changes.
