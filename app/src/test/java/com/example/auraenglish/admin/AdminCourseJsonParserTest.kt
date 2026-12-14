package com.example.auraenglish.admin

import com.example.auraenglish.admin.data.AdminCourseJsonParser
import com.example.auraenglish.admin.data.AdminCourseWordItem
import com.example.auraenglish.admin.data.AdminGrammarQuestionItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdminCourseJsonParserTest {

    @Test
    fun normalizePosTag_mapsShortAndFullFormsToStandardTags() {
        assertEquals(AdminCourseJsonParser.POS_NOUN, AdminCourseJsonParser.normalizePosTag("n"))
        assertEquals(AdminCourseJsonParser.POS_NOUN, AdminCourseJsonParser.normalizePosTag("noun"))
        assertEquals(AdminCourseJsonParser.POS_VERB, AdminCourseJsonParser.normalizePosTag("VERB"))
        assertEquals(AdminCourseJsonParser.POS_ADJ, AdminCourseJsonParser.normalizePosTag("adj"))
        assertEquals(AdminCourseJsonParser.POS_ADV, AdminCourseJsonParser.normalizePosTag("adverb"))
        assertEquals(AdminCourseJsonParser.POS_VERB, AdminCourseJsonParser.normalizePosTag("(v) Động từ"))
        assertEquals(AdminCourseJsonParser.POS_NOUN, AdminCourseJsonParser.normalizePosTag(""))
    }

    @Test
    fun normalizePhonetic_wrapsWithSlashesOrReturnsDefault() {
        assertEquals("/ˈdedlaɪn/", AdminCourseJsonParser.normalizePhonetic("ˈdedlaɪn"))
        assertEquals("/ˈdedlaɪn/", AdminCourseJsonParser.normalizePhonetic("/ˈdedlaɪn/"))
        assertEquals("/.../", AdminCourseJsonParser.normalizePhonetic("  "))
        assertEquals("/.../", AdminCourseJsonParser.normalizePhonetic(null))
    }

    @Test
    fun parseCorrectIndex_supportsBothLettersAndNumbers() {
        assertEquals(0, AdminCourseJsonParser.parseCorrectIndex("A"))
        assertEquals(1, AdminCourseJsonParser.parseCorrectIndex("b"))
        assertEquals(2, AdminCourseJsonParser.parseCorrectIndex("C"))
        assertEquals(3, AdminCourseJsonParser.parseCorrectIndex("D"))
        assertEquals(0, AdminCourseJsonParser.parseCorrectIndex(0))
        assertEquals(3, AdminCourseJsonParser.parseCorrectIndex(3))
        assertEquals(2, AdminCourseJsonParser.parseCorrectIndex("2"))
        assertNull(AdminCourseJsonParser.parseCorrectIndex("E"))
        assertNull(AdminCourseJsonParser.parseCorrectIndex(4))
        assertNull(AdminCourseJsonParser.parseCorrectIndex(-1))
        assertNull(AdminCourseJsonParser.parseCorrectIndex(null))
    }

    @Test
    fun formatPreviews_includeWordMeaningAndCorrectLetter() {
        val vocabPreview = AdminCourseJsonParser.formatVocabPreview(
            listOf(
                AdminCourseWordItem(
                    id = "1",
                    word = "Negotiate",
                    phonetic = "/nɪˈɡəʊʃieɪt/",
                    posTag = "(v) Động từ",
                    meaning = "Đàm phán",
                    example = ""
                )
            )
        )
        assertTrue(vocabPreview.contains("1. Negotiate /nɪˈɡəʊʃieɪt/ [(v) Động từ] → Đàm phán"))

        val grammarPreview = AdminCourseJsonParser.formatGrammarPreview(
            listOf(
                AdminGrammarQuestionItem(
                    id = "1",
                    order = 1,
                    content = "If I ___ time, I would go.",
                    options = listOf("have", "had", "has", "having"),
                    correctIndex = 1,
                    explanationRule = "Type 2",
                    explanationExample = ""
                )
            )
        )
        assertTrue(grammarPreview.contains("1. If I ___ time, I would go. → Đáp án: B"))
    }
}
