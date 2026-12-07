package info.plateaukao.einkbro.unit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InlineDictionaryProviderTest {

    @Test
    fun `normalizeInlineDictionaryKeyword accepts short single-line terms`() {
        assertEquals("落雷", normalizeInlineDictionaryKeyword("  落雷  "))
        assertEquals("hello world", normalizeInlineDictionaryKeyword("hello   world"))
        assertEquals("a".repeat(40), normalizeInlineDictionaryKeyword("a".repeat(40)))
    }

    @Test
    fun `normalizeInlineDictionaryKeyword rejects blank, multiline, and long selections`() {
        assertNull(normalizeInlineDictionaryKeyword(""))
        assertNull(normalizeInlineDictionaryKeyword("   \t "))
        assertNull(normalizeInlineDictionaryKeyword("line1\nline2"))
        assertNull(normalizeInlineDictionaryKeyword("line1\r\nline2"))
        assertNull(normalizeInlineDictionaryKeyword("a".repeat(41)))
    }

    @Test
    fun `parseOnyxResultsJson parses valid entries and skips null or blank explanations`() {
        val json = """
            [
              {
                "originWord": "落雷",
                "candidate": "落雷",
                "explanation": "<p>雷が落ちること。</p>",
                "dictionary": {
                  "name": "大辞林",
                  "styleSheet": ".hw { font-weight: bold; }"
                }
              },
              {
                "originWord": "落雷",
                "explanation": null,
                "dictionary": { "name": "EmptyDict" }
              },
              {
                "originWord": "落雷",
                "explanation": "   ",
                "dictionary": { "name": "BlankDict" }
              },
              {
                "originWord": "落雷",
                "explanation": "<div>lightning strike</div>"
              }
            ]
        """.trimIndent()

        val entries = parseOnyxResultsJson(json, "落雷")
        assertEquals(2, entries.size)
        assertEquals("大辞林", entries[0].dictName)
        assertEquals("落雷", entries[0].headword)
        assertEquals("<p>雷が落ちること。</p>", entries[0].explanationHtml)
        assertEquals(".hw { font-weight: bold; }", entries[0].styleSheet)

        assertEquals("Dictionary 2", entries[1].dictName)
        assertEquals("落雷", entries[1].headword)
        assertEquals("<div>lightning strike</div>", entries[1].explanationHtml)
        assertEquals("", entries[1].styleSheet)
    }

    @Test
    fun `parseOnyxResultsJson prefers storage filename without extension over internal title`() {
        val json = """
            [
              {
                "originWord": "埋没",
                "explanation": "<p>body1</p>",
                "dictionary": {
                  "name": "広辞苑 第四版, 付属資料 (BOOX暫定修正版) +活用語幹",
                  "dictPath": "/storage/emulated/0/dicts/Kojien_4th/Kojien_4th.ifo"
                }
              },
              {
                "originWord": "埋没",
                "explanation": "<p>body2</p>",
                "dictionary": {
                  "name": "ウィクショナリー 日本語-日本語",
                  "dictPath": "/storage/emulated/0/dicts/wiktionary-ja-ja",
                  "files": [
                    "/storage/emulated/0/dicts/wiktionary-ja-ja/ja-ja.css",
                    "/storage/emulated/0/dicts/wiktionary-ja-ja/ja-ja.dict.dz",
                    "/storage/emulated/0/dicts/wiktionary-ja-ja/ja-ja.ifo"
                  ]
                }
              },
              {
                "originWord": "埋没",
                "explanation": "<p>body3</p>",
                "dictionary": {
                  "name": "JMdict Long Title",
                  "dictPath": "/storage/emulated/0/dicts/jmdict-ja-en/jmdict-ja-en.dict.dz"
                }
              },
              {
                "originWord": "test",
                "explanation": "<p>body4</p>",
                "dictionary": {
                  "name": "English Dictionary",
                  "dictPath": "/storage/emulated/0/dicts/EnglishDict/EnglishDict.mdx"
                }
              },
              {
                "originWord": "test",
                "explanation": "<p>body5</p>",
                "dictionary": {
                  "name": "Fallback Dir Dict",
                  "dictPath": "/storage/emulated/0/dicts/Custom.v2"
                }
              }
            ]
        """.trimIndent()

        val entries = parseOnyxResultsJson(json, "埋没")
        assertEquals(5, entries.size)
        assertEquals("Kojien_4th", entries[0].dictName)
        assertEquals("ja-ja", entries[1].dictName)
        assertEquals("jmdict-ja-en", entries[2].dictName)
        assertEquals("EnglishDict", entries[3].dictName)
        assertEquals("Custom.v2", entries[4].dictName)
    }

    @Test
    fun `parseOnyxResultsJson returns empty list on malformed json`() {
        assertTrue(parseOnyxResultsJson("", "word").isEmpty())
        assertTrue(parseOnyxResultsJson("{not-an-array}", "word").isEmpty())
    }
}
