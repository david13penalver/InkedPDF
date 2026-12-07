# 05 — Local Storage & Third-Party Sync Safety Specification

## 1. Storage Architecture (Zero Cloud Dependencies)

InkedPDF does **not** connect to Google Drive or the internet. The user's third-party sync app (e.g., Autosync, FolderSync, DriveSync) synchronizes Google Drive folders with local folders on the Bigme tablet's 64 GB storage.

InkedPDF treats those synced directories as standard local files, mediated through the `DocumentStoragePort` interface in `:domain`.

## 2. Android 11 (API 30) File Access Strategy

On Android 11, accessing user folders outside app-private storage has two viable mechanisms. Because storage access is isolated behind `DocumentStoragePort`, we specify the primary mechanism and an optional fallback adapter:

### 2.1 Primary Adapter: Storage Access Framework (`SafDocumentStorageAdapter`)
- Uses `Intent.ACTION_OPEN_DOCUMENT_TREE` so the user grants persistent access (`takePersistableUriPermission` for read + write) to their synced root folder (e.g., `Internal Storage/GoogleDrive/Papers`).
- **Pros:** Standard Android 11 permission model, zero special system permissions, works cleanly with any local folder or external file manager `ACTION_VIEW` intent.
- **Working-copy pattern for MuPDF:**
  - MuPDF JNI works most reliably on a real filesystem path (`File`).
  - When opening a SAF `content://` URI, copy the PDF to an app-private cache working file (`cacheDir/work/<docHash>.pdf`) and record the source file's `lastModified` timestamp and byte size.
  - When saving, MuPDF writes to a temp file (`cacheDir/work/<docHash>.tmp.pdf`), verifies the written PDF is valid/openable, and streams it back to the SAF `DocumentFile` via `ContentResolver.openOutputStream(uri, "wt")`.

### 2.2 Optional Adapter: Direct Local File Access (`DirectFileStorageAdapter`)
- Because InkedPDF is a personal/sideloaded Android 11 app, Android 11 supports `MANAGE_EXTERNAL_STORAGE` (granted once in Android Settings → *All files access*).
- **Pros:**
  - Zero initial copy overhead on large (50–100 MB) scientific papers.
  - Enables true **same-filesystem atomic rename** (`File.renameTo` / `Files.move(ATOMIC_MOVE)`), which is the gold standard for cooperating with background Google Drive sync apps.
  - Faster recursive folder listing than Android's slow `DocumentFile` SAF traversal.
- **Recommendation:** Implement `DirectFileStorageAdapter` (for synced local folders when granted) alongside SAF support for single-file `ACTION_VIEW` / picker flows, both cleanly implementing `DocumentStoragePort`.

## 3. Coexisting Safely with Third-Party Google Drive Sync Apps

Third-party Drive sync apps monitor local folders (periodically or via `FileObserver`/inotify) and upload changed files to Google Drive. Poor file-writing habits can trigger partial uploads, file corruption, or sync conflicts.

InkedPDF enforces the following safety invariants:

### 3.1 Read-Only Until Annotated
- Simply opening, reading, zooming, changing pages, or toggling auto-crop **NEVER modifies the PDF file**.
- Reading progress (last page, zoom preset, per-document auto-crop toggle) is stored exclusively in the app's local **Room SQLite database** (`ReadingState`), leaving the PDF's timestamp and hash untouched so the Drive sync app doesn't waste bandwidth re-uploading unmodified papers.

### 3.2 Atomic, Verified Writes
When annotations are added, edited, or deleted:
1. Write incremental PDF changes to a **staging temp file** outside the watched synced folder (e.g., `cacheDir/staging/<docHash>.tmp.pdf`)—this ensures the sync app **never** sees a half-written temporary file!
2. Run a quick integrity check (verify non-zero size + MuPDF can open the staged file and match `pageCount`).
3. Check the target PDF's current `lastModified` timestamp and size against the snapshot captured when the paper was opened.
4. **If unchanged:** Write/move the staged file cleanly into the target path (updating `lastModified` atomically so the sync app detects one clean change and uploads it to Drive).
5. **If externally modified (sync conflict):** Do **not** silently overwrite! Present a crisp, high-contrast conflict dialog offering:
   - `Save as Copy (<name>_annotated.pdf)` (safest default)
   - `Overwrite External File`
   - `Discard My Changes & Reload`

### 3.3 Save Timing Strategy
To balance crash safety on mobile with avoiding excessive sync-app churn while reading:
- **Dirty tracking:** Track whether unsaved annotations exist (`hasUnsavedChanges`).
- **Crash-safe local journal:** Keep pending session annotations recoverable or flush cleanly.
- **Auto-commit triggers:**
  1. Debounced save after **10 seconds of inactivity** following an annotation edit (prevents rewriting a 30 MB PDF on every single stroke while writing a margin note!).
  2. Immediate commit when the user **navigates away from the document**, taps **`[Save]`**, or sends the app to the background (`onStop`).

## 4. Local Metadata Persistence (Room + DataStore)

### 4.1 Room Database (`inkedpdf.db`)
- `reading_state`:
  - `document_id` (PK: stable canonical path or SAF URI hash)
  - `display_name`
  - `uri_or_path`
  - `last_page_index` (`Int`)
  - `total_pages` (`Int`)
  - `auto_crop_enabled` (`Boolean`)
  - `last_opened_epoch_ms` (`Long`)
- `root_folders`:
  - `folder_id` (PK)
  - `display_name`
  - `uri_or_path`
  - `added_epoch_ms` (`Long`)

### 4.2 DataStore Preferences (`settings.preferences_pb`)
- `default_auto_crop: Boolean` (default `true`)
- `default_tool: ToolMode` (default `HIGHLIGHT`)
- `default_highlight_color: HighlightColor` (default `YELLOW`)
- `default_ink_color: InkColor` (default `RED`)
- `default_ink_width: StrokeWidth` (default `MEDIUM`)
- `allow_finger_drawing: Boolean` (default `false` — stylus-only in Draw mode by default, toggleable)
- `two_finger_swipe_pagination: Boolean` (default `true`)
- `hardware_key_pagination: Boolean` (default `true`)
- `highlight_opacity: Float` (default `0.42f`, tunable for Kaleido 3 preference)
