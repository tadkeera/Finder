# FINDER — Technical Architecture

**Package:** `com.finder.smartfiles` · **App name:** FINDER – Smart File Manager
**Stack:** Kotlin · Jetpack Compose · Material 3 · Room + SQLite FTS5 · WorkManager · Coroutines

## Layered structure

```
ui/        Compose screens + ViewModels (MVVM) — no business logic
search/    SearchEngine (multi-layer) + NameMatcher + TfIdfIndex
indexing/  FileScanner + IndexingService + IndexingWorker + extraction/
analysis/  StorageAnalyzer + PerceptualHash (dHash) + duplicates
data/      Room entities/DAOs + FinderDatabase (FTS5) + SettingsRepository (DataStore)
core/util/ TextNormalizer (Arabic-aware) + HashUtils (SHA-256) + FileClassifier + Format
di/        AppContainer — manual dependency injection
```

## 1. Indexing pipeline (priority module)

`IndexingWorker` (WorkManager, periodic 6h + on-demand) runs `IndexingService`:

1. **Discovery** — `FileScanner` merges three sources, deduplicated by path:
   - MediaStore (`MediaStore.Files`) — works under scoped storage
   - File-tree walk — only when `MANAGE_EXTERNAL_STORAGE` is granted
   - SAF trees the user persisted via `ACTION_OPEN_DOCUMENT_TREE`
2. **Metadata upsert** — `files` table keyed by unique path; incremental skip when
   `(size, dateModified, name)` unchanged. Parent directory rows are auto-created.
3. **Content extraction** (bounded: ≤ 30 MB input, ≤ 200 K chars stored):
   - PDF → PDFBox text; scanned PDFs → page render + Tesseract OCR (3 pages)
   - DOCX/XLSX/PPTX → streaming OOXML parser (ZipFile + XmlPullParser, no POI needed)
   - DOC/XLS/PPT (OLE2) → Apache POI, failure degrades to name-only
   - TXT/MD/CSV/JSON/XML/RTF… → charset-sniffing reader
   - ZIP → entry names indexed, never extracted to disk
   - Images → Tesseract 5 OCR (Arabic + English models bundled in APK), on-device only
4. **Index writes** — one transaction: FTS5 row (`name`, `path`, `content`) +
   `documents` row; then TF-IDF postings rebuilt (`content_terms`).
5. **Hashing** — streaming SHA-256 for files ≤ 30 MB (exact duplicate detection).
6. **Finalize** — rows not seen this scan are pruned **from the index only**;
   corpus stats refreshed; checkpoint written to `index_state`.

Progress/cancellation: `IndexingProgressTracker` StateFlow drives UI; WorkManager
supports cancel; foreground notification keeps long scans alive.

## 2. Search engine (priority module)

`SearchEngine.search()` merges three layers, each max-normalized to 3.0:

| Layer | Tech | Weight | Capability |
|---|---|---|---|
| Full-text | SQLite **FTS5** `MATCH` + `bm25()` + `snippet()` | 1.00 | Inside-document search, highlighted snippets |
| Filename | exact / prefix / substring / **Damerau–Levenshtein fuzzy** (`NameMatcher`) | 1.15 | Typo tolerance, partial names |
| Semantic | **TF-IDF** cosine-style over normalized tokens (`TfIdfIndex`) | 0.85 | Natural-language queries, cross-language Arabic normalization |

- Query pipeline: phrase extraction (quoted) → tokenization → OR-ed prefix FTS
  query → candidate name scan → semantic postings accumulation → merge →
  category filter → pagination (`LIMIT/OFFSET` pages of 50).
- Arabic normalization before indexing AND querying: diacritics stripped,
  أ/إ/آ→ا, ى→ي, ة→ه, tatweel removed — so "مُحَمَّد" matches "محمد".
- Suggestions: recent queries + filename completions (debounced 250 ms).

### FTS5 schema

```sql
CREATE VIRTUAL TABLE search_fts USING fts5(
  fileId UNINDEXED, name, path, content,
  tokenize = 'unicode61 remove_diacritics 2'
);
```

Ranking query: `SELECT fileId, -bm25(search_fts, 10.0, 4.0, 1.0) AS rank,
snippet(search_fts, 3, '[', ']', '…', 14) FROM search_fts WHERE search_fts MATCH ?`

### TF-IDF semantic index

`content_terms(fileId, term, tf)` + `corpus_stats(docCount)`.
idf = `ln(1 + N/df)`, tf weight = `1 + ln(tf)`; query score = Σ idf·tf per term,
normalized by distinct query terms. Fully local — no embeddings leave the device.

## 3. Analysis

- Exact duplicates: SHA-256 groups (`DuplicateGroup`).
- Similar images: dHash (64-bit) + Hamming distance ≤ 8 bits.
- Recoverable estimate = extra duplicate copies + empty files (never "old = junk").

## 4. State & settings

Room `index_state` for scan checkpoints; DataStore `finder_settings` for theme,
OCR toggle, online-AI toggle (default **off**), etc.

## Performance notes

- Incremental indexing, batched discovery (500 files/batch), bounded parsing.
- Search: indexed columns + capped candidate sets (600/key), pagination.
- WorkManager constraints: periodic runs skip low battery.
- Cancellation points between files; recovery = simply run again (idempotent).
