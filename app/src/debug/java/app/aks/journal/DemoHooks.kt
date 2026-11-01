package app.aks.journal

import android.content.Intent
import app.aks.journal.ui.PREF_SECURE
import app.aks.journal.ui.Route

/**
 * Debug builds only: fills the journal with sample entries and opens a screen, so CI can take
 * real screenshots on an emulator. Triggered by `am start -a app.aks.journal.DEMO`.
 */
object DemoHooks {
    fun handle(activity: MainActivity, model: AksModel, intent: Intent): Boolean {
        if (intent.action != "app.aks.journal.DEMO") return false
        model.prefs.edit().putBoolean(PREF_SECURE, false).apply()
        activity.setScreenProtection(false)
        if (intent.getBooleanExtra("seed", false)) model.insertDemo(samples())
        val nav = model.nav
        val route = intent.getStringExtra("route").orEmpty()
        model.showTour(route == "tour")
        when (val r = route) {
            "tour" -> Unit
            "today" -> nav.tab(Route.Today)
            "journal" -> nav.tab(Route.Journal)
            "ask" -> nav.tab(Route.Ask)
            "settings" -> { nav.tab(Route.Today); nav.go(Route.Settings) }
            "storage" -> { nav.tab(Route.Today); nav.go(Route.Settings); nav.go(Route.Storage) }
            "write" -> { nav.tab(Route.Today); nav.go(Route.Open("new", Entry())) }
            else -> if (r.startsWith("entry:")) { nav.tab(Route.Today); nav.go(Route.Open(r.removePrefix("entry:"))) }
        }
        return true
    }

    private fun samples(): List<Pair<Entry, ByteArray?>> {
        val day = 86_400_000L; val now = System.currentTimeMillis()
        fun e(id: String, daysAgo: Double, title: String, body: String, mood: Int = 0, tags: List<String> = emptyList(), voice: Boolean = false, ms: Long = 0) =
            Entry(id = id, createdAt = now - (daysAgo * day).toLong(), updatedAt = now, title = title, body = body, mood = mood, tags = tags,
                fromVoice = voice, audioMs = ms, audioMime = if (ms > 0) "audio/mp4" else "")
        val clip = ByteArray(180_000) { (it % 97).toByte() }
        return listOf(
            e("demo-board-0001", 0.1, "Board prep, and what I am not saying",
                "The numbers are fine. What I keep avoiding is the hiring plan. Two senior roles have been open for eleven weeks and I have been calling it a pipeline problem. It is a clarity problem. I have not decided what those people own.\n\nTomorrow: write the one-page role brief before the call, not after.",
                4, listOf("work", "hiring")) to null,
            e("demo-walk-0002", 0.6, "", "", 0, emptyList(), false, 214_000) to clip,
            e("demo-papa-0003", 1.2, "Papa ka call",
                "Aaj papa se baat hui, bahut der baad itni lambi. Unhone pucha ki kaam kaisa chal raha hai aur maine pehli baar sach bataya ki thoda thak gaya hoon. Unhone kuch advice nahi di, bas suna. Achha laga.",
                5, listOf("family"), true, 0) to null,
            e("demo-run-0004", 3.0, "Morning run", "6 km before the city woke up. Best thinking happens at kilometre four.", 4, listOf("health")) to null,
            e("demo-hindi-0005", 5.0, "छोटी जीत", "आज मैंने फ़ोन देखे बिना एक घंटा पढ़ा। छोटी बात है, पर इसी से दिन बनता है।", 4, listOf("habits")) to null,
            e("demo-call-0006", 9.0, "", "", 0, emptyList(), false, 96_000) to clip,
            e("demo-q3-0007", 365.0, "Q3 offsite", "We spent two days on strategy and the most useful hour was the one where nobody had slides.", 3, listOf("work")) to null,
        )
    }
}
