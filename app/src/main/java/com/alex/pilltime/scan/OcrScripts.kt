package com.alex.pilltime.scan

/**
 * ML Kit 端侧文字识别支持的 5 种文字系统。
 *
 * 只有这 5 种：拉丁、汉字、天城文、日文、韩文。
 * 阿拉伯语、泰文、西里尔文等**没有对应模型**，离线无法识别——
 * 要支持只能走云端 OCR，那会同时破坏「不联网」和「图片不出本机」两条红线。
 */
enum class OcrScript { LATIN, CHINESE, JAPANESE, KOREAN, DEVANAGARI }

/**
 * 把语言标签映射到要用的识别模型；不支持返回 null。
 *
 * 注意：这是**语言 → 文字系统**的映射，不是语言识别。
 * 例如 hi / mr / ne / sa 都写天城文，共用同一个模型。
 */
fun ocrScriptFor(language: String): OcrScript? {
    // 只取主语言子标签：Locale 可能给 "zh"、"zh-CN"、"zh_TW"，都要归到汉字模型
    val tag = language.substringBefore('-').substringBefore('_').lowercase()
    return when (tag) {
        "zh" -> OcrScript.CHINESE
        "ja" -> OcrScript.JAPANESE
        "ko" -> OcrScript.KOREAN
        "hi", "mr", "ne", "sa" -> OcrScript.DEVANAGARI
        // ML Kit 无阿拉伯语、泰文模型，这两个语言下不提供识别入口
        "ar", "th" -> null
        else -> OcrScript.LATIN
    }
}

/**
 * 一次扫图要尝试的模型顺序。
 *
 * - 拉丁语言：先拉丁；识别不出再试中文——覆盖「英文用户扫中文药盒」的情况
 *   （跨境购药、进口药常见），这是唯一值得多跑一次的场景。
 * - 中日韩/天城文语言：这些模型**本身也能识别拉丁文字**，所以一次就够，
 *   没必要再叠一个拉丁模型。
 * - 阿拉伯语/泰文：返回空列表，调用方据此隐藏识别入口。
 */
fun ocrScriptCandidates(language: String): List<OcrScript> = when (val primary = ocrScriptFor(language)) {
    null -> emptyList()
    OcrScript.LATIN -> listOf(OcrScript.LATIN, OcrScript.CHINESE)
    else -> listOf(primary)
}