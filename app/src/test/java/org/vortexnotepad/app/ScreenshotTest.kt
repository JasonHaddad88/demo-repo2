package org.vortexnotepad.app

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.appcompat.app.AppCompatDelegate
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

    private fun shoot(name: String, nightMode: Int, docs: List<Document>) {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        ctx.getSharedPreferences("vortex", 0).edit().putInt("nightMode", nightMode).commit()
        SessionStore(ctx).save(docs, 0)
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.findViewById<android.view.View>(R.id.editor).requestFocus()
        repeat(5) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(150) }
        val root = activity.window.decorView
        val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        val out = File("build/screenshots").apply { mkdirs() }
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        controller.pause().stop().destroy()
    }

    private fun doc(id: Long, name: String, text: String, lang: org.vortexnotepad.app.editor.Language, dirty: Boolean = false, caret: Int = 0) =
        Document(id, name, android.net.Uri.parse("content://demo/$name"), text, lang, dirty = dirty, selStart = caret, selEnd = caret)

    @Test fun darkKotlin() = shoot(
        "vortex_dark", AppCompatDelegate.MODE_NIGHT_YES,
        listOf(
            doc(1, "Orbit.kt", sample, Languages.KOTLIN, caret = sample.indexOf("val r") + 4),
            doc(2, "README.md", markdown, Languages.MARKDOWN, dirty = true),
            doc(3, "config.json", "{}", Languages.JSON),
        ),
    )

    @Test fun lightMarkdown() = shoot(
        "vortex_light", AppCompatDelegate.MODE_NIGHT_NO,
        listOf(
            doc(2, "README.md", markdown, Languages.MARKDOWN, caret = 30),
            doc(1, "Orbit.kt", sample, Languages.KOTLIN, dirty = true),
        ),
    )
}
