# vortex-theme

`vortex-theme` is the shared Vortex look for every Android app in this repository. It is an Android library module
(namespace `org.vortexnotepad.theme`, minSdk 24). It contains the Material 3 themes, the color palettes,
the gradient app-bar drawables, the swirl logo and launcher-icon layers, and a small helper for switching themes.

| Variant | Style | Mode |
|---|---|---|
| Deep Vortex | `Theme.Vortex` | dark (`values-night`) |
| Event Horizon | `Theme.Vortex` | light |
| Singularity | `Theme.Vortex.Singularity` | all-black (true `#000000`, for OLED screens) |
| System | `Theme.Vortex` | follows the device |

## Use it in another app

1. Add the module to the app's Gradle files:

   ```kotlin
   // settings.gradle.kts
   include(":vortex-theme")

   // yourapp/build.gradle.kts
   dependencies { implementation(project(":vortex-theme")) }
   ```

   The module provides Material Components and AppCompat as `api` dependencies, so the app doesn't need to declare them.

2. Use the theme in `AndroidManifest.xml`:

   ```xml
   <application android:theme="@style/Theme.Vortex" … >
   ```

3. Apply the user's saved variant in each activity. This is required for Singularity and for in-app switching:

   ```kotlin
   override fun onCreate(savedInstanceState: Bundle?) {
       VortexTheme.applyBeforeCreate(this)
       super.onCreate(savedInstanceState)
   }

   // e.g. from a menu
   VortexTheme.select(this, VortexVariant.SINGULARITY)
   ```

   `VortexVariant.entries` together with each variant's `label` string gives you a ready-made theme picker.
   The variant is stored in a shared-preferences file named `vortex_theme`.

## What's inside

- **Theme attributes** (`?attr/…`) that follow the active variant:
  - Editor: `vxEditorBackground`, `vxEditorText`, `vxCurrentLine`, `vxSelection`, `vxCursor`
  - Gutter: `vxGutterBackground`, `vxGutterText`, `vxGutterTextActive`, `vxGutterDivider`
  - Bars: `vxStatusBackground`, `vxStatusText`, `vxBarStart`, `vxBarCenter`, `vxBarEnd`, `vxBarBackground`
  - Syntax: `vxSynKeyword`, `vxSynType`, `vxSynString`, `vxSynNumber`, `vxSynComment`, `vxSynFunction`, `vxSynTag`, `vxSynAttr`, `vxSynOperator`, `vxSynHeading`
- **`VortexPalette.from(context)`** resolves all of those to `@ColorInt`s for custom drawing.
  `VortexPalette.css(color)` turns one into a CSS color for WebViews.
- **Drawables:**
  - `@drawable/vortex_bar_gradient`: void → indigo → violet app bar
  - `@drawable/vortex_glow_line`: magenta → violet → cyan underline
  - `@drawable/vortex_logo`
  - `@drawable/vortex_cursor`
  - `@drawable/vortex_icon_background`, `vortex_icon_foreground`, `vortex_icon_monochrome`: adaptive launcher-icon layers
- **Styles:** `Widget.Vortex.Toolbar`, `ThemeOverlay.Vortex.Toolbar`, `TextAppearance.Vortex.Title`, `TextAppearance.Vortex.Tab`.
- **Brand colors:**
  - `@color/vortex_violet` `#7C4DFF`
  - `@color/vortex_cyan` `#00E5FF`
  - `@color/vortex_magenta` `#FF3D9A`
  - `@color/vortex_indigo`
  - `@color/vortex_void`

A gradient app bar looks like this:

```xml
<com.google.android.material.appbar.MaterialToolbar
    android:background="@drawable/vortex_bar_gradient"
    android:theme="@style/ThemeOverlay.Vortex.Toolbar"
    app:titleTextAppearance="@style/TextAppearance.Vortex.Title" … />
<View android:layout_height="2dp" android:background="@drawable/vortex_glow_line" … />
```

The app module uses `nonTransitiveRClass`, so library resources are referenced from Kotlin as
`org.vortexnotepad.theme.R.color.vortex_cyan`.

## Outside Android

`tools/gen_npp_themes.py` reads `src/main/res/values*/colors.xml` and writes Notepad++ theme files to
`themes/notepad++/`. To use them in Notepad++ on Windows, copy the files into `%AppData%\Notepad++\themes`
and pick one in *Settings › Style Configurator*. Run the script again after changing a color:

```bash
python3 tools/gen_npp_themes.py
```
