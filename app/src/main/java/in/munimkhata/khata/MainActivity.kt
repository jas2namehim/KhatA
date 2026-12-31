package `in`.munimkhata.khata

import android.app.Activity
import android.app.DatePickerDialog
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToLong

class MainActivity : Activity() {

    private lateinit var db: KhataDb
    private val prefs by lazy { getSharedPreferences("khata_prefs", Context.MODE_PRIVATE) }

    // Theme Palette (Blue & White / Blue & Pure Black)
    private var darkMode = false
    private val blue = Color.parseColor("#1D63ED")
    private val red = Color.parseColor("#DC2626")
    private val green = Color.parseColor("#16A34A")
    private val bg get() = if (darkMode) Color.parseColor("#000000") else Color.parseColor("#FFFFFF")
    private val surface get() = if (darkMode) Color.parseColor("#0D1117") else Color.parseColor("#F8FAFC")
    private val surfaceAlt get() = if (darkMode) Color.parseColor("#161B22") else Color.parseColor("#F1F5F9")
    private val border get() = if (darkMode) Color.parseColor("#21262D") else Color.parseColor("#E2E8F0")
    private val textPrimary get() = if (darkMode) Color.parseColor("#F8FAFC") else Color.parseColor("#0F172A")
    private val textMuted get() = if (darkMode) Color.parseColor("#8B949E") else Color.parseColor("#64748B")
    private val blueSoft get() = if (darkMode) Color.parseColor("#172554") else Color.parseColor("#EFF6FF")
    private val redSoft get() = if (darkMode) Color.parseColor("#2A1215") else Color.parseColor("#FEF2F2")
    private val greenSoft get() = if (darkMode) Color.parseColor("#0F291A") else Color.parseColor("#F0FDF4")

    // App State
    private var currentTab = 0 // 0=Entry, 1=Query, 2=Watchlist

    // Entry Pad State
    private var expr = ""
    private var isIncome = false
    private var selectedWalletId = -1L
    private var entryDate: LocalDate = LocalDate.now()
    private var entryNote = ""
    private var showNoteBar = false
    private val selectedTagIds = linkedSetOf<Long>()
    private var lastSavedEntryId: Long? = null

    // Query State
    private var queryRange = 2 // 0=Day, 1=Week, 2=Month, 3=Year, 4=All
    private val queryTagIds = linkedSetOf<Long>()
    private var queryMatchAll = true
    private var queryWalletId: Long? = null

    // Root Containers
    private lateinit var rootLayout: LinearLayout
    private lateinit var contentHost: FrameLayout
    private lateinit var capBtn: TextView
    private lateinit var undoBar: LinearLayout
    private lateinit var undoText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        db = KhataDb(this)
        darkMode = prefs.getBoolean("dark_mode", false)
        selectedWalletId = db.getWallets().firstOrNull()?.id ?: -1L
        rebuildWholeUi()
    }

    // =========================================================================
    // SHELL (HEADER + CONTENT + BOTTOM NAV)
    // =========================================================================

    private fun rebuildWholeUi() {
        window.statusBarColor = bg
        window.navigationBarColor = bg
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (darkMode) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR

        rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            fitsSystemWindows = true
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // Crisp Header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }

        val iconView = ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher)
            layoutParams = LinearLayout.LayoutParams(dp(28), dp(28)).apply { rightMargin = dp(8) }
        }
        val title = TextView(this).apply {
            text = "KhatA"
            setTextColor(textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        capBtn = pillButton("Cap ${formatRupees(db.totalCapitalPaise())}", blueSoft, blue, strokeColor = if (darkMode) blue else Color.parseColor("#BFDBFE"), bold = true) {
            showCapitalSheet()
        }.apply {
            fontFeatureSettings = "tnum"
        }
        val themeBtn = TextView(this).apply {
            text = if (darkMode) "☀" else "☾"
            gravity = Gravity.CENTER
            setTextColor(textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            background = rounded(surfaceAlt, dp(18), border)
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { leftMargin = dp(8) }
            setOnClickListener {
                darkMode = !darkMode
                prefs.edit().putBoolean("dark_mode", darkMode).apply()
                rebuildWholeUi()
            }
        }

        header.addView(iconView)
        header.addView(title)
        header.addView(capBtn)
        header.addView(themeBtn)
        rootLayout.addView(header)
        rootLayout.addView(divider())

        // Undo Banner
        undoBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(blue)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            visibility = View.GONE
        }
        undoText = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val undoAction = TextView(this).apply {
            text = "UNDO"
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(10), dp(4), dp(4), dp(4))
            setOnClickListener {
                lastSavedEntryId?.let { id ->
                    db.deleteEntry(id)
                    lastSavedEntryId = null
                    undoBar.visibility = View.GONE
                    refreshHeaderCapital()
                    renderCurrentTab()
                }
            }
        }
        undoBar.addView(undoText)
        undoBar.addView(undoAction)
        rootLayout.addView(undoBar)

        // Content Host
        contentHost = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        rootLayout.addView(contentHost)

        // Bottom Navigation
        rootLayout.addView(divider())
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(bg)
            setPadding(dp(10), dp(6), dp(10), dp(8))
        }
        listOf("Entry", "Query", "Watchlist").forEachIndexed { idx, label ->
            val active = currentTab == idx
            val btn = TextView(this).apply {
                text = label
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setTextColor(if (active) blue else textMuted)
                background = rounded(if (active) blueSoft else Color.TRANSPARENT, dp(12))
                setPadding(dp(8), dp(9), dp(8), dp(9))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = dp(4); marginEnd = dp(4)
                }
                setOnClickListener {
                    if (currentTab != idx) {
                        currentTab = idx
                        rebuildWholeUi()
                    }
                }
            }
            nav.addView(btn)
        }
        rootLayout.addView(nav)

        setContentView(rootLayout)
        renderCurrentTab()
    }

    private fun refreshHeaderCapital() {
        capBtn.text = "Cap ${formatRupees(db.totalCapitalPaise())}"
    }

    private fun renderCurrentTab() {
        contentHost.removeAllViews()
        when (currentTab) {
            0 -> contentHost.addView(buildEntryTab())
            1 -> contentHost.addView(buildQueryTab())
            2 -> contentHost.addView(buildWatchlistTab())
        }
    }

    // =========================================================================
    // TAB 0: ZERO-SCROLL ONE-HANDED ENTRY PAD
    // =========================================================================

    private fun buildEntryTab(): View {
        val wallets = db.getWallets()
        if (wallets.none { it.id == selectedWalletId }) {
            selectedWalletId = wallets.firstOrNull()?.id ?: -1L
        }
        val activeWallet = wallets.firstOrNull { it.id == selectedWalletId }

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // 1. Hero Amount Display + Live Wallet Impact Pill
        val amountPaise = evalExprPaise(expr)
        val amountCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = rounded(surface, dp(16), border)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        val amountTv = TextView(this).apply {
            text = if (expr.isEmpty()) "₹ 0" else "₹ $expr"
            setTextColor(if (isIncome) green else textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 36f)
            typeface = Typeface.DEFAULT_BOLD
            fontFeatureSettings = "tnum"
            gravity = Gravity.CENTER
            maxLines = 1
        }
        amountCard.addView(amountTv)

        if (activeWallet != null) {
            val hasAmt = amountPaise > 0
            val after = activeWallet.currentPaise + if (isIncome) amountPaise else -amountPaise
            val previewText = if (hasAmt) {
                "${activeWallet.name}: ${formatRupees(activeWallet.currentPaise)} → ${formatRupees(after)}"
            } else {
                "${activeWallet.name} balance: ${formatRupees(activeWallet.currentPaise)}"
            }
            val pBg = when {
                !hasAmt -> Color.TRANSPARENT
                isIncome -> greenSoft
                else -> redSoft
            }
            val pFg = when {
                !hasAmt -> textMuted
                isIncome -> green
                else -> red
            }
            val previewPill = TextView(this).apply {
                text = previewText
                setTextColor(pFg)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = if (hasAmt) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                fontFeatureSettings = "tnum"
                background = rounded(pBg, dp(12))
                setPadding(dp(10), dp(3), dp(10), dp(3))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4) }
            }
            amountCard.addView(previewPill)
        }
        col.addView(amountCard)

        // 2. Wrapped Tag Tray (Internal scroll only if many tags)
        val tagScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            isVerticalScrollBarEnabled = false
        }
        val tagBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val combos = db.getRecentCombos(3)
        if (combos.isNotEmpty()) {
            tagBox.addView(labelTv("RECENT COMBOS", 10f, textMuted, bold = true).apply {
                setPadding(dp(2), 0, 0, dp(4))
            })
            val comboWrap = WrapLayout(this, dp(6), dp(6))
            combos.forEach { combo ->
                val label = combo.joinToString(" · ") { it.name }
                val active = combo.all { it.id in selectedTagIds } && selectedTagIds.size == combo.size
                comboWrap.addView(
                    pillButton(label, if (active) blue else blueSoft, if (active) Color.WHITE else blue, bold = true) {
                        selectedTagIds.clear()
                        combo.forEach { selectedTagIds += it.id }
                        renderCurrentTab()
                    }
                )
            }
            tagBox.addView(comboWrap)
            tagBox.addView(space(dp(8)))
        }

        val tagsWrap = WrapLayout(this, dp(6), dp(6))
        val allTags = db.getTags().sortedByDescending { it.id in selectedTagIds }
        allTags.forEach { tag ->
            val checked = tag.id in selectedTagIds
            tagsWrap.addView(
                pillButton(
                    if (checked) "✓ ${tag.name}" else tag.name,
                    if (checked) blue else surfaceAlt,
                    if (checked) Color.WHITE else textPrimary,
                    strokeColor = if (checked) blue else border,
                    bold = checked
                ) {
                    if (checked) selectedTagIds.remove(tag.id) else selectedTagIds.add(tag.id)
                    renderCurrentTab()
                }
            )
        }
        tagsWrap.addView(pillButton("+ New", Color.TRANSPARENT, blue, strokeColor = blue, bold = true) {
            showNewTagSheet { newId ->
                selectedTagIds.add(newId)
                renderCurrentTab()
            }
        })
        tagBox.addView(tagsWrap)
        tagScroll.addView(tagBox)
        col.addView(tagScroll)

        // Optional Note Bar (Toggled)
        if (showNoteBar) {
            val noteEdit = EditText(this).apply {
                setText(entryNote)
                hint = "Optional note (e.g. Apollo Pharmacy)"
                setTextColor(textPrimary)
                setHintTextColor(textMuted)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                background = rounded(surface, dp(12), border)
                setPadding(dp(12), dp(9), dp(12), dp(9))
                setSingleLine(true)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(6) }
            }
            noteEdit.addTextChangedListener(SimpleTextWatcher { entryNote = it })
            col.addView(noteEdit)
        }

        // 3. Thumb-Zone Controls Row (Segmented Out/In + Wallet + Date + Note)
        val ctrlRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8); bottomMargin = dp(6) }
        }

        // Segmented Out / In Toggle
        val segToggle = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(surfaceAlt, dp(20), border)
            setPadding(dp(3), dp(3), dp(3), dp(3))
        }
        val outSeg = TextView(this).apply {
            text = "− Out"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(if (!isIncome) Color.WHITE else textMuted)
            background = rounded(if (!isIncome) red else Color.TRANSPARENT, dp(16))
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setOnClickListener {
                if (isIncome) { isIncome = false; renderCurrentTab() }
            }
        }
        val inSeg = TextView(this).apply {
            text = "+ In"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(if (isIncome) Color.WHITE else textMuted)
            background = rounded(if (isIncome) green else Color.TRANSPARENT, dp(16))
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setOnClickListener {
                if (!isIncome) { isIncome = true; renderCurrentTab() }
            }
        }
        segToggle.addView(outSeg)
        segToggle.addView(inSeg)

        val walletBtn = pillButton("${activeWallet?.name ?: "Wallet"} ▾", surfaceAlt, textPrimary, strokeColor = border, bold = true) {
            showWalletPickerSheet(includeAll = false, currentId = selectedWalletId) { picked ->
                if (picked != null) {
                    selectedWalletId = picked
                    renderCurrentTab()
                }
            }
        }
        val dateLabel = if (entryDate == LocalDate.now()) "Today"
                        else entryDate.format(DateTimeFormatter.ofPattern("dd MMM"))
        val dateBtn = pillButton(dateLabel, surfaceAlt, textPrimary, strokeColor = border) {
            DatePickerDialog(this, { _, y, m, d ->
                entryDate = LocalDate.of(y, m + 1, d)
                renderCurrentTab()
            }, entryDate.year, entryDate.monthValue - 1, entryDate.dayOfMonth).show()
        }
        val noteBtn = pillButton(
            if (entryNote.isNotBlank()) "Note •" else "Note",
            if (showNoteBar || entryNote.isNotBlank()) blueSoft else surfaceAlt,
            if (showNoteBar || entryNote.isNotBlank()) blue else textPrimary,
            strokeColor = if (showNoteBar || entryNote.isNotBlank()) blue else border,
            bold = entryNote.isNotBlank()
        ) {
            showNoteBar = !showNoteBar
            renderCurrentTab()
        }

        ctrlRow.addView(segToggle)
        ctrlRow.addView(space(dp(6)))
        ctrlRow.addView(walletBtn)
        ctrlRow.addView(space(dp(6)))
        ctrlRow.addView(dateBtn)
        ctrlRow.addView(space(dp(6)))
        ctrlRow.addView(noteBtn)
        col.addView(ctrlRow)

        // 4. 4x4 Calculator Keypad + Chunky Save
        val keys = listOf(
            listOf("7", "8", "9", "⌫"),
            listOf("4", "5", "6", "+"),
            listOf("1", "2", "3", "−"),
            listOf(".", "0", "×", "Save")
        )
        val pad = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        keys.forEach { rowKeys ->
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(52)
                ).apply { topMargin = dp(5) }
            }
            rowKeys.forEachIndexed { idx, k ->
                val isSave = k == "Save"
                val isOp = k in setOf("+", "−", "×", "⌫")
                val keyBtn = TextView(this).apply {
                    text = k
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isSave) 16f else 20f)
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(
                        when {
                            isSave -> Color.WHITE
                            isOp -> blue
                            else -> textPrimary
                        }
                    )
                    background = rounded(
                        when {
                            isSave -> blue
                            isOp -> blueSoft
                            else -> surfaceAlt
                        },
                        dp(14),
                        if (isSave || isOp) Color.TRANSPARENT else border
                    )
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                        if (idx > 0) leftMargin = dp(6)
                    }
                    setOnClickListener { handleKey(k) }
                    if (k == "⌫") {
                        setOnLongClickListener {
                            expr = ""
                            renderCurrentTab()
                            true
                        }
                    }
                }
                r.addView(keyBtn)
            }
            pad.addView(r)
        }
        col.addView(pad)
        return col
    }

    private fun handleKey(k: String) {
        when (k) {
            "⌫" -> if (expr.isNotEmpty()) expr = expr.dropLast(1)
            "Save" -> saveCurrentEntry()
            "+", "−", "×" -> {
                if (expr.isNotEmpty() && expr.last() !in setOf('+', '−', '×', '.')) {
                    expr += k
                }
            }
            "." -> {
                val lastToken = expr.split('+', '−', '×').lastOrNull().orEmpty()
                if (!lastToken.contains('.')) {
                    expr += if (lastToken.isEmpty()) "0." else "."
                }
            }
            else -> if (expr.length < 18) expr += k
        }
        if (k != "Save") renderCurrentTab()
    }

    private fun saveCurrentEntry() {
        val paise = evalExprPaise(expr)
        if (paise <= 0L) {
            Toast.makeText(this, "Enter an amount", Toast.LENGTH_SHORT).show()
            return
        }
        val walletId = selectedWalletId.takeIf { it > 0 } ?: db.getWallets().first().id
        val millis = if (entryDate == LocalDate.now()) System.currentTimeMillis()
                     else entryDate.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() + 43_200_000L

        val id = db.insertEntry(paise, isIncome, walletId, millis, entryNote, selectedTagIds)
        lastSavedEntryId = id

        val tagNames = db.getTags().filter { it.id in selectedTagIds }.joinToString(", ") { it.name }
        undoText.text = "Saved ${formatRupees(paise)}" + if (tagNames.isNotEmpty()) " · $tagNames" else ""
        undoBar.visibility = View.VISIBLE

        expr = ""
        entryNote = ""
        showNoteBar = false
        entryDate = LocalDate.now()
        refreshHeaderCapital()
        renderCurrentTab()
    }

    // =========================================================================
    // TAB 1: QUERY & 4-METRIC ANALYTICS
    // =========================================================================

    private fun buildQueryTab(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(4))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // 1. Segmented Time Range Bar
        val rangeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(surfaceAlt, dp(12), border)
            setPadding(dp(3), dp(3), dp(3), dp(3))
        }
        listOf("Day", "Week", "Month", "Year", "All").forEachIndexed { idx, label ->
            val active = queryRange == idx
            val b = TextView(this).apply {
                text = label
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setTextColor(if (active) Color.WHITE else textMuted)
                background = rounded(if (active) blue else Color.TRANSPARENT, dp(9))
                setPadding(dp(4), dp(7), dp(4), dp(7))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener {
                    queryRange = idx
                    renderCurrentTab()
                }
            }
            rangeRow.addView(b)
        }
        col.addView(rangeRow)
        col.addView(space(dp(8)))

        // 2. Checkable Tag Pills + Wallet Filter
        val tagsWrap = WrapLayout(this, dp(6), dp(6))
        val allTags = db.getTags().sortedByDescending { it.id in queryTagIds }
        allTags.forEach { tag ->
            val checked = tag.id in queryTagIds
            tagsWrap.addView(
                pillButton(
                    if (checked) "✓ ${tag.name}" else tag.name,
                    if (checked) blue else surfaceAlt,
                    if (checked) Color.WHITE else textPrimary,
                    strokeColor = if (checked) blue else border,
                    bold = checked
                ) {
                    if (checked) queryTagIds.remove(tag.id) else queryTagIds.add(tag.id)
                    renderCurrentTab()
                }
            )
        }

        val wallets = db.getWallets()
        val wLabel = wallets.firstOrNull { it.id == queryWalletId }?.name ?: "All Wallets"
        tagsWrap.addView(pillButton("$wLabel ▾", Color.TRANSPARENT, textMuted, strokeColor = border) {
            showWalletPickerSheet(includeAll = true, currentId = queryWalletId) { picked ->
                queryWalletId = picked
                renderCurrentTab()
            }
        })
        if (queryTagIds.size >= 2) {
            tagsWrap.addView(
                pillButton(if (queryMatchAll) "Match: ALL" else "Match: ANY", blueSoft, blue, bold = true) {
                    queryMatchAll = !queryMatchAll
                    renderCurrentTab()
                }
            )
        }
        if (queryTagIds.isNotEmpty() || queryWalletId != null) {
            tagsWrap.addView(pillButton("Clear", redSoft, red, bold = true) {
                queryTagIds.clear()
                queryWalletId = null
                renderCurrentTab()
            })
        }
        col.addView(tagsWrap)
        col.addView(space(dp(10)))

        // 3. 4-Metric Summary Card
        val (startMs, endMs, baseStart, baseEnd, baseDivisor, trendLabel) = computeRangeWindow(queryRange)
        val tagList = queryTagIds.toList()
        val m = db.queryMetrics(startMs, endMs, tagList, queryMatchAll, queryWalletId)
        val base = if (baseStart != null && baseEnd != null) {
            db.queryMetrics(baseStart, baseEnd, tagList, queryMatchAll, queryWalletId)
        } else null
        val baseExp = if (base != null && baseDivisor > 0) base.expensePaise / baseDivisor else 0L

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(surface, dp(16), border)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val oopCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        oopCol.addView(labelTv("OUT OF POCKET", 10.5f, textMuted, bold = true))
        oopCol.addView(labelTv(formatRupees(m.outOfPocketPaise), 28f, textPrimary, bold = true, tnum = true))
        topRow.addView(oopCol)

        if (tagList.isNotEmpty()) {
            topRow.addView(pillButton("Pin", blueSoft, blue, bold = true) {
                val defaultLabel = allTags.filter { it.id in tagList }.joinToString(" + ") { it.name }
                db.pinCombo(defaultLabel, tagList, queryMatchAll)
                Toast.makeText(this, "Pinned $defaultLabel to Watchlist", Toast.LENGTH_SHORT).show()
            })
        }
        card.addView(topRow)

        val splitRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        val expBadge = TextView(this).apply {
            text = "Exp ${formatRupees(m.expensePaise)}"
            setTextColor(red)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.DEFAULT_BOLD
            fontFeatureSettings = "tnum"
            background = rounded(redSoft, dp(10))
            setPadding(dp(10), dp(6), dp(10), dp(6))
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(6) }
        }
        val incBadge = TextView(this).apply {
            text = "Inc ${formatRupees(m.incomePaise)}"
            setTextColor(green)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.DEFAULT_BOLD
            fontFeatureSettings = "tnum"
            background = rounded(greenSoft, dp(10))
            setPadding(dp(10), dp(6), dp(10), dp(6))
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        splitRow.addView(expBadge)
        splitRow.addView(incBadge)
        card.addView(splitRow)

        if (trendLabel.isNotEmpty()) {
            val trendText = when {
                baseExp == 0L && m.expensePaise == 0L -> "No spend $trendLabel"
                baseExp == 0L -> "New spend $trendLabel"
                else -> {
                    val pct = (((m.expensePaise - baseExp).toDouble() / baseExp.toDouble()) * 100.0).roundToLong()
                    val arrow = if (pct > 0) "↑" else if (pct < 0) "↓" else "→"
                    "$arrow ${abs(pct)}% $trendLabel"
                }
            }
            val trendColor = if (baseExp > 0L && m.expensePaise > baseExp) red
                             else if (baseExp > 0L && m.expensePaise < baseExp) green
                             else textMuted
            card.addView(labelTv(trendText, 12f, trendColor, bold = true).apply {
                setPadding(dp(2), dp(8), 0, 0)
            })
        }
        col.addView(card)

        // 4. Co-Occurring Tags Drill-Down
        if (tagList.isNotEmpty()) {
            val coTags = db.queryCoOccurringTags(startMs, endMs, tagList, queryWalletId)
            if (coTags.isNotEmpty()) {
                val coWrap = WrapLayout(this, dp(6), dp(6)).apply {
                    setPadding(0, dp(8), 0, dp(2))
                }
                coTags.forEach { ct ->
                    coWrap.addView(pillButton("+ ${ct.name} ${formatRupees(ct.expensePaise)}", blueSoft, blue) {
                        queryTagIds.add(ct.tagId)
                        renderCurrentTab()
                    })
                }
                col.addView(coWrap)
            }
        }

        // 5. Scrollable Matching Entries
        val listScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                topMargin = dp(8)
            }
        }
        val listCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val entries = db.queryEntries(startMs, endMs, tagList, queryMatchAll, queryWalletId)

        if (entries.isEmpty()) {
            listCol.addView(labelTv("No matching entries", 14f, textMuted).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(28), 0, dp(28))
            })
        } else {
            entries.forEach { e ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = rounded(surface, dp(12), border)
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(6) }
                    setOnClickListener { showEditEntrySheet(e) }
                }
                val left = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                val topLine = if (e.tagNames.isNotEmpty()) e.tagNames.joinToString(" · ") else "Untagged"
                left.addView(labelTv(topLine, 13.5f, textPrimary, bold = true))
                val dateStr = Instant.ofEpochMilli(e.occurredAt)
                    .atZone(ZoneId.systemDefault()).toLocalDate()
                    .format(DateTimeFormatter.ofPattern("dd MMM"))
                val sub = buildString {
                    append(e.walletName)
                    append(" · ")
                    append(dateStr)
                    if (e.note.isNotBlank()) append(" · ${e.note}")
                }
                left.addView(labelTv(sub, 12f, textMuted))

                val amt = labelTv(
                    (if (e.isIncome) "+" else "−") + formatRupees(e.amountPaise),
                    15f,
                    if (e.isIncome) green else red,
                    bold = true,
                    tnum = true
                )
                row.addView(left)
                row.addView(amt)
                listCol.addView(row)
            }
        }
        listScroll.addView(listCol)
        col.addView(listScroll)
        return col
    }

    // =========================================================================
    // TAB 2: WATCHLIST, WALLETS & BACKUP
    // =========================================================================

    private fun buildWatchlistTab(): View {
        val scroll = ScrollView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(18))
        }

        // Total Capital Hero Card
        val heroCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(blueSoft, dp(16), if (darkMode) blue else Color.parseColor("#BFDBFE"))
            setPadding(dp(16), dp(14), dp(16), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
            setOnClickListener { showCapitalSheet() }
        }
        val heroLeft = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        heroLeft.addView(labelTv("TOTAL CAPITAL POOL", 10.5f, blue, bold = true))
        heroLeft.addView(labelTv(formatRupees(db.totalCapitalPaise()), 26f, textPrimary, bold = true, tnum = true))
        heroCard.addView(heroLeft)
        heroCard.addView(pillButton("Manage", blue, Color.WHITE, bold = true) { showCapitalSheet() })
        col.addView(heroCard)

        // Wallets Section
        val wHead = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        wHead.addView(labelTv("WALLETS", 11f, textMuted, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        wHead.addView(pillButton("+ Add Wallet", blueSoft, blue, bold = true) { showAddWalletSheet() })
        col.addView(wHead)
        col.addView(space(dp(8)))

        db.getWallets().forEach { w ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = rounded(surface, dp(14), border)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(6) }
                setOnClickListener { showEditWalletSheet(w) }
            }
            card.addView(labelTv(w.name, 15f, textPrimary, bold = true).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            card.addView(labelTv(formatRupees(w.currentPaise), 15f, blue, bold = true, tnum = true))
            col.addView(card)
        }

        // Pinned Watchlist
        col.addView(space(dp(14)))
        col.addView(labelTv("PINNED WATCHLIST (THIS MONTH)", 11f, textMuted, bold = true))
        col.addView(space(dp(8)))

        val (mStart, mEnd, _, _, _, _) = computeRangeWindow(2)
        val pinned = db.getPinnedCombos()
        if (pinned.isEmpty()) {
            col.addView(labelTv("Pin any tag combo from the Query tab to track it here.", 13f, textMuted))
        } else {
            pinned.forEach { p ->
                val met = db.queryMetrics(mStart, mEnd, p.tagIds, p.matchAll, null)
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = rounded(surface, dp(14), border)
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(8) }
                    setOnClickListener {
                        queryTagIds.clear()
                        queryTagIds.addAll(p.tagIds)
                        queryMatchAll = p.matchAll
                        currentTab = 1
                        rebuildWholeUi()
                    }
                }
                val info = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                info.addView(labelTv(p.label, 14.5f, textPrimary, bold = true))
                info.addView(labelTv("Out of pocket: ${formatRupees(met.outOfPocketPaise)}", 13f, blue, bold = true, tnum = true))
                card.addView(info)
                card.addView(pillButton("+ Log", blue, Color.WHITE, bold = true) {
                    selectedTagIds.clear()
                    selectedTagIds.addAll(p.tagIds)
                    currentTab = 0
                    rebuildWholeUi()
                })
                card.addView(space(dp(6)))
                card.addView(pillButton("✕", redSoft, red, bold = true) {
                    db.unpinCombo(p.id)
                    renderCurrentTab()
                })
                col.addView(card)
            }
        }

        // Offline Backup
        col.addView(space(dp(16)))
        col.addView(labelTv("OFFLINE BACKUP", 11f, textMuted, bold = true))
        col.addView(space(dp(8)))
        val bkRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        bkRow.addView(pillButton("Copy JSON", surfaceAlt, textPrimary, strokeColor = border, bold = true) {
            val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("KhatA Backup", db.exportJson()))
            Toast.makeText(this, "Backup JSON copied to clipboard", Toast.LENGTH_SHORT).show()
        })
        bkRow.addView(space(dp(8)))
        bkRow.addView(pillButton("Restore JSON", surfaceAlt, textPrimary, strokeColor = border, bold = true) {
            showRestoreSheet()
        })
        col.addView(bkRow)

        scroll.addView(col)
        return scroll
    }

    // =========================================================================
    // CUSTOM SLIDE-UP BOTTOM SHEETS (ZERO SYSTEM ALERTDIALOGS)
    // =========================================================================

    private fun openBottomSheet(title: String, buildContent: (LinearLayout, Dialog) -> Unit) {
        val dialog = Dialog(this, android.R.style.Theme_Translucent_NoTitleBar)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.parseColor("#88000000")))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }

        val backdrop = FrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setOnClickListener { dialog.dismiss() }
        }

        val sheetBg = GradientDrawable().apply {
            setColor(bg)
            cornerRadii = floatArrayOf(
                dp(22).toFloat(), dp(22).toFloat(),
                dp(22).toFloat(), dp(22).toFloat(),
                0f, 0f, 0f, 0f
            )
            setStroke(dp(1), border)
        }

        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = sheetBg
            setPadding(dp(18), dp(10), dp(18), dp(22))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
            isClickable = true
        }

        // Drag handle
        val handle = View(this).apply {
            background = rounded(border, dp(4))
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(12)
            }
        }
        sheet.addView(handle)

        // Sheet header
        val headRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        headRow.addView(labelTv(title, 18f, textPrimary, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        headRow.addView(pillButton("✕", surfaceAlt, textMuted, bold = true) { dialog.dismiss() })
        sheet.addView(headRow)

        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        buildContent(body, dialog)
        sheet.addView(body)

        backdrop.addView(sheet)
        dialog.setContentView(backdrop)
        dialog.show()
    }

    private fun showCapitalSheet() {
        openBottomSheet("Capital & Wallets") { body, dialog ->
            val totalBox = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(blueSoft, dp(14))
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(12) }
            }
            totalBox.addView(labelTv("TOTAL CAPITAL", 10.5f, blue, bold = true))
            totalBox.addView(labelTv(formatRupees(db.totalCapitalPaise()), 26f, textPrimary, bold = true, tnum = true))
            body.addView(totalBox)

            db.getWallets().forEach { w ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = rounded(surface, dp(12), border)
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(6) }
                    setOnClickListener {
                        dialog.dismiss()
                        showEditWalletSheet(w)
                    }
                }
                row.addView(labelTv(w.name, 15f, textPrimary, bold = true).apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                row.addView(labelTv(formatRupees(w.currentPaise), 15f, blue, bold = true, tnum = true))
                body.addView(row)
            }

            body.addView(space(dp(8)))
            body.addView(fullWidthButton("+ Add New Wallet", blue, Color.WHITE) {
                dialog.dismiss()
                showAddWalletSheet()
            })
        }
    }

    private fun showWalletPickerSheet(includeAll: Boolean, currentId: Long?, onPick: (Long?) -> Unit) {
        openBottomSheet("Select Wallet") { body, dialog ->
            if (includeAll) {
                val active = currentId == null
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = rounded(if (active) blueSoft else surface, dp(12), if (active) blue else border)
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(6) }
                    setOnClickListener {
                        dialog.dismiss()
                        onPick(null)
                    }
                }
                row.addView(labelTv("All Wallets", 15f, if (active) blue else textPrimary, bold = true))
                body.addView(row)
            }
            db.getWallets().forEach { w ->
                val active = w.id == currentId
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = rounded(if (active) blueSoft else surface, dp(12), if (active) blue else border)
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(6) }
                    setOnClickListener {
                        dialog.dismiss()
                        onPick(w.id)
                    }
                }
                row.addView(labelTv(w.name, 15f, if (active) blue else textPrimary, bold = true).apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                row.addView(labelTv(formatRupees(w.currentPaise), 14f, textMuted, bold = true, tnum = true))
                body.addView(row)
            }
            body.addView(space(dp(6)))
            body.addView(fullWidthButton("+ Add Wallet", surfaceAlt, blue) {
                dialog.dismiss()
                showAddWalletSheet()
            })
        }
    }

    private fun showAddWalletSheet() {
        openBottomSheet("New Wallet") { body, dialog ->
            val nameEt = styledInput("Wallet name (e.g. HDFC, Pocket Money)")
            val balEt = styledInput("Current balance in ₹ (e.g. 5000)", isNumber = true)
            body.addView(nameEt)
            body.addView(space(dp(8)))
            body.addView(balEt)
            body.addView(space(dp(12)))
            body.addView(fullWidthButton("Add Wallet", blue, Color.WHITE) {
                val paise = parseRupeesToPaise(balEt.text.toString())
                val id = db.addWallet(nameEt.text.toString(), paise)
                if (id > 0) {
                    selectedWalletId = id
                    refreshHeaderCapital()
                    renderCurrentTab()
                    dialog.dismiss()
                }
            })
        }
    }

    private fun showEditWalletSheet(w: Wallet) {
        openBottomSheet("Edit Wallet") { body, dialog ->
            val nameEt = styledInput("Wallet name", initial = w.name)
            val balEt = styledInput(
                "Exact current balance (₹)",
                initial = String.format("%.2f", w.currentPaise / 100.0).removeSuffix(".00"),
                isNumber = true
            )
            body.addView(nameEt)
            body.addView(space(dp(8)))
            body.addView(balEt)
            body.addView(space(dp(12)))
            body.addView(fullWidthButton("Save Changes", blue, Color.WHITE) {
                db.updateWallet(w.id, nameEt.text.toString(), parseRupeesToPaise(balEt.text.toString()))
                refreshHeaderCapital()
                renderCurrentTab()
                dialog.dismiss()
            })
            body.addView(space(dp(8)))
            body.addView(fullWidthButton("Delete Wallet", redSoft, red) {
                if (!db.deleteWallet(w.id)) {
                    Toast.makeText(this, "Cannot delete wallet with entries or last wallet", Toast.LENGTH_SHORT).show()
                } else {
                    refreshHeaderCapital()
                    renderCurrentTab()
                    dialog.dismiss()
                }
            })
        }
    }

    private fun showNewTagSheet(onCreated: (Long) -> Unit) {
        openBottomSheet("New Tag") { body, dialog ->
            val et = styledInput("Tag name (e.g. Dental, Petrol)")
            body.addView(et)
            body.addView(space(dp(12)))
            body.addView(fullWidthButton("Add Tag", blue, Color.WHITE) {
                val id = db.getOrCreateTag(et.text.toString())
                if (id > 0) {
                    dialog.dismiss()
                    onCreated(id)
                }
            })
        }
    }

    private fun showEditEntrySheet(e: Entry) {
        openBottomSheet(if (e.isIncome) "Edit Income" else "Edit Expense") { body, dialog ->
            val amtEt = styledInput(
                "Amount (₹)",
                initial = String.format("%.2f", e.amountPaise / 100.0).removeSuffix(".00"),
                isNumber = true
            )
            val noteEt = styledInput("Note", initial = e.note)
            body.addView(amtEt)
            body.addView(space(dp(8)))
            body.addView(noteEt)
            body.addView(space(dp(12)))
            body.addView(fullWidthButton("Update Entry", blue, Color.WHITE) {
                val newPaise = parseRupeesToPaise(amtEt.text.toString())
                if (newPaise > 0) {
                    db.updateEntry(e.id, newPaise, e.isIncome, e.walletId, e.occurredAt, noteEt.text.toString(), e.tagIds)
                    refreshHeaderCapital()
                    renderCurrentTab()
                    dialog.dismiss()
                }
            })
            body.addView(space(dp(8)))
            body.addView(fullWidthButton("Delete Entry", redSoft, red) {
                db.deleteEntry(e.id)
                refreshHeaderCapital()
                renderCurrentTab()
                dialog.dismiss()
            })
        }
    }

    private fun showRestoreSheet() {
        openBottomSheet("Restore JSON Backup") { body, dialog ->
            val input = styledInput("Paste KhatA JSON here")
            body.addView(input)
            body.addView(space(dp(12)))
            body.addView(fullWidthButton("Restore Backup", blue, Color.WHITE) {
                val ok = db.importJson(input.text.toString())
                Toast.makeText(this, if (ok) "Restored!" else "Invalid JSON", Toast.LENGTH_SHORT).show()
                if (ok) {
                    refreshHeaderCapital()
                    renderCurrentTab()
                    dialog.dismiss()
                }
            })
        }
    }

    // =========================================================================
    // MATH, DATE RANGES & UI HELPERS
    // =========================================================================

    private data class RangeWindow(
        val startMs: Long,
        val endMs: Long,
        val baseStart: Long?,
        val baseEnd: Long?,
        val baseDivisor: Long,
        val trendLabel: String
    )

    private fun computeRangeWindow(range: Int): RangeWindow {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        fun startOf(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()
        val nowEnd = Long.MAX_VALUE / 2

        return when (range) {
            0 -> RangeWindow(startOf(today), nowEnd, startOf(today.minusDays(7)), startOf(today) - 1, 7L, "vs 7d avg")
            1 -> RangeWindow(startOf(today.minusDays(6)), nowEnd, startOf(today.minusDays(34)), startOf(today.minusDays(6)) - 1, 4L, "vs 4w avg")
            2 -> {
                val m1 = today.withDayOfMonth(1)
                RangeWindow(startOf(m1), nowEnd, startOf(m1.minusMonths(1)), startOf(m1) - 1, 1L, "vs last month")
            }
            3 -> {
                val y1 = today.withDayOfYear(1)
                RangeWindow(startOf(y1), nowEnd, startOf(y1.minusYears(1)), startOf(y1) - 1, 1L, "vs last year")
            }
            else -> RangeWindow(0L, nowEnd, null, null, 1L, "")
        }
    }

    private fun evalExprPaise(raw: String): Long {
        if (raw.isBlank()) return 0L
        val cleaned = raw.trimEnd('+', '−', '×', '.')
        if (cleaned.isEmpty()) return 0L
        val nums = mutableListOf<Double>()
        val ops = mutableListOf<Char>()
        val buf = StringBuilder()
        for (ch in cleaned) {
            if (ch == '+' || ch == '−' || ch == '×') {
                nums += buf.toString().toDoubleOrNull() ?: 0.0
                buf.clear()
                ops += ch
            } else buf.append(ch)
        }
        nums += buf.toString().toDoubleOrNull() ?: 0.0
        var i = 0
        while (i < ops.size) {
            if (ops[i] == '×') {
                nums[i] = nums[i] * nums.removeAt(i + 1)
                ops.removeAt(i)
            } else i++
        }
        var acc = nums.firstOrNull() ?: 0.0
        for (j in ops.indices) {
            acc = if (ops[j] == '+') acc + nums[j + 1] else acc - nums[j + 1]
        }
        return (acc * 100.0).roundToLong().coerceAtLeast(0L)
    }

    private fun parseRupeesToPaise(raw: String): Long =
        ((raw.trim().toDoubleOrNull() ?: 0.0) * 100.0).roundToLong()

    private fun formatRupees(paise: Long): String {
        val neg = paise < 0
        val absP = abs(paise)
        val rupees = absP / 100
        val rem = absP % 100
        val s = rupees.toString()
        val grouped = if (s.length <= 3) s else {
            val last3 = s.takeLast(3)
            val rest = s.dropLast(3).reversed().chunked(2).joinToString(",").reversed()
            "$rest,$last3"
        }
        val dec = if (rem == 0L) "" else ".${rem.toString().padStart(2, '0')}"
        return (if (neg) "−" else "") + "₹$grouped$dec"
    }

    private fun styledInput(hintText: String, initial: String = "", isNumber: Boolean = false) = EditText(this).apply {
        setText(initial)
        hint = hintText
        setTextColor(textPrimary)
        setHintTextColor(textMuted)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        background = rounded(surfaceAlt, dp(12), border)
        setPadding(dp(14), dp(12), dp(14), dp(12))
        setSingleLine(true)
        if (isNumber) {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
        }
    }

    private fun fullWidthButton(label: String, bgColor: Int, fgColor: Int, onClick: () -> Unit) = TextView(this).apply {
        text = label
        gravity = Gravity.CENTER
        setTextColor(fgColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        typeface = Typeface.DEFAULT_BOLD
        background = rounded(bgColor, dp(14))
        setPadding(dp(14), dp(13), dp(14), dp(13))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        setOnClickListener { onClick() }
    }

    private fun pillButton(
        label: String,
        bgColor: Int,
        fgColor: Int,
        strokeColor: Int = Color.TRANSPARENT,
        bold: Boolean = false,
        onClick: () -> Unit
    ): TextView = TextView(this).apply {
        text = label
        setTextColor(fgColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        background = rounded(bgColor, dp(20), strokeColor)
        setPadding(dp(12), dp(7), dp(12), dp(7))
        setOnClickListener { onClick() }
    }

    private fun labelTv(
        txt: String,
        sp: Float,
        color: Int,
        bold: Boolean = false,
        tnum: Boolean = false
    ) = TextView(this).apply {
        text = txt
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        if (tnum) fontFeatureSettings = "tnum"
    }

    private fun rounded(fill: Int, radiusPx: Int, stroke: Int = Color.TRANSPARENT) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = radiusPx.toFloat()
        if (stroke != Color.TRANSPARENT) setStroke(dp(1), stroke)
    }

    private fun divider() = View(this).apply {
        setBackgroundColor(border)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
    }

    private fun space(sizePx: Int) = Space(this).apply {
        layoutParams = LinearLayout.LayoutParams(sizePx, sizePx)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}

class WrapLayout(
    context: Context,
    private val hGap: Int,
    private val vGap: Int
) : ViewGroup(context) {

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val maxWidth = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        var x = 0
        var y = 0
        var rowHeight = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            measureChild(child, widthMeasureSpec, heightMeasureSpec)
            val cw = child.measuredWidth
            val ch = child.measuredHeight
            if (x > 0 && x + cw > maxWidth) {
                x = 0
                y += rowHeight + vGap
                rowHeight = 0
            }
            x += cw + hGap
            if (ch > rowHeight) rowHeight = ch
        }
        setMeasuredDimension(
            MeasureSpec.getSize(widthMeasureSpec),
            y + rowHeight + paddingTop + paddingBottom
        )
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val maxWidth = r - l - paddingLeft - paddingRight
        var x = paddingLeft
        var y = paddingTop
        var rowHeight = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val cw = child.measuredWidth
            val ch = child.measuredHeight
            if (x > paddingLeft && x - paddingLeft + cw > maxWidth) {
                x = paddingLeft
                y += rowHeight + vGap
                rowHeight = 0
            }
            child.layout(x, y, x + cw, y + ch)
            x += cw + hGap
            if (ch > rowHeight) rowHeight = ch
        }
    }
}

private class SimpleTextWatcher(val onChange: (String) -> Unit) : android.text.TextWatcher {
    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
        onChange(s?.toString().orEmpty())
    }
    override fun afterTextChanged(s: android.text.Editable?) {}
}
