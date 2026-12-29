package me.rerere.rikkahub.ui.components.skills

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import me.rerere.rikkahub.shared.core.skills.SkillStore
import me.rerere.rikkahub.shared.core.skills.StoredSkill
import platform.Foundation.NSUserDefaults

private const val SKILLS_CATALOG_KEY = "rikkahub.skills.catalog.json"

@Composable
actual fun rememberPlatformSkillStore(): SkillStore = remember {
    val defaults = NSUserDefaults.standardUserDefaults
    object : SkillStore {
        override suspend fun read(): List<StoredSkill> =
            defaults.stringForKey(SKILLS_CATALOG_KEY)?.let(SkillStoreJsonCodec::decode) ?: emptyList()

        override suspend fun write(skills: List<StoredSkill>): Boolean {
            defaults.setObject(SkillStoreJsonCodec.encode(skills), SKILLS_CATALOG_KEY)
            return true
        }
    }
}
