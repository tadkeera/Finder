# FINDER — Known Limitations (honest list)

1. **Legacy binary Office (.doc/.xls/.ppt)** — extracted via Apache POI; odd or
   corrupted files may yield no text (they remain name-indexed). POI pulls a
   larger dependency footprint than the OOXML path.
2. **Scanned PDF OCR** — only the first 3 pages are OCR'd as a fallback; large
   scanned books should be processed in a dedicated batch job (roadmap).
3. **Semantic search** is a local TF-IDF vector space (lexical-semantic). Truly
   semantic retrieval (embeddings) is roadmap: TFLite embedding model or opt-in
   online service. Current approach needs shared vocabulary between query and
   document (helped a lot by Arabic normalization + synonyms on the roadmap).
4. **Android/data & Android/obb** of other apps cannot be indexed (platform
   policy, not a bug). The UI explains this.
5. **RAR/7z archives** — only the outer file is indexed (ZIP entry names are
   indexed; full archive browsing is roadmap).
6. **OCR** uses Tesseract 5 (Arabic + English) — handwriting and complex layouts have lower accuracy than cloud OCR; other scripts (Chinese etc.) are not bundled.
7. **Similar-image detection** loads images sampled-down for dHash; exotic
   formats (HEIC on old devices) may fail decoding and are skipped.
8. **Release APK is debug-signed** in this repository so `assembleRelease`
   produces an installable artifact. For Play Store upload you must configure
   your own keystore (`keystore.properties` — see README).
9. **Instrumentation/UI tests** are not yet implemented (unit tests cover the
   engine math). The QA checklist in `TESTING.md` is the current manual gate.
10. **APK build** requires Android Studio (or a local Android SDK + JDK 17);
   this repository ships full source, not a prebuilt binary.
