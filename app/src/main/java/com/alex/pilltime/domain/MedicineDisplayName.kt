package com.alex.pilltime.domain

import com.alex.pilltime.data.entity.Medicine

/** 规格含量按整数优先展示，避免 500.0 这类多余小数。 */
fun specToText(value: Double): String =
    if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()

/**
 * 列表、提醒、通知、历史里显示的药名：带规格，如「二甲双胍缓释片 (500 mg)」，
 * 用来区分同名不同剂量的药；规格缺失（旧数据）时只显示名字。
 */
fun medicineDisplayName(name: String, specValue: Double, specUnit: String): String {
    val unit = specUnit.trim()
    return if (specValue > 0.0 && unit.isNotEmpty()) {
        "$name (${specToText(specValue)} $unit)"
    } else {
        name
    }
}

/** [Medicine] 的显示名，所有面向用户的地方统一用它，而不是直接取 [Medicine.name]。 */
fun Medicine.displayName(): String = medicineDisplayName(name, specValue, specUnit)
