package com.phoneuse.agent

import com.phoneuse.mcp.McpSurface
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The resilience catalog — DESIGN.md's 내성 카탈로그 section and the skill text's copy of it — must say what
 * the served specs' envelopes actually say: every served tool's row against Refs' own defaults (action,
 * refusal, snapshot), the refusal rows against Refs.error, and all four delivery values over retry
 * safe/unsafe/unknown. One table in two files, pinned to the code.
 */
class ResilienceCatalogPinTest {
    private fun table(rel: String): List<List<String>> {
        val file = listOf(File(rel), File("../$rel")).firstOrNull { it.exists() } ?: error("$rel not found")
        val section = file.readText().substringAfter("## 내성 카탈로그").substringBefore("\n## ")
        return section.lines()
            .filter { it.startsWith("|") }
            .map { it.split("|").map(String::trim).filter(String::isNotEmpty) }
            .filter { it.size == 4 && it[2] != "delivery" && !it[0].startsWith("---") }
    }

    private fun refused() =
        Json.parseToJsonElement(Refs.error("tap", "STALE_REF", "m", "s", "reobserve"))
            .jsonObject["error"]!!.jsonObject["disposition"]!!.jsonObject

    @Test fun theCatalogSaysWhatTheEnvelopesSay() {
        val design = table("DESIGN.md")
        val skill = table("skills/phone-use/SKILL.md")
        assertEquals(design, skill) // 스킬텍스트에 반영: the same table in both files
        for (tool in McpSurface.TOOLS) {
            val row = design.single { it[0] == tool }
            val expected = if (tool == "get_screen") {
                assertTrue(Refs.screenData(null)["disposition"] == null) // 읽기는 배달하지 않는다
                listOf("none", "safe")
            } else {
                val d = Refs.actionData(tool, null)["disposition"]!!.jsonObject
                listOf(d["delivery"]!!.jsonPrimitive.content, d["retry"]!!.jsonPrimitive.content)
            }
            assertEquals(tool, expected, listOf(row[2], row[3]))
        }
        val refusal = refused()
        for (row in design.filter { it[2] == "not_delivered" }) {
            assertEquals(
                listOf(refusal["delivery"]!!.jsonPrimitive.content, refusal["retry"]!!.jsonPrimitive.content),
                listOf(row[2], row[3]),
            )
        }
        val deliveries = design.map { it[2] }.toSet()
        val retries = design.map { it[3] }.toSet()
        assertTrue(
            deliveries.containsAll(listOf("not_delivered", "delivery_uncertain", "delivered_unverified", "delivered_verified")),
        )
        assertTrue(retries.containsAll(listOf("safe", "unsafe", "unknown")))
    }
}