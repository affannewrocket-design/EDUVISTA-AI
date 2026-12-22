# EDUVISTA AI — Website edition

This ZIP preserves the original Native Android Kotlin/Jetpack Compose project unchanged and adds a separate `website/` folder.

## Host on InfinityFree
1. Create a free hosting account at https://infinityfree.com/
2. Open the hosting account's File Manager.
3. Open `htdocs`.
4. Upload `website/index.html`, `website/style.css`, and `website/app.js` into `htdocs` (not the whole Android project).
5. Open your domain.

The website uses PDF.js from a CDN, so visitors need an internet connection for PDF import. It reads selectable text from PDFs in the browser. Scanned/image-only PDFs need OCR and are not supported. Books and progress are stored in browser localStorage on the current device/browser; they are not synced to other devices. The web edition is a separate adaptation and does not modify the Android app.
