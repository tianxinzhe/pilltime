package com.alex.pilltime.scan

import com.alex.pilltime.domain.model.MedicineForm

/**
 * 药盒上识别出的表单字段。所有字段都是字面匹配结果，
 * 没匹配到的位置保持 null，不填默认值、不猜。
 */
data class MedicineBoxInfo(
    val nameCandidates: List<String>,
    val form: MedicineForm? = null,
    val specValue: Double? = null,
    val specUnit: String? = null,   // 归一化为 mg / mcg / g / ml / U
    val packSize: Int? = null
)

/**
 * 从 OCR 按行文本里挑出药名、剂型、规格与每盒数量。
 *
 * 原则：只做字面匹配。不做医学推断、不做单位换算（0.5g 不会变成 500mg）、
 * 不做包装乘法（12片×2板 只取 12），识别不到就返回 null。
 */
object MedicineBoxParser {

    /**
     * 剂型关键词按优先级排列，先命中先返回。
     * 顺序很关键：滴眼液同时含「液」与「滴」，必须让 DROPS 先判定，
     * 否则会被当成液体；同理鼻喷剂要排在液体之前。
     */
    private val FORM_RULES: List<Pair<MedicineForm, List<String>>> = listOf(
        MedicineForm.DROPS to listOf("滴眼", "滴耳", "滴鼻", "滴剂", "drops"),
        MedicineForm.SPRAY to listOf("喷雾", "鼻喷", "spray"),
        MedicineForm.PEN to listOf("注射笔", "笔芯", "预充", "insulin pen"),
        MedicineForm.LIQUID to listOf(
            "口服液", "糖浆", "溶液", "混悬", "solution", "syrup", "suspension"
        ),
        MedicineForm.CAPSULE to listOf("胶囊", "capsule"),
        MedicineForm.TABLET to listOf("片", "tablet")
    )

    /**
     * 「数字 + 单位」。多字单位写在前面，避免 mg 抢先吃掉 mcg 的边角；
     * 数字允许小数与省略整数位的写法（0.5 / .5）。
     */
    private val SPEC_REGEX = Regex(
        "(\\d+(?:\\.\\d+)?|\\.\\d+)\\s*(万单位|毫克|微克|毫升|单位|μg|mcg|mg|ml|iu|ug|g|u)",
        RegexOption.IGNORE_CASE
    )

    /** 规格单位只做写法归一化，不做量的换算。 */
    private val SPEC_UNIT_ALIASES: Map<String, String> = mapOf(
        "mg" to "mg", "毫克" to "mg",
        "mcg" to "mcg", "μg" to "mcg", "ug" to "mcg", "微克" to "mcg",
        "g" to "g", "克" to "g",
        "ml" to "ml", "毫升" to "ml",
        "iu" to "U", "u" to "U", "单位" to "U", "万单位" to "U"
    )

    /** 含这些词的行里出现的数字+单位更像规格，优先采用。 */
    private val SPEC_HINTS = listOf("规格", "含量", "strength")

    /**
     * 每盒数量：数字 + 计件单位。取字面第一个，
     * 「12片×2板」不会相乘成 24，因为 板 不在计件单位里。
     */
    private val PACK_REGEX = Regex(
        "(\\d{1,4})\\s*(片|粒|袋|支|瓶|枚|tablets|capsules)",
        RegexOption.IGNORE_CASE
    )

    /** 「1片/1支」多半是用法说明，数量限定在这个区间才算每盒数量。 */
    private val PACK_SIZE_RANGE = 2..1000

    fun parse(lines: List<String>): MedicineBoxInfo {
        val spec = detectSpec(lines)
        return MedicineBoxInfo(
            // 药名沿用原有候选逻辑，保证"挑药名"的行为不变
            nameCandidates = MedicineNameExtractor.extract(lines),
            form = detectForm(lines),
            specValue = spec?.first,
            specUnit = spec?.second,
            packSize = detectPackSize(lines)
        )
    }

    /** 按优先级扫描所有行，第一个命中的剂型胜出。 */
    private fun detectForm(lines: List<String>): MedicineForm? {
        if (lines.isEmpty()) return null
        val texts = lines.map { it.lowercase() }
        for ((form, keywords) in FORM_RULES) {
            val hit = texts.any { text -> keywords.any { text.contains(it) } }
            if (hit) return form
        }
        return null
    }

    /**
     * 先在含「规格/含量/strength」的行里找，找不到再退回全文第一个匹配。
     * 全文用空格拼接，允许 OCR 把 "500" 与 "mg" 拆到两行时仍能配对。
     */
    private fun detectSpec(lines: List<String>): Pair<Double, String>? {
        if (lines.isEmpty()) return null
        val hintMatch = lines
            .filter { line -> SPEC_HINTS.any { line.lowercase().contains(it) } }
            .firstNotNullOfOrNull { line -> matchSpec(line) }
        if (hintMatch != null) return hintMatch
        return matchSpec(lines.joinToString(" "))
    }

    private fun matchSpec(text: String): Pair<Double, String>? {
        val match = SPEC_REGEX.find(text) ?: return null
        val value = match.groupValues[1].toDoubleOrNull() ?: return null
        val unit = SPEC_UNIT_ALIASES[match.groupValues[2].lowercase()] ?: return null
        return value to unit
    }

    /** 取字面第一个落在合法区间内的「数字 + 计件单位」，不做任何相乘或取整推断。 */
    private fun detectPackSize(lines: List<String>): Int? {
        if (lines.isEmpty()) return null
        val text = lines.joinToString(" ")
        for (match in PACK_REGEX.findAll(text)) {
            val value = match.groupValues[1].toIntOrNull() ?: continue
            if (value in PACK_SIZE_RANGE) return value
        }
        return null
    }
}