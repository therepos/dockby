package com.ry4nyeo.dockby

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.ListView

/** Lets the user tick which apps count as needing attention. */
class AppPickerActivity : Activity() {

    private data class Entry(val pkg: String, val label: String) {
        override fun toString() = label
    }

    private lateinit var list: ListView
    private var entries: List<Entry> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_picker)
        list = findViewById(R.id.list)

        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        entries = packageManager.queryIntentActivities(launcher, 0)
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == packageName) null else Entry(pkg, info.loadLabel(packageManager).toString())
            }
            .distinctBy { it.pkg }
            .sortedBy { it.label.lowercase() }

        list.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_multiple_choice, entries)
        val chosen = Prefs.attentionApps(this)
        for ((index, entry) in entries.withIndex()) {
            if (entry.pkg in chosen) list.setItemChecked(index, true)
        }
    }

    override fun onPause() {
        super.onPause()
        val checked = list.checkedItemPositions
        val chosen = HashSet<String>()
        for (index in entries.indices) {
            if (checked.get(index)) chosen.add(entries[index].pkg)
        }
        Prefs.setAttentionApps(this, chosen)
        DockState.requestRefresh?.run()
    }
}
