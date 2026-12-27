package me.rerere.rikkahub.ui.components.richtext

import me.rerere.rikkahub.shared.core.chat.MessageNode

/** One-based current/total label for a valid selected branch. */
fun MessageNode.branchPositionLabel(): String = "${selectedIndex + 1}/${alternatives.size}"
