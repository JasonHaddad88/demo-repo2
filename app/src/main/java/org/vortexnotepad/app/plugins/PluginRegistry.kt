package org.vortexnotepad.app.plugins

import android.content.Context
import org.vortexnotepad.app.editor.Languages
import org.vortexnotepad.app.editor.SchemeSpec
import org.vortexnotepad.app.plugins.builtin.BuiltInPlugins
import org.vortexnotepad.app.plugins.loaders.PluginLoader
import java.io.File

/**
 * Keeps track of built-in and installed plugins. Installed plugin files live in the app's
 * private storage; the enabled/disabled state is kept in preferences.
 */
class PluginRegistry private constructor(private val app: Context) {

    companion object {
        @Volatile private var instance: PluginRegistry? = null

        fun get(context: Context): PluginRegistry {
            val appCtx = context.applicationContext
            instance?.takeIf { it.app === appCtx }?.let { return it }
            return synchronized(this) {
                instance?.takeIf { it.app === appCtx } ?: PluginRegistry(appCtx).also { instance = it }
            }
        }
    }

    private val dir = File(app.filesDir, "plugins").apply { mkdirs() }
    private val prefs = app.getSharedPreferences("plugins", Context.MODE_PRIVATE)

    val builtIns: List<Plugin> = BuiltInPlugins.all()

    var installed: List<Plugin> = emptyList()
        private set

    /** Files that failed to load, with the reason. */
    var loadErrors: Map<String, String> = emptyMap()
        private set

    /** Bumped on every change so screens can tell when to refresh. */
    var version = 0
        private set

    val all: List<Plugin> get() = builtIns + installed

    init { reload() }

    fun reload() {
        val errors = LinkedHashMap<String, String>()
        installed = dir.listFiles().orEmpty().filter { it.isFile }.sortedBy { it.name.lowercase() }.mapNotNull { f ->
            try {
                PluginLoader.load(f.name, f.readBytes()).copy(fileName = f.name)
            } catch (e: Exception) {
                errors[f.name] = e.message ?: e.javaClass.simpleName
                null
            }
        }
        loadErrors = errors
        publish()
    }

    fun isEnabled(p: Plugin) = p.id !in disabledIds()

    fun setEnabled(p: Plugin, enabled: Boolean) {
        val ids = disabledIds().toMutableSet()
        if (enabled) ids -= p.id else ids += p.id
        prefs.edit().putStringSet("disabled", ids).apply()
        publish()
    }

    fun enabled(): List<Plugin> = all.filter(::isEnabled)

    fun schemes(): List<SchemeSpec> = enabled().flatMap { it.schemes }

    /** Validates and installs a plugin file, replacing an installed plugin with the same id. */
    fun install(fileName: String, bytes: ByteArray): Plugin {
        val plugin = PluginLoader.load(fileName, bytes)
        if (builtIns.any { it.id == plugin.id }) throw PluginException("\"${plugin.id}\" is reserved by a built-in plugin")
        installed.filter { it.id == plugin.id }.forEach { old -> old.fileName?.let { File(dir, it).delete() } }
        val safe = fileName.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._ -]"), "_").ifBlank { "plugin" }
        var target = File(dir, safe)
        var n = 2
        while (target.exists()) {
            target = File(dir, safe.substringBeforeLast('.') + " ($n)" + safe.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" })
            n++
        }
        target.writeBytes(bytes)
        reload()
        return installed.firstOrNull { it.id == plugin.id } ?: plugin
    }

    fun remove(p: Plugin) {
        p.fileName?.let { File(dir, it).delete() }
        reload()
    }

    fun removeBroken(fileName: String) {
        File(dir, fileName).delete()
        reload()
    }

    private fun disabledIds(): Set<String> = prefs.getStringSet("disabled", emptySet()).orEmpty()

    private fun publish() {
        Languages.pluginLanguages = enabled().flatMap { it.languages }
        version++
    }
}
