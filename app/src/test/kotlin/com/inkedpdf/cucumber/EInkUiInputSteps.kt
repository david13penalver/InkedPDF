package com.inkedpdf.cucumber

import com.inkedpdf.domain.model.ScreenPoint
import com.inkedpdf.domain.model.ToolMode
import com.inkedpdf.ui.reader.*
import io.cucumber.java.en.Given
import io.cucumber.java.en.Then
import io.cucumber.java.en.When
import org.junit.Assert.*

class EInkUiInputSteps {
    private lateinit var arbiter: ReaderInputArbiter
    private var toolMode = ToolMode.HIGHLIGHT
    private var allowFingerDrawing = false
    private var lastAction: SinglePointerAction? = null
    private var lastRelease: PointerReleaseOutcome? = null
    private var lastMultiTouch: MultiTouchStartResult? = null
    private var lastHardwareAction: HardwareKeyAction? = null

    @Given("a reader input arbiter in {word} mode with finger drawing {word}")
    fun createArbiter(mode: String, fingerDraw: String) {
        arbiter = ReaderInputArbiter()
        toolMode = ToolMode.valueOf(mode)
        allowFingerDrawing = fingerDraw.toBoolean()
    }

    @When("a {word} pointer drags from {int}, {int} to {int}, {int} and releases")
    fun pointerDragAndRelease(ptrType: String, sx: Int, sy: Int, ex: Int, ey: Int) {
        val type = InputPointerType.valueOf(ptrType)
        lastAction = arbiter.onSinglePointerDown(
            pointerType = type,
            point = ScreenPoint(sx.toFloat(), sy.toFloat()),
            timestampMs = 1000L,
            toolMode = toolMode,
            allowFingerDrawing = allowFingerDrawing,
            isZoomed = false,
        )
        arbiter.onSinglePointerMove(ScreenPoint(ex.toFloat(), ey.toFloat()), 1050L)
        lastRelease = arbiter.onSinglePointerUp(ScreenPoint(ex.toFloat(), ey.toFloat()), 1070L)
    }

    @Then("the release outcome is {word}")
    fun verifyReleaseOutcome(expected: String) {
        when (expected) {
            "CommitHighlight" -> assertTrue("Got $lastRelease", lastRelease is PointerReleaseOutcome.CommitHighlight)
            "CommitInk" -> assertTrue("Got $lastRelease", lastRelease is PointerReleaseOutcome.CommitInk)
            "None" -> assertEquals(PointerReleaseOutcome.None, lastRelease)
            else -> fail("Unexpected outcome expectation: $expected")
        }
    }

    @When("a {word} pointer presses down on an unzoomed page")
    fun pressOnUnzoomed(ptrType: String) {
        lastAction = arbiter.onSinglePointerDown(
            pointerType = InputPointerType.valueOf(ptrType),
            point = ScreenPoint(100f, 100f),
            timestampMs = 1000L,
            toolMode = toolMode,
            allowFingerDrawing = allowFingerDrawing,
            isZoomed = false,
        )
    }

    @Then("the pointer action is {word}")
    fun verifyPointerAction(expected: String) {
        assertEquals(SinglePointerAction.valueOf(expected), lastAction)
    }

    @When("a {word} pointer presses down at timestamp {int} ms")
    fun pressAtTimestamp(ptrType: String, ts: Int) {
        lastAction = arbiter.onSinglePointerDown(
            pointerType = InputPointerType.valueOf(ptrType),
            point = ScreenPoint(200f, 200f),
            timestampMs = ts.toLong(),
            toolMode = toolMode,
            allowFingerDrawing = allowFingerDrawing,
            isZoomed = false,
        )
    }

    @When("a second pointer arrives at timestamp {int} ms")
    fun secondPointerArrives(ts: Int) {
        lastMultiTouch = arbiter.onMultiPointerStart(ts.toLong())
    }

    @Then("the pending single-pointer stroke is cancelled")
    fun verifyCancelled() {
        assertTrue(lastMultiTouch?.cancelledPendingSingleStroke == true)
    }

    @Then("releasing the pointer produces {word}")
    fun releaseProduces(expected: String) {
        lastRelease = arbiter.onSinglePointerUp(ScreenPoint(205f, 200f), 1045L)
        verifyReleaseOutcome(expected)
    }

    @When("hardware key {word} is pressed with hardware pagination {word}")
    fun pressHardwareKey(keyName: String, stateWord: String) {
        val enabled = stateWord == "enabled"
        lastHardwareAction = ReaderInputArbiter.mapHardwareKey(
            HardwarePaginationKey.valueOf(keyName),
            enabled = enabled,
        )
    }

    @Then("the hardware key action is {word}")
    fun verifyHardwareAction(expected: String) {
        assertEquals(HardwareKeyAction.valueOf(expected), lastHardwareAction)
    }
}
