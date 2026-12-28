package me.rerere.rikkahub.shared.core.speech

private val assistantSpeechRateSteps = listOf(0.75f, 1f, 1.25f, 1.5f)

/** Returns a bounded local synthesizer rate multiplier, defaulting unknown values to normal speed. */
fun nextAssistantSpeechRate(current: Float, direction: Int): Float {
    val currentIndex = assistantSpeechRateSteps.indexOfFirst { it == current }.takeIf { it >= 0 } ?: 1
    return assistantSpeechRateSteps[(currentIndex + direction.coerceIn(-1, 1)).coerceIn(0, assistantSpeechRateSteps.lastIndex)]
}

fun assistantSpeechRateLabel(rate: Float): String = "朗读速度 ${((rate * 100).toInt())}%"
