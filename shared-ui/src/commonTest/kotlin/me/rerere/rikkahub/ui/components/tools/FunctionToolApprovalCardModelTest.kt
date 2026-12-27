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
            ToolApproval.APPROVED to "已批准 · 未返回结果",
            ToolApproval.DENIED to "已拒绝",
            ToolApproval.AUTO to "自动执行 · 未返回结果",
        )) {
            val model = FunctionToolApprovalCardModel.from(
                ChatPart.Tool("call", "tool", "invalid input", approval = approval),
                isGenerating = false,
            )
            assertEquals(label, model.statusLabel)
            assertFalse(model.showDecisionButtons)
            assertEquals("invalid input", model.readableInput)
            assertEquals(null, model.readableOutput)
            assertEquals(null, model.outputLabel)
        }
    }

    @Test
    fun approvedAndAutomaticToolsExposeSelectableResultText() {
        val approved = FunctionToolApprovalCardModel.from(
            ChatPart.Tool("call", "tool", "{}", output = "written", approval = ToolApproval.APPROVED),
            isGenerating = false,
        )
        val automaticEmpty = FunctionToolApprovalCardModel.from(
            ChatPart.Tool("call-auto", "tool", "{}", output = "", approval = ToolApproval.AUTO),
            isGenerating = false,
        )

        assertEquals("工具结果", approved.outputLabel)
        assertEquals("written", approved.readableOutput)
        assertEquals("已批准 · 已完成", approved.statusLabel)
        assertEquals("（工具返回了空结果）", automaticEmpty.readableOutput)
        assertEquals("自动执行 · 已完成", automaticEmpty.statusLabel)
    }

    @Test
    fun approvedWithoutResultReportsExecutionWhenGenerationIsActive() {
        val model = FunctionToolApprovalCardModel.from(
            ChatPart.Tool("call", "tool", "{}", approval = ToolApproval.APPROVED),
            isGenerating = true,
        )

        assertEquals("已批准 · 执行中", model.statusLabel)
        assertEquals(null, model.readableOutput)
    }
}
