package com.alex.pilltime.ui.text

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import java.util.Locale

/**
 * 应用内当前语言对应的 locale。
 *
 * 不要用 [Locale.getDefault]：那是**系统**语言。应用内切换语言后系统语言不变，
 * 直接用 getDefault() 会得到"界面是德语、日期却是中文"的错位。
 *
 * 也不能只看 `resources.configuration`：ViewModel 里拿到的是 Application context，
 * 而 AppCompat 的语言覆盖只作用于 Activity 的 resources（API 33 以下尤其明显），
 * 所以优先读 AppCompatDelegate 记录的应用内语言，没有才回落到 resources。
 */
fun Context.appLocale(): Locale {
    val appLocales = AppCompatDelegate.getApplicationLocales()
    if (!appLocales.isEmpty) {
        appLocales[0]?.let { return it }
    }
    return resources.configuration.locales[0]
}