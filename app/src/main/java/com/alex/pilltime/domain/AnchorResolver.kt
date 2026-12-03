package com.alex.pilltime.domain

import com.alex.pilltime.data.entity.Schedule
import com.alex.pilltime.domain.model.AnchorType
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** CLOCK 锚点缺省时刻。 */
private val DEFAULT_CLOCK_TIME: LocalTime = LocalTime.of(8, 0)

/**
 * 解析计划在 [date] 当天的计划时刻。
 * MEAL 锚点加偏移后允许跨日（如 23:50 + 30 分钟 → 次日 00:20），不得截断回当天。
 * [mealType] 为空时回退到 08:00。
 */
fun Schedule.resolveTime(date: LocalDate, meals: MealTimes): LocalDateTime {
    return when (anchorType) {
        AnchorType.CLOCK -> date.atTime(
            clockHour ?: DEFAULT_CLOCK_TIME.hour,
            clockMinute ?: DEFAULT_CLOCK_TIME.minute
        )
        AnchorType.MEAL -> date
            .atTime(mealType?.let { meals.timeOf(it) } ?: DEFAULT_CLOCK_TIME)
            .plusMinutes(offsetMin.toLong())
    }
}

/** 解析计划在 [date] 当天对应的绝对时刻。 */
fun Schedule.resolveInstant(date: LocalDate, meals: MealTimes, zone: ZoneId): Instant =
    resolveTime(date, meals).atZone(zone).toInstant()