package com.calcs.app.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.calcs.app.core.Catalog
import com.calcs.app.core.Project
import com.calcs.app.core.RowData
import com.calcs.app.core.ToolDef
import com.calcs.app.core.ToolState
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

sealed class Screen {
    object Home : Screen()
    data class BranchScr(val branchId: String) : Screen()
    object Units : Screen()
}

/** Everything the user typed, kept on disk so it survives closing the app. */
class AppState(private val ctx: Context) {
    val states = HashMap<String, ToolState>()
    var project = Project()
    val units = HashMap<String, Pair<String, String>>()       // group → (value, unit)
    val lastTab = HashMap<String, Int>()

    /** bumped on every edit → results recompute */
    var version by mutableIntStateOf(0)
        private set
    /** bumped when inputs are replaced (example / clear / new project) → text fields reload */
    var generation by mutableIntStateOf(0)
        private set
    var screen by mutableStateOf<Screen>(Screen.Home)

    private val file = File(ctx.filesDir, "calcs.json")
    private val handler = Handler(Looper.getMainLooper())
    private val saver = Runnable { saveNow() }

    init { load() }

    fun state(t: ToolDef): ToolState = states.getOrPut(t.id) { t.defaults() }

    fun touch() { version++; handler.removeCallbacks(saver); handler.postDelayed(saver, 600) }
    fun reload() { generation++; touch() }

    fun resetTool(t: ToolDef, blank: Boolean) {
        states[t.id] = if (blank) (t.blank ?: t.defaults)() else t.defaults()
        reload()
    }

    fun newProject() {
        archiveCurrent()
        states.clear(); Catalog.TOOLS.forEach { states[it.id] = it.blank?.invoke() ?: it.defaults() }
        project = Project(); reload()
    }

    fun loadExamples() {
        Catalog.TOOLS.forEach { states[it.id] = it.defaults() }
        reload()
    }

    /* ------------------------------ persistence ------------------------------ */
    private fun load() {
        Catalog.TOOLS.forEach { states[it.id] = it.defaults() }
        if (!file.exists()) return
        try { fromJson(JSONObject(file.readText())) } catch (_: Exception) { /* corrupt file: start from the examples */ }
    }

    /** Replace everything with the content of a saved project (current file, archive entry or backup). */
    private fun fromJson(o: JSONObject) {
        states.clear(); Catalog.TOOLS.forEach { states[it.id] = it.defaults() }
        project = Project()
        o.optJSONObject("project")?.let { p ->
            project = Project(p.optString("name"), p.optString("location"), p.optString("engineer"), p.optString("client"), p.optString("date"))
        }
        val tools = o.optJSONObject("tools")
        Catalog.TOOLS.forEach { t ->
            val js = tools?.optJSONObject(t.id) ?: return@forEach
            val st = t.defaults()
            js.optJSONObject("f")?.let { f -> f.keys().forEach { k -> st.f[k] = f.optString(k) } }
            js.optJSONObject("lists")?.let { ls ->
                ls.keys().forEach { k ->
                    val arr = ls.optJSONArray(k) ?: return@forEach
                    val rows = mutableListOf<RowData>()
                    for (i in 0 until arr.length()) {
                        val ro = arr.optJSONObject(i) ?: continue
                        val m: RowData = linkedMapOf(); ro.keys().forEach { kk -> m[kk] = ro.optString(kk) }; rows.add(m)
                    }
                    val def = st.lists[k]
                    // fixed lists (fixtures, orientations) must keep their length
                    if (def != null && isFixed(t, k) && rows.size != def.size) return@forEach
                    if (rows.isNotEmpty()) st.lists[k] = rows
                }
            }
            states[t.id] = st
        }
        o.optJSONObject("units")?.let { u -> u.keys().forEach { k -> u.optJSONArray(k)?.let { a -> units[k] = a.optString(0) to a.optString(1) } } }
    }

    private fun isFixed(t: ToolDef, key: String) = t.blocks.any { it is com.calcs.app.core.Grid && it.key == key && (it.fixed != null || it.count != null) }

    private fun toJson(): JSONObject {
        val o = JSONObject()
        o.put("project", JSONObject().put("name", project.name).put("location", project.location).put("engineer", project.engineer).put("client", project.client).put("date", project.date))
        val tools = JSONObject()
        states.forEach { (id, st) ->
            val js = JSONObject()
            val f = JSONObject(); st.f.forEach { (k, v) -> f.put(k, v) }; js.put("f", f)
            val ls = JSONObject()
            st.lists.forEach { (k, rows) -> val a = JSONArray(); rows.forEach { r -> val ro = JSONObject(); r.forEach { (kk, vv) -> ro.put(kk, vv) }; a.put(ro) }; ls.put(k, a) }
            js.put("lists", ls); tools.put(id, js)
        }
        o.put("tools", tools)
        val u = JSONObject(); units.forEach { (k, v) -> u.put(k, JSONArray().put(v.first).put(v.second)) }; o.put("units", u)
        return o
    }

    fun saveNow() {
        try {
            val tmp = File(file.parentFile, "calcs.json.tmp"); tmp.writeText(toJson().toString()); tmp.renameTo(file)
        } catch (_: Exception) { }
    }

    /* ------------------------------ old projects ------------------------------ */
    class Archived(val id: String, val name: String, val savedAt: Long)
    private val archiveDir = File(ctx.filesDir, "projects")
    /** bumped when the old-projects list changes */
    var archiveVersion by mutableIntStateOf(0)
        private set

    fun archived(): List<Archived> = (archiveDir.listFiles() ?: emptyArray()).filter { it.name.endsWith(".json") }.mapNotNull { f ->
        try {
            val o = JSONObject(f.readText())
            Archived(f.nameWithoutExtension, o.optJSONObject("project")?.optString("name").orEmpty().ifBlank { "Untitled project" }, o.optLong("savedAt", f.lastModified()))
        } catch (_: Exception) { null }
    }.sortedByDescending { it.savedAt }

    /** Keep a copy of the current project in the old-projects list. */
    fun archiveCurrent() {
        try {
            archiveDir.mkdirs()
            val now = System.currentTimeMillis()
            File(archiveDir, "p$now.json").writeText(toJson().put("savedAt", now).toString())
            archiveVersion++
        } catch (_: Exception) { }
    }

    fun openArchived(id: String) {
        val f = File(archiveDir, "$id.json")
        val o = try { JSONObject(f.readText()) } catch (_: Exception) { return }
        archiveCurrent()
        f.delete()
        fromJson(o); saveNow(); archiveVersion++; reload()
    }

    fun deleteArchived(id: String) { File(archiveDir, "$id.json").delete(); archiveVersion++ }

    /* ------------------------------ from the drawing (MEP Design) ------------------------------ */

    /**
     * A new project filled from a drawing: the rooms go to the cooling load and fresh air & exhaust,
     * their fixtures to water supply and drainage, the drawn ducts and pipes to the sizing tools.
     * The project that was open goes to Old projects. Returns a short summary, or null.
     */
    fun importFromMep(text: String): String? {
        val o = try { JSONObject(text) } catch (_: Exception) { return null }
        newProject()
        val pub = o.optBoolean("pub", false)
        project = com.calcs.app.core.Project(o.optString("name"), "", "", "", "")
        val rooms = o.optJSONArray("rooms") ?: JSONArray()
        val cool = mutableListOf<RowData>(); val spaces = mutableListOf<RowData>(); val exh = mutableListOf<RowData>()
        val ws = mutableListOf<RowData>(); val dr = mutableListOf<RowData>()
        // MEP fixtures: WC, basin, shower, kitchen sink, urinal, bathtub, floor drain, washing machine
        val wsIdx = if (pub) intArrayOf(25, 12, 14, 9, 18, 3, -1, 20) else intArrayOf(23, 11, 15, 8, 18, 2, -1, 19)
        val drIdx = if (pub) intArrayOf(2, 8, 9, 12, 4, 10, 18, 15) else intArrayOf(0, 8, 9, 12, 4, 10, 18, 14)
        for (i in 0 until rooms.length()) {
            val r = rooms.optJSONObject(i) ?: continue
            val name = r.optString("name"); val type = r.optInt("type"); val area = r.optDouble("area", 0.0)
            val ppl = r.optInt("people", 0); val h = r.optDouble("height", 3.0)
            if (r.optBoolean("cooled")) {
                val equip = when (type) { 4 -> 40; 19 -> 300; 6, 7, 8, 14 -> 15; 10, 11 -> 20; else -> 10 }
                fun opt(k: String) = if (r.has(k)) round1(r.optDouble(k, 0.0)) else ""
                cool.add(com.calcs.app.core.row("name" to name, "area" to round1(area), "people" to ppl, "orient" to r.optString("orient", "N").ifEmpty { "N" },
                    "wall" to opt("wall"), "glass" to opt("glass"), "roof" to opt("roof"), "light" to 10, "equip" to equip, "oa" to ""))
                val cat = OCC_OF.getOrNull(type)
                if (cat != null) spaces.add(com.calcs.app.core.row("name" to name, "cat" to cat, "area" to round1(area), "people" to ppl, "ez" to 1))
            }
            val fx = r.optJSONArray("fix")
            val f = IntArray(8) { k -> fx?.optInt(k) ?: 0 }
            when (type) {
                15, 16 -> exh.add(com.calcs.app.core.row("name" to name, "type" to if (pub) "Toilet – public (per WC / urinal)" else "Toilet – private (per WC)",
                    "qty" to (f[0] + f[4]), "area" to round1(area), "height" to h, "ach" to ""))
                4 -> exh.add(com.calcs.app.core.row("name" to name, "type" to "Kitchenette", "qty" to "", "area" to round1(area), "height" to h, "ach" to ""))
                17 -> exh.add(com.calcs.app.core.row("name" to name, "type" to "By air changes per hour (ACH)", "qty" to "", "area" to round1(area), "height" to h, "ach" to 10))
            }
            if (f.sum() > 0) {
                val icon = if (f[0] > 0 && (f[2] > 0 || f[5] > 0)) "bathgroup" else if (f[0] > 0) "wc" else if (f[7] > 0) "washer" else "sink"
                val wl = (0 until 8).filter { wsIdx[it] >= 0 && f[it] > 0 }.joinToString(",") { "${wsIdx[it]}:${f[it]}" }
                val dl = (0 until 8).filter { f[it] > 0 }.joinToString(",") { "${drIdx[it]}:${f[it]}" }
                if (wl.isNotEmpty()) ws.add(com.calcs.app.core.row("name" to name, "icon" to icon, "n" to 1, "where" to "apt", "fx" to wl))
                if (dl.isNotEmpty()) dr.add(com.calcs.app.core.row("name" to name, "icon" to icon, "n" to 1, "where" to "apt", "fx" to dl))
            }
        }
        fun st(id: String) = states.getOrPut(id) { Catalog.TOOLS.first { it.id == id }.let { it.blank?.invoke() ?: it.defaults() } }
        if (cool.isNotEmpty()) st("hvac-load").lists["rooms"] = cool
        if (spaces.isNotEmpty()) st("hvac-air").lists["spaces"] = spaces
        if (exh.isNotEmpty()) st("hvac-air").lists["exhaust"] = exh
        if (ws.isNotEmpty()) st("ws-building").apply { f["units"] = "1"; lists["rooms"] = ws }
        if (dr.isNotEmpty()) st("dr-fixtures").apply { f["units"] = "1"; lists["rooms"] = dr }
        // drawn runs → sizing rows (lengths and the size on the drawing; flows to be filled in)
        val ducts = o.optJSONArray("ducts"); val water = o.optJSONArray("water"); val drain = o.optJSONArray("drain")
        val dRows = mutableListOf<RowData>(); val wRows = mutableListOf<RowData>(); val drRows = mutableListOf<RowData>()
        for (i in 0 until (ducts?.length() ?: 0)) {
            val d = ducts!!.optJSONObject(i) ?: continue
            val size = d.optString("size")
            dRows.add(com.calcs.app.core.row("name" to label(d, "Duct", i), "type" to if (d.optBoolean("flex")) "Run-out" else if (i == 0) "Main" else "Branch",
                "shape" to if (size.contains("Ø") || d.optBoolean("flex")) "Round" else "Rectangular",
                "q" to if (d.has("q")) round1(d.optDouble("q", 0.0)) else "", "len" to round1(d.optDouble("len", 0.0)),
                "k" to "", "crit" to "No", "depth" to ""))
        }
        for (i in 0 until (water?.length() ?: 0)) {
            val d = water!!.optJSONObject(i) ?: continue
            wRows.add(com.calcs.app.core.row("name" to label(d, "Pipe", i), "gpm" to if (d.has("gpm")) round1(d.optDouble("gpm", 0.0)) else "", "vt" to 1.5, "id" to "", "len" to round1(d.optDouble("len", 0.0)), "fpct" to 30))
        }
        for (i in 0 until (drain?.length() ?: 0)) {
            val d = drain!!.optJSONObject(i) ?: continue
            drRows.add(com.calcs.app.core.row("name" to label(d, "Drain", i), "type" to "Horizontal branch", "dfu" to if (d.has("dfu")) round1(d.optDouble("dfu", 0.0)) else "", "intervals" to "", "atInterval" to "",
                "slope" to "", "wc" to if (d.optString("size").contains("100") || d.optString("size").contains("110")) "Yes" else "No", "selected" to inchOf(d.optString("size"))))
        }
        if (dRows.isNotEmpty()) st("hvac-duct").lists["seg"] = dRows
        if (wRows.isNotEmpty()) st("ws-segments").lists["seg"] = wRows
        if (drRows.isNotEmpty()) st("dr-pipes").lists["seg"] = drRows
        saveNow(); reload()
        return "${cool.size} rooms to cooling, ${ws.size} to water, ${dr.size} to drainage, ${dRows.size + wRows.size + drRows.size} runs to sizing"
    }

    private fun round1(v: Double) = Math.round(v * 10) / 10.0

    private fun label(d: JSONObject, what: String, i: Int): String {
        val tag = d.optString("tag").trim(); val size = d.optString("size").trim()
        return listOf(if (tag.isNotEmpty()) tag else "$what ${i + 1}", size).filter { it.isNotEmpty() }.joinToString(" · ")
    }

    private fun inchOf(size: String): String {
        val mm = Regex("(\\d+)").find(size)?.value?.toIntOrNull() ?: return ""
        return when {
            mm >= 200 -> "8"; mm >= 150 -> "6"; mm >= 125 -> "5"; mm >= 100 -> "4"; mm >= 75 -> "3"
            mm >= 65 -> "2.5"; mm >= 50 -> "2"; mm >= 40 -> "1.5"; mm >= 32 -> "1.25"; else -> ""
        }
    }

    /* MEP room types → ASHRAE 62.1 categories (null: no fresh air space) */
    private val OCC_OF = listOf("Residential living (approx.)", "Residential living (approx.)", "Residential living (approx.)",
        "Residential living (approx.)", "Residential living (approx.)", "Residential living (approx.)", "Office space", "Conference / meeting",
        "Classroom (age 9+)", "Corridor / lobby (office)", "Retail sales", "Restaurant dining", "Place of worship", "Gym – weight room", "Office space",
        null, null, null, null, "Office space")

    /* ------------------------------ backup file ------------------------------ */
    fun backupText(): String = toJson().put("calcsBackup", 1).put("savedAt", System.currentTimeMillis()).toString(1)

    /** Opens a .calcs backup. The project that was open goes to Old projects. Returns the project name, or null if the file isn't a Calcs backup. */
    fun importBackup(text: String): String? {
        val o = try { JSONObject(text) } catch (_: Exception) { return null }
        if (!o.has("tools")) return null
        archiveCurrent()
        fromJson(o); saveNow(); reload()
        return project.name.ifBlank { "Untitled project" }
    }
}
