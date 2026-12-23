# iOS and Android side by side

Compared with TinyBench.iOS `6b3561a` (its README, `ToolKind` and screens), on 2026-12-21.

| Tool | iOS | Android | Notes |
|---|---|---|---|
| Image Compressor | Ready | **Ready** | WebP where iOS has HEIC and AVIF: Android can't write HEIC everywhere |
| EXIF Viewer & Remover | Ready | **Ready** | JPEG, PNG and WebP aren't compressed again. Other kinds become JPEG or PNG, also HEIC, which iOS keeps. Also says when a file hides more than it can list. Captions in IPTC count as that |
| HEIC & RAW Converter | Ready | **Ready** | To JPEG, PNG or WebP, where iOS has HEIC and AVIF. Which RAW files open differs per phone |
| Image to Text | Ready | **Ready** | Tesseract, in English, French, German and Spanish. iOS knows more languages, and keeps tables. More is in [an issue](https://github.com/techeretic/TinyBench.Android/issues/1) |
| Background Remover | Ready | **Ready** | A small model (U2-NetP), so rougher than iOS with groups and fine edges. A larger one is in [an issue](https://github.com/techeretic/TinyBench.Android/issues/1). Blue as the fourth background, where iOS has a color picker. ONNX Runtime stays at 1.28.0: later ones report usage and ask for internet permission |
| Images to PDF | Ready | **Ready** | No paper scanner yet |
| PDF to Images | Ready | **Ready** | |
| Merge PDF | Ready | **Ready** | Keeps bookmarks, which iOS drops |
| Split PDF | Ready | **Ready** | |
| Rotate PDF | Ready | **Ready** | |
| Organize PDF Pages | Ready | **Ready** | When pages are left out, the copy loses tags for screen readers and attachments: they can lead to deleted pages |
| Add Page Numbers | Ready | **Ready** | |
| Watermark PDF | Ready | **Ready** | Black as the fourth color, where iOS has a color picker |
| Compress PDF | Ready | **Ready** | Pictures in CMYK stay as they are, as Android can't write those |
| Protect PDF | Ready | **Ready** | Before Android 15 the result can't be viewed in the app, as Android can't open it |
| Unlock PDF | Ready | **Ready** | Damaged files with a password aren't put together again |
| Redact PDF | Ready | **Ready** | Damaged files are repaired by PdfBox without saying so |
| Sign & Fill PDF | Ready | **Ready** | Damaged files are repaired by PdfBox without saying so. Handwriting is Android's own font. With permanent answers, empty fields that the file has no picture for lose their box |
| PDF to Text | Ready | **Ready** | Scans are read right away, where iOS asks first. Columns come in the order they were written, which iOS puts right |

## The app around the tools

| Part | Android | Notes |
|---|---|---|
| Three tabs, tool screen, results, viewer | Ready | |
| Home screen | Different | Three blocks that unfold (PDF, Images, Text), so all fit on one screen. iOS shows all tiles at once, in two groups. PDF to Text and Image to Text are in Text here, and yellow |
| Light and dark | Ready | |
| Share sheet | Ready | Opens the app itself, as Android apps do |
| Location of picked photos | Different | Android's photo picker takes it out before the app gets the photo. Files keeps it, and the tools say so |
| Names of picked photos | Different | Android's photo picker gives a number ("24.webp") and hides the real name. Files and sharing give the name |
| Reorder files | Different | Arrows in the row, where iOS drags |
| PDF reader | Ready | Scroll, zoom, all pages. Text can't be selected yet, and links don't open |
| Remove a file | Different | A button in the row, where iOS swipes |
| Use in another tool | Ready | |
| Scan paper | To do | Comes with the PDF tools |
| Tablet layout with two panes | Ready | From 700 dp wide, like iOS. Organize, Sign and Redact use the whole width instead of two panes |
| Drag and drop | Ready | Onto a tool. Tested with drags that start in the app itself, not yet by hand from another app |
| Large text | Mostly checked | Home, Files, Settings, Image Compressor, Merge, Organize, Sign and the PDF viewer at 200%. Not yet the other tools |
| TalkBack | Not checked | Buttons have names, but nobody has tried it yet |

## Phones

| Phone | Android | Tests | Notes |
|---|---|---|---|
| OPPO CPH2913 | 17 | 133 of 133, on 2026-12-22 | Without the two that resize the screen or use the clipboard. Found two problems that Android 16 doesn't show: boxes in Redact that were up to 2 pixels off, and letters that were lost when text the app wrote was copied, because of the phone's own font. Both are fixed |
| Samsung SM-S948U1 | 17 | 134 of 134, on 2026-12-22 | Without the same two. Two tests expected too much of its font and were changed: it has a symbol for U+E123, and it smooths letters a little differently. The app itself needed no fix |
