package com.phoneuse.agent

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The skill text an outside agent reads (skills/phone-use/SKILL.md): it exists, names the five served tools and
 * the ref syntax, carries the app's version and its provenance on the lines, and keeps the catalog table —
 * pinned so a rewrite cannot quietly drop what the surface teaches.
 */
class PhoneUseSkillTest {
    private val text: String = (listOf("skills/phone-use/SKILL.md", "../skills/phone-use/SKILL.md")
        .map(::File).firstOrNull { it.exists() } ?: error("skills/phone-use/SKILL.md not found")).readText()

    @Test fun theSkillTextNamesTheSurfaceItTeaches() {
        for (tool in listOf("get_screen", "tap", "type_text", "batch", "wait")) assertTrue(tool, text.contains(tool))
        assertTrue(text.contains("@s1:e3")) // 레프 문법 (ref syntax)
        assertTrue(text.contains("표면: 앱 11/0.1.0")) // 버전 줄 (version line)
        assertTrue(text.contains("도구 다섯: get_screen, tap, type_text, batch, wait"))
        assertTrue(text.contains("name: phone-use")) // 헤더 (header)
        assertTrue(text.contains("agent-desktop") && text.contains("Apache-2.0")) // 출처 규율 (provenance)
        assertTrue(text.contains("OpenPhoneUse") && text.contains("MIT")) // 기반 (base)
        assertTrue(text.contains("| tap | 배달 | delivered_unverified | unsafe |")) // 카탈로그 표 (catalog)
    }
}