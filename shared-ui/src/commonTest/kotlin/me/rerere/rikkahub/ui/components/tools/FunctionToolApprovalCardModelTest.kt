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
    fun unavailableMcpApprovalRemainsVisibleButCannotBeResolvedUntilReconnect() {
        val pending = FunctionToolApprovalCardModel.from(
            ChatPart.Tool("call-offline", "mcp_0", "{}", approval = ToolApproval.PENDING),
            isGenerating = false,
            isToolAvailable = false,
        )
        val approved = FunctionToolApprovalCardModel.from(
            ChatPart.Tool("call-approved-offline", "mcp_0", "{}", approval = ToolApproval.APPROVED),
            isGenerating = false,
            isToolAvailable = false,
        )

        assertEquals("等待工具可用", pending.statusLabel)
        assertTrue(pending.showDecisionButtons)
        assertFalse(pending.decisionButtonsEnabled)
        assertEquals("已批准 · 等待工具可用", approved.statusLabel)
        assertFalse(approved.showDecisionButtons)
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

    @Test
    fun interruptedToolExplainsAmbiguousResultWithoutShowingProtocolJson() {
        val model = FunctionToolApprovalCardModel.from(
            ChatPart.Tool(
                callId = "call-interrupted",
                name = "filesystem.write",
                inputJson = "{}",
                output = "{\"error\":\"tool_execution_interrupted\",\"message\":\"The tool may have completed. It was not automatically repeated.\"}",
                approval = ToolApproval.APPROVED,
            ),
            isGenerating = false,
        )

        assertEquals("执行中断 · 结果不确定", model.statusLabel)
        assertEquals("恢复状态", model.outputLabel)
        assertTrue(model.readableOutput.orEmpty().contains("操作可能已经完成"))
        assertTrue(model.readableOutput.orEmpty().contains("没有自动重试"))
        assertFalse(model.readableOutput.orEmpty().contains("tool_execution_interrupted"))
        assertFalse(model.showDecisionButtons)
    }

    @Test
    fun failedExecutionIsNotPresentedAsAUserRejection() {
        val model = FunctionToolApprovalCardModel.from(
            ChatPart.Tool(
                callId = "call-failed",
                name = "filesystem.write",
                inputJson = "{}",
                output = "{\"error\":\"tool_execution_failed\"}",
                approval = ToolApproval.DENIED,
            ),
            isGenerating = false,
        )

        assertEquals("执行失败", model.statusLabel)
        assertEquals("执行状态", model.outputLabel)
        assertEquals("工具执行失败。模型可以根据此结果调整后续操作。", model.readableOutput)
        assertFalse(model.showDecisionButtons)
    }
}
