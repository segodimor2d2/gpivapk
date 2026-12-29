package com.rec.gpiv

import com.rec.gpiv.model.OperationStatus
import com.rec.gpiv.model.PlayerUiState
import com.rec.gpiv.model.adjustedCrf
import org.junit.Assert.assertEquals
import org.junit.Test

class CrfAdjustmentTest {
    @Test fun adjustsOneStepWithinBounds() {
        val initial = PlayerUiState()
        assertEquals(23, initial.compres)
        assertEquals(22, initial.adjustedCrf(-1).compres)
        assertEquals(24, initial.adjustedCrf(1).compres)
        assertEquals(16, initial.copy(compres = 16).adjustedCrf(-1).compres)
        assertEquals(51, initial.copy(compres = 51).adjustedCrf(1).compres)
    }

    @Test fun ignoresChangesWhileEncoding() {
        val busy = PlayerUiState(compres = 28, crfStatus = OperationStatus.RUNNING)
        assertEquals(busy, busy.adjustedCrf(1))
        assertEquals(busy, busy.adjustedCrf(-1))
    }
}
