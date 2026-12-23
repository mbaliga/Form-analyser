package xyz.mdhv.formanalyser.coach

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class CutShortTest {
    @Test
    fun `each provider's token cap marks the answer as incomplete`() {
        for (stop in listOf("max_tokens", "length", "MAX_TOKENS")) assertTrue(isCutShort(stop), stop)
        for (stop in listOf("end_turn", "stop", "STOP", null)) assertFalse(isCutShort(stop), "$stop")
    }

    @Test
    fun `a stream that ended on the cap is not shown as whole`() {
        val assembler = StreamAssembler("gpt-6-luna") { StreamDirective.CONTINUE }
        assembler.delta("Half an ans")
        assertTrue(assertIs<CompletionResult.Success>(assembler.finish("length")).response.truncated)
    }
}
