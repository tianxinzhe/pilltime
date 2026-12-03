package com.alex.pilltime.scan

import com.alex.pilltime.domain.model.MedicineForm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MedicineBoxParserTest {

    @Test
    fun `keeps grams literal and never converts to milligrams`() {
        val info = MedicineBoxParser.parse(listOf("每片 0.5g"))

        assertEquals(0.5, info.specValue)
        assertEquals("g", info.specUnit)
    }

    @Test
    fun `reads strength with or without a space and in Chinese units`() {
        val spaced = MedicineBoxParser.parse(listOf("每片 500 mg"))
        assertEquals(500.0, spaced.specValue)
        assertEquals("mg", spaced.specUnit)

        val chinese = MedicineBoxParser.parse(listOf("500毫克"))
        assertEquals(500.0, chinese.specValue)
        assertEquals("mg", chinese.specUnit)
    }

    @Test
    fun `normalises millilitres and international units`() {
        val liquid = MedicineBoxParser.parse(listOf("10ml"))
        assertEquals(10.0, liquid.specValue)
        assertEquals("ml", liquid.specUnit)

        val pen = MedicineBoxParser.parse(listOf("100 IU"))
        assertEquals(100.0, pen.specValue)
        assertEquals("U", pen.specUnit)

        val micro = MedicineBoxParser.parse(listOf("250μg"))
        assertEquals(250.0, micro.specValue)
        assertEquals("mcg", micro.specUnit)
    }

    @Test
    fun `prefers the line that mentions strength`() {
        val info = MedicineBoxParser.parse(listOf("10ml", "规格 500 mg"))

        assertEquals(500.0, info.specValue)
        assertEquals("mg", info.specUnit)
    }

    @Test
    fun `reads pack size literally without multiplying boards`() {
        assertEquals(24, MedicineBoxParser.parse(listOf("24片/盒")).packSize)
        // 10ml×6支：ml 不是计件单位，第一个计件匹配是 6 支
        assertEquals(6, MedicineBoxParser.parse(listOf("10ml×6支")).packSize)
        // 12片×2板：板 不在计件单位里，只取 12，不做 12×2 的推断
        assertEquals(12, MedicineBoxParser.parse(listOf("12片×2板")).packSize)
    }

    @Test
    fun `detects dosage form by keyword priority`() {
        assertEquals(MedicineForm.CAPSULE, MedicineBoxParser.parse(listOf("阿莫西林胶囊")).form)
        // 滴眼液同时含「滴」与「液」，必须判成滴剂而不是液体
        assertEquals(MedicineForm.DROPS, MedicineBoxParser.parse(listOf("滴眼液")).form)
        assertEquals(MedicineForm.SPRAY, MedicineBoxParser.parse(listOf("喷雾剂")).form)
        assertEquals(MedicineForm.PEN, MedicineBoxParser.parse(listOf("胰岛素注射笔")).form)
        assertEquals(MedicineForm.LIQUID, MedicineBoxParser.parse(listOf("布洛芬口服液")).form)
        assertEquals(MedicineForm.TABLET, MedicineBoxParser.parse(listOf("布洛芬片")).form)
    }

    @Test
    fun `collects name candidates through the existing extractor`() {
        val info = MedicineBoxParser.parse(listOf("阿莫西林胶囊", "500 mg"))

        assertEquals(listOf("阿莫西林胶囊"), info.nameCandidates)
        assertEquals(MedicineForm.CAPSULE, info.form)
    }

    @Test
    fun `returns nulls when nothing useful is recognised`() {
        val info = MedicineBoxParser.parse(listOf("12345", "---", "  "))

        assertEquals(emptyList<String>(), info.nameCandidates)
        assertNull(info.form)
        assertNull(info.specValue)
        assertNull(info.specUnit)
        assertNull(info.packSize)
    }

    @Test
    fun `returns nulls for empty input`() {
        val info = MedicineBoxParser.parse(emptyList())

        assertEquals(emptyList<String>(), info.nameCandidates)
        assertNull(info.form)
        assertNull(info.specValue)
        assertNull(info.specUnit)
        assertNull(info.packSize)
    }
}