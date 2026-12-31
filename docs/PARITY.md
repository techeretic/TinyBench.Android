# iOS and Android side by side

Compared with TinyBench.iOS `0f4a61a` (its README, `ToolKind` and screens), on 2026-12-23.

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
| Word Counter | Ready | **Ready** | Android decides where words and sentences end, so a few languages can count a little differently |
| Case Converter | Ready | **Ready** | |
| Text Cleaner | Ready | **Ready** | "Also if only capitals differ" is hidden while duplicate lines stay |
| Find and Replace | Ready | **Ready** | The app has its own pattern reader, so patterns mean the same as on the website and slow ones can be stopped |
| Slug Generator | Ready | **Ready** | |
| Lorem Ipsum Generator | Ready | **Ready** | |
| Markdown Editor | Ready | **Ready** | The preview is under the text, where iOS has two tabs. A long one opens on a screen of its own. The website shows pictures: here, as on iOS, they are their description, as nothing is loaded |

## Every tool on the website

All 107 tools of TinyBench.Tools `b506e74`, on 2026-12-23: 86 ready, 0 to do, 21 that need a decision. None is known not to fit a phone.

### PDF

| Tool | Android | Why |
|---|---|---|
| Merge PDF | **Ready** |  |
| Split PDF | **Ready** |  |
| Rotate PDF | **Ready** |  |
| Organize PDF Pages | **Ready** |  |
| Add Page Numbers | **Ready** |  |
| Watermark PDF | **Ready** |  |
| Sign & Fill PDF | **Ready** |  |
| Redact PDF | **Ready** |  |
| Compress PDF | **Ready** |  |
| Protect PDF | **Ready** |  |
| Unlock PDF | **Ready** |  |
| Images to PDF | **Ready** |  |
| PDF to Images | **Ready** |  |
| PDF to Text | **Ready** |  |
| Make PDF Searchable | **Ready** | The languages are in the app: English, French, German and Spanish, where the site offers more as downloads. Several PDFs at once. A large page is read with fewer dots, and blank pages are named in the result |
| PDF Metadata Editor | **Ready** | "Remove all metadata" also clears what apps noted about single pages and pictures, which the website leaves. Dates that nobody changed keep their time zone |

### Images

| Tool | Android | Why |
|---|---|---|
| Image Compressor | **Ready** |  |
| EXIF Viewer & Remover | **Ready** |  |
| HEIC & RAW Converter | **Ready** |  |
| Image to Text (OCR) | **Ready** |  |
| Background Remover | **Ready** |  |
| Image Converter | **Ready** | Date, camera and location come along. Also opens HEIC and RAW itself, where the website sends you to HEIC & RAW Converter |
| Object Eraser | Needs a decision | Needs a new model, as a large or optional download |
| Portrait Blur | Needs a decision | Needs a new model, as a large or optional download |
| Blur Faces & Plates | **Ready** | The browser downloads the models, as the app has no internet, and people choose the file. Looks for faces by itself, without a button. Works by hand without a model. Leaves out “plates” that are larger than the part of the photo they were found in. Saves at the full size, where the website stops at 16 megapixels |
| Image Upscaler | **Ready** | The model is downloaded as for Blur Faces & Plates. Takes several images. Photos keep their date, camera and location. An image that is already 16 megapixels is refused, where the website makes it smaller |
| Photo Noise Remover | **Ready** | Only the website’s Classic mode. Its AI mode needs a model to be downloaded: see the decision list. Works and saves with 8 bits per color, and of camera RAW files uses the picture that the camera put in them |
| Fit This Upload | **Ready** | Takes several photos at once. Without the switch, no details are kept |
| Image Resizer | **Ready** | Date, camera and location come along, as in the app's other photo tools. The website leaves them out |
| Photo Editor | **Ready** | Android can’t save AVIF on every phone this app runs on, so that is left out. Photos keep their date, camera and location, which the website takes out unless asked |
| Collage Maker | **Ready** | Two fingers make a photo larger. Buttons and screen reader actions replace the website’s keys. A file that can’t be read is left out |
| Passport & ID Photo Maker | **Ready** | The model that finds the face is downloaded as for Blur Faces & Plates. The one that cuts out the person is in the app. The same seven documents and checks. Saves the photo and the sheet together |
| Add Text & Watermark to Images | **Ready** | Uses this phone’s own fonts. Two lines at most. Photos keep their date, camera and location, which the website takes out |
| Image Compare | **Ready** | Compares at up to 8.3 megapixels, as much as a 4K screen, to fit in memory. The website goes up to 16. Saves both pictures at once |
| Image Splitter | **Ready** | Splits several photos at once. Makes separate files instead of a ZIP, and at most 1000 frames. Names say “part 1” or “row 1, column 2” |
| Screenshot Beautifier | **Ready** | Choose a screenshot instead of pasting one. A tall screenshot counts as one from a phone, with 3 pixels to a point. A wide picture background isn’t kept for the next time |
| Crop & Rotate Image | **Ready** | Flipping mirrors what you see, also after turning. The website mirrors before it turns. Date, camera and location come along |
| Image Color Picker | **Ready** | Buttons move the point by one pixel. Photos over 4096 pixels are picked from a smaller copy, and the app says so |
| Favicon Generator | **Ready** | Emoji need no font of their own. Files are saved to a folder or shared one by one, not as a ZIP |

### Text

| Tool | Android | Why |
|---|---|---|
| Word Counter | **Ready** |  |
| Case Converter | **Ready** |  |
| Text Cleaner | **Ready** |  |
| Find and Replace | **Ready** |  |
| Slug Generator | **Ready** |  |
| Lorem Ipsum Generator | **Ready** |  |
| Markdown Editor | **Ready** |  |

### Utilities

| Tool | Android | Why |
|---|---|---|
| QR Code Generator | **Ready** | The picture keeps whole pixels for every module, so its size can be a little under what was asked |
| Unit Converter | **Ready** | Shows every unit of the measure at once. Reads numbers the way the phone writes them |
| Focus Timer | **Ready** | No alert while the app is closed: that needs a permission. Can keep the screen on while it runs |
| Date Calculator | **Ready** |  |
| Time Zone Converter | **Ready** | The cities are the ones Android knows by their time zone |
| Invoice Generator | **Ready** | Any script works in the PDF. Up to 100 items |
| Barcode Generator | **Ready** | The digits are in one line under the bars for every kind |

### Security

| Tool | Android | Why |
|---|---|---|
| Password Generator | **Ready** | The same words, characters and strength. A copied password is marked as secret, so Android doesn’t show it. |
| Find Personal Info | **Ready** | The same patterns, but not the model that finds names, places and organizations anywhere: that is a download (see the decision list). It says that names can be missed. Also looks in form fields, notes and links of a PDF. Pages without text are named, and it points to Make PDF Searchable for them. |
| Certificate Decoder | **Ready** | The same, with up to 25 certificates at once. No sample. |
| SSH Key Generator | **Ready** | The same formats, checked with ssh-keygen. Changing the kind or comment asks for a new key. Private keys can be saved and copied, not shared. |
| Hash Generator | **Ready** | The same. Large files are read bit by bit. |
| Encrypt / Decrypt | **Ready** | The same format, so each can open what the other made. Files up to 40 MB, as all of it has to be in memory. |
| TOTP / 2FA Codes | **Ready** | The same. Nothing is kept: it is for testing, not an authenticator app. |

### Design

| Tool | Android | Why |
|---|---|---|
| Color Converter | **Ready** | The same. Reads CSS colors with its own code, checked against Chrome, apart from wide color spaces such as display-p3. |
| Contrast Checker | **Ready** | The same. The ratio is cut off after two places, so a fail never looks like a pass. |
| SVG Optimizer | **Ready** | SVGO is a JavaScript library, so its main steps are written anew. Left out: moving attributes between groups and shapes, putting style sheets into elements, removing unknown attributes, paths outside of the drawing and reused paths. Files get a little less small, and where a style sheet, script or animation could depend on a part, it stays. |
| Gradient Generator | **Ready** | The same. |
| Palette Generator | **Ready** | The same. A tap on a scale opens its steps, as eleven next to each other are too small to tap. |
| Box Shadow Generator | **Ready** | The same. |

### Developer

| Tool | Android | Why |
|---|---|---|
| JSON Formatter | **Ready** | Says what is wrong in the app's own words, with line and column. A schema is checked in JSON Schema Validator, through Use in another tool |
| JSON Query | **Ready** | Lists the first 100 matches, where the website lists 500; the result has all. The examples are only offered with the sample |
| JSON Schema Validator & Generator | **Ready** | The line of a problem is given, but a tap doesn't jump to it. Passes the official tests of the three drafts |
| XML Formatter & XPath Tester | **Ready** | Has an XPath 1.0 reader of its own. Lists the first 100 matches, and marks them in the formatted document |
| Fake Data Generator | **Ready** | The same seed gives the website's data. One table and one field are open at a time. A reference stays when a table or field gets another name |
| Base64 Encode / Decode | **Ready** | Swap is **Replace text with result**, which also turns the direction. An image or another file in Base64 gets a message of its own |
| URL Encode / Decode | **Ready** | Swap is **Replace text with result**, which also turns the direction |
| JWT Decoder | **Ready** | As on the website, only signatures with a shared secret can be checked |
| Regex Tester | **Ready** | Patterns work as in JavaScript, with the app's own reader. It shows the text around one match, and Next match goes on. One that would take forever is stopped |
| Diff Checker | **Ready** | The changed text can be opened from a file, too. Long texts that are mostly the same have no limit |
| UUID Generator | **Ready** |  |
| CSV Viewer & Converter | **Ready** | A file can have up to 30 MB. The first 60 columns are shown, and the first 20 rows, with the rest behind View all. Copy is for texts of up to 2 MB, and Save for all |
| API Tester | Needs a decision | Needs internet, which the app promises not to have |
| Timestamp Converter | **Ready** | An empty field is now, and ticks, in place of two Now buttons |
| YAML ⇄ JSON | **Ready** | Swap is **Replace text with result**, which also turns the direction |
| SQL Formatter | **Ready** | Has a formatter of its own, so lines can break in other places than on the website |
| Cron Explainer | **Ready** | The sentence is written by the app itself, so its words differ from the website's |
| cURL Converter | **Ready** | Says so if the request has a password or key in it |
| HTML Entities | **Ready** | Swap is **Replace text with result**, which also turns the direction |
| JSON to TypeScript | **Ready** | A list of addresses gives the type Address, where the website writes Addresse |
| Subnet Calculator | **Ready** | Lists the first 100 parts, where the website lists 256, and always the one with the address |
| chmod Calculator | **Ready** | The file's name is quoted if the shell would misread it |
| Number Base Converter | **Ready** | One field and a choice of its base, where the website has a field for each base |

### Media

| Tool | Android | Why |
|---|---|---|
| Audio Trimmer | Needs a decision | May need a new library for sound and video |
| Noise Remover | Needs a decision | Needs a new model for voices, and work on sound |
| Voice Recorder | Needs a decision | Needs the microphone permission |
| Screen Recorder | Needs a decision | Needs a recording notice, and a service that keeps running |
| Compress Video | Needs a decision | May need a new library for sound and video |
| Trim & Cut Video | Needs a decision | May need a new library for sound and video |
| Convert Video | Needs a decision | May need a new library for sound and video |
| Extract Audio from Video | Needs a decision | May need a new library for sound and video |
| Video to GIF | Needs a decision | May need a new library for sound and video |

### AI

| Tool | Android | Why |
|---|---|---|
| Transcribe Audio & Video | Needs a decision | Needs a new model, as a large or optional download |
| Translate | Needs a decision | Needs a new model, as a large or optional download |
| Alt Text Generator | Needs a decision | Needs a new model, as a large or optional download |
| Token Counter | Needs a decision | Needs word lists of several MB for each tokenizer |
| Text to Speech | Needs a decision | Needs a new model, as a large or optional download |
| Summarize & Rewrite | Needs a decision | Needs a new model, as a large or optional download |
| Ask Your Documents | Needs a decision | Needs a new model, as a large or optional download |
| AI Chat | Needs a decision | Needs internet, which the app promises not to have |
| MCP Server Tester | Needs a decision | Needs internet, which the app promises not to have |

## The app around the tools

| Part | Android | Notes |
|---|---|---|
| Tabs, tool screen, results, viewer | Ready | Four tabs, with Gallery, where iOS has three |
| Gallery | Different | Not on iOS yet. Photos and folders someone chose, to look at and use in any tool that takes photos. Android remembers the access, so there are no copies and no permission |
| Home screen | Different | Three blocks that unfold (PDF, Images, Text), so all fit on one screen. iOS shows all tiles at once, in two groups. PDF to Text and Image to Text are in Text here, and yellow |
| Languages | Different | English, Spanish, Brazilian Portuguese, French and German, like the website. iOS is only in English. The choice is on Android's own page for the app, from Android 13 on. Names in code, sample data, "Untitled" and "document" as names of files, and the licenses stay in English. Find Personal Info only knows English words, and says so in other languages. Title Case and Slug Generator leave out small English words only |
| Privacy policy | Different | A row in Settings opens it in the browser, because Google Play wants it in the app. Not on iOS yet |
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
