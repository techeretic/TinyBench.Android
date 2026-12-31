# TinyBench for Android: working notes

Read `README.md` first. Rules that are easy to miss:

- **iOS is the reference** for design, words and behaviour. Use Android's own way for back, pickers, sharing and permissions,
  and write each difference down in `docs/PARITY.md`.
- **No permissions, no networking, no analytics.** `scripts/check-permissions.ps1` must pass.
- **Models people download** are in `core/Model.kt`, and never in the app or in git. The browser gets them, `ModelShelf` checks and keeps them,
  and `ToolJob.missing` says what a tool still needs. `scripts/get-models.ps1` gets them for the tests, into `build/models`.
- **Don't edit `generated/`, `tool_*.xml` or the fonts.** Run `scripts/sync.ps1 -Ios <checkout> -Site <checkout>`. `scripts/source.json`
  says which commits they came from.
- **A new tool that takes files** is a case in `ToolKind`, its options in `ToolOptions` and `Options`, and its work in `ToolJob.pdfs` or `ToolJob.photo`. Never show
  a tool that isn't built.
- **A new tool that takes typed text or numbers** is a `Desk` in `desk/`: it names its fields and makes its result, and `DeskScreen` draws the rest.
  Its answers live in `DeskJob`. `make` runs again after every letter, so it must be quick, and call `work.goOn()` in long loops.
  A field for a link, code or anything that must stay as typed gets `isExact`, or the keyboard changes its capitals.
- **A tool is done** when its logic has tests, lint passes, and someone has used it in the emulator, in light and dark, with a
  good file and a bad one. Then update `docs/PARITY.md`.
- **Photos come in through `rememberPickers` and `PhotoSources`,** so every tool also has the gallery. `Gallery` stores nothing: it is the access Android keeps.
- **State that must survive turning the phone** goes in `ToolJob` or `AppModel`, not in `remember`.
- **Words:** plain and short, sentence case, in `strings.xml`. Errors say what to do next.
  Never mention the website in the app: people only see an app, and nothing in it goes online. The one exception is the privacy policy in Settings, which Google Play asks for.
- **Every new or changed text needs all five languages:** `values`, `-es`, `-pt` (Brazilian), `-fr` and `-de`. Lint and `TranslationsTest` fail without them.
  Tone and words are in the website's `docs/languages`. Whole sentences only, never glued from parts. What `core` says goes through `Say`, in English, and is in `Terms`.
  `LanguagesTest` opens every tool in each language and finds words that don't fit.
- **What the app keeps** between two uses is listed in `promise_copies` and `store/privacy.md`. Change both when a tool starts or stops keeping something.
- **Look:** square corners, 2dp ink rules, category colour for identity only.
- **Test files are made in code.** Never commit a real document or photo.
- **PdfBox stays in `core/`** so it can be replaced. `docs/PDF.md` says why it was chosen and what is weak.
- **Ask before adding a library,** and check its license.

Good to know:

- `compileSdk` is 36, so AndroidX versions that need a newer one can't be used. That is why some aren't the latest.
- If the build says a resource that exists isn't found, the build cache can hold a bad result. Try `--no-build-cache` once.
- If Gradle can't "establish loopback connection", Java dislikes a short `TEMP` path. `scripts/env.ps1` works around it.
- App tests need `StandardTestDispatcher()` in their rule. Without it, Compose's test rule goes on in background threads, and layout
  now and then crashes with "performMeasureAndLayout called during measure layout".
