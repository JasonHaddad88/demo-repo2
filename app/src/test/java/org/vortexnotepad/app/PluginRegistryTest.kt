package org.vortexnotepad.app

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.vortexnotepad.app.editor.Languages
import org.vortexnotepad.app.plugins.PluginRegistry
import java.io.File

@RunWith(RobolectricTestRunner::class)
class PluginRegistryTest {

    private fun example(name: String) =
        listOf(File("examples/plugins/$name"), File("../examples/plugins/$name")).first { it.exists() }

    @Test fun installToggleAndRemove() {
        val reg = PluginRegistry.get(ApplicationProvider.getApplicationContext())
        assertEquals(12, reg.builtIns.size)
        val toml = example("TOML.udl.xml")
        val p = reg.install(toml.name, toml.readBytes())
        assertEquals(p.languages.single().id, Languages.forFileName("Cargo.toml").id) // plugins win over built-ins
        assertTrue(Languages.all.any { it.id == p.languages.single().id })

        reg.setEnabled(p, false)
        assertFalse(Languages.all.any { it.id == p.languages.single().id })
        assertEquals(Languages.TOML, Languages.forFileName("Cargo.toml"))
        reg.setEnabled(p, true)

        // Reinstalling the same plugin replaces it instead of duplicating it.
        reg.install("copy.xml", toml.readBytes())
        assertEquals(1, reg.installed.size)

        reg.remove(reg.installed.single())
        assertTrue(reg.installed.isEmpty())
        assertEquals(Languages.TOML, Languages.forFileName("Cargo.toml"))
    }
}
