package com.alex.pilltime.ui.export

import android.content.Context

/**
 * 导出隐私声明的一次性确认标志。
 * 用 SharedPreferences 存，不入 Room/数据库：首次分享弹一次，记住后不再打扰。
 */
object ExportConsent {

    private const val PREFS = "export_consent"
    private const val KEY_ACK = "privacy_acknowledged"

    fun isAcknowledged(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_ACK, false)

    fun acknowledge(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ACK, true)
            .apply()
    }
}
