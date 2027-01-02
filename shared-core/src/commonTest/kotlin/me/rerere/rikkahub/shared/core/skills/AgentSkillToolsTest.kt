package me.rerere.rikkahub.shared.core.skills

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.tools.FunctionToolRegistry
import me.rerere.rikkahub.shared.core.tools.ToolExecutionResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class AgentSkillToolsTest {
    @Test
    fun useSkillRunsThroughFunctionRegistryAndReturnsCorrelatedInstructions() = kotlinx.coroutines.test.runTest {
        val selected = skill("research", "Use primary sources.", enabled = true)
        val registry = FunctionToolRegistry(AgentSkillTools.create(listOf(selected)))
        val call = ChatPart.Tool(
            callId = "skill-call-7",
            name = AgentSkillTools.USE_SKILL,
            inputJson = """{"name":"research"}""",
        )

        val result = registry.execute(call)

        assertIs<ToolExecutionResult.Success>(result)
        assertEquals("skill-call-7", result.callId)
        assertEquals(AgentSkillTools.USE_SKILL, result.name)
        val decoded = kotlinx.serialization.json.Json.parseToJsonElement(result.outputJson).jsonObject
        assertEquals("research", decoded["name"]?.jsonPrimitive?.content)
        assertEquals("Use primary sources.", decoded["instructions"]?.jsonPrimitive?.content)
    }

    @Test
    fun installedSkillEnablementFlowsIntoPromptAndOnDemandResourceActivation() = kotlinx.coroutines.test.runTest {
        var stored: List<StoredSkill> = emptyList()
        val repository = SkillsRepository(object : SkillStore {
            override suspend fun read(): List<StoredSkill> = stored
            override suspend fun write(skills: List<StoredSkill>): Boolean {
                stored = skills.toList()
                return true
            }
        })
        val packageValue = SkillPackage(
            skillMarkdown = skill("research", "Follow the cited research workflow.", enabled = false).content,
            resources = mapOf("references/rubric.md" to "Prefer primary sources."),
        )
        assertIs<SkillRepositoryResult.Success>(repository.install(packageValue))
        assertEquals(emptyList(), repository.enabledSkills(setOf("research")))
        assertIs<SkillRepositoryResult.Success>(repository.setEnabled("research", true))

        val selected = repository.enabledSkills(setOf("research"))
        val context = AgentSkillTools.promptContext(selected)
        val tool = AgentSkillTools.create(selected).single()
        val activated = tool.execute(buildJsonObject {
            put("name", "research")
            put("path", "references/rubric.md")
        })

        assertTrue(context.contains("<name>research</name>"))
        assertTrue(context.contains("<resource>references/rubric.md</resource>"))
        assertEquals("Prefer primary sources.", activated["instructions"]?.jsonPrimitive?.content)
    }

    @Test
    fun publishesOnlySelectedEnabledSkillSummariesAndActivatesByExactName() = kotlinx.coroutines.test.runTest {
        val selected = skill("research", "Use primary sources.", enabled = true)
        val unselected = skill("private", "Do not publish this.", enabled = false)
        val disabled = skill("disabled", "Unavailable.", enabled = false)
        val context = AgentSkillTools.promptContext(listOf(unselected, disabled, selected))

        assertTrue(context.contains("<name>research</name>"))
        assertFalse(context.contains("Do not publish this."))
        assertFalse(context.contains("Unavailable."))
        assertFalse(context.contains("Use primary sources."))

        val tool = AgentSkillTools.create(listOf(unselected, disabled, selected)).single()
        assertEquals(AgentSkillTools.USE_SKILL, tool.definition.name)
        val result = tool.execute(buildJsonObject { put("name", "research") })
        assertEquals("research", result["name"]?.jsonPrimitive?.content)
        assertEquals("Use primary sources.", result["instructions"]?.jsonPrimitive?.content)
        assertEquals("false", result["truncated"]?.jsonPrimitive?.content)
        val failure = tool.execute(buildJsonObject { put("name", "private") })
        assertEquals("skill_unavailable", failure["error"]?.jsonPrimitive?.content)
    }

    @Test
    fun publishesCompatibilityRequirementsAsEscapedSkillContext() {
        val selected = skill("script-helper", "Instructions stay on-demand.", enabled = true).copy(
            metadata = SkillFrontmatter(
                name = "script-helper",
                description = "Run repository scripts when requested.",
                compatibility = "Requires a workspace with <tool> & python3.",
            ),
        )

        val context = AgentSkillTools.promptContext(listOf(selected))

        assertTrue(context.contains("<compatibility>Requires a workspace with &lt;tool&gt; &amp; python3.</compatibility>"))
        assertFalse(context.contains("Instructions stay on-demand."))
        assertTrue(context.length <= AgentSkillTools.MAX_PROMPT_CONTEXT_CHARS)
    }

    @Test
    fun activatesSkillWhenModelCopiesXmlEscapedNameFromPrompt() = kotlinx.coroutines.test.runTest {
        val selected = skill("research&verify", "Use primary sources.", enabled = true)
        val context = AgentSkillTools.promptContext(listOf(selected))
        val tool = AgentSkillTools.create(listOf(selected)).single()

        assertTrue(context.contains("<name>research&amp;verify</name>"))
        val result = tool.execute(buildJsonObject { put("name", "research&amp;verify") })

        assertEquals("research&verify", result["name"]?.jsonPrimitive?.content)
        assertEquals("Use primary sources.", result["instructions"]?.jsonPrimitive?.content)
    }

    @Test
    fun escapesThirdPartyMetadataAndBoundsActivatedInstructions() = kotlinx.coroutines.test.runTest {
        val malicious = skill("<research>", "Use & verify", enabled = true).copy(
            metadata = SkillFrontmatter("<research>", "Use <source> & verify"),
        )
        val context = AgentSkillTools.promptContext(listOf(malicious))
        assertTrue(context.contains("&lt;research&gt;"))
        assertTrue(context.contains("Use &lt;source&gt; &amp; verify"))

        val long = skill("long", "Long instructions", enabled = true).copy(
            content = "---\nname: long\ndescription: Long instructions\n---\n" +
                "x".repeat(AgentSkillTools.MAX_ACTIVATED_BODY_CHARS + 10),
        )
        val result = AgentSkillTools.create(listOf(long)).single()
            .execute(buildJsonObject { put("name", "long") })
        assertEquals(AgentSkillTools.MAX_ACTIVATED_BODY_CHARS, result["instructions"]?.jsonPrimitive?.content?.length)
        assertEquals("true", result["truncated"]?.jsonPrimitive?.content)
    }

    @Test
    fun boundedActivationDoesNotSplitSupplementaryUnicodeCharacters() = kotlinx.coroutines.test.runTest {
        val limit = AgentSkillTools.MAX_ACTIVATED_BODY_CHARS
        val long = skill("unicode", "unused", enabled = true).copy(
            content = "---\nname: unicode\ndescription: Unicode\n---\n" + "x".repeat(limit - 1) + "😀tail",
        )

        val result = AgentSkillTools.create(listOf(long)).single()
            .execute(buildJsonObject { put("name", "unicode") })
        val instructions = result["instructions"]?.jsonPrimitive?.content.orEmpty()

        assertEquals(limit - 1, instructions.length)
        assertTrue(instructions.all { it.code !in 0xD800..0xDFFF })
        assertEquals("true", result["truncated"]?.jsonPrimitive?.content)
    }

    @Test
    fun longImportedResourceCanBeReadInUnicodeSafeContinuationChunks() = kotlinx.coroutines.test.runTest {
        val limit = AgentSkillTools.MAX_ACTIVATED_BODY_CHARS
        val resourceBody = "x".repeat(limit - 1) + "😀" + "tail"
        val selected = skill("research", "Read the large reference.", enabled = true).copy(
            resources = mapOf("references/large.md" to resourceBody),
        )
        val tool = AgentSkillTools.create(listOf(selected)).single()
        val first = tool.execute(buildJsonObject {
            put("name", "research")
            put("path", "references/large.md")
        })
        val nextOffset = first["nextOffset"]?.jsonPrimitive?.content?.toInt()
        val firstChunk = first["instructions"]?.jsonPrimitive?.content.orEmpty()

        assertEquals(limit - 1, firstChunk.length)
        assertEquals("true", first["truncated"]?.jsonPrimitive?.content)
        assertEquals(limit - 1, nextOffset)

        val second = tool.execute(buildJsonObject {
            put("name", "research")
            put("path", "references/large.md")
            put("offset", nextOffset ?: -1)
        })
        val secondChunk = second["instructions"]?.jsonPrimitive?.content.orEmpty()

        assertEquals("😀tail", secondChunk)
        assertEquals("false", second["truncated"]?.jsonPrimitive?.content)
        assertEquals(resourceBody, firstChunk + secondChunk)

        val splitPairOffset = tool.execute(buildJsonObject {
            put("name", "research")
            put("path", "references/large.md")
            put("offset", limit)
        })
        assertEquals("invalid_offset", splitPairOffset["error"]?.jsonPrimitive?.content)
    }

    @Test
    fun promptContextBoundsXmlExpansionWithoutDroppingNextAvailableSkill() {
        val skills = (1..6).map { index ->
            skill("skill-$index", "unused", enabled = true).copy(
                metadata = SkillFrontmatter("skill-$index", "&".repeat(1024)),
            )
        }

        val context = AgentSkillTools.promptContext(skills)

        assertTrue(context.length <= AgentSkillTools.MAX_PROMPT_CONTEXT_CHARS)
        assertTrue(context.contains("<name>skill-5</name>"))
        assertTrue(context.contains("&amp;"))
    }

    @Test
    fun loadsOnlyImportedSkillResourcesByExactSafeRelativePath() = kotlinx.coroutines.test.runTest {
        val skill = skill("research", "Read [the rubric](references/rubric.md).", enabled = true).copy(
            resources = mapOf("references/rubric.md" to "Use primary sources.", "examples/sample.md" to "Example."),
        )
        val tool = AgentSkillTools.create(listOf(skill)).single()

        val loaded = tool.execute(buildJsonObject {
            put("name", "research")
            put("path", "references/rubric.md")
        })
        assertEquals("references/rubric.md", loaded["path"]?.jsonPrimitive?.content)
        assertEquals("Use primary sources.", loaded["instructions"]?.jsonPrimitive?.content)

        // Android resolves a conventional Markdown link such as
        // `[rubric](./references/rubric.md)` relative to the skill directory.
        val dottedRelativeLink = tool.execute(buildJsonObject {
            put("name", "research")
            put("path", "./references/rubric.md")
        })
        assertEquals("references/rubric.md", dottedRelativeLink["path"]?.jsonPrimitive?.content)
        assertEquals("Use primary sources.", dottedRelativeLink["instructions"]?.jsonPrimitive?.content)

        listOf("../outside", "/absolute", "missing.md").forEach { path ->
            val result = tool.execute(buildJsonObject { put("name", "research"); put("path", path) })
            assertTrue(result["error"] != null)
        }
        val missing = tool.execute(buildJsonObject { put("name", "research"); put("path", "missing.md") })
        assertEquals("resource_unavailable", missing["error"]?.jsonPrimitive?.content)
        val malformed = tool.execute(buildJsonObject {
            put("name", "research")
            putJsonObject("path") { put("nested", "not a path") }
        })
        assertEquals("invalid_arguments", malformed["error"]?.jsonPrimitive?.content)
    }

    @Test
    fun activatesResourceWhenModelCopiesXmlEscapedPathFromPrompt() = kotlinx.coroutines.test.runTest {
        val storedPath = "references/a&b<notes>.md"
        val selected = skill("research", "Read the linked note.", enabled = true).copy(
            resources = mapOf(storedPath to "Imported reference content."),
        )
        val context = AgentSkillTools.promptContext(listOf(selected))
        val tool = AgentSkillTools.create(listOf(selected)).single()

        assertTrue(context.contains("<resource>references/a&amp;b&lt;notes&gt;.md</resource>"))
        val result = tool.execute(buildJsonObject {
            put("name", "research")
            put("path", "references/a&amp;b&lt;notes&gt;.md")
        })

        assertEquals(storedPath, result["path"]?.jsonPrimitive?.content)
        assertEquals("Imported reference content.", result["instructions"]?.jsonPrimitive?.content)
    }

    @Test
    fun publishesBoundedExactResourcePathsOnlyForSelectedEnabledSkills() {
        val selected = skill("research", "Read the linked reference.", enabled = true).copy(
            resources = mapOf(
                "references/rubric & notes.md" to "Use primary sources.",
                "examples/sample.md" to "Example.",
            ),
        )
        val disabled = skill("disabled", "Unavailable.", enabled = false).copy(
            resources = mapOf("private/secret.md" to "secret"),
        )

        val context = AgentSkillTools.promptContext(listOf(disabled, selected))

        assertTrue(context.contains("<resource>examples/sample.md</resource>"))
        assertTrue(context.contains("<resource>references/rubric &amp; notes.md</resource>"))
        assertFalse(context.contains("private/secret.md"))
        assertTrue(context.length <= AgentSkillTools.MAX_PROMPT_CONTEXT_CHARS)
    }

    private fun skill(name: String, body: String, enabled: Boolean) = IndexedSkill(
        metadata = SkillFrontmatter(name, "Description for $name"),
        content = "---\nname: $name\ndescription: Description\n---\n$body",
        enabled = enabled,
    )
}
