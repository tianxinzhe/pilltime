package com.alex.pilltime.scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 文字系统选择：早期实现固定用 Latin 模型，中文药盒一个字符都认不出来。
 */
class OcrScriptsTest {

    @Test
    fun `中文用汉字模型`() {
        assertEquals(OcrScript.CHINESE, ocrScriptFor("zh"))
        assertEquals(OcrScript.CHINESE, ocrScriptFor("zh-CN"))
        assertEquals(OcrScript.CHINESE, ocrScriptFor("zh-TW"))
    }

    @Test
    fun `日文韩文天城文各自用对应模型`() {
        assertEquals(OcrScript.JAPANESE, ocrScriptFor("ja"))
        assertEquals(OcrScript.KOREAN, ocrScriptFor("ko"))
        assertEquals(OcrScript.DEVANAGARI, ocrScriptFor("hi"))
        assertEquals(OcrScript.DEVANAGARI, ocrScriptFor("mr"))
        assertEquals(OcrScript.DEVANAGARI, ocrScriptFor("ne"))
    }

    @Test
    fun `拉丁语系走拉丁模型`() {
        listOf("en", "de", "es", "pt", "it", "vi", "id").forEach { language ->
            assertEquals("$language 应该走拉丁模型", OcrScript.LATIN, ocrScriptFor(language))
        }
    }

    @Test
    fun `阿拉伯语与泰文没有模型`() {
        assertNull(ocrScriptFor("ar"))
        assertNull(ocrScriptFor("th"))
        assertTrue(ocrScriptCandidates("ar").isEmpty())
        assertTrue(ocrScriptCandidates("th").isEmpty())
    }

    @Test
    fun `拉丁语言识别不出时回退到中文模型`() {
        // 跨境购药、进口药常见：英文用户扫到中文药盒
        assertEquals(listOf(OcrScript.LATIN, OcrScript.CHINESE), ocrScriptCandidates("en"))
    }

    @Test
    fun `非拉丁模型本身也能识别拉丁文字 不需要再叠拉丁模型`() {
        assertEquals(listOf(OcrScript.CHINESE), ocrScriptCandidates("zh"))
        assertEquals(listOf(OcrScript.JAPANESE), ocrScriptCandidates("ja"))
        assertEquals(listOf(OcrScript.KOREAN), ocrScriptCandidates("ko"))
        assertEquals(listOf(OcrScript.DEVANAGARI), ocrScriptCandidates("hi"))
    }

    @Test
    fun `语言标签大小写不敏感`() {
        assertEquals(OcrScript.CHINESE, ocrScriptFor("ZH"))
        assertEquals(OcrScript.LATIN, ocrScriptFor("DE"))
    }
}