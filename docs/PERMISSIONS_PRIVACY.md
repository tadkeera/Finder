# FINDER — Permissions & Privacy

## Privacy principles

1. **Local-first.** All scanning, indexing, OCR, and search run on-device.
2. **No automatic uploads.** FINDER never sends file content anywhere by itself.
3. **Online AI is strictly opt-in** (Settings → default OFF) and requires an
   explicit confirmation dialog explaining that document *snippets* may be sent
   to external services. Files themselves are never uploaded.
4. **No silent deletions.** Every destructive action goes through the system
   confirmation (`MediaStore.createDeleteRequest`) or an in-app dialog — both.
5. **Index data stays local** (app-private Room database); excluded from backup
   rules where appropriate.

## Permissions requested

| Permission | Why | When |
|---|---|---|
| `READ_MEDIA_IMAGES/VIDEO/AUDIO` | List & index media under scoped storage | Android 13+ |
| `READ_EXTERNAL_STORAGE` (maxSdk 32) | List & index files | Android 8–12 |
| `MANAGE_EXTERNAL_STORAGE` | Full-file-manager indexing (documents outside MediaStore) | Optional, user-initiated from the home banner |
| `POST_NOTIFICATIONS` | Indexing progress notification | Android 13+ |
| `FOREGROUND_SERVICE(_DATA_SYNC)` | Keep long index runs alive under WorkManager | Background indexing |
| `INTERNET` | Only for optional online AI (off by default) | Optional |

## Storage access honesty

- Android's scoped-storage rules are **never bypassed**.
- `Android/data` and `Android/obb` of other apps are inaccessible by platform
  policy; FINDER explains this instead of pretending otherwise.
- SAF (`ACTION_OPEN_DOCUMENT_TREE`) grants are persisted only after the user
  picks a folder; the user can revoke them from system settings at any time.

## Data collected

None. There is no analytics, no crash reporting, no accounts. The database
contains only metadata + extracted text of the user's own files, on their device.
