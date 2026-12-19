package com.moviro.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class SourceSelectionTest {
    @Test fun missingOrDisabledSelectionFallsBackToTheFirstEnabledSource() {
        val enabled = listOf("first-enabled", "second-enabled")
        assertEquals("first-enabled", SourceSelection.availableSelection("removed", enabled))
        assertEquals("first-enabled", SourceSelection.availableSelection("disabled", enabled))
        assertEquals("second-enabled", SourceSelection.availableSelection("second-enabled", enabled))
    }

    @Test fun noEnabledSourcesClearsSelection() {
        assertEquals("cs-unselected", SourceSelection.availableSelection("removed", emptyList()))
    }
}
