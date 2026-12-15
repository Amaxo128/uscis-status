package com.sergei.uscisstatus

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.webkit.WebView
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var store: CaseStore
    private lateinit var checker: StatusChecker
    private lateinit var listBox: LinearLayout
    private lateinit var swipe: SwipeRefreshLayout
    private lateinit var progressText: TextView
    private lateinit var webPanel: LinearLayout
    private lateinit var webView: WebView

    private val expanded = mutableSetOf<String>()
    private var webShownByUser = false

    private val dateFmt = SimpleDateFormat("MM/dd/yyyy h:mm a", Locale.US)

    private val MATCH = LinearLayout.LayoutParams.MATCH_PARENT
    private val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = CaseStore(this)

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.parseColor("#F2F4F7"))

        // ---- top bar ----
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(dp(16), dp(10), dp(4), dp(10))
        bar.setBackgroundColor(Color.parseColor("#1F3A5F"))
        val title = TextView(this)
        title.text = "USCIS Status"
        title.setTextColor(Color.WHITE)
        title.textSize = 20f
        title.typeface = Typeface.DEFAULT_BOLD
        bar.addView(title, LinearLayout.LayoutParams(0, WRAP, 1f))
        bar.addView(barButton("＋") { showAddDialog() })
        bar.addView(barButton("⟳") { startRefresh() })
        bar.addView(barButton("🌐") { toggleWebByUser() })
        root.addView(bar, LinearLayout.LayoutParams(MATCH, WRAP))

        // ---- progress line ----
        progressText = TextView(this)
        progressText.setPadding(dp(16), dp(6), dp(16), dp(6))
        progressText.textSize = 13f
        progressText.setTextColor(Color.parseColor("#1F3A5F"))
        progressText.setBackgroundColor(Color.parseColor("#DCE6F2"))
        progressText.visibility = View.GONE
        root.addView(progressText, LinearLayout.LayoutParams(MATCH, WRAP))

        // ---- list with pull-to-refresh ----
        swipe = SwipeRefreshLayout(this)
        val scroll = ScrollView(this)
        listBox = LinearLayout(this)
        listBox.orientation = LinearLayout.VERTICAL
        listBox.setPadding(dp(12), dp(8), dp(12), dp(24))
        scroll.addView(listBox)
        swipe.addView(scroll)
        swipe.setOnRefreshListener { startRefresh() }
        root.addView(swipe, LinearLayout.LayoutParams(MATCH, 0, 1f))

        // ---- USCIS site panel (visible while checking) ----
        webPanel = LinearLayout(this)
        webPanel.orientation = LinearLayout.VERTICAL
        webPanel.visibility = View.GONE
        val webHeader = LinearLayout(this)
        webHeader.orientation = LinearLayout.HORIZONTAL
        webHeader.gravity = Gravity.CENTER_VERTICAL
        webHeader.setBackgroundColor(Color.parseColor("#E5E7EB"))
        webHeader.setPadding(dp(12), dp(4), dp(4), dp(4))
        val webTitle = TextView(this)
        webTitle.text = "USCIS website. If a 'Verify you are human' check appears, complete it here."
        webTitle.textSize = 12f
        webTitle.setTextColor(Color.DKGRAY)
        webHeader.addView(webTitle, LinearLayout.LayoutParams(0, WRAP, 1f))
        val closeBtn = Button(this)
        closeBtn.text = "✕"
        closeBtn.setOnClickListener {
            webShownByUser = false
            if (!checker.isRunning) webPanel.visibility = View.GONE
        }
        webHeader.addView(closeBtn, LinearLayout.LayoutParams(dp(48), dp(40)))
        webPanel.addView(webHeader, LinearLayout.LayoutParams(MATCH, WRAP))
        webView = WebView(this)
        webPanel.addView(webView, LinearLayout.LayoutParams(MATCH, 0, 1f))
        root.addView(webPanel, LinearLayout.LayoutParams(MATCH, 0, 0.8f))

        setContentView(root)
        checker = StatusChecker(webView)
        render()
    }

    override fun onDestroy() {
        checker.stop()
        webView.destroy()
        super.onDestroy()
    }

    private fun barButton(label: String, action: () -> Unit): TextView {
        val b = TextView(this)
        b.text = label
        b.textSize = 22f
        b.setTextColor(Color.WHITE)
        b.gravity = Gravity.CENTER
        b.setPadding(dp(12), dp(4), dp(12), dp(4))
        b.setOnClickListener { action() }
        return b
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

    private fun formatTime(ms: Long): String = if (ms <= 0) "never" else dateFmt.format(Date(ms))

    // ================= refresh =================

    private fun startRefresh() {
        if (checker.isRunning) {
            swipe.isRefreshing = true
            return
        }
        val cases = store.load()
        if (cases.isEmpty()) {
            swipe.isRefreshing = false
            toast("Add a receipt number first (＋ button)")
            return
        }
        swipe.isRefreshing = true
        webPanel.visibility = View.VISIBLE
        progressText.visibility = View.VISIBLE
        checker.checkAll(
            cases.map { it.receipt },
            onProgress = { i, total, msg ->
                progressText.text = "Checking ${i + 1} of $total: $msg"
            },
            onResult = { receipt, res ->
                store.applyResult(receipt, res)
                render()
            },
            onDone = {
                swipe.isRefreshing = false
                progressText.text = "Updated: ${dateFmt.format(Date())}"
                if (!webShownByUser) webPanel.visibility = View.GONE
            }
        )
    }

    private fun toggleWebByUser() {
        if (webPanel.visibility == View.VISIBLE && !checker.isRunning) {
            webShownByUser = false
            webPanel.visibility = View.GONE
        } else {
            webShownByUser = true
            webPanel.visibility = View.VISIBLE
            checker.openSite()
        }
    }

    // ================= list =================

    private fun render() {
        listBox.removeAllViews()
        val cases = store.load()
        if (cases.isEmpty()) {
            val empty = TextView(this)
            empty.text = "The list is empty.\n\nTap ＋ at the top to add a receipt number (e.g. IOE0123456789).\nThen pull the list down or tap ⟳ to check statuses."
            empty.textSize = 16f
            empty.setTextColor(Color.DKGRAY)
            empty.setPadding(dp(8), dp(32), dp(8), dp(8))
            listBox.addView(empty)
            return
        }
        for (c in cases) listBox.addView(makeCard(c))
    }

    private fun makeCard(c: CaseItem): View {
        val isOpen = expanded.contains(c.receipt)

        val card = LinearLayout(this)
        card.orientation = LinearLayout.VERTICAL
        card.setPadding(dp(14), dp(12), dp(14), dp(12))
        val bg = GradientDrawable()
        bg.cornerRadius = dp(10).toFloat()
        bg.setColor(Color.WHITE)
        if (c.changed) bg.setStroke(dp(2), Color.parseColor("#D97706"))
        card.background = bg
        val lp = LinearLayout.LayoutParams(MATCH, WRAP)
        lp.setMargins(0, dp(6), 0, dp(6))
        card.layoutParams = lp

        // row 1: name + arrow
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        val name = TextView(this)
        name.text = if (c.label.isNotEmpty()) c.label else c.receipt
        name.textSize = 17f
        name.typeface = Typeface.DEFAULT_BOLD
        name.setTextColor(Color.parseColor("#111827"))
        row.addView(name, LinearLayout.LayoutParams(0, WRAP, 1f))
        if (c.changed) {
            val badge = TextView(this)
            badge.text = " CHANGED "
            badge.textSize = 11f
            badge.typeface = Typeface.DEFAULT_BOLD
            badge.setTextColor(Color.WHITE)
            val bb = GradientDrawable()
            bb.cornerRadius = dp(6).toFloat()
            bb.setColor(Color.parseColor("#D97706"))
            badge.background = bb
            badge.setPadding(dp(6), dp(2), dp(6), dp(2))
            row.addView(badge)
        }
        val arrow = TextView(this)
        arrow.text = if (isOpen) "  ▲" else "  ▼"
        arrow.setTextColor(Color.GRAY)
        row.addView(arrow)
        card.addView(row)

        // row 2: receipt number (if label is set)
        if (c.label.isNotEmpty()) {
            val num = TextView(this)
            num.text = c.receipt
            num.textSize = 14f
            num.typeface = Typeface.MONOSPACE
            num.setTextColor(Color.parseColor("#374151"))
            card.addView(num)
        }

        // row 3: last check time
        val checked = TextView(this)
        checked.text = "Last checked: ${formatTime(c.checkedAt)}"
        checked.textSize = 13f
        checked.setTextColor(Color.parseColor("#6B7280"))
        card.addView(checked)

        // row 4: short status title
        if (c.title.isNotEmpty() || c.text.isNotEmpty()) {
            val st = TextView(this)
            st.text = if (c.title.isNotEmpty()) c.title else "Status received (tap to view)"
            st.textSize = 15f
            st.typeface = Typeface.DEFAULT_BOLD
            st.setTextColor(Color.parseColor("#1F3A5F"))
            st.setPadding(0, dp(6), 0, 0)
            card.addView(st)
        }

        if (c.error.isNotEmpty()) {
            val err = TextView(this)
            err.text = "⚠ Last refresh failed: ${c.error}"
            err.textSize = 13f
            err.setTextColor(Color.parseColor("#B91C1C"))
            err.setPadding(0, dp(6), 0, 0)
            if (!isOpen) {
                err.maxLines = 2
                err.ellipsize = android.text.TextUtils.TruncateAt.END
            }
            card.addView(err)
        }

        // expanded part: full answer from the site
        if (isOpen) {
            val divider = View(this)
            divider.setBackgroundColor(Color.parseColor("#E5E7EB"))
            val dlp = LinearLayout.LayoutParams(MATCH, dp(1))
            dlp.setMargins(0, dp(10), 0, dp(10))
            card.addView(divider, dlp)

            val full = TextView(this)
            full.text = if (c.text.isNotEmpty()) c.text else "No answer from the site yet. Pull the list down or tap ⟳."
            full.textSize = 15f
            full.setTextColor(Color.parseColor("#1F2937"))
            full.setLineSpacing(0f, 1.2f)
            full.setTextIsSelectable(true)
            card.addView(full)

            if (c.prevTitle.isNotEmpty()) {
                val prev = TextView(this)
                prev.text = "Previous status: ${c.prevTitle}"
                prev.textSize = 13f
                prev.setTextColor(Color.parseColor("#6B7280"))
                prev.setPadding(0, dp(8), 0, 0)
                card.addView(prev)
            }

            val hint = TextView(this)
            hint.text = "Long-press the card to rename or delete"
            hint.textSize = 11f
            hint.setTextColor(Color.parseColor("#9CA3AF"))
            hint.setPadding(0, dp(10), 0, 0)
            card.addView(hint)
        }

        card.setOnClickListener {
            if (isOpen) expanded.remove(c.receipt) else expanded.add(c.receipt)
            if (c.changed && !isOpen) store.markSeen(c.receipt)
            render()
        }
        card.setOnLongClickListener {
            showItemMenu(c)
            true
        }
        return card
    }

    // ================= dialogs =================

    private fun showAddDialog() {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), 0)

        val numInput = EditText(this)
        numInput.hint = "Receipt number, e.g. IOE0123456789"
        numInput.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
        box.addView(numInput)

        val labelInput = EditText(this)
        labelInput.hint = "Name (optional), e.g. I-765 wife"
        labelInput.inputType = InputType.TYPE_CLASS_TEXT
        box.addView(labelInput)

        val dialog = AlertDialog.Builder(this)
            .setTitle("Add receipt number")
            .setView(box)
            .setPositiveButton("Add", null)
            .setNegativeButton("Cancel", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val rn = numInput.text.toString().uppercase(Locale.US).replace(Regex("[^A-Z0-9]"), "")
                if (!Regex("^[A-Z]{3}[0-9]{10}$").matches(rn)) {
                    numInput.error = "Must be 3 letters and 10 digits, e.g. IOE0123456789"
                    return@setOnClickListener
                }
                if (!store.add(rn, labelInput.text.toString().trim())) {
                    numInput.error = "This number is already in the list"
                    return@setOnClickListener
                }
                dialog.dismiss()
                render()
            }
        }
        dialog.show()
    }

    private fun showItemMenu(c: CaseItem) {
        AlertDialog.Builder(this)
            .setTitle(c.receipt)
            .setItems(arrayOf("Rename", "Delete")) { _, which ->
                if (which == 0) showRenameDialog(c) else confirmDelete(c)
            }
            .show()
    }

    private fun showRenameDialog(c: CaseItem) {
        val input = EditText(this)
        input.setText(c.label)
        input.hint = "Name"
        val box = LinearLayout(this)
        box.setPadding(dp(20), dp(8), dp(20), 0)
        box.addView(input, LinearLayout.LayoutParams(MATCH, WRAP))
        AlertDialog.Builder(this)
            .setTitle("Name for ${c.receipt}")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                store.rename(c.receipt, input.text.toString().trim())
                render()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun confirmDelete(c: CaseItem) {
        AlertDialog.Builder(this)
            .setTitle("Delete ${c.receipt}?")
            .setPositiveButton("Delete") { _, _ ->
                store.remove(c.receipt)
                expanded.remove(c.receipt)
                render()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
