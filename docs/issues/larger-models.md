# Offer larger models as an optional download

Not on GitHub yet: this repo has no remote. Post it as an issue once it has one. It doesn't block Image to Text or Background Remover,
which ship with small models.

**Goal:** someone who wants better results can choose to download a larger model. The app stays small for everyone else.

**Candidates**

| Tool | Built in | Larger |
|---|---|---|
| Image to Text | Tesseract | PP-OCRv6 small, about 31 MB, Apache 2.0 |
| Background Remover | U2-NetP, about 5 MB | BiRefNet lite, about 115 MB, MIT |

More languages for Image to Text are 1 to 6 MB each. English, French, German and Spanish are built in.

**To decide**
- The app has no internet permission, and says that it sends nothing. Downloading in the app needs that permission. Choosing a model file
  that was downloaded in the browser doesn't.
- Where the files are hosted.

**Done when**
- The tool offers the model with its size, and only downloads it after a yes.
- The file is checked against a known SHA-256 before it is used.
- No connection, a full device, cancelling and a damaged file each leave the small model working.
- The model can be deleted in Settings, and the text about privacy is still true.
- Speed, memory and results are compared with the small model on a real phone.
- BiRefNet's licence is looked at again: its author allows commercial use, but some training photos were non-commercial.
