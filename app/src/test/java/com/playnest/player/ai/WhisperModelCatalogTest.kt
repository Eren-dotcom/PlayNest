package com.playnest.player.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WhisperModelCatalogTest {
    @Test
    fun `catalog pins official archive sizes and hashes`() {
        val expected = mapOf(
            "tiny.en" to (118_071_777L to "2bd6cf965c8bb3e068ef9fa2191387ee63a9dfa2a4e37582a8109641c20005dd"),
            "tiny" to (116_204_861L to "c46116994e539aa165266d96b325252728429c12535eb9d8b6a2b10f129e66b1"),
            "base.en" to (208_576_005L to "475bc7052ce299c007f6d5d5407ba8601f819a2867f6eecee510ed17df581542"),
            "base" to (207_557_382L to "911b2083efd7c0dca2ac3b358b75222660dc09fb716d64fbfc417ba6c99ff3de"),
            "small.en" to (635_693_775L to "0cdba2b8aaab69e04847f3427cc9709574112e67913a1a84b7fec3a8729faa9a"),
            "small" to (639_387_718L to "486a46afbb7ba798507190ffe02fea2dd726049af212e774537efac6afb210a6"),
            "medium.en" to (1_905_872_689L to "73d95c169a410b5f23a79f8901374b26e0a16a09ea7f02b5e1db983f4cdfdd67"),
            "medium" to (1_931_372_882L to "614b1172557049069d846c29d9399640bce83a4dd6c580decebd9ce2a4f32c33"),
        )
        assertEquals(expected.size, WhisperModelCatalog.options.size)
        assertEquals(expected.size, WhisperModelCatalog.options.map { it.id }.distinct().size)
        expected.forEach { (id, values) ->
            val option = WhisperModelCatalog.find(id)
            assertTrue("missing $id", option != null)
            assertEquals(values.first, option!!.archiveSizeBytes)
            assertEquals(values.second, option.sha256)
            assertTrue(option.sha256.matches(Regex("[0-9a-f]{64}")))
            assertEquals(
                "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/${option.archiveName}",
                option.url,
            )
        }
    }

    @Test
    fun `english models declare language and multilingual models detect it`() {
        assertEquals("en", WhisperModelCatalog.find("small.en")?.defaultLanguage)
        assertNull(WhisperModelCatalog.find("small")?.defaultLanguage)
        assertEquals("English only", WhisperModelCatalog.find("base.en")?.languageLabel)
        assertEquals("Multilingual", WhisperModelCatalog.find("base")?.languageLabel)
    }

    @Test
    fun `archive selection accepts only required int8 files`() {
        val option = WhisperModelCatalog.find("small.en")!!
        val root = "sherpa-onnx-whisper-small.en/"
        assertEquals(
            WhisperFileKind.ENCODER,
            whisperFileKind(root + "small.en-encoder.int8.onnx", option),
        )
        assertEquals(
            WhisperFileKind.DECODER,
            whisperFileKind(root + "small.en-decoder.int8.onnx", option),
        )
        assertEquals(
            WhisperFileKind.TOKENS,
            whisperFileKind(root + "small.en-tokens.txt", option),
        )
        assertNull(whisperFileKind(root + "small.en-encoder.onnx", option))
        assertNull(whisperFileKind(root + "other-small.en-encoder.int8.onnx", option))
    }

    @Test
    fun `fp32 is limited to models whose extracted files fit the store cap`() {
        listOf("tiny.en", "tiny", "base.en", "base", "small.en", "small").forEach { id ->
            assertTrue("FP32 should be available for $id", WhisperModelCatalog.find(id)!!.supportsFp32)
        }
        assertFalse(WhisperModelCatalog.find("medium.en")!!.supportsFp32)
        assertFalse(WhisperModelCatalog.find("medium")!!.supportsFp32)
    }

    @Test
    fun `precision selects matching encoder decoder files and output names`() {
        val option = WhisperModelCatalog.find("small.en")!!
        val root = "sherpa-onnx-whisper-small.en/"
        assertEquals(
            WhisperFileKind.ENCODER,
            whisperFileKind(root + "small.en-encoder.onnx", option, WhisperModelPrecision.FP32),
        )
        assertEquals(
            WhisperFileKind.DECODER,
            whisperFileKind(root + "small.en-decoder.onnx", option, WhisperModelPrecision.FP32),
        )
        assertNull(whisperFileKind(root + "small.en-encoder.int8.onnx", option, WhisperModelPrecision.FP32))
        assertEquals("encoder.onnx", whisperOutputName(WhisperFileKind.ENCODER, WhisperModelPrecision.FP32))
        assertEquals("decoder.int8.onnx", whisperOutputName(WhisperFileKind.DECODER, WhisperModelPrecision.INT8))
        assertEquals("tokens.txt", whisperOutputName(WhisperFileKind.TOKENS, WhisperModelPrecision.FP32))
        assertNull(
            whisperFileKind(
                "sherpa-onnx-whisper-medium.en/medium.en-encoder.onnx",
                WhisperModelCatalog.find("medium.en")!!,
                WhisperModelPrecision.FP32,
            ),
        )
    }

    @Test
    fun `unsafe archive paths are not selected`() {
        val option = WhisperModelCatalog.find("tiny")!!
        assertNull(whisperFileKind("../tiny-encoder.int8.onnx", option))
        assertNull(whisperFileKind("/tiny-encoder.int8.onnx", option))
        assertNull(whisperFileKind("folder\\..\\tiny-encoder.int8.onnx", option))
        assertEquals(
            WhisperFileKind.ENCODER,
            whisperFileKind("./sherpa-onnx-whisper-tiny/tiny-encoder.int8.onnx", option),
        )
    }
}
