package com.sergei.uscisstatus

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class CaseItem(
    var receipt: String,
    var label: String,
    var title: String = "",
    var text: String = "",
    var checkedAt: Long = 0L,
    var changed: Boolean = false,
    var prevTitle: String = "",
    var error: String = ""
)

/** Saves the list of receipt numbers and their last known status on the phone. */
class CaseStore(context: Context) {
    private val prefs = context.getSharedPreferences("cases", Context.MODE_PRIVATE)

    fun load(): MutableList<CaseItem> {
        val list = mutableListOf<CaseItem>()
        val raw = prefs.getString("list", "[]") ?: "[]"
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    CaseItem(
                        receipt = o.optString("receipt"),
                        label = o.optString("label"),
                        title = o.optString("title"),
                        text = o.optString("text"),
                        checkedAt = o.optLong("checkedAt"),
                        changed = o.optBoolean("changed"),
                        prevTitle = o.optString("prevTitle"),
                        error = o.optString("error")
                    )
                )
            }
        } catch (e: Exception) {
            // broken data: start with an empty list
        }
        return list
    }

    private fun save(list: List<CaseItem>) {
        val arr = JSONArray()
        for (c in list) {
            val o = JSONObject()
            o.put("receipt", c.receipt)
            o.put("label", c.label)
            o.put("title", c.title)
            o.put("text", c.text)
            o.put("checkedAt", c.checkedAt)
            o.put("changed", c.changed)
            o.put("prevTitle", c.prevTitle)
            o.put("error", c.error)
            arr.put(o)
        }
        prefs.edit().putString("list", arr.toString()).apply()
    }

    fun add(receipt: String, label: String): Boolean {
        val list = load()
        for (c in list) {
            if (c.receipt == receipt) return false
        }
        list.add(CaseItem(receipt, label))
        save(list)
        return true
    }

    fun remove(receipt: String) {
        val list = load()
        list.removeAll { it.receipt == receipt }
        save(list)
    }

    fun rename(receipt: String, label: String) {
        val list = load()
        for (c in list) {
            if (c.receipt == receipt) c.label = label
        }
        save(list)
    }

    fun markSeen(receipt: String) {
        val list = load()
        for (c in list) {
            if (c.receipt == receipt) c.changed = false
        }
        save(list)
    }

    fun applyResult(receipt: String, r: CheckResult) {
        val list = load()
        for (c in list) {
            if (c.receipt != receipt) continue
            if (r.ok) {
                val hadStatus = c.title.isNotEmpty() || c.text.isNotEmpty()
                val differs = c.title != r.title || c.text != r.text
                if (hadStatus && differs) {
                    c.changed = true
                    c.prevTitle = c.title
                }
                c.title = r.title
                c.text = r.text
                c.error = ""
                c.checkedAt = System.currentTimeMillis()
            } else {
                // keep the old status, only show the error
                c.error = r.error
            }
        }
        save(list)
    }
}
