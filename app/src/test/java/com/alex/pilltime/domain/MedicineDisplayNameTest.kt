package com.alex.pilltime.domain

import org.junit.Assert.assertEquals
import org.junit.Test

/** 药名显示规则（纯 JVM）。 */
class MedicineDisplayNameTest {

    @Test
    fun `同名不同规格的显示名可区分`() {
        assertEquals("二甲双胍缓释片 (500 mg)", medicineDisplayName("二甲双胍缓释片", 500.0, "mg"))
        assertEquals("二甲双胍缓释片 (250 mg)", medicineDisplayName("二甲双胍缓释片", 250.0, "mg"))
    }

    @Test
    fun `整数规格不带小数点，小数规格原样保留，复合单位照常显示`() {
        assertEquals("氨氯地平片 (5 mg)", medicineDisplayName("氨氯地平片", 5.0, "mg"))
        assertEquals("片剂 (0.5 g)", medicineDisplayName("片剂", 0.5, "g"))
        assertEquals("口服溶液 (5 mg/ml)", medicineDisplayName("口服溶液", 5.0, "mg/ml"))
    }

    @Test
    fun `规格缺失的旧数据只显示名字`() {
        assertEquals("旧数据", medicineDisplayName("旧数据", 0.0, "mg"))
        assertEquals("旧数据", medicineDisplayName("旧数据", 500.0, "  "))
    }
}
