package me.rerere.rikkahub.ui.components.skills

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import me.rerere.rikkahub.shared.core.skills.SkillStore
import me.rerere.rikkahub.shared.core.skills.StoredSkill

private const val SKILLS_PREFERENCES = "rikkahub_skills"
private const val SKILLS_CATALOG_KEY = "catalog_json"

@Composable
actual fun rememberPlatformSkillStore(): SkillStore {
    val context = LocalContext.current.applicationContext
    return remember(context) {
        val preferences = context.getSharedPreferences(SKILLS_PREFERENCES, Context.MODE_PRIVATE)
        object : SkillStore {
            override suspend fun read(): List<StoredSkill> = preferences.getString(SKILLS_CATALOG_KEY, null)
                ?.let(SkillStoreJsonCodec::decode) ?: emptyList()

            override suspend fun write(skills: List<StoredSkill>): Boolean =
                preferences.edit().putString(SKILLS_CATALOG_KEY, SkillStoreJsonCodec.encode(skills)).commit()
        }
    }
}
