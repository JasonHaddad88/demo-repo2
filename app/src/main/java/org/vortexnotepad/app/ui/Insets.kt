package org.vortexnotepad.app.ui

import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding

/** Pads [topBar] below the status bar and [root] above the navigation bar / keyboard. */
fun applyVortexInsets(root: View, topBar: View) {
    ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
        topBar.updatePadding(top = bars.top, left = bars.left, right = bars.right)
        root.updatePadding(bottom = maxOf(bars.bottom, ime.bottom))
        insets
    }
}
