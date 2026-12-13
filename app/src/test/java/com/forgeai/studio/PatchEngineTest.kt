package com.forgeai.studio

import com.forgeai.studio.agent.FilePatchEdit
import com.forgeai.studio.agent.PatchEngine
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PatchEngineTest {

    @Test
    fun fuzzyWhitespaceMatchAppliesCleanly() {
        val src = """
            public class Demo {
                public void hello() {
                    int x = 1;
                }
            }
        """.trimIndent()

        val (updated, outcome) = PatchEngine.applyEdits(
            src,
            listOf(FilePatchEdit(search = "int   x  =  1;", replace = "int x = 42;")),
            strictAutoFixGuard = true
        )
        assertTrue(outcome.success)
        assertTrue(updated.contains("int x = 42;"))
    }

    @Test
    fun autoFixGuardBlocksTruncatingExistingLargeFile() {
        val lines = (1..40).joinToString("\n") { "int line$it = $it;" }
        val (_, outcome) = PatchEngine.applyEdits(
            lines,
            listOf(FilePatchEdit(startLine = 1, endLine = 38, replace = "int onlyOne = 1;")),
            strictAutoFixGuard = true
        )
        assertFalse(outcome.success)
    }
}
