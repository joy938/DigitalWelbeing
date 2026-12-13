package com.joy.wellbeing

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Process
import java.util.Calendar
import java.util.Locale

data class AppUsageEntry(
    val pkg: String,
    val label: String,
    val icon: Drawable?,
    val durationMs: Long
)

data class DayTotal(
    val dayLabel: String,
    val totalMs: Long
)

data class WellbeingReport(
    val todayTotalMs: Long,
    val yesterdayTotalMs: Long,
    val unlocksToday: Int,
    val appList: List<AppUsageEntry>,
    val weeklyDays: List<DayTotal>,
    val morningMs: Long,
    val afternoonMs: Long,
    val eveningMs: Long,
    val nightMs: Long
)

object UsageRepo {
    private const val PREF = "wellbeing_prefs"
    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun getDailyLimitMin(ctx: Context): Int = prefs(ctx).getInt("daily_limit_min", 180) // 3h default
    fun setDailyLimitMin(ctx: Context, min: Int) = prefs(ctx).edit().putInt("daily_limit_min", min).apply()

    fun getAppLimitMin(ctx: Context, pkg: String): Int = prefs(ctx).getInt("app_lim_$pkg", 0)
    fun setAppLimitMin(ctx: Context, pkg: String, min: Int) {
        if (min <= 0) prefs(ctx).edit().remove("app_lim_$pkg").apply()
        else prefs(ctx).edit().putInt("app_lim_$pkg", min).apply()
    }

    fun hasUsagePermission(ctx: Context): Boolean {
        val appOps = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            ctx.packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun startOfDayOffset(daysAgo: Int): Long {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        cal.add(Calendar.DAY_OF_YEAR, -daysAgo)
        return cal.timeInMillis
    }

    private fun dayShortLabel(daysAgo: Int): String {
        if (daysAgo == 0) return "আজ"
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, -daysAgo)
        return when (cal.get(Calendar.DAY_OF_WEEK)) {
            Calendar.SATURDAY -> "শনি"
            Calendar.SUNDAY -> "রবি"
            Calendar.MONDAY -> "সোম"
            Calendar.TUESDAY -> "মঙ্গল"
            Calendar.WEDNESDAY -> "বুধ"
            Calendar.THURSDAY -> "বৃহ"
            Calendar.FRIDAY -> "শুক্র"
            else -> ""
        }
    }

    fun loadReport(ctx: Context): WellbeingReport {
        val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val pm = ctx.packageManager
        val now = System.currentTimeMillis()
        val todayStart = startOfDayOffset(0)

        // 1. Detailed today pass (apps, unlocks, time-of-day)
        val todayMap = HashMap<String, Long>()
        val activeStart = HashMap<String, Long>()
        var unlocks = 0
        var keyguardUnlocks = 0
        var screenOnCount = 0

        var morningMs = 0L
        var afternoonMs = 0L
        var eveningMs = 0L
        var nightMs = 0L

        val ev = usm.queryEvents(todayStart, now)
        val event = UsageEvents.Event()
        val cal = Calendar.getInstance()

        fun addTimeToBucket(startMs: Long, durMs: Long) {
            cal.timeInMillis = startMs
            val hr = cal.get(Calendar.HOUR_OF_DAY)
            when (hr) {
                in 6..11 -> morningMs += durMs
                in 12..16 -> afternoonMs += durMs
                in 17..20 -> eveningMs += durMs
                else -> nightMs += durMs
            }
        }

        while (ev.hasNextEvent()) {
            ev.getNextEvent(event)
            val pkg = event.packageName ?: continue
            when (event.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> {
                    activeStart[pkg] = event.timeStamp
                }
                UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> {
                    val s = activeStart.remove(pkg)
                    if (s != null && event.timeStamp > s) {
                        val d = (event.timeStamp - s).coerceAtMost(6 * 3600_000L)
                        todayMap[pkg] = (todayMap[pkg] ?: 0L) + d
                        addTimeToBucket(s, d)
                    }
                }
                UsageEvents.Event.KEYGUARD_HIDDEN -> {
                    keyguardUnlocks++
                }
                UsageEvents.Event.SCREEN_INTERACTIVE -> {
                    screenOnCount++
                }
            }
        }
        // Close any still-foreground app up to now
        for ((pkg, s) in activeStart) {
            if (now > s) {
                val d = (now - s).coerceAtMost(3600_000L)
                todayMap[pkg] = (todayMap[pkg] ?: 0L) + d
                addTimeToBucket(s, d)
            }
        }
        unlocks = if (keyguardUnlocks > 0) keyguardUnlocks else screenOnCount

        val appList = ArrayList<AppUsageEntry>()
        var todayTotal = 0L
        for ((pkg, ms) in todayMap) {
            if (ms < 5_000L) continue // ignore <5s flashes
            if (pkg == "com.android.systemui" || pkg.contains("launcher")) continue
            todayTotal += ms
            val appInfo = try { pm.getApplicationInfo(pkg, 0) } catch (_: PackageManager.NameNotFoundException) { null }
            val label = appInfo?.let { pm.getApplicationLabel(it).toString() } ?: pkg.substringAfterLast('.')
            val icon = appInfo?.let { try { pm.getApplicationIcon(it) } catch (_: Exception) { null } }
            appList.add(AppUsageEntry(pkg, label, icon, ms))
        }
        appList.sortByDescending { it.durationMs }

        // 2. Last 7 days totals
        val weeklyDays = ArrayList<DayTotal>()
        for (d in 6 downTo 0) {
            val totalForDay = if (d == 0) {
                todayTotal
            } else {
                val s = startOfDayOffset(d)
                val e = startOfDayOffset(d - 1)
                computeDayTotal(usm, s, e)
            }
            weeklyDays.add(DayTotal(dayShortLabel(d), totalForDay))
        }
        val yesterdayTotal = if (weeklyDays.size >= 2) weeklyDays[weeklyDays.size - 2].totalMs else 0L

        return WellbeingReport(
            todayTotalMs = todayTotal,
            yesterdayTotalMs = yesterdayTotal,
            unlocksToday = unlocks,
            appList = appList,
            weeklyDays = weeklyDays,
            morningMs = morningMs,
            afternoonMs = afternoonMs,
            eveningMs = eveningMs,
            nightMs = nightMs
        )
    }

    private fun computeDayTotal(usm: UsageStatsManager, startMs: Long, endMs: Long): Long {
        val active = HashMap<String, Long>()
        var total = 0L
        val ev = usm.queryEvents(startMs, endMs)
        val event = UsageEvents.Event()
        while (ev.hasNextEvent()) {
            ev.getNextEvent(event)
            val pkg = event.packageName ?: continue
            if (pkg == "com.android.systemui" || pkg.contains("launcher")) continue
            when (event.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> active[pkg] = event.timeStamp
                UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> {
                    val s = active.remove(pkg)
                    if (s != null && event.timeStamp > s) {
                        total += (event.timeStamp - s).coerceAtMost(6 * 3600_000L)
                    }
                }
            }
        }
        return total
    }

    fun formatDuration(ms: Long): String {
        val totalMin = (ms / 60_000L).toInt()
        val h = totalMin / 60
        val m = totalMin % 60
        return when {
            h > 0 && m > 0 -> "$h ঘ. $m মি."
            h > 0 -> "$h ঘণ্টা"
            m > 0 -> "$m মিনিট"
            else -> "${(ms / 1000L).toInt()} সে."
        }
    }
}
