package com.alex.pilltime

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.alex.pilltime.alarm.NotificationHelper
import com.alex.pilltime.ui.settings.LANGUAGE_SYSTEM
import com.google.android.gms.ads.MobileAds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class PillTimeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // 初始化全局依赖入口
        ServiceLocator.init(this)
        // 应用内语言必须在界面创建前恢复，否则重装后会回退到系统语言
        restoreSelectedLanguage()
        // 提前创建通知渠道，语言变化后名称随渠道重建更新
        NotificationHelper(this).ensureChannel()
        // 初始化 AdMob（后台线程）。无网络权限时不会出广告，但不影响其它功能。
        ServiceLocator.launchInBackground { MobileAds.initialize(this@PillTimeApp) {} }
    }

    /**
     * 把用户选过的应用内语言重新应用一次。
     *
     * AppCompatDelegate 只在"切换那一刻"生效，它自己的持久化在重装或清数据后会丢失；
     * 此时数据库里仍有用户选的语言，界面却回退到系统语言，设置页还会错误地显示该语言被选中。
     */
    private fun restoreSelectedLanguage() {
        ServiceLocator.launchInBackground {
            val tag = ServiceLocator.settingsRepository.get().appLanguage
            val desired = if (tag == LANGUAGE_SYSTEM) {
                LocaleListCompat.getEmptyLocaleList()
            } else {
                LocaleListCompat.forLanguageTags(tag)
            }
            // setApplicationLocales 必须在主线程调用，在 IO 线程调用会被静默忽略
            withContext(Dispatchers.Main) {
                val current = AppCompatDelegate.getApplicationLocales().toLanguageTags()
                if (desired.toLanguageTags() != current) {
                    AppCompatDelegate.setApplicationLocales(desired)
                }
            }
        }
    }
}