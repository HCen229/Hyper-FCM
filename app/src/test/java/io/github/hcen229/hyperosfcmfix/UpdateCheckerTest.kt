package io.github.hcen229.hyperosfcmfix

import io.github.hcen229.hyperosfcmfix.core.UpdateChecker
import org.junit.Assert.assertEquals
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

    @Test
    fun formatReleaseNotesCleansMarkdown() {
        val raw = "## Hyper-FCM v0.1.0\r\n\r\n### 主要特性\r\n- **独立守护**：`libhfc_daemon.so`\r\n- 基于 [dingwen07/hyperos-fcm-fix](https://github.com/dingwen07/hyperos-fcm-fix)\r\n\r\n\r\n---\r\n**Full Changelog**: https://example.com"
        val formatted = UpdateChecker.formatReleaseNotes(raw)
        assertEquals(
            "Hyper-FCM v0.1.0\n\n主要特性\n• 独立守护：libhfc_daemon.so\n• 基于 dingwen07/hyperos-fcm-fix",
            formatted,
        )
    }

    @Test
    fun parseAtomReleasesExtractsTagAndNotes() {
        val xml = """
            <feed>
              <entry>
                <link rel="alternate" type="text/html" href="https://github.com/HCen229/Hyper-FCM/releases/tag/v0.2.0"/>
                <title>HyperFCM 0.2.0</title>
                <updated>2026-12-23T01:00:00Z</updated>
                <content type="html">&lt;h3&gt;更新内容&lt;/h3&gt;&lt;ul&gt;&lt;li&gt;新增问题反馈&lt;/li&gt;&lt;/ul&gt;</content>
              </entry>
            </feed>
        """.trimIndent()
        val list = UpdateChecker.parseAtomReleases(xml)
        assertEquals(1, list.size)
        assertEquals("v0.2.0", list[0].tagName)
        assertFalse(list[0].prerelease)
        assertTrue(list[0].body.contains("新增问题反馈"))
    }
}
