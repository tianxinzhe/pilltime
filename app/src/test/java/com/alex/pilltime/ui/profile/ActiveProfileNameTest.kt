package com.alex.pilltime.ui.profile

import com.alex.pilltime.data.entity.AppSettings
import com.alex.pilltime.data.entity.Profile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 当前用药人名称的查找逻辑（纯 JVM）。 */
class ActiveProfileNameTest {

    private val profiles = listOf(
        Profile(id = 1, name = "默认档案", isDefault = true),
        Profile(id = 2, name = "妈妈"),
        // 数据库初始化时默认档案的名称就是空串
        Profile(id = 3, name = "", isDefault = true)
    )

    @Test
    fun `按当前档案 id 找到名字`() {
        assertEquals("妈妈", activeProfileName(profiles, AppSettings(activeProfileId = 2)))
        assertEquals("默认档案", activeProfileName(profiles, AppSettings(activeProfileId = 1)))
    }

    @Test
    fun `设置尚未加载或档案不存在时返回 null`() {
        assertNull(activeProfileName(profiles, null))
        assertNull(activeProfileName(profiles, AppSettings(activeProfileId = 99)))
        assertNull(activeProfileName(emptyList(), AppSettings(activeProfileId = 1)))
    }

    @Test
    fun `名称为空串的默认档案也返回 null，由界面显示本地化默认名`() {
        assertNull(activeProfileName(profiles, AppSettings(activeProfileId = 3)))
    }
}
