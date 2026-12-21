package org.vortexnotepad.app.ui

import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.vortexnotepad.app.R
import org.vortexnotepad.app.plugins.Plugin
import org.vortexnotepad.app.plugins.PluginException
import org.vortexnotepad.app.plugins.PluginRegistry
import org.vortexnotepad.app.plugins.loaders.PluginLoader
import org.vortexnotepad.theme.VortexTheme

/** Lists built-in and installed plugins; enable/disable, install and remove them. */
class PluginManagerActivity : AppCompatActivity() {

    private lateinit var registry: PluginRegistry
    private lateinit var list: LinearLayout

    private val pickPlugin = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(::install)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        VortexTheme.applyBeforeCreate(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_plugin_manager)
        applyVortexInsets(findViewById(R.id.root), findViewById(R.id.top_bar))
        registry = PluginRegistry.get(this)
        list = findViewById(R.id.plugin_list)
        findViewById<MaterialToolbar>(R.id.toolbar).apply {
            setTitle(R.string.plugin_manager)
            setNavigationOnClickListener { finish() }
        }
        findViewById<View>(R.id.install_button).setOnClickListener { pickPlugin.launch(arrayOf("*/*")) }
        render()
    }

    private fun render() {
        list.removeAllViews()
        list.addView(TextView(this).apply {
            setText(R.string.plugins_intro)
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium)
            val pad = (4 * resources.displayMetrics.density).toInt()
            setPadding(pad, 0, pad, pad * 4)
        })
        registry.all.forEach { list.addView(row(it)) }
        registry.loadErrors.forEach { (file, reason) -> list.addView(errorRow(file, reason)) }
    }

    private fun row(p: Plugin): View {
        val v = LayoutInflater.from(this).inflate(R.layout.item_plugin, list, false)
        v.findViewById<TextView>(R.id.plugin_name).text = p.name
        v.findViewById<TextView>(R.id.plugin_meta).text = listOfNotNull(
            p.kind.label,
            p.version.takeIf { it.isNotBlank() }?.let { "v$it" },
            p.author.takeIf { it.isNotBlank() },
        ).joinToString("  ·  ")
        v.findViewById<TextView>(R.id.plugin_description).apply {
            text = p.description
            visibility = if (p.description.isBlank()) View.GONE else View.VISIBLE
        }
        v.findViewById<TextView>(R.id.plugin_summary).text = p.summary()
        v.findViewById<MaterialSwitch>(R.id.plugin_enabled).apply {
            isChecked = registry.isEnabled(p)
            contentDescription = p.name
            setOnCheckedChangeListener { _, checked -> registry.setEnabled(p, checked) }
        }
        v.findViewById<Button>(R.id.plugin_remove).apply {
            visibility = if (p.isBuiltIn) View.GONE else View.VISIBLE
            setOnClickListener {
                MaterialAlertDialogBuilder(this@PluginManagerActivity)
                    .setTitle(R.string.remove_plugin_title)
                    .setMessage(getString(R.string.remove_plugin_msg, p.name))
                    .setPositiveButton(R.string.remove) { _, _ -> registry.remove(p); render() }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
        }
        return v
    }

    private fun errorRow(file: String, reason: String): View {
        val v = LayoutInflater.from(this).inflate(R.layout.item_plugin, list, false)
        v.findViewById<TextView>(R.id.plugin_name).text = file
        v.findViewById<TextView>(R.id.plugin_meta).setText(R.string.plugin_failed_to_load)
        v.findViewById<TextView>(R.id.plugin_description).text = reason
        v.findViewById<View>(R.id.plugin_enabled).visibility = View.GONE
        v.findViewById<View>(R.id.plugin_summary).visibility = View.GONE
        v.findViewById<Button>(R.id.plugin_remove).apply {
            visibility = View.VISIBLE
            setOnClickListener { registry.removeBroken(file); render() }
        }
        return v
    }

    private fun install(uri: Uri) {
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val name = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getString(0) else null
                    } ?: uri.lastPathSegment ?: "plugin"
                    val bytes = contentResolver.openInputStream(uri)?.use { input ->
                        val buf = input.readNBytesCompat(PluginLoader.MAX_BYTES + 1)
                        if (buf.size > PluginLoader.MAX_BYTES) throw PluginException("Plugin file is too large")
                        buf
                    } ?: throw PluginException("Couldn't read the file")
                    registry.install(name, bytes)
                }
            }
            result.onSuccess {
                Toast.makeText(this@PluginManagerActivity, getString(R.string.plugin_installed, it.name), Toast.LENGTH_SHORT).show()
                render()
            }.onFailure {
                MaterialAlertDialogBuilder(this@PluginManagerActivity)
                    .setTitle(R.string.plugin_install_failed)
                    .setMessage(it.message ?: it.javaClass.simpleName)
                    .setPositiveButton(R.string.ok, null)
                    .show()
            }
        }
    }

    private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (out.size() < limit) {
            val n = read(buf, 0, minOf(buf.size, limit - out.size()))
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
