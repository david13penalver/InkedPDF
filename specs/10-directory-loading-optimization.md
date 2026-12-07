# 10 — Directory Loading Optimization Specification

## 1. Problem Statement

Opening directories containing many subfolders and PDF files via Android's Storage Access Framework (SAF) currently exhibits multi-second lag on the **Bigme InkNote Color Lite**.

### Root Cause
`LocalDocumentStorageAdapter.listEntries()` currently uses `androidx.documentfile.provider.DocumentFile.listFiles()` and reads `name`, `isDirectory`, `isFile`, `type`, `lastModified()`, and `length()` on each returned `DocumentFile`. Because `TreeDocumentFile` executes a separate `ContentResolver.query()` Binder IPC call per property per child, a folder with $N$ entries triggers $\approx 6N + 1$ sequential IPC queries (~1,200 queries for 200 items).

Additionally, toggling sort order (`Sort: A-Z` ↔ `Sort: Recent`) or navigating `← Up` back to a parent folder re-queries storage from scratch instead of reusing already-loaded entries.

## 2. Optimization 1 — Single-Query `DocumentsContract` Projection (`:adapters`)

Replace `DocumentFile.listFiles()` in `LocalDocumentStorageAdapter.listEntries()` for SAF URIs (`folderRef.isSafUri == true`) with a **single** `ContentResolver.query()` against `DocumentsContract.buildChildDocumentsUriUsingTree(...)`:

### 2.1 Query Contract
- **Parent Document ID Resolution:**
  - If `DocumentsContract.isDocumentUri(context, uri)` is `true` (nested subfolder URI built via `buildDocumentUriUsingTree`), extract `parentDocId = DocumentsContract.getDocumentId(uri)`.
  - Otherwise (root tree URI from `ACTION_OPEN_DOCUMENT_TREE`), extract `parentDocId = DocumentsContract.getTreeDocumentId(uri)`.
- **Children URI:**
  - `val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(uri, parentDocId)`
- **5-Column Projection (Single IPC Pass):**
  1. `DocumentsContract.Document.COLUMN_DOCUMENT_ID`
  2. `DocumentsContract.Document.COLUMN_DISPLAY_NAME`
  3. `DocumentsContract.Document.COLUMN_MIME_TYPE`
  4. `DocumentsContract.Document.COLUMN_LAST_MODIFIED`
  5. `DocumentsContract.Document.COLUMN_SIZE`

### 2.2 Row Mapping & Filtering Rules
- Use `cursor.getColumnIndex(...)` defensively (handle `-1` or `isNull(col)` safely if a provider omits `COLUMN_LAST_MODIFIED` or `COLUMN_SIZE`, defaulting to `0L`).
- Skip hidden entries whose `displayName` starts with `"."`.
- Classify each row in-memory from the single cursor pass:
  - **Folder:** `mimeType == DocumentsContract.Document.MIME_TYPE_DIR`
    - Child URI: `DocumentsContract.buildDocumentUriUsingTree(uri, childDocId).toString()`
  - **PDF File:** `mimeType == "application/pdf"` OR `displayName.endsWith(".pdf", ignoreCase = true)` (excluding directories)
    - Child URI: `DocumentsContract.buildDocumentUriUsingTree(uri, childDocId).toString()`
    - `documentId = DocumentId("saf:${DirectFilesystemGateway.sha256Hex(childUriStr)}")`
- Sort folders alphabetically (`displayName.lowercase()`) first, followed by PDFs ordered by `SortOrder` (`NAME_ASC` or `MODIFIED_DESC`).
- **Fallback:** If `ContentResolver.query(...)` returns `null`, return `emptyList()` cleanly without crashing.

### 2.3 Expected Performance Impact
- Reduces Binder IPC calls from $6N + 1$ to **$1$** per directory open (~50x–100x faster on large folders with 100–500+ items).
- Requires zero additional Android permissions and preserves full compatibility with SAF tree URIs and nested subfolders.

## 3. Optimization 2 — In-Memory Re-Sorting & Folder Cache (`:app`)

Optimize `LibraryViewModel` so UI interactions avoid redundant storage round-trips:

### 3.1 Instant In-Memory Re-Sorting
- Add a pure helper `sortStorageEntries(entries: List<StorageEntry>, sortOrder: SortOrder): List<StorageEntry>` that keeps folders sorted A–Z at the top and sorts PDFs by `NAME_ASC` or `MODIFIED_DESC`.
- When `LibraryViewModel.toggleSortOrder()` is called:
  - Immediately re-sort `currentEntries` (and cached folder lists) in memory (`< 1 ms`) without showing a loading state or re-querying `DocumentStoragePort.listEntries()`.

### 3.2 Per-Folder In-Memory Cache (Stale-While-Revalidate)
- Maintain a bounded in-memory map `folderCache: LinkedHashMap<String, List<StorageEntry>>` (e.g., max 24 folders, keyed by `folderRef.uriOrPath`) inside `LibraryViewModel`.
- When opening a folder (`openRootFolder`, `openSubfolder`, or `navigateUp`):
  - **Cache Hit:** Display `sortStorageEntries(cached, sortOrder)` immediately (`isLoading = false`, zero flash on E-ink), then launch a quiet background refresh (`listEntries`) that updates the cache and UI only if the refreshed list differs from what is displayed.
  - **Cache Miss:** Set `isLoading = true`, fetch via `listEntries`, store in `folderCache`, and emit the sorted list.
- Cancel any superseded in-flight folder load `Job` when the user taps another folder or navigates `← Up` rapidly (preventing out-of-order stale responses from overwriting the active directory).

## 4. Verification Strategy (Strict TDD + Cucumber-JVM)

- **Pure JVM Unit Tests (`:adapters` & `:app`):**
  - `SafCursorMapperTest` (pure mapping logic over rows/columns): verifies directory vs. PDF classification, `.hidden` exclusion, `.pdf` fallback when MIME type is generic (`application/octet-stream`), and null/missing `lastModified`/`size` handling.
  - `LibraryViewModelTest`:
    - `toggleSortOrder()` re-sorts entries in memory with **0** additional calls to `DocumentStoragePort.listEntries()`.
    - Navigating into a subfolder and back `← Up` displays cached parent entries immediately (`isLoading == false`) and performs stale-while-revalidate refresh.
    - Rapid folder switches cancel stale loads so the final selected folder's entries always win.
- **Cucumber-JVM Acceptance Tests (`app/src/test/resources/features/10_directory_loading_optimization_edge_cases.feature`):**
  - Toggling sort order on a loaded folder re-orders PDFs while keeping folders on top with zero extra storage queries.
  - Navigating back to a previously visited folder serves cached entries immediately without showing a loading screen, then quietly applies any newly synced PDF discovered on refresh.
- **On-Device Deployment Rule:**
  - Deploy to the Bigme InkNote Color Lite using **in-place `./gradlew :app:installDebug` only** (never running `:app:connectedDebugAndroidTest` on the personal tablet) so the user's synced folder and reading state remain intact.
