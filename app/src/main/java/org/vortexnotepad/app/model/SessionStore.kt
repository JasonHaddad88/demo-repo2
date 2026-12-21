package org.vortexnotepad.app.model

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import org.vortexnotepad.app.editor.Languages
import org.vortexnotepad.app.io.Eol
import org.vortexnotepad.app.io.TextEncoding
import java.io.File

/**
 * Session snapshot: every open tab (including unsaved and untitled ones) is persisted to
 * private storage so nothing is lost when Android kills the app — the same idea as
 * Notepad++'s "remember current session" + periodic backup.
 */
class SessionStore(context: Context) {
    private val dir = File(context.filesDir, "session").apply { mkdirs() }
    private val index = File(dir, "session.json")

    data class Session(val docs: List<Document>, val activeIndex: Int)

    fun save(docs: List<Document>, activeIndex: Int) {
        val arr = JSONArray()
        val keep = HashSet<String>()
        for (d in docs) {
            val file = "doc_${d.id}.txt"
            keep += file
            writeAtomic(File(dir, file), d.text)
            arr.put(
                JSONObject()
                    .put("id", d.id)
                    .put("name", d.name)
                    .put("uri", d.uri?.toString())
                    .put("language", d.language.id)
                    .put("encoding", d.encoding.name)
                    .put("eol", d.eol.name)
                    .put("dirty", d.dirty)
                    .put("selStart", d.selStart)
                    .put("selEnd", d.selEnd)
                    .put("scrollY", d.scrollY)
                    .put("file", file),
            )
        }
        writeAtomic(index, JSONObject().put("active", activeIndex).put("docs", arr).toString())
        dir.listFiles()?.forEach { if (it.name.startsWith("doc_") && it.name !in keep) it.delete() }
    }

    fun load(): Session? {
        if (!index.exists()) return null
        return try {
            val root = JSONObject(index.readText())
            val arr = root.getJSONArray("docs")
            val docs = (0 until arr.length()).mapNotNull { i ->
                val o = arr.getJSONObject(i)
                val file = File(dir, o.getString("file"))
                if (!file.exists()) return@mapNotNull null
                Document(
                    id = o.getLong("id"),
                    name = o.getString("name"),
                    uri = o.optString("uri").takeIf { it.isNotEmpty() && it != "null" }?.let(Uri::parse),
                    text = file.readText(),
                    language = Languages.byId(o.optString("language")),
                    encoding = runCatching { TextEncoding.valueOf(o.getString("encoding")) }.getOrDefault(TextEncoding.UTF8),
                    eol = runCatching { Eol.valueOf(o.getString("eol")) }.getOrDefault(Eol.LF),
                    dirty = o.optBoolean("dirty"),
                    selStart = o.optInt("selStart"),
                    selEnd = o.optInt("selEnd"),
                    scrollY = o.optInt("scrollY"),
                )
            }
            Session(docs, root.optInt("active").coerceIn(0, (docs.size - 1).coerceAtLeast(0)))
        } catch (e: Exception) {
            null
        }
    }

    private fun writeAtomic(target: File, content: String) {
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeText(content)
        if (!tmp.renameTo(target)) {
            target.writeText(content)
            tmp.delete()
        }
    }
}
