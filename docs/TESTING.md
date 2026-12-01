# FINDER — Testing & QA

## Automated unit tests (pure JVM, run with `./gradlew test`)

| Test | Covers |
|---|---|
| `TextNormalizerTest` | Arabic normalization (diacritics, أ/إ/آ, ى/ي, ة/ه), tokenization, Damerau–Levenshtein incl. transposition, early-exit bound, similarity symmetry |
| `NameMatcherTest` | Exact/prefix/substring/typo-tolerant scoring, unrelated-name floor, extension stripping |
| `TfIdfScorerTest` | IDF monotonicity, TF saturation, multi-term accumulation, multi-term-match dominance |
| `EngineUtilsTest` | SHA-256 known vectors, classifier (extension/MIME/Arabic+English domain keywords, media precedence) |

These cover the core matching/ranking math — the parts where silent regressions
would damage search quality.

## Manual QA checklist (device)

- [ ] First-run permissions flow (media permissions on 13+, legacy on ≤12)
- [ ] "Grant access" banner → MANAGE_EXTERNAL_STORAGE round trip
- [ ] Full scan over a large library (≥ 5 000 files): progress, cancellation, resume
- [ ] Incremental rescan is fast (skips unchanged files)
- [ ] Search: exact name, partial name, typo ("calibraton"), Arabic query with
      and without diacritics, phrase query, content-only query, category filter
- [ ] Snippet highlighting inside PDF/DOCX content
- [ ] OCR on an image containing Arabic text (device with GMS)
- [ ] Duplicates: create copies, verify group + system delete confirmation
- [ ] Rotation/dark mode/Arabic locale (RTL) rendering
- [ ] Battery: periodic work doesn't run while battery low

## Performance targets (measured on mid-range device)

- Indexing: ≥ 500 small files/min metadata-only; content parse bounded per file
- Search latency: < 300 ms typical on 50 K-file index (warm DB)
- Memory: no whole-document loads > 2 MB; bitmaps sampled for dHash/OCR

## Honest status

Engine logic is unit-tested; end-to-end instrumentation tests (Espresso/UI) and
on-device measurements are scheduled next — see `KNOWN_LIMITATIONS.md`.
