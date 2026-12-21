package com.alex.pilltime.ui.nav

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.alex.pilltime.ui.export.ExportRoute
import com.alex.pilltime.ui.history.HistoryRoute
import com.alex.pilltime.ui.medicine.MedicineEditRoute
import com.alex.pilltime.ui.medicine.MedicineListRoute
import com.alex.pilltime.ui.medicine.ScheduleEditRoute
import com.alex.pilltime.ui.medicine.ScheduleListRoute
import com.alex.pilltime.ui.profile.ProfileRoute
import com.alex.pilltime.ui.settings.LanguageRoute
import com.alex.pilltime.ui.settings.SettingsRoute
import com.alex.pilltime.ui.stock.StockRoute
import com.alex.pilltime.ui.today.TodayRoute
import java.time.LocalDate

/**
 * 路由名固定下来，后续任务直接往对应 Composable 里填内容。
 */
object AppRoutes {
    const val TODAY = "today"
    const val MEDICINES = "medicines"
    const val SCHEDULES = "schedules"
    const val HISTORY = "history"
    const val SETTINGS = "settings"
    const val SETTINGS_LANGUAGE = "settings/language"
    const val MEDICINE_EDIT = "medicine_edit/{medicineId}"
    const val STOCK = "stock/{medicineId}"
    const val SCHEDULE_EDIT = "schedule_edit/{medicineId}/{scheduleId}?startDate={startDate}"
    const val EXPORT = "export/{content}"
    const val PROFILES = "profiles"

    const val ARG_MEDICINE_ID = "medicineId"
    const val ARG_SCHEDULE_ID = "scheduleId"
    const val ARG_START_DATE = "startDate"
    const val ARG_EXPORT_CONTENT = "content"

    fun medicineEdit(medicineId: Long): String = "medicine_edit/$medicineId"

    fun stock(medicineId: Long): String = "stock/$medicineId"

    fun scheduleEdit(medicineId: Long, scheduleId: Long, startDate: LocalDate? = null): String =
        "schedule_edit/$medicineId/$scheduleId" +
            (startDate?.let { "?startDate=${it.toEpochDay()}" } ?: "")

    /** 导出内容由入口决定：records（服药记录）、stock（库存清单）或 plans（用药计划清单）。 */
    fun export(content: String): String = "export/$content"
}

/**
 * 今日首页、药品列表与药品/计划编辑已接通，库存与其余页面先占位。
 */
@Composable
fun AppNavHost(navController: NavHostController, modifier: Modifier = Modifier) {
    NavHost(
        navController = navController,
        startDestination = AppRoutes.TODAY,
        modifier = modifier
    ) {
        composable(AppRoutes.TODAY) {
            TodayRoute(
                onNavigateToMedicines = {
                    navController.navigate(AppRoutes.MEDICINES) {
                        popUpTo(navController.graph.findStartDestination().id) {
                            saveState = true
                        }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                onNavigateToSchedules = {
                    navController.navigate(AppRoutes.SCHEDULES) {
                        popUpTo(navController.graph.findStartDestination().id) {
                            saveState = true
                        }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                onNavigateToProfiles = { navController.navigate(AppRoutes.PROFILES) },
                // 首页的提醒权限提示行直接跳到设置页看具体缺哪项
                onNavigateToSettings = {
                    navController.navigate(AppRoutes.SETTINGS) {
                        popUpTo(navController.graph.findStartDestination().id) {
                            saveState = true
                        }
                        launchSingleTop = true
                        restoreState = true
                    }
                }
            )
        }
        composable(AppRoutes.MEDICINES) {
            MedicineListRoute(
                onAdd = { navController.navigate(AppRoutes.medicineEdit(0L)) },
                onOpenMedicine = { medicineId ->
                    navController.navigate(AppRoutes.medicineEdit(medicineId))
                },
                onOpenStock = { medicineId ->
                    navController.navigate(AppRoutes.stock(medicineId))
                },
                onExportStock = { navController.navigate(AppRoutes.export("stock")) },
                onNavigateToProfiles = { navController.navigate(AppRoutes.PROFILES) }
            )
        }
        composable(AppRoutes.SCHEDULES) {
            ScheduleListRoute(
                onEditSchedule = { medicineId, scheduleId ->
                    navController.navigate(AppRoutes.scheduleEdit(medicineId, scheduleId))
                },
                onAddPlan = { medicineId, startDate ->
                    navController.navigate(AppRoutes.scheduleEdit(medicineId, 0L, startDate))
                },
                onNavigateToMedicines = {
                    navController.navigate(AppRoutes.MEDICINES) {
                        popUpTo(navController.graph.findStartDestination().id) {
                            saveState = true
                        }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                onNavigateToProfiles = { navController.navigate(AppRoutes.PROFILES) },
                onExportPlans = { navController.navigate(AppRoutes.export("plans")) }
            )
        }
        composable(AppRoutes.HISTORY) {
            HistoryRoute(
                onExport = { navController.navigate(AppRoutes.export("records")) },
                onNavigateToProfiles = { navController.navigate(AppRoutes.PROFILES) }
            )
        }
        composable(AppRoutes.SETTINGS) {
            SettingsRoute(
                onNavigateToLanguage = { navController.navigate(AppRoutes.SETTINGS_LANGUAGE) },
                onNavigateToProfiles = { navController.navigate(AppRoutes.PROFILES) }
            )
        }
        composable(AppRoutes.SETTINGS_LANGUAGE) {
            LanguageRoute(onBack = { navController.popBackStack() })
        }
        composable(AppRoutes.PROFILES) {
            ProfileRoute(onBack = { navController.popBackStack() })
        }
        composable(
            route = AppRoutes.MEDICINE_EDIT,
            arguments = listOf(
                navArgument(AppRoutes.ARG_MEDICINE_ID) { type = NavType.LongType }
            )
        ) { entry ->
            val medicineId = entry.arguments?.getLong(AppRoutes.ARG_MEDICINE_ID) ?: 0L
            MedicineEditRoute(
                medicineId = medicineId,
                onBack = { navController.popBackStack() },
                // 从同名提示打开已有药品：用新页面替换当前编辑页，返回时不会回到重复的那张表单
                onOpenExisting = { existingId ->
                    navController.navigate(AppRoutes.medicineEdit(existingId)) {
                        popUpTo(AppRoutes.MEDICINE_EDIT) { inclusive = true }
                    }
                }
            )
        }
        composable(
            route = AppRoutes.STOCK,
            arguments = listOf(
                navArgument(AppRoutes.ARG_MEDICINE_ID) { type = NavType.LongType }
            )
        ) { entry ->
            val medicineId = entry.arguments?.getLong(AppRoutes.ARG_MEDICINE_ID) ?: 0L
            StockRoute(
                medicineId = medicineId,
                onBack = { navController.popBackStack() }
            )
        }
        composable(
            route = AppRoutes.SCHEDULE_EDIT,
            arguments = listOf(
                navArgument(AppRoutes.ARG_MEDICINE_ID) { type = NavType.LongType },
                navArgument(AppRoutes.ARG_SCHEDULE_ID) { type = NavType.LongType },
                navArgument(AppRoutes.ARG_START_DATE) {
                    type = NavType.LongType
                    defaultValue = 0L
                }
            )
        ) { entry ->
            val medicineId = entry.arguments?.getLong(AppRoutes.ARG_MEDICINE_ID) ?: 0L
            val scheduleId = entry.arguments?.getLong(AppRoutes.ARG_SCHEDULE_ID) ?: 0L
            val startEpochDay = entry.arguments?.getLong(AppRoutes.ARG_START_DATE) ?: 0L
            ScheduleEditRoute(
                medicineId = medicineId,
                scheduleId = scheduleId,
                defaultStartDate = if (startEpochDay > 0L) {
                    LocalDate.ofEpochDay(startEpochDay)
                } else {
                    null
                },
                onBack = { navController.popBackStack() }
            )
        }
        composable(
            route = AppRoutes.EXPORT,
            arguments = listOf(
                navArgument(AppRoutes.ARG_EXPORT_CONTENT) {
                    type = NavType.StringType
                    defaultValue = "records"
                }
            )
        ) { entry ->
            ExportRoute(
                content = entry.arguments?.getString(AppRoutes.ARG_EXPORT_CONTENT) ?: "records",
                onBack = { navController.popBackStack() }
            )
        }
    }
}