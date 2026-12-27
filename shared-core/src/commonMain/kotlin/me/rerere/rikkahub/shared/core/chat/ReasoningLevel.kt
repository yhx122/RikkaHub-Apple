package me.rerere.rikkahub.shared.core.chat

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Mirrors Android's persisted reasoning modes and provider-neutral effort values. */
@Serializable
enum class ReasoningLevel(val budgetTokens: Int, val effort: String) {
    @SerialName("off") OFF(0, "none"),
    @SerialName("auto") AUTO(-1, "auto"),
    @SerialName("low") LOW(1_000, "low"),
    @SerialName("medium") MEDIUM(2_000, "medium"),
    @SerialName("high") HIGH(8_000, "high"),
    @SerialName("xhigh") XHIGH(16_000, "xhigh"),
    @SerialName("max") MAX(32_000, "max"),
    ;

    val isEnabled: Boolean get() = this != OFF
}
