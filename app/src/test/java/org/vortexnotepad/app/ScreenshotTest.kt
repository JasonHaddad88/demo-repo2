package org.vortexnotepad.app

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.vortexnotepad.app.editor.Languages
import org.vortexnotepad.app.model.Document
import org.vortexnotepad.app.model.SessionStore
import org.vortexnotepad.app.plugins.PluginRegistry
import org.vortexnotepad.app.ui.PluginManagerActivity
import org.vortexnotepad.theme.VortexVariant
import java.io.File
import android.os.Looper

/**
 * Renders the real activity off-device so the Vortex theme can be reviewed without an
 * emulator. Output: PNG files in app/build/screenshots
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h820dp-xxhdpi")
class ScreenshotTest {

    private val sample = """
        |package org.vortexnotepad.demo
        |
        |/* Vortex Notepad: a free & open-source editor */
        |@JvmInline
        |value class Orbit(val radius: Double)
        |
        |fun spiral(turns: Int = 3): List<Orbit> {
        |    // Each arm pulls tighter toward the core
        |    val arms = mutableListOf<Orbit>()
        |    for (i in 0 until turns * 120) {
        |        val r = 0.5 + i * 0.075
        |        arms += Orbit(radius = r)
        |    }
        |    println("Generated ${'$'}{arms.size} orbits")
        |    return arms
        |}
        |
        |fun main() {
        |    val core = spiral()
        |    if (core.isNotEmpty()) println("event horizon reached")
        |}
    """.trimMargin()

    private val markdown = """
        |# Vortex Notepad
        |
        |A **free** and *open-source* editor for Android.
        |
        |## Features
        |- Tabs, session restore and `Ctrl+S` shortcuts
        |- Syntax highlighting for 20+ languages
        |- Find / Replace with [regex](https://example.org)
        |
        |> Inspired by Notepad++.
        |
        |```kotlin
        |fun main() = println("hi")
        |```
    """.trimMargin()

    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    private fun useTheme(variant: VortexVariant) {
        ctx.getSharedPreferences("vortex_theme", 0).edit().putString("variant", variant.id).commit()
    }

    private fun installExamples(vararg names: String) {
        val reg = PluginRegistry.get(ctx)
        for (n in names) {
            val f = listOf(File("examples/plugins/$n"), File("../examples/plugins/$n"), File("themes/notepad++/$n"), File("../themes/notepad++/$n"))
                .first { it.exists() }
            reg.install(f.name, f.readBytes())
        }
    }

    private fun capture(name: String, activity: android.app.Activity) {
        repeat(5) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(150) }
        val root = activity.window.decorView
        val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        val out = File("build/screenshots").apply { mkdirs() }
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun shoot(name: String, variant: VortexVariant, docs: List<Document>) {
        useTheme(variant)
        SessionStore(ctx).save(docs, 0)
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.findViewById<android.view.View>(R.id.editor).requestFocus()
        capture(name, activity)
        controller.pause().stop().destroy()
    }

    private fun doc(id: Long, name: String, text: String, lang: org.vortexnotepad.app.editor.Language, dirty: Boolean = false, caret: Int = 0) =
        Document(id, name, android.net.Uri.parse("content://demo/$name"), text, lang, dirty = dirty, selStart = caret, selEnd = caret)

    @Test fun darkKotlin() = shoot(
        "vortex_dark", VortexVariant.DEEP_VORTEX,
        listOf(
            doc(1, "Orbit.kt", sample, Languages.KOTLIN, caret = sample.indexOf("val r") + 4),
            doc(2, "README.md", markdown, Languages.MARKDOWN, dirty = true),
            doc(3, "config.json", "{}", Languages.JSON),
        ),
    )

    @Test fun lightMarkdown() = shoot(
        "vortex_light", VortexVariant.EVENT_HORIZON,
        listOf(
            doc(2, "README.md", markdown, Languages.MARKDOWN, caret = 30),
            doc(1, "Orbit.kt", sample, Languages.KOTLIN, dirty = true),
        ),
    )

    private val log = """
        |# nightly build
        |2026-12-21 02:00:01 INFO  [main] Starting Vortex build on 10.0.4.12
        |2026-12-21 02:00:03 DEBUG [gradle] Resolving dependencies
        |2026-12-21 02:00:09 WARN  [lint] 25 warnings in app
        |2026-12-21 02:00:12 ERROR [test] ScreenshotTest failed: "no display"
        |2026-12-21 02:00:15 INFO  [test] Retrying with native graphics
        |2026-12-21 02:00:21 INFO  [main] BUILD SUCCESSFUL in 20s
    """.trimMargin()

    @Test fun singularityWithPlugins() {
        installExamples("log-tools.vxplugin.json", "TOML.udl.xml", "kotlin-snippets.md")
        shoot(
            "vortex_singularity", VortexVariant.SINGULARITY,
            listOf(
                doc(4, "build.log", log, Languages.byId("example.log"), caret = 40),
                doc(1, "Orbit.kt", sample, Languages.KOTLIN),
                doc(5, "Cargo.toml", "[package]\nname = \"vortex\" # crate\nversion = \"0.1.0\"\nedition = 2021\npublish = false\n", Languages.byId("udl:toml")),
            ),
        )
    }

    @Test fun pluginManager() {
        useTheme(VortexVariant.DEEP_VORTEX)
        installExamples("log-tools.vxplugin.json", "TOML.udl.xml", "kotlin-snippets.md", "Singularity.xml")
        val controller = Robolectric.buildActivity(PluginManagerActivity::class.java).setup()
        capture("plugin_manager", controller.get())
        val list = controller.get().findViewById<android.view.View>(R.id.plugin_list)
        (list.parent as android.widget.ScrollView).scrollTo(0, list.height)
        capture("plugin_manager_installed", controller.get())
        controller.pause().stop().destroy()
    }
}
