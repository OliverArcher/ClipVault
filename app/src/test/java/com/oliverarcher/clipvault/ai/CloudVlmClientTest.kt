package com.oliverarcher.clipvault.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class CloudVlmClientTest {

    private val client = CloudVlmClient()

    @Test
    fun buildEndpoint_normalizesCommonVariants() {
        assertEquals("https://api.example.com/v1", CloudVlmClient.buildEndpoint("https://api.example.com"))
        assertEquals("https://api.example.com/v1", CloudVlmClient.buildEndpoint("https://api.example.com/"))
        assertEquals("https://api.example.com/v1", CloudVlmClient.buildEndpoint("https://api.example.com/v1"))
        assertEquals("https://api.example.com/v1", CloudVlmClient.buildEndpoint("https://api.example.com/v1/chat/completions"))
        assertEquals("https://api.example.com/v1", CloudVlmClient.buildEndpoint("https://api.example.com/chat/completions"))
    }

    @Test
    fun parseVlmResponse_parsesMarkdownWrappedJson() {
        val raw = """
            {
              "choices": [{
                "message": {
                  "content": "```json\n{\"tags\": [\"发票\", \"报销\"], \"ocr_text\": \"金额 100 元\"}\n```"
                }
              }]
            }
        """.trimIndent()
        val result = client.parseVlmResponse(raw)
        assertNotNull(result)
        assertEquals(listOf("发票", "报销"), result!!.tags)
        assertEquals("金额 100 元", result.ocrText)
    }

    @Test
    fun parseVlmResponse_fallsBackToReasoningAndRescuesTruncatedTags() {
        val raw = """
            {
              "choices": [{
                "message": {
                  "content": "",
                  "reasoning": "思考中... {\"tags\": [\"手机\", \"截图\"], \"ocr_text\": \"未闭合的文本"
                }
              }]
            }
        """.trimIndent()
        val result = client.parseVlmResponse(raw)
        assertNotNull(result)
        assertEquals(listOf("手机", "截图"), result!!.tags)
        assertNull(result.ocrText)
    }

    @Test
    fun parseVlmResponse_sanitizesControlCharsInOcrText() {
        val raw = """{"choices":[{"message":{"content":"{\"tags\":[\"文档\"],\"ocr_text\":\"第一行\n第二行\"}"}}]}"""
        val result = client.parseVlmResponse(raw)
        assertNotNull(result)
        assertEquals(listOf("文档"), result!!.tags)
        assertEquals("第一行 第二行", result.ocrText)
    }

    @Test
    fun parseVlmResponse_extractsJsonFromReasoningContentAfterEarlierBraces() {
        val raw = """
            {
              "choices": [{
                "message": {
                  "content": "",
                  "reasoning_content": "先参考模板 {\"example\": 1}，最终结果是 {\"tags\": [\"漫画\", \"B站\"], \"ocr_text\": \"弹幕内容\"}"
                }
              }]
            }
        """.trimIndent()
        val result = client.parseVlmResponse(raw)
        assertNotNull(result)
        assertEquals(listOf("漫画", "B站"), result!!.tags)
        assertEquals("弹幕内容", result.ocrText)
    }
}
