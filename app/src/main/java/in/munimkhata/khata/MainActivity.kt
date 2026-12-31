package `in`.munimkhata.khata

import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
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

    private var darkMode = false
    private val blue = Color.parseColor("#1D63ED")
    private val red = Color.parseColor("#DC2626")
    private val green = Color.parseColor("#16A34A")
    private val bg get() = if (darkMode) Color.BLACK else Color.WHITE
    private val surface get() = if (darkMode) Color.parseColor("#0D1117") else Color.parseColor("#F1F5F9")
    private val border get() = if (darkMode) Color.parseColor("#1F2937") else Color.parseColor("#E2E8F0")
    private val textPrimary get() = if (darkMode) Color.WHITE else Color.parseColor("#0F172A")
    private val textMuted get() = if (darkMode) Color.parseColor("#94A3B8") else Color.parseColor("#64748B")
    private val blueSoft get() = if (darkMode) Color.parseColor("#172554") else Color.parseColor("#EFF6FF")

    private var currentTab = 0

    private var expr = ""
    private var isIncome = false
    private var selectedWalletId = -1L
    private var entryDate: LocalDate = LocalDate.now()
    private var entryNote = ""
    private var showNoteBar = false
    private val selectedTagIds = linkedSetOf<Long>()
    private var lastSavedEntryId: Long? = null

    private var queryRange = 2
    private val queryTagIds = linkedSetOf<Long>()
    private var queryMatchAll = true
    private var queryWalletId: Long? = null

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

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(8))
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
        capBtn = pillButton("Cap ${formatRupees(db.totalCapitalPaise())}", blueSoft, blue, bold = true) {
            showWalletsDialog()
        }.apply {
            fontFeatureSettings = "tnum"
        }
        val themeBtn = pillButton(if (darkMode) "☀" else "☾", surface, textPrimary) {
            darkMode = !darkMode
            prefs.edit().putBoolean("dark_mode", darkMode).apply()
            rebuildWholeUi()
        }

        header.addView(iconView)
        header.addView(title)
        header.addView(capBtn)
        header.addView(space(dp(6)))
        header.addView(themeBtn)
        rootLayout.addView(header)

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

        contentHost = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        rootLayout.addView(contentHost)

        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(bg)
            setPadding(dp(8), dp(6), dp(8), dp(8))
        }
        listOf("Entry", "Query", "Watchlist").forEachIndexed { idx, label ->
            val active = currentTab == idx
            val btn = TextView(this).apply {
                text = label
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setTextColor(if (active) blue else textMuted)
                background = rounded(if (active) blueSoft else Color.TRANSPARENT, dp(10))
                setPadding(dp(8), dp(10), dp(8), dp(10))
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
        rootLayout.addView(divider())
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

    private fun buildEntryTab(): View {
        val wallets = db.getWallets()
        if (wallets.none { it.id == selectedWalletId }) {
            selectedWalletId = wallets.firstOrNull()?.id ?: -1L
        }
        val activeWallet = wallets.firstOrNull { it.id == selectedWalletId }

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(4), dp(12), dp(8))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val amountPaise = evalExprPaise(expr)
        val amountRow = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(4), 0, dp(6))
        }
        val amountTv = TextView(this).apply {
            text = if (expr.isEmpty()) "₹ 0" else "₹ $expr"
            setTextColor(if (isIncome) green else textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 34f)
            typeface = Typeface.DEFAULT_BOLD
            fontFeatureSettings = "tnum"
            gravity = Gravity.CENTER
        }
        val previewText = if (activeWallet != null && amountPaise > 0) {
            val after = activeWallet.currentPaise + if (isIncome) amountPaise else -amountPaise
            "${activeWallet.name}: ${formatRupees(activeWallet.currentPaise)} → ${formatRupees(after)}"
        } else if (activeWallet != null) {
            "${activeWallet.name}: ${formatRupees(activeWallet.currentPaise)}"
        } else ""

        val previewTv = TextView(this).apply {
            text = previewText
            setTextColor(if (amountPaise > 0) (if (isIncome) green else red) else textMuted)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            fontFeatureSettings = "tnum"
            gravity = Gravity.CENTER
        }
        amountRow.addView(amountTv)
        amountRow.addView(previewTv)
        col.addView(amountRow)

        val tagScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            isVerticalScrollBarEnabled = false
        }
        val tagBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val combos = db.getRecentCombos(3)
        if (combos.isNotEmpty()) {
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
                    if (checked) blue else surface,
                    if (checked) Color.WHITE else textPrimary,
                    bold = checked
                ) {
                    if (checked) selectedTagIds.remove(tag.id) else selectedTagIds.add(tag.id)
                    renderCurrentTab()
                }
            )
        }
        tagsWrap.addView(pillButton("+ New", Color.TRANSPARENT, blue, strokeColor = blue, bold = true) {
            showNewTagDialog { newId ->
                selectedTagIds.add(newId)
                renderCurrentTab()
            }
        })
        tagBox.addView(tagsWrap)
        tagScroll.addView(tagBox)
        col.addView(tagScroll)

        if (showNoteBar) {
            val noteEdit = EditText(this).apply {
                setText(entryNote)
                hint = "Optional note (e.g. Apollo Pharmacy)"
                setTextColor(textPrimary)
                setHintTextColor(textMuted)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                background = rounded(surface, dp(10), border)
                setPadding(dp(12), dp(8), dp(12), dp(8))
                setSingleLine(true)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(6) }
            }
            noteEdit.addTextChangedListener(SimpleTextWatcher { entryNote = it })
            col.addView(noteEdit)
        }

        val ctrlRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8); bottomMargin = dp(8) }
        }
        val dirBtn = pillButton(
            if (isIncome) "+ In" else "− Out",
            if (isIncome) green else red,
            Color.WHITE,
            bold = true
        ) {
            isIncome = !isIncome
            renderCurrentTab()
        }
        val walletBtn = pillButton("${activeWallet?.name ?: "Wallet"} ▾", surface, textPrimary, strokeColor = border) {
            val names = wallets.map { "${it.name} (${formatRupees(it.currentPaise)})" }.toTypedArray()
            AlertDialog.Builder(this)
                .setTitle("Select Wallet")
                .setItems(names) { _, which ->
                    selectedWalletId = wallets[which].id
                    renderCurrentTab()
                }
                .setNeutralButton("+ Add Wallet") { _, _ -> showAddWalletDialog() }
                .show()
        }
        val dateLabel = if (entryDate == LocalDate.now()) "Today"
                        else entryDate.format(DateTimeFormatter.ofPattern("dd MMM"))
        val dateBtn = pillButton(dateLabel, surface, textPrimary, strokeColor = border) {
            DatePickerDialog(this, { _, y, m, d ->
                entryDate = LocalDate.of(y, m + 1, d)
                renderCurrentTab()
            }, entryDate.year, entryDate.monthValue - 1, entryDate.dayOfMonth).show()
        }
        val noteBtn = pillButton(
            if (entryNote.isNotBlank()) "Note •" else "Note",
            if (showNoteBar || entryNote.isNotBlank()) blueSoft else surface,
            if (showNoteBar || entryNote.isNotBlank()) blue else textPrimary,
            strokeColor = border
        ) {
            showNoteBar = !showNoteBar
            renderCurrentTab()
        }

        ctrlRow.addView(dirBtn)
        ctrlRow.addView(space(dp(6)))
        ctrlRow.addView(walletBtn)
        ctrlRow.addView(space(dp(6)))
        ctrlRow.addView(dateBtn)
        ctrlRow.addView(space(dp(6)))
        ctrlRow.addView(noteBtn)
        col.addView(ctrlRow)

        val keys = listOf(
            listOf("7", "8", "9", "⌫"),
            listOf("4", "5", "6", "+"),
            listOf("1", "2", "3", "−"),
            listOf(".", "0", "×", "SAVE")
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
                val isSave = k == "SAVE"
                val isOp = k in setOf("+", "−", "×", "⌫")
                val keyBtn = TextView(this).apply {
                    text = k
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isSave) 15f else 20f)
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
                            else -> surface
                        },
                        dp(12)
                    )
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                        if (idx > 0) leftMargin = dp(5)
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
            "SAVE" -> saveCurrentEntry()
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
        if (k != "SAVE") renderCurrentTab()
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

    private fun buildQueryTab(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(4), dp(12), dp(4))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val rangeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        listOf("Day", "Week", "Month", "Year", "All").forEachIndexed { idx, label ->
            val active = queryRange == idx
            val b = TextView(this).apply {
                text = label
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setTextColor(if (active) Color.WHITE else textPrimary)
                background = rounded(if (active) blue else surface, dp(8))
                setPadding(dp(4), dp(8), dp(4), dp(8))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) leftMargin = dp(4)
                }
                setOnClickListener {
                    queryRange = idx
                    renderCurrentTab()
                }
            }
            rangeRow.addView(b)
        }
        col.addView(rangeRow)
        col.addView(space(dp(8)))

        val tagsWrap = WrapLayout(this, dp(6), dp(6))
        val allTags = db.getTags().sortedByDescending { it.id in queryTagIds }
        allTags.forEach { tag ->
            val checked = tag.id in queryTagIds
            tagsWrap.addView(
                pillButton(
                    if (checked) "✓ ${tag.name}" else tag.name,
                    if (checked) blue else surface,
                    if (checked) Color.WHITE else textPrimary,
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
            val opts = (listOf("All Wallets") + wallets.map { it.name }).toTypedArray()
            AlertDialog.Builder(this)
                .setTitle("Filter Wallet")
                .setItems(opts) { _, which ->
                    queryWalletId = if (which == 0) null else wallets[which - 1].id
                    renderCurrentTab()
                }.show()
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
            tagsWrap.addView(pillButton("Clear", Color.TRANSPARENT, red, strokeColor = red) {
                queryTagIds.clear()
                queryWalletId = null
                renderCurrentTab()
            })
        }
        col.addView(tagsWrap)
        col.addView(space(dp(10)))

        val (startMs, endMs, baseStart, baseEnd, baseDivisor, trendLabel) = computeRangeWindow(queryRange)
        val tagList = queryTagIds.toList()
        val m = db.queryMetrics(startMs, endMs, tagList, queryMatchAll, queryWalletId)
        val base = if (baseStart != null && baseEnd != null) {
            db.queryMetrics(baseStart, baseEnd, tagList, queryMatchAll, queryWalletId)
        } else null
        val baseExp = if (base != null && baseDivisor > 0) base.expensePaise / baseDivisor else 0L

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(surface, dp(14), border)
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
        oopCol.addView(labelTv("OUT OF POCKET", 11f, textMuted, bold = true))
        oopCol.addView(labelTv(formatRupees(m.outOfPocketPaise), 26f, textPrimary, bold = true, tnum = true))
        topRow.addView(oopCol)

        if (tagList.isNotEmpty()) {
            topRow.addView(pillButton("Pin", blueSoft, blue, bold = true) {
                val defaultLabel = allTags.filter { it.id in tagList }.joinToString(" + ") { it.name }
                db.pinCombo(defaultLabel, tagList, queryMatchAll)
                Toast.makeText(this, "Pinned "$defaultLabel" to Watchlist", Toast.LENGTH_SHORT).show()
            })
        }
        card.addView(topRow)

        val splitRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        splitRow.addView(labelTv("Exp: ${formatRupees(m.expensePaise)}", 13f, red, bold = true, tnum = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        splitRow.addView(labelTv("Inc: ${formatRupees(m.incomePaise)}", 13f, green, bold = true, tnum = true))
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
                setPadding(0, dp(6), 0, 0)
            })
        }
        col.addView(card)

        if (tagList.isNotEmpty()) {
            val coTags = db.queryCoOccurringTags(startMs, endMs, tagList, queryWalletId)
            if (coTags.isNotEmpty()) {
                val coWrap = WrapLayout(this, dp(6), dp(6)).apply {
                    setPadding(0, dp(8), 0, dp(4))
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
                setPadding(0, dp(24), 0, dp(24))
            })
        } else {
            entries.forEach { e ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = rounded(surface, dp(10))
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(6) }
                    setOnClickListener { showEditEntryDialog(e) }
                }
                val left = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                val meta = buildString {
                    append(e.walletName)
                    if (e.tagNames.isNotEmpty()) append(" · ${e.tagNames.joinToString(", ")}")
                }
                left.addView(labelTv(meta, 13f, textPrimary, bold = true))
                val dateStr = Instant.ofEpochMilli(e.occurredAt)
                    .atZone(ZoneId.systemDefault()).toLocalDate()
                    .format(DateTimeFormatter.ofPattern("dd MMM"))
                val sub = if (e.note.isNotBlank()) "$dateStr · ${e.note}" else dateStr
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

    private fun buildWatchlistTab(): View {
        val scroll = ScrollView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(16))
        }

        val wHead = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        wHead.addView(labelTv("WALLETS & CAPITAL", 12f, textMuted, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        wHead.addView(pillButton("+ Add Wallet", blueSoft, blue, bold = true) { showAddWalletDialog() })
        col.addView(wHead)
        col.addView(space(dp(8)))

        db.getWallets().forEach { w ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = rounded(surface, dp(12), border)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(6) }
                setOnClickListener { showEditWalletDialog(w) }
            }
            card.addView(labelTv(w.name, 15f, textPrimary, bold = true).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            card.addView(labelTv(formatRupees(w.currentPaise), 15f, blue, bold = true, tnum = true))
            col.addView(card)
        }

        col.addView(space(dp(14)))
        col.addView(labelTv("PINNED WATCHLIST (THIS MONTH)", 12f, textMuted, bold = true))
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
                    background = rounded(surface, dp(12), border)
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
                    setOnLongClickListener {
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle("Unpin "${p.label}"?")
                            .setPositiveButton("Unpin") { _, _ ->
                                db.unpinCombo(p.id)
                                renderCurrentTab()
                            }
                            .setNegativeButton("Cancel", null)
                            .show()
                        true
                    }
                }
                val info = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                info.addView(labelTv(p.label, 14f, textPrimary, bold = true))
                info.addView(labelTv("Out of pocket: ${formatRupees(met.outOfPocketPaise)}", 13f, blue, bold = true, tnum = true))
                card.addView(info)
                card.addView(pillButton("+ Log", blue, Color.WHITE, bold = true) {
                    selectedTagIds.clear()
                    selectedTagIds.addAll(p.tagIds)
                    currentTab = 0
                    rebuildWholeUi()
                })
                col.addView(card)
            }
        }

        col.addView(space(dp(16)))
        col.addView(labelTv("OFFLINE BACKUP", 12f, textMuted, bold = true))
        col.addView(space(dp(8)))
        val bkRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        bkRow.addView(pillButton("Copy JSON Backup", surface, textPrimary, strokeColor = border) {
            val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("KhatA Backup", db.exportJson()))
            Toast.makeText(this, "Backup JSON copied to clipboard", Toast.LENGTH_SHORT).show()
        })
        bkRow.addView(space(dp(8)))
        bkRow.addView(pillButton("Restore JSON", surface, textPrimary, strokeColor = border) {
            val input = EditText(this).apply { hint = "Paste KhatA JSON here" }
            AlertDialog.Builder(this)
                .setTitle("Restore Backup")
                .setView(input)
                .setPositiveButton("Restore") { _, _ ->
                    val ok = db.importJson(input.text.toString())
                    Toast.makeText(this, if (ok) "Restored!" else "Invalid JSON", Toast.LENGTH_SHORT).show()
                    refreshHeaderCapital()
                    renderCurrentTab()
                }
                .setNegativeButton("Cancel", null)
                .show()
        })
        col.addView(bkRow)

        scroll.addView(col)
        return scroll
    }

    private fun showWalletsDialog() {
        val wallets = db.getWallets()
        val items = wallets.map { "${it.name}  —  ${formatRupees(it.currentPaise)}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Total Capital: ${formatRupees(db.totalCapitalPaise())}")
            .setItems(items) { _, which -> showEditWalletDialog(wallets[which]) }
            .setPositiveButton("+ Add Wallet") { _, _ -> showAddWalletDialog() }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun showAddWalletDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), 0)
        }
        val nameEt = EditText(this).apply { hint = "Wallet name (e.g. HDFC, Pocket Money)" }
        val balEt = EditText(this).apply {
            hint = "Current balance in ₹ (e.g. 5000)"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
        }
        box.addView(nameEt)
        box.addView(balEt)
        AlertDialog.Builder(this)
            .setTitle("New Wallet")
            .setView(box)
            .setPositiveButton("Add") { _, _ ->
                val paise = parseRupeesToPaise(balEt.text.toString())
                val id = db.addWallet(nameEt.text.toString(), paise)
                if (id > 0) {
                    selectedWalletId = id
                    refreshHeaderCapital()
                    renderCurrentTab()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showEditWalletDialog(w: Wallet) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), 0)
        }
        val nameEt = EditText(this).apply { setText(w.name) }
        val balEt = EditText(this).apply {
            setText(String.format("%.2f", w.currentPaise / 100.0).removeSuffix(".00"))
            hint = "Set exact current balance (₹)"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
        }
        box.addView(nameEt)
        box.addView(balEt)
        AlertDialog.Builder(this)
            .setTitle("Edit Wallet")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                db.updateWallet(w.id, nameEt.text.toString(), parseRupeesToPaise(balEt.text.toString()))
                refreshHeaderCapital()
                renderCurrentTab()
            }
            .setNeutralButton("Delete") { _, _ ->
                if (!db.deleteWallet(w.id)) {
                    Toast.makeText(this, "Can't delete wallet with entries or last wallet", Toast.LENGTH_SHORT).show()
                } else {
                    refreshHeaderCapital()
                    renderCurrentTab()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showNewTagDialog(onCreated: (Long) -> Unit) {
        val et = EditText(this).apply { hint = "Tag name (e.g. Dental, Petrol)" }
        AlertDialog.Builder(this)
            .setTitle("New Tag")
            .setView(et)
            .setPositiveButton("Add") { _, _ ->
                val id = db.getOrCreateTag(et.text.toString())
                if (id > 0) onCreated(id)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showEditEntryDialog(e: Entry) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), 0)
        }
        val amtEt = EditText(this).apply {
            setText(String.format("%.2f", e.amountPaise / 100.0).removeSuffix(".00"))
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        }
        val noteEt = EditText(this).apply {
            setText(e.note)
            hint = "Note"
        }
        box.addView(amtEt)
        box.addView(noteEt)
        AlertDialog.Builder(this)
            .setTitle(if (e.isIncome) "Edit Income" else "Edit Expense")
            .setView(box)
            .setPositiveButton("Update") { _, _ ->
                val newPaise = parseRupeesToPaise(amtEt.text.toString())
                if (newPaise > 0) {
                    db.updateEntry(e.id, newPaise, e.isIncome, e.walletId, e.occurredAt, noteEt.text.toString(), e.tagIds)
                    refreshHeaderCapital()
                    renderCurrentTab()
                }
            }
            .setNeutralButton("Delete") { _, _ ->
                db.deleteEntry(e.id)
                refreshHeaderCapital()
                renderCurrentTab()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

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
        setPadding(dp(12), dp(8), dp(12), dp(8))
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
