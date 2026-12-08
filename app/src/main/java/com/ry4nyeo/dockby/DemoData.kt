package com.ry4nyeo.dockby

/**
 * Sample content for the "preview with sample content" button and for screenshots.
 * App names are generic: these screens become Google Play screenshots, where other
 * companies' app names are not allowed.
 */
object DemoData {
    private val removed = HashSet<String>()

    @Synchronized
    fun reset() {
        removed.clear()
    }

    @Synchronized
    fun remove(key: String) {
        removed.add(key)
    }

    @Synchronized
    fun items(): List<DockItem> {
        val now = System.currentTimeMillis()
        fun item(key: String, app: String, title: String, text: String, minutes: Int, priority: Boolean, kind: Int) =
            DockItem(key, "demo.$key", app, title, text, now - minutes * 60_000L, priority, kind, null, true)
        return listOf(
            item("a", "Messages", "Jia Hui", "Can you call me back before 5? It is about tomorrow.", 2, true, DockItem.KIND_CHAT),
            item("b", "Work mail", "Client finance team", "Re: Draft report. Comments attached, please reply today.", 9, true, DockItem.KIND_MAIL),
            item("c", "Mail", "Building management", "Lift maintenance notice for Monday", 24, true, DockItem.KIND_MAIL),
            item("d", "Chat", "Marcus", "Are we still on for badminton on Thursday?", 31, true, DockItem.KIND_CHAT),
            item("e", "Calendar", "Reminder", "Renew road tax this week", 55, false, DockItem.KIND_OTHER),
            item("f", "Shopping", "Your parcel is out for delivery", "Arriving today before 6pm", 80, false, DockItem.KIND_OTHER),
            item("g", "News", "Morning briefing", "Five things to know today", 140, false, DockItem.KIND_OTHER)
        ).filter { it.key !in removed }
    }
}
