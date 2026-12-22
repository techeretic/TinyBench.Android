# TinyBench for Android

TinyBench's tools as a native Android app: Kotlin and Jetpack Compose, no web views. It follows
[TinyBench for iOS](https://github.com/techeretic/TinyBench.iOS) in design, words and tools. [docs/PARITY.md](docs/PARITY.md)
lists what is built.

**0 bytes sent.** The app doesn't ask for the internet permission, so Android itself stops it from sending anything. It has
no analytics and no account, and asks for no other permissions. Tools work on copies in a private folder, which is deleted
when the job is over.

## Run it

Needs JDK 21 and the Android SDK (platform 36, build tools 36.1.0). Android 10 is the oldest version it runs on.

```powershell
. .\scripts\env.ps1                              # finds Java and the SDK, for this shell
.\gradlew.bat assembleDebug testDebugUnitTest lintDebug
$env:ANDROID_SERIAL = 'emulator-5554'            # so tests never run on a phone that is plugged in
.\gradlew.bat connectedDebugAndroidTest
powershell -File scripts\check-permissions.ps1
```

## Where things are

In `app/src/main/java/tools/tinybench/android`:

| Folder | What |
|---|---|
| `core/` | The tools' logic, with no screens |
| `job/` | One job from files to results (`ToolJob`), the list of tools (`ToolKind`), saving and sharing |
| `ui/` | The look (`Theme`), the three tabs (`Root`), a tool's screen and the viewer |
| `generated/` | Names, icons and colours from the iOS app, made by `scripts/sync-from-ios.ps1` |

## Size

Tesseract and ONNX Runtime have code for each kind of processor, so one APK for all of them is about 160 MB. Release the App Bundle
instead (`gradlew bundleRelease`): a phone then downloads only its own part, about 26 MB. Larger models are for later, see
[the issue about larger models](https://github.com/techeretic/TinyBench.Android/issues/1).
