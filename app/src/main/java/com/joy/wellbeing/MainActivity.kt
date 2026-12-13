package com.joy.wellbeing

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {


    private var isLightTheme = false
    private fun cPage() = if (isLightTheme) "#F8FAFC" else "#0B1320"
    private fun cCard() = if (isLightTheme) "#FFFFFF" else "#131E30"
    private fun cSub() = if (isLightTheme) "#F1F5F9" else "#0F172A"
    private fun cDeep() = if (isLightTheme) "#E2E8F0" else "#0B1320"
    private fun cStroke() = if (isLightTheme) "#CBD5E1" else "#24324A"
    private fun cText() = if (isLightTheme) "#0F172A" else "#F8FAFC"
    private fun cSubText() = if (isLightTheme) "#475569" else "#94A3B8"
    private fun cBody() = if (isLightTheme) "#334155" else "#CBD5E1"
    private fun cGreen() = if (isLightTheme) "#16A34A" else "#4ADE80"
    private fun cRed() = if (isLightTheme) "#DC2626" else "#F87171"
    private fun cRedSoft() = if (isLightTheme) "#B91C1C" else "#FCA5A5"

    private fun toggleTheme() {
        getSharedPreferences("theme_prefs", Context.MODE_PRIVATE).edit().putBoolean("is_light", !isLightTheme).apply()
        recreate()
    }

    private lateinit var permCard: LinearLayout
    private lateinit var mainContent: LinearLayout

    private lateinit var tvTodayTime: TextView
    private lateinit var tvCompareYesterday: TextView
    private lateinit var tvLimitBanner: TextView
    private lateinit var tvUnlocks: TextView
    private lateinit var tvDailyLimitBtn: Button

    private lateinit var weeklyChart: WeeklyBarView
    private lateinit var tvTimeOfDay: TextView
    private lateinit var appListContainer: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        isLightTheme = getSharedPreferences("theme_prefs", Context.MODE_PRIVATE).getBoolean("is_light", false)
        setTheme(if (isLightTheme) android.R.style.Theme_DeviceDefault_Light_NoActionBar else android.R.style.Theme_DeviceDefault_NoActionBar)
        super.onCreate(savedInstanceState)
        buildUi()
    }

    override fun onResume() {
        super.onResume()
        refreshDashboard()
    }

    private fun refreshDashboard() {
        val hasPerm = UsageRepo.hasUsagePermission(this)
        permCard.visibility = if (hasPerm) View.GONE else View.VISIBLE
        mainContent.visibility = if (hasPerm) View.VISIBLE else View.GONE
        if (!hasPerm) return

        Thread {
            val report = UsageRepo.loadReport(this)
            runOnUiThread { renderReport(report) }
        }.start()
    }

    private fun renderReport(r: WellbeingReport) {
        tvTodayTime.text = UsageRepo.formatDuration(r.todayTotalMs)

        val diffMin = ((r.todayTotalMs - r.yesterdayTotalMs) / 60_000L).toInt()
        tvCompareYesterday.text = when {
            r.yesterdayTotalMs == 0L -> "গতকালের তথ্য নেই"
            diffMin > 0 -> "গতকালের চেয়ে $diffMin মি. বেশি"
            diffMin < 0 -> "গতকালের চেয়ে ${-diffMin} মি. কম"
            else -> "গতকালের সমান"
        }
        tvCompareYesterday.setTextColor(
            Color.parseColor(if (diffMin <= 0) cGreen() else if (isLightTheme) "#D97706" else "#FBBF24")
        )

        tvUnlocks.text = "${r.unlocksToday} বার"

        val limitMin = UsageRepo.getDailyLimitMin(this)
        tvDailyLimitBtn.text = if (limitMin > 0) "টার্গেট: ${UsageRepo.formatDuration(limitMin * 60_000L)}" else "টার্গেট: বন্ধ"
        val todayMin = (r.todayTotalMs / 60_000L).toInt()
        if (limitMin > 0 && todayMin >= limitMin) {
            tvLimitBanner.visibility = View.VISIBLE
            tvLimitBanner.text = "⚠ আজকের দৈনিক লিমিট (${UsageRepo.formatDuration(limitMin * 60_000L)}) অতিক্রম হয়েছে!"
        } else {
            tvLimitBanner.visibility = View.GONE
        }

        weeklyChart.setDays(r.weeklyDays)

        tvTimeOfDay.text =
            "🌅 সকাল (৬-১২): ${UsageRepo.formatDuration(r.morningMs)}   •   " +
            "☀️ দুপুর (১২-৫): ${UsageRepo.formatDuration(r.afternoonMs)}\n" +
            "🌆 সন্ধ্যা (৫-৯): ${UsageRepo.formatDuration(r.eveningMs)}   •   " +
            "🌙 রাত (৯-৬): ${UsageRepo.formatDuration(r.nightMs)}"

        appListContainer.removeAllViews()
        val maxAppMs = r.appList.firstOrNull()?.durationMs?.coerceAtLeast(1L) ?: 1L
        if (r.appList.isEmpty()) {
            appListContainer.addView(makeText("আজ এখনো কোনো অ্যাপ ব্যবহারের তথ্য নেই।", 12.5f, cSubText()))
            return
        }

        for (app in r.appList.take(30)) {
            val appLimMin = UsageRepo.getAppLimitMin(this, app.pkg)
            val appMin = (app.durationMs / 60_000L).toInt()
            val overLimit = appLimMin > 0 && appMin >= appLimMin

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = roundBg(cSub(), 14, if (overLimit) "#EF4444" else cStroke())
                setPadding(dp(10), dp(10), dp(12), dp(10))
                setOnClickListener { showAppLimitDialog(app) }
            }

            val iconView = ImageView(this).apply {
                if (app.icon != null) setImageDrawable(app.icon)
                else setImageResource(android.R.drawable.sym_def_app_icon)
            }
            row.addView(iconView, LinearLayout.LayoutParams(dp(34), dp(34)).apply { rightMargin = dp(10) })

            val mid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val topLine = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val limBadge = if (appLimMin > 0) " (লিমিট ${appLimMin} মি.)" else ""
            topLine.addView(
                makeText(app.label + limBadge, 13f, if (overLimit) cRedSoft() else cText(), bold = true),
                LinearLayout.LayoutParams(0, -2, 1f)
            )
            topLine.addView(makeText(UsageRepo.formatDuration(app.durationMs), 12.5f, if (overLimit) cRed() else cGreen(), bold = true))

            val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                progress = ((app.durationMs * 100L) / maxAppMs).toInt().coerceIn(2, 100)
            }

            mid.addView(topLine)
            mid.addView(bar, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
            row.addView(mid, LinearLayout.LayoutParams(0, -2, 1f))

            appListContainer.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        }
    }

    private fun showDailyLimitDialog() {
        val labels = arrayOf("১ ঘণ্টা", "২ ঘণ্টা", "৩ ঘণ্টা", "৪ ঘণ্টা", "৫ ঘণ্টা", "লিমিট বন্ধ করুন")
        val mins = intArrayOf(60, 120, 180, 240, 300, 0)
        AlertDialog.Builder(this)
            .setTitle("দৈনিক স্ক্রিন টাইম টার্গেট")
            .setItems(labels) { _, which ->
                UsageRepo.setDailyLimitMin(this, mins[which])
                refreshDashboard()
            }
            .show()
    }

    private fun showAppLimitDialog(app: AppUsageEntry) {
        val labels = arrayOf("১৫ মিনিট", "৩০ মিনিট", "৪৫ মিনিট", "১ ঘণ্টা", "২ ঘণ্টা", "লিমিট মুছুন")
        val mins = intArrayOf(15, 30, 45, 60, 120, 0)
        AlertDialog.Builder(this)
            .setTitle("${app.label} — দৈনিক লিমিট")
            .setItems(labels) { _, which ->
                UsageRepo.setAppLimitMin(this, app.pkg, mins[which])
                Toast.makeText(
                    this,
                    if (mins[which] > 0) "${app.label}-এর লিমিট ${mins[which]} মিনিট সেট হয়েছে" else "লিমিট মুছে ফেলা হয়েছে",
                    Toast.LENGTH_SHORT
                ).show()
                refreshDashboard()
            }
            .show()
    }

    private fun buildUi() {
        val scroll = ScrollView(this).apply { setBackgroundColor(Color.parseColor(cPage())) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(26), dp(16), dp(26))
        }

        // Header
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(makeText("💚 Digital Wellbeing", 21f, cText(), bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        val btnTheme = Button(this).apply {
            text = if (isLightTheme) "🌙" else "☀️"
            textSize = 13f
            isAllCaps = false
            setTextColor(Color.parseColor(cText()))
            background = roundBg(cCard(), 10, cStroke())
            minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
            setPadding(dp(9), dp(6), dp(9), dp(6))
            setOnClickListener { toggleTheme() }
        }
        head.addView(btnTheme, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(6) })
        val btnRef = Button(this).apply {
            text = "রিফ্রেশ"
            textSize = 11.5f
            isAllCaps = false
            setTextColor(Color.parseColor(cGreen()))
            background = roundBg(cCard(), 10, cStroke())
            minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setOnClickListener { refreshDashboard() }
        }
        head.addView(btnRef)
        root.addView(head)
        root.addView(makeText("ব্যাকগ্রাউন্ড ছাড়াই ফোনের আসল স্ক্রিন টাইম ও আনলক হিসাব", 11.5f, cSubText()).apply {
            setPadding(0, dp(3), 0, dp(14))
        })

        // Permission Card
        permCard = cardLayout().apply { gravity = Gravity.CENTER_HORIZONTAL }
        permCard.addView(makeText("Usage Access অনুমতি প্রয়োজন", 16f, cText(), bold = true))
        permCard.addView(makeText("অ্যাপ ব্যবহারের সময় ও আনলক সংখ্যা দেখাতে সেটিংস থেকে Digital Wellbeing-এর Usage Access চালু করুন।", 12.5f, cSubText()).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, dp(14))
        })
        val btnPerm = Button(this).apply {
            text = "সেটিংস থেকে অনুমতি দিন"
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundBg("#16A34A", 12)
            setPadding(dp(16), dp(11), dp(16), dp(11))
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            }
        }
        permCard.addView(btnPerm)
        root.addView(permCard, LinearLayout.LayoutParams(-1, -2))

        // Main Content
        mainContent = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        // Limit warning banner
        tvLimitBanner = makeText("", 12.5f, "#FFFFFF", bold = true).apply {
            background = roundBg("#B91C1C", 12)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            visibility = View.GONE
        }
        mainContent.addView(tvLimitBanner, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        // Today Hero Card
        val heroCard = cardLayout()
        heroCard.addView(makeText("আজকের মোট স্ক্রিন টাইম", 12.5f, cSubText()))
        tvTodayTime = makeText("0 মিনিট", 34f, cGreen(), bold = true).apply {
            setPadding(0, dp(4), 0, dp(2))
        }
        tvCompareYesterday = makeText("হিসাব হচ্ছে...", 12.5f, cSubText())
        heroCard.addView(tvTodayTime)
        heroCard.addView(tvCompareYesterday)

        val statsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(12), 0, 0)
        }
        val unlockBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundBg(cDeep(), 12, cStroke())
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        unlockBox.addView(makeText("ফোন আনলক", 11f, cSubText()))
        tvUnlocks = makeText("0 বার", 15f, cText(), bold = true)
        unlockBox.addView(tvUnlocks)

        tvDailyLimitBtn = Button(this).apply {
            text = "টার্গেট: ৩ ঘণ্টা"
            textSize = 12f
            isAllCaps = false
            setTextColor(Color.parseColor(cText()))
            background = roundBg(cDeep(), 12, "#16A34A")
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setOnClickListener { showDailyLimitDialog() }
        }
        statsRow.addView(unlockBox, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
        statsRow.addView(tvDailyLimitBtn, LinearLayout.LayoutParams(0, -2, 1f))
        heroCard.addView(statsRow)
        mainContent.addView(heroCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        // Weekly Chart Card
        val weekCard = cardLayout()
        weekCard.addView(makeText("📊 গত ৭ দিনের ব্যবহার", 14f, cText(), bold = true))
        weeklyChart = WeeklyBarView(this).apply { setLightTheme(isLightTheme) }
        weekCard.addView(weeklyChart, LinearLayout.LayoutParams(-1, dp(125)).apply { topMargin = dp(10) })
        tvTimeOfDay = makeText("", 11.5f, cBody()).apply {
            setPadding(0, dp(10), 0, 0)
        }
        weekCard.addView(tvTimeOfDay)
        mainContent.addView(weekCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        // App Usage List Card
        val appsCard = cardLayout()
        appsCard.addView(makeText("📱 অ্যাপ অনুযায়ী সময় (ট্যাপ করে লিমিট সেট)", 13.5f, cText(), bold = true))
        appListContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        appsCard.addView(appListContainer, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        mainContent.addView(appsCard)

        root.addView(mainContent)
        scroll.addView(root)
        setContentView(scroll)
    }

    private fun cardLayout(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = roundBg(cCard(), 18, cStroke())
        setPadding(dp(15), dp(15), dp(15), dp(15))
    }

    private fun makeText(txt: String, size: Float, colorHex: String, bold: Boolean = false): TextView = TextView(this).apply {
        text = txt
        textSize = size
        setTextColor(Color.parseColor(colorHex))
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun roundBg(colorHex: String, radiusDp: Int, strokeHex: String? = null): GradientDrawable = GradientDrawable().apply {
        setColor(Color.parseColor(colorHex))
        cornerRadius = dp(radiusDp).toFloat()
        if (strokeHex != null) setStroke(dp(1), Color.parseColor(strokeHex))
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    private class WeeklyBarView(ctx: Context) : View(ctx) {
        private val days = ArrayList<DayTotal>()
        private val bgPaint = Paint().apply { color = Color.parseColor("#0B1320") }
        private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#16A34A") }
        private val todayBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#4ADE80") }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#94A3B8")
            textSize = 28f
            textAlign = Paint.Align.CENTER
        }
        private val valPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E2E8F0")
            textSize = 24f
            textAlign = Paint.Align.CENTER
        }

        fun setLightTheme(light: Boolean) {
            bgPaint.color = Color.parseColor(if (light) "#F1F5F9" else "#0B1320")
            textPaint.color = Color.parseColor(if (light) "#475569" else "#94A3B8")
            valPaint.color = Color.parseColor(if (light) "#0F172A" else "#E2E8F0")
            todayBarPaint.color = Color.parseColor(if (light) "#22C55E" else "#4ADE80")
            invalidate()
        }

        fun setDays(list: List<DayTotal>) {
            days.clear()
            days.addAll(list)
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            canvas.drawRoundRect(0f, 0f, w, h, 24f, 24f, bgPaint)
            if (days.isEmpty()) return

            val maxMs = (days.maxOfOrNull { it.totalMs } ?: 3_600_000L).coerceAtLeast(3_600_000L)
            val slotW = w / days.size
            val topPad = 36f
            val bottomPad = 42f
            val chartH = (h - topPad - bottomPad).coerceAtLeast(20f)

            for (i in days.indices) {
                val d = days[i]
                val cx = i * slotW + slotW / 2f
                val barW = slotW * 0.44f
                val barH = ((d.totalMs.toFloat() / maxMs.toFloat()) * chartH).coerceAtLeast(6f)
                val top = h - bottomPad - barH
                val paint = if (i == days.lastIndex) todayBarPaint else barPaint
                canvas.drawRoundRect(cx - barW / 2f, top, cx + barW / 2f, h - bottomPad, 10f, 10f, paint)

                val hrs = d.totalMs / 3_600_000f
                val hrsLbl = if (hrs >= 1f) String.format("%.1fh", hrs) else "${(d.totalMs / 60_000L)}m"
                canvas.drawText(hrsLbl, cx, top - 8f, valPaint)
                canvas.drawText(d.dayLabel, cx, h - 14f, textPaint)
            }
        }
    }
}
