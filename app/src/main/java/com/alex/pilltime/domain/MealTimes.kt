package com.alex.pilltime.domain

import com.alex.pilltime.domain.model.MealType
import java.time.LocalTime

/** 四个餐次对应的饭点时刻。按用药人档案配置。 */
data class MealTimes(
    val breakfast: LocalTime = LocalTime.of(8, 0),
    val lunch: LocalTime = LocalTime.of(12, 0),
    val dinner: LocalTime = LocalTime.of(18, 30),
    val bedtime: LocalTime = LocalTime.of(22, 0)
) {
    /** 餐次对应的饭点时刻。 */
    fun timeOf(meal: MealType): LocalTime = when (meal) {
        MealType.BREAKFAST -> breakfast
        MealType.LUNCH -> lunch
        MealType.DINNER -> dinner
        MealType.BEDTIME -> bedtime
    }

    companion object {
        /** 默认饭点，也是未配置时的兜底值。 */
        val DEFAULT = MealTimes()
    }
}