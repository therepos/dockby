package com.ry4nyeo.dockby

import android.app.Activity
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.ListView
import android.widget.TextView
import java.util.Locale
import java.util.TimeZone

/** Picks the city for the second clock, or turns it off. */
class CityPickerActivity : Activity() {

    private class Entry(val zoneId: String?, val label: String) {
        override fun toString() = label
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_picker)
        title = "Second clock"
        findViewById<TextView>(R.id.picker_intro).text =
            "Pick a city to show its time next to your own, or choose Off."
        val search = findViewById<EditText>(R.id.picker_search)
        search.visibility = View.VISIBLE
        search.hint = "Search city"
        val list = findViewById<ListView>(R.id.list)
        list.choiceMode = ListView.CHOICE_MODE_NONE

        val regions = setOf(
            "Africa", "America", "Antarctica", "Asia", "Atlantic", "Australia", "Europe", "Indian", "Pacific"
        )
        val now = System.currentTimeMillis()
        val cities = TimeZone.getAvailableIDs()
            .filter { it.contains('/') && it.substringBefore('/') in regions }
            .distinct()
            .map { id ->
                val offsetMinutes = TimeZone.getTimeZone(id).getOffset(now) / 60000
                val sign = if (offsetMinutes < 0) "-" else "+"
                val hours = Math.abs(offsetMinutes) / 60
                val minutes = Math.abs(offsetMinutes) % 60
                val offset = if (minutes == 0) "GMT$sign$hours" else String.format(Locale.ROOT, "GMT%s%d:%02d", sign, hours, minutes)
                Entry(id, "${TimeUtil.cityLabel(id)}  (${id.substringBefore('/')}, $offset)")
            }
            .sortedBy { it.label.lowercase(Locale.ROOT) }
        val entries = ArrayList<Entry>()
        entries.add(Entry(null, "Off"))
        entries.addAll(cities)

        val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, entries)
        list.adapter = adapter
        list.setOnItemClickListener { _, _, position, _ ->
            val entry = adapter.getItem(position) ?: return@setOnItemClickListener
            Prefs.setSecondZone(this, entry.zoneId)
            finish()
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                adapter.filter.filter(s?.toString().orEmpty())
            }
        })
    }
}
