package me.rerere.rikkahub.ui.components.tools

import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ToolApproval
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FunctionToolApprovalCardModelTest {
    @Test
    fun pendingToolShowsReadableInputAndDisablesDecisionsWhileGenerating() {
        val tool = ChatPart.Tool(
            callId = "call-7",
            name = "filesystem.write",
            inputJson = "{\"path\":\"notes.txt\",\"content\":\"hello\"}",
            approval = ToolApproval.PENDING,
        )

        val model = FunctionToolApprovalCardModel.from(tool, isGenerating = true)

        assertEquals("filesystem.write", model.toolName)
        assertTrue(model.readableInput.contains("\n"))
        assertEquals("等待审批", model.statusLabel)
        assertTrue(model.showDecisionButtons)
        assertFalse(model.decisionButtonsEnabled)
    }

    @Test
    fun terminalStatesDoNotOfferDecisionButtonsAndKeepInvalidInputVisible() {
        for ((approval, label) in listOf(
            ToolApproval.APPROVED to "已批准",
            ToolApproval.DENIED to "已拒绝",
            ToolApproval.AUTO to "自动执行",
        )) {
            val model = FunctionToolApprovalCardModel.from(
                ChatPart.Tool("call", "tool", "invalid input", approval = approval),
                isGenerating = false,
            )
            assertEquals(label, model.statusLabel)
            assertFalse(model.showDecisionButtons)
            assertEquals("invalid input", model.readableInput)
        }
    }
}
