package com.alex.pilltime.scan

import android.content.Context
import android.net.Uri
import com.alex.pilltime.ui.text.appLocale
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * ML Kit 端侧识别封装：文字识别与条码扫描都使用 bundled 模型，
 * 图片只在内存与本机模型间流转，识别全程离线，不会发起网络请求。
 * 所有异常都被吞掉并返回空结果，识别不可用时不影响手工录入。
 *
 * 文字识别按**当前应用语言的文字系统**选模型（拉丁/汉字/日文/韩文/天城文）。
 * 早期版本固定用 Latin 模型，导致中文药盒一个字符都认不出来。
 */
class MlKitRecognizer {

    /**
     * 识别器按文字系统缓存：模型初始化有成本，一次扫描回退到第二个模型时不必重建。
     * 实例随 ViewModel 存活，扫描结束后不显式 close（重建一次比多留一个对象更贵）。
     */
    private val clients = mutableMapOf<OcrScript, TextRecognizer>()

    /**
     * 当前语言下是否提供识别能力。
     * 阿拉伯语、泰文没有 ML Kit 模型，直接返回 false，让界面隐藏识别入口——
     * 给一个点了必然失败的按钮，比没有按钮更糟。
     */
    fun isAvailable(context: Context): Boolean {
        if (ocrScriptCandidates(context.appLocale().language).isEmpty()) return false
        return runCatching {
            val loader = context.classLoader
            Class.forName("com.google.mlkit.vision.text.TextRecognition", false, loader)
            Class.forName("com.google.mlkit.vision.text.latin.TextRecognizerOptions", false, loader)
            Class.forName("com.google.mlkit.vision.barcode.BarcodeScanning", false, loader)
            Class.forName("com.google.mlkit.vision.barcode.common.Barcode", false, loader)
        }.isSuccess
    }

    /**
     * 返回识别出的按行文本；失败或没有结果时返回空列表。
     *
     * 按 [ocrScriptCandidates] 的顺序逐个模型尝试，第一个出结果的胜出。
     */
    suspend fun recognizeText(context: Context, uri: Uri): List<String> =
        withContext(Dispatchers.IO) {
            val candidates = ocrScriptCandidates(context.appLocale().language)
            for (script in candidates) {
                val lines = runCatching {
                    val image = InputImage.fromFilePath(context, uri)
                    clientFor(script).process(image).awaitResult()
                }.getOrNull()
                    ?.textBlocks
                    ?.flatMap { block -> block.lines.map { line -> line.text } }
                    .orEmpty()
                if (lines.isNotEmpty()) return@withContext lines
            }
            emptyList()
        }

    /** 返回首个条码值；失败或没有条码时返回 null。条码与文字系统无关，任何语言都可用。 */
    suspend fun recognizeBarcode(context: Context, uri: Uri): String? =
        withContext(Dispatchers.IO) {
            runCatching {
                val image = InputImage.fromFilePath(context, uri)
                val client = BarcodeScanning.getClient()
                try {
                    client.process(image).awaitResult()
                } finally {
                    client.close()
                }
            }.getOrNull()
                ?.firstOrNull()
                ?.rawValue
        }

    private fun clientFor(script: OcrScript): TextRecognizer =
        clients.getOrPut(script) {
            TextRecognition.getClient(
                when (script) {
                    OcrScript.LATIN -> TextRecognizerOptions.DEFAULT_OPTIONS
                    OcrScript.CHINESE -> ChineseTextRecognizerOptions.Builder().build()
                    OcrScript.JAPANESE -> JapaneseTextRecognizerOptions.Builder().build()
                    OcrScript.KOREAN -> KoreanTextRecognizerOptions.Builder().build()
                    OcrScript.DEVANAGARI -> DevanagariTextRecognizerOptions.Builder().build()
                }
            )
        }

    /** 用协程桥接 GMS Task，避免额外引入 kotlinx-coroutines-play-services。 */
    private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { continuation ->
        addOnSuccessListener { result ->
            if (continuation.isActive) continuation.resume(result)
        }
        addOnFailureListener { error ->
            if (continuation.isActive) continuation.resumeWithException(error)
        }
        addOnCanceledListener {
            continuation.cancel()
        }
    }
}