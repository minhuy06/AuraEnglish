package com.example.auraenglish.vocab

import com.example.auraenglish.vocab.helper.VocabLookupHelper
import com.example.auraenglish.vocab.helper.VocabLookupResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VocabLookupHelperTest {

    @Test
    fun normalizeWord_trimsAndCollapsesWhitespace() {
        assertEquals("make up", VocabLookupHelper.normalizeWord("   make    up  "))
        assertEquals("", VocabLookupHelper.normalizeWord("   "))
    }

    @Test
    fun shouldLookup_requiresAtLeastTwoCharsWithLatinLetter() {
        assertFalse(VocabLookupHelper.shouldLookup(""))
        assertFalse(VocabLookupHelper.shouldLookup("a"))
        assertFalse(VocabLookupHelper.shouldLookup("1234"))
        assertTrue(VocabLookupHelper.shouldLookup("go"))
        assertTrue(VocabLookupHelper.shouldLookup("negotiate"))
        assertTrue(VocabLookupHelper.shouldLookup("take off"))
    }

    @Test
    fun isSingleEnglishWord_distinguishesWordFromPhrase() {
        assertTrue(VocabLookupHelper.isSingleEnglishWord("schedule"))
        assertTrue(VocabLookupHelper.isSingleEnglishWord("well-known"))
        assertTrue(VocabLookupHelper.isSingleEnglishWord("don't"))
        assertFalse(VocabLookupHelper.isSingleEnglishWord("look up"))
        assertFalse(VocabLookupHelper.isSingleEnglishWord("123"))
    }

    @Test
    fun mapPartOfSpeech_mapsStandardDictionaryValuesToUiTags() {
        assertEquals(VocabLookupHelper.POS_NOUN, VocabLookupHelper.mapPartOfSpeech("noun"))
        assertEquals(VocabLookupHelper.POS_VERB, VocabLookupHelper.mapPartOfSpeech("VERB"))
        assertEquals(VocabLookupHelper.POS_ADJ, VocabLookupHelper.mapPartOfSpeech("Adjective"))
        assertEquals(VocabLookupHelper.POS_ADV, VocabLookupHelper.mapPartOfSpeech("adverb"))
        assertNull(VocabLookupHelper.mapPartOfSpeech("preposition"))
        assertNull(VocabLookupHelper.mapPartOfSpeech(null))
    }

    @Test
    fun normalizePhonetic_wrapsIpaWithSlashes() {
        assertEquals("/ˈskedʒ.uːl/", VocabLookupHelper.normalizePhonetic("ˈskedʒ.uːl"))
        assertEquals("/ˈskedʒ.uːl/", VocabLookupHelper.normalizePhonetic("/ˈskedʒ.uːl/"))
        assertEquals("/ˈskedʒ.uːl/", VocabLookupHelper.normalizePhonetic("[ˈskedʒ.uːl]"))
        assertEquals("", VocabLookupHelper.normalizePhonetic("  "))
        assertEquals("", VocabLookupHelper.normalizePhonetic(null))
    }

    @Test
    fun formatMeaning_capitalizesAndFiltersUnchangedWords() {
        assertEquals("Đàm phán", VocabLookupHelper.formatMeaning("đàm phán", "negotiate"))
        assertEquals("Lịch trình", VocabLookupHelper.formatMeaning("  lịch   trình ", "schedule"))
        assertEquals("", VocabLookupHelper.formatMeaning("Negotiate", "negotiate"))
        assertEquals("", VocabLookupHelper.formatMeaning("", "schedule"))
    }

    @Test
    fun buildUrls_encodeSpacesSafely() {
        val gUrl = VocabLookupHelper.buildGoogleTranslateUrl("take off")
        assertTrue(gUrl.contains("sl=en&tl=vi"))
        assertTrue(gUrl.contains("q=take+off"))

        val mUrl = VocabLookupHelper.buildMyMemoryUrl("take off")
        assertTrue(mUrl.contains("langpair=en|vi"))
        assertTrue(mUrl.contains("q=take+off"))

        val dUrl = VocabLookupHelper.buildDictionaryUrl("Negotiate")
        assertTrue(dUrl.endsWith("/entries/en/negotiate"))
    }

    @Test
    fun lookupResult_hasAnyDataReflectsNonEmptyFields() {
        assertFalse(VocabLookupResult().hasAnyData)
        assertTrue(VocabLookupResult(meaningVi = "Đàm phán").hasAnyData)
        assertTrue(VocabLookupResult(phonetic = "/nɪˈɡəʊʃieɪt/").hasAnyData)
        assertTrue(VocabLookupResult(posTag = VocabLookupHelper.POS_VERB).hasAnyData)
    }
}
