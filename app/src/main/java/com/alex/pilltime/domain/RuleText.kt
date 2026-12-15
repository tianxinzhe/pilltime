package com.alex.pilltime.domain

import com.alex.pilltime.data.entity.Schedule
import com.alex.pilltime.domain.model.AnchorType
import com.alex.pilltime.domain.model.MealType

/**
 * 规则整句回显的文案来源。UI 层用 strings.xml 实现，本层不得出现硬编码文案。
 */
interface RuleTextResources {
    fun daily(dosePhrase: String): String
    fun everyOtherDay(dosePhrase: String): String
    fun everyNDays(days: Int, dosePhrase: String): String
    fun weekly(days: String, dosePhrase: String): String
    fun monthly(day: Int, dosePhrase: String): String
    fun clockPhrase(doseText: String, timeText: String): String
    fun mealPhrase(doseText: String, meal: MealType, offsetMin: Int): String

    /** 睡时锚点的整句片段：offset 为负表示睡前若干分钟。 */
    fun bedtimePhrase(doseText: String, minutesBefore: Int): String

    fun weekdayList(mask: Int): String
}

/** 剂量与时刻的已本地化片段。 */
data class RuleTextInput(val doseText: String, val timeText: String)

/**
 * 只拼锚点与剂量的片段（不含重复节奏），供多剂次预览逐条列出。
 */
fun Schedule.describeAnchor(
    resources: RuleTextResources,
    doseText: String,
    timeText: String
): String = when (anchorType) {
    AnchorType.CLOCK -> resources.clockPhrase(doseText, timeText)
    AnchorType.MEAL -> {
        val meal = mealType ?: MealType.BREAKFAST
        when {
            meal != MealType.BEDTIME -> resources.mealPhrase(doseText, meal, offsetMin)
            // 睡前没有"之前之后"这组饭点关系，单独成句，避免"睡前前"
            offsetMin < 0 -> resources.bedtimePhrase(doseText, -offsetMin)
            // 正数（历史数据）退化为"睡前"，不渲染"睡前后"
            else -> resources.mealPhrase(doseText, meal, 0)
        }
    }
}

/**
 * 组合成一句完整的规则描述。
 * 先由锚点与剂量得到 dosePhrase，再按节奏选择整句模板，禁止片段拼接。
 */
fun Schedule.describeRule(resources: RuleTextResources, input: RuleTextInput): String {
    val dosePhrase = describeAnchor(resources, input.doseText, input.timeText)
    weekdaysMask?.let { mask ->
        return resources.weekly(resources.weekdayList(mask), dosePhrase)
    }
    monthlyDay?.let { day ->
        return resources.monthly(day, dosePhrase)
    }
    return when {
        everyNDays <= 1 -> resources.daily(dosePhrase)
        everyNDays == 2 -> resources.everyOtherDay(dosePhrase)
        else -> resources.everyNDays(everyNDays, dosePhrase)
    }
}