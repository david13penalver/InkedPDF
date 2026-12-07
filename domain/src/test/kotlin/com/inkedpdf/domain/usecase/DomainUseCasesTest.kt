package com.inkedpdf.domain.usecase

import com.inkedpdf.domain.*
import com.inkedpdf.domain.engine.PanelKind
import com.inkedpdf.domain.engine.YInterval
import com.inkedpdf.domain.model.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class DomainUseCasesTest {

    private val docRef = DocumentRef(DocumentId("doc-1"), "content://tree/doc-1.pdf", "paper.pdf", isSafUri = true)

    @Test
    fun `LibraryUseCase delegates folder observation, recent docs, add, remove, and listing`() = runTest {
        val storage = FakeDocumentStoragePort()
        val readingState = FakeReadingStatePort()
        val useCase = LibraryUseCase(storage, readingState)

        val added = useCase.addRootFolder("content://tree/papers", "Papers", isSafUri = true).getOrThrow()
        assertEquals(1, useCase.observeRootFolders().first().size)

        val folderRef = FolderRef(added.id, added.uriOrPath, added.isSafUri)
        storage.entriesToReturn = listOf(
            StorageEntry.Folder("Sub", "content://tree/papers/sub", true, 100L),
            StorageEntry.PdfFile(DocumentId("d1"), "a.pdf", "content://tree/papers/a.pdf", true, 200L, 512L),
        )
        assertEquals(2, useCase.listEntries(folderRef).size)
        assertEquals(SortOrder.NAME_ASC, storage.lastSortOrder)

        useCase.listEntries(folderRef, SortOrder.MODIFIED_DESC)
        assertEquals(SortOrder.MODIFIED_DESC, storage.lastSortOrder)

        val recentDoc = RecentDocument(DocumentId("d1"), "a.pdf", "content://a.pdf", true, 2, 10, 500L)
        readingState.recentFlow.value = listOf(recentDoc)
        assertEquals(listOf(recentDoc), useCase.observeRecentDocuments().first())
        assertEquals(20, readingState.lastObservedLimit)
        assertEquals(listOf(recentDoc), useCase.observeRecentDocuments(5).first())
        assertEquals(5, readingState.lastObservedLimit)

        useCase.removeRootFolder(added.id)
        assertTrue(useCase.observeRootFolders().first().isEmpty())
        assertEquals(listOf(added.id), storage.removedFolderIds)
    }

    @Test
    fun `OpenDocumentUseCase handles prepare failure, open failure, fresh state, saved state clamping, outline error, progress, and close`() = runTest {
        val storage = FakeDocumentStoragePort()
        val engine = FakePdfEnginePort()
        val statePort = FakeReadingStatePort()
        val prefsPort = FakePreferencesPort()
        val useCase = OpenDocumentUseCase(storage, engine, statePort, prefsPort)

        // 1. Storage prepareLocalFile failure
        storage.prepareResult = Result.failure(IllegalStateException("missing"))
        assertTrue(useCase.open(docRef, defaultAutoCrop = true).isFailure)

        // 2. Engine open failure
        storage.prepareResult = Result.success(LocalWorkingCopy("/cache/work.pdf", 100L, 200L))
        engine.openResult = Result.failure(IllegalArgumentException("corrupt"))
        assertTrue(useCase.open(docRef, defaultAutoCrop = true).isFailure)

        // 3. Fresh open with defaults + outline exception fallback
        engine.openResult = null
        engine.outlineError = RuntimeException("bad outline")
        val fresh = useCase.open(docRef, defaultAutoCrop = false).getOrThrow()
        assertEquals(0, fresh.initialPage.index)
        assertFalse(fresh.autoCropEnabled)
        assertEquals(ReadingViewMode.PAGE, fresh.viewMode)
        assertTrue(fresh.outline.isEmpty())

        // 4. Saved state restores autoCrop/viewMode and clamps out-of-range page index
        engine.outlineError = null
        engine.outline = listOf(OutlineItem("Abstract", PageNumber(0), level = 0))
        statePort.states[docRef.id] = ReadingState(
            documentId = docRef.id,
            displayName = docRef.displayName,
            uriOrPath = docRef.uriOrPath,
            isSafUri = docRef.isSafUri,
            lastPageIndex = 999,
            totalPages = 10,
            autoCropEnabled = true,
            lastOpenedEpochMs = 500L,
            viewMode = ReadingViewMode.COLUMN_FLOW,
        )
        val restored = useCase.open(docRef, defaultAutoCrop = false, defaultViewMode = ReadingViewMode.PAGE).getOrThrow()
        assertEquals(9, restored.initialPage.index)
        assertTrue(restored.autoCropEnabled)
        assertEquals(ReadingViewMode.COLUMN_FLOW, restored.viewMode)
        assertEquals(1, restored.outline.size)

        // 5. Update progress (default and explicit viewMode) and close session
        useCase.updateProgress(docRef, 10, PageNumber(4), autoCropEnabled = false)
        assertEquals(ReadingViewMode.PAGE, statePort.states[docRef.id]?.viewMode)
        useCase.updateProgress(docRef, 10, PageNumber(5), autoCropEnabled = true, viewMode = ReadingViewMode.COLUMN_FLOW)
        assertEquals(5, statePort.states[docRef.id]?.lastPageIndex)
        assertEquals(ReadingViewMode.COLUMN_FLOW, statePort.states[docRef.id]?.viewMode)

        useCase.close(fresh.session.sessionId)
        assertEquals(listOf(fresh.session.sessionId), engine.closedSessionIds)
    }

    @Test
    fun `RenderPageUseCase delegates metrics and render with optional clipNormalized`() = runTest {
        val engine = FakePdfEnginePort()
        val useCase = RenderPageUseCase(engine)
        val sessionId = SessionId("s1")
        val page = PageNumber(2)
        val crop = CropBox(PdfRect(10f, 10f, 590f, 770f), isAutoDetected = true)

        assertEquals(engine.pageMetrics, useCase.getMetrics(sessionId, page))

        val bmpFull = useCase.render(sessionId, page, crop, 800, 1200)
        assertEquals(800, bmpFull.widthPx)
        assertEquals(1200, bmpFull.heightPx)
        assertNull(engine.lastRenderClip)
        assertEquals(true, engine.lastRenderAnnotations)

        val clip = PdfRect(0f, 0.25f, 1f, 0.75f)
        useCase.render(sessionId, page, null, 600, 900, clipNormalized = clip)
        assertEquals(clip, engine.lastRenderClip)
        assertEquals(page, engine.lastRenderedPage)
    }

    @Test
    fun `SaveDocumentUseCase covers clean incremental save, both failing with or without message, and conflict resolution`() = runTest {
        val engine = FakePdfEnginePort()
        val storage = FakeDocumentStoragePort()
        val useCase = SaveDocumentUseCase(engine, storage)
        val session = OpenSession(
            sessionId = SessionId("s1"),
            handle = DocumentHandle(docRef.id, docRef.displayName, 10, 1000L),
            localWorkingPath = "/cache/work.pdf",
            sourceLastModifiedEpochMs = 1000L,
            sourceSizeBytes = 2048L,
        )

        // Incremental save succeeds immediately
        assertTrue(useCase.save(session, docRef) is CommitResult.Success)
        assertNull(storage.lastCommitResolution)

        // Both incremental & full fail with non-null message
        engine.incrementalResult = Result.failure(IllegalStateException("inc fail"))
        engine.fullResult = Result.failure(IllegalStateException("full fail"))
        val failWithMsg = useCase.save(session, docRef) as CommitResult.Failure
        assertEquals("full fail", failWithMsg.message)
        assertNotNull(failWithMsg.cause)

        // Both fail with null exception message -> default message branch
        engine.fullResult = Result.failure(RuntimeException())
        val failNoMsg = useCase.save(session, docRef) as CommitResult.Failure
        assertEquals("Failed to serialize PDF", failNoMsg.message)

        // Conflict resolution pass-through
        engine.fullResult = Result.success(Unit)
        storage.commitResult = CommitResult.ConflictDetected(3000L, 4096L)
        assertTrue(useCase.save(session, docRef, ConflictResolution.OVERWRITE_EXTERNAL) is CommitResult.ConflictDetected)
        assertEquals(ConflictResolution.OVERWRITE_EXTERNAL, storage.lastCommitResolution)
    }

    @Test
    fun `SelectTextUseCase, ComputeAutoCropUseCase, and ComputeReadingPanelsUseCase orchestrate domain engines`() = runTest {
        val engine = FakePdfEnginePort()
        val selectUseCase = SelectTextUseCase(engine)
        val autoCropUseCase = ComputeAutoCropUseCase(engine)
        val panelsUseCase = ComputeReadingPanelsUseCase(engine)
        val sessionId = SessionId("s1")
        val page = PageNumber(0)

        // SelectTextUseCase
        val charH = TextChar('H', Quad.fromRect(PdfRect(20f, 100f, 30f, 112f)), PdfRect(20f, 100f, 30f, 112f))
        val charI = TextChar('i', Quad.fromRect(PdfRect(30f, 100f, 36f, 112f)), PdfRect(30f, 100f, 36f, 112f))
        engine.pageTextLayout = PageTextLayout(
            page = page,
            pageSize = PdfSize(612f, 792f),
            blocks = listOf(TextBlock(0, PdfRect(20f, 100f, 36f, 112f), listOf(TextLine("Hi", PdfRect(20f, 100f, 36f, 112f), listOf(charH, charI))))),
        )
        val analyzedSingle = selectUseCase.analyzePage(sessionId, page)
        val selected = selectUseCase.select(analyzedSingle, PdfPoint(22f, 106f), PdfPoint(34f, 106f))
        assertEquals("Hi", selected?.extractedText)
        assertNull(selectUseCase.select(analyzedSingle, PdfPoint(400f, 400f), PdfPoint(420f, 400f), snapToWords = false))

        // ComputeAutoCropUseCase
        val pageSize = PdfSize(612f, 792f)
        val disabledCrop = autoCropUseCase.getCropBox(sessionId, page, pageSize, autoCropEnabled = false)
        assertFalse(disabledCrop.isAutoDetected)
        assertEquals(PdfRect.fromSize(pageSize), disabledCrop.rect)

        val enabledCrop = autoCropUseCase.getCropBox(sessionId, page, pageSize, autoCropEnabled = true)
        assertTrue(enabledCrop.isAutoDetected)
        autoCropUseCase.resetSession()

        // ComputeReadingPanelsUseCase: single-column skips detectGutterCrossingBands
        val singlePanels = panelsUseCase.planPanels(sessionId, page, analyzedSingle, PdfRect.fromSize(pageSize), 960, 1280)
        assertFalse(engine.detectGutterCalled)
        assertEquals(PanelKind.FULL_WIDTH, singlePanels.first().kind)

        // Two-column with non-null gutterX invokes detectGutterCrossingBands
        val analyzedTwoCol = analyzedSingle.copy(isTwoColumn = true, gutterX = 306f)
        engine.gutterCrossingBands = listOf(YInterval(200f, 320f))
        val twoColPanels = panelsUseCase.planPanels(sessionId, page, analyzedTwoCol, PdfRect.fromSize(pageSize), 960, 1280)
        assertTrue(engine.detectGutterCalled)
        assertTrue(twoColPanels.isNotEmpty())
    }
}
