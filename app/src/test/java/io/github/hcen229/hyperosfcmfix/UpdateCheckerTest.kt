package io.github.hcen229.hyperosfcmfix

import io.github.hcen229.hyperosfcmfix.core.UpdateChecker
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {
    @Test
    fun semVerComparisonHandlesTagsAndPrereleaseSuffix() {
        assertTrue(UpdateChecker.isNewer("v0.5.0", "0.4.0"))
        assertTrue(UpdateChecker.isNewer("v0.4.11", "0.4.2"))
        assertTrue(UpdateChecker.isNewer("v0.4.1", "0.4.0"))
        assertFalse(UpdateChecker.isNewer("v0.4.0", "0.4.0"))
        assertFalse(UpdateChecker.isNewer("v0.3.9", "0.4.0"))
        assertTrue(UpdateChecker.isNewer("v1.0.0-beta01", "0.9.9"))
        assertFalse(UpdateChecker.isNewer("v1.0.0", "1.1.0"))
        assertFalse(UpdateChecker.isNewer("v1.0.0", "1.0.1"))
    }
}
