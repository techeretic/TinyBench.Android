# Contributing to TinyBench for Android

Thanks for helping. For anything larger than a small fix, open an issue first and ask. It saves you work.

## Ground rules

1. **Nothing leaves the phone.** No permissions, no network, no analytics. `scripts/check-permissions.ps1` must pass.
2. **Ask before adding a library.** Say what it is for, its license and its size.
3. **Never commit a real document or photo.** Tests make their own files.
4. **Every text is in all five languages.** Lint and the tests fail if one is missing.
5. **Don't edit generated files by hand:** `generated/`, `tool_*.xml` and the fonts. They come from the website and the iOS app.

`CLAUDE.md` has the longer notes on how the code is put together. They are written for an AI agent, and are just as useful for people.

## Set up and check

[README.md](README.md#-run-it) says what to install. The scripts are for PowerShell on Windows; the Gradle commands work anywhere. Before you open a pull request:

```powershell
.\gradlew.bat assembleDebug testDebugUnitTest lintDebug
powershell -File scripts\check-permissions.ps1
```

`scripts\check.ps1` also runs the tests on emulators. Pull requests have no automatic checks yet, so say what you ran and on which Android version.

Keep a pull request to one tool or one change.

## Translations

The translations are by AI, and corrections from people who speak the language are very welcome. The texts are in `app/src/main/res/values-es`, `-pt`, `-fr` and `-de`.

## Security problems

Don't open an issue. Follow [SECURITY.md](.github/SECURITY.md).

## License of your contribution

TinyBench for Android is under the [Functional Source License, Version 1.1, ALv2 Future License](LICENSE.md). By opening a pull request, you agree that your contribution is licensed under those same terms, including its change to Apache 2.0 two years after release. You keep the copyright to what you wrote, and there's no separate agreement to sign.
