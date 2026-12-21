# Vortex Notepad

**A free & open-source tabbed code editor for Android, inspired by Notepad++, with Vortex theming.**

| Deep Vortex (dark) | Event Horizon (light) | Singularity (black) | Plugin Manager |
|---|---|---|---|
| <img src="docs/screenshot-dark.png" width="200"> | <img src="docs/screenshot-light.png" width="200"> | <img src="docs/screenshot-singularity.png" width="200"> | <img src="docs/screenshot-plugins.png" width="200"> |

| Function List | Compare | CSV table view | Colored HTML / PDF export |
|---|---|---|---|
| <img src="docs/screenshot-function-list.png" width="200"> | <img src="docs/screenshot-compare.png" width="200"> | <img src="docs/screenshot-csv.png" width="200"> | <img src="docs/screenshot-export.png" width="200"> |

## About the "fork"

Notepad++ is a Win32 application built on Scintilla and the Windows API, so its code can't
run on Android. Vortex Notepad is a native Kotlin reimplementation of the Notepad++ workflow
(tabs, session snapshots, highlighting, find/replace, encodings, EOL conversion, keyboard shortcuts),
released under the same license family: **GPL-3.0-or-later**.

It is an independent project and is not affiliated with or endorsed by the Notepad++ project.
It does not use the Notepad++ name, logo or artwork.

## Features

- **Tabs and session snapshot.** Every tab, including unsaved and untitled ones (`new 1`, `new 2`, …), is restored after the app restarts or is killed.
- **Syntax highlighting** for 34 languages: Batch, C, C++, C#, CSS, CSV/TSV, Dart, Diff/Patch, Dockerfile, Go,
  Groovy/Gradle, HTML, INI/Properties, Java, JavaScript, JSON, Kotlin, Lua, Makefile, Markdown, Perl, PHP,
  PowerShell, Python, R, Ruby, Rust, Shell, SQL, Swift, TOML, TypeScript, XML and YAML. The language is detected
  from the file name (including `Makefile`, `Dockerfile`, `Gemfile`, `Jenkinsfile`) and can be changed from the **Language** menu.
- **Function List**: classes, functions, sections and headings of the current file, with a filter. Tap one to jump to it.
- **Toggle comment** (line or block, using each language's comment syntax), **move lines up and down**, and
  **auto-closing brackets and quotes** (with step-over and pair delete). Pressing Enter between `{}` opens an indented block.
- **Find All in Current Document**: every match with its line, as a tappable list.
- **Recent files**, **Share**, and **Print / Save as PDF** with syntax colors and line numbers.
- **Editor**: line-number gutter, current-line glow, word wrap, pinch-to-zoom, auto-indent, Tab and Shift+Tab for block indent and outdent.
- **Find / Replace** with match case, whole word, regular expressions and Replace All.
- **Encodings**: auto-detects UTF-8, UTF-8-BOM, UTF-16 LE/BE (BOM) and ANSI (Windows-1252), and can convert between them.
- **EOL conversion**: CRLF / LF / CR. The original line endings are kept on save.
- **Line operations**: duplicate, delete, UPPER/lower case, trim trailing whitespace, go to line.
- **Plugins**:
  - 12 built-in plugins: Markdown Viewer, XML Tools, JSON Tools, Text Tools, Compare, CSV Tools, Change Case,
    Converter, Generators, Code Alignment, Hex Viewer and Export.
  - Installable Notepad++ User Defined Languages and themes (`.xml`), Vortex plugin manifests (`.json`) and Markdown snippet packs (`.md`).
  - See [docs/PLUGINS.md](docs/PLUGINS.md).
- **Four themes**: Deep Vortex (dark), Event Horizon (light), Singularity (all-black for OLED screens) and System. Editor color schemes can also come from plugins.
- **Coding key bar** above the status bar: undo, redo, Tab and the symbols phone keyboards hide.
- **Status bar**: line, column, selection, language, encoding and EOL.
- **Opens from other apps**: "Open with…" for text files, and "Share → Vortex Notepad" for text.
- **Privacy**: no internet permission, no ads, no analytics. Files are accessed through the Android Storage Access Framework.

### Keyboard shortcuts

| Keys | Action | Keys | Action |
|---|---|---|---|
| Ctrl+N | New tab | Ctrl+F | Find |
| Ctrl+O | Open | Ctrl+H | Replace |
| Ctrl+S | Save | F3 / Shift+F3 | Find next / previous |
| Ctrl+Shift+S | Save all | Ctrl+G | Go to line |
| Ctrl+W | Close tab | Ctrl+D | Duplicate line |
| Ctrl+Tab | Next tab | Ctrl+Shift+L | Delete line |
| Ctrl+Z / Ctrl+Y | Undo / Redo | Ctrl+U / Ctrl+Shift+U | lower / UPPER case |
| Ctrl+ + / − / 0 | Zoom in / out / reset | Tab / Shift+Tab | Indent / outdent |
| Ctrl+Q | Toggle comment | Ctrl+Shift+Q | Toggle block comment |
| Ctrl+Shift+↑ / ↓ | Move line up / down | Ctrl+Shift+O | Function List |
| Ctrl+Shift+F | Find all | Ctrl+P | Print / Save as PDF |
| Ctrl+Shift+P | Plugins palette | | |

## The Vortex theme

| Token | Deep Vortex | Event Horizon | Singularity |
|---|---|---|---|
| Background | `#0E0C20` void | `#FBFAFF` | `#000000` |
| Accent | `#7C4DFF` violet → `#00E5FF` cyan | `#6A3DF0` | `#7C4DFF` → `#00E5FF` |
| Keywords | `#C792FF` | `#7B1FA2` | `#C792FF` |
| Strings | `#5EF2D6` | `#00796B` | `#5EF2D6` |
| Numbers | `#FF7AB8` | `#C2185B` | `#FF7AB8` |
| Functions | `#FFCB6B` | `#B25E00` | `#FFCB6B` |

The app bar uses an event-horizon gradient (void → indigo → violet) with a magenta → violet → cyan
glow line. The three-armed swirl launcher icon is an adaptive icon and supports Android 13+ themed (monochrome) icons.
The theme lives in a separate library module, [`vortex-theme/`](vortex-theme/README.md), so any Android app
in this repository can use it with `implementation(project(":vortex-theme"))` and `@style/Theme.Vortex`.
The same palettes are exported as Notepad++ themes for Windows in [`themes/notepad++/`](themes/notepad++).
They are generated by `tools/gen_npp_themes.py`.

## Building

Requirements: JDK 17+ and the Android SDK (platform 35).

```bash
./gradlew assembleDebug        # APK: app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest    # unit tests + Robolectric screenshot renders (app/build/screenshots)
```

The project has no proprietary dependencies (AndroidX + Material Components only) and disables the
dependency-info blob, which keeps it [F-Droid](https://f-droid.org)-friendly. Store metadata is in
`fastlane/metadata/android/`.

## Project layout

```
app/src/main/java/org/vortexnotepad/app/
├── MainActivity.kt          tabs, menus, find/replace, open/save, shortcuts, key bar
├── editor/CodeEditText.kt   gutter, current line, wrap, pinch-zoom
├── editor/Highlighter.kt    background tokenizer and viewport-only span application
├── editor/Languages.kt      language definitions (ordered regex rules)
├── editor/EditorScheme.kt   editor colors (from the theme or a plugin)
├── editor/EditOps.kt        toggle comment, move lines, auto-close rules
├── editor/Symbols.kt        Function List scanner
├── editor/EditHistory.kt    coalescing per-tab undo/redo
├── io/TextCodec.kt          encoding + EOL detection/conversion
├── model/                   Document, SessionStore (session snapshot)
├── plugins/                 plugin model, registry, built-ins, loaders, JSON/XML/Markdown/text tools
└── ui/                      Plugin Manager, HTML viewer
vortex-theme/                shared Vortex theme library (themes, palettes, drawables, VortexTheme helper)
themes/notepad++/            Vortex themes for Notepad++ on Windows
examples/plugins/            example .xml / .json / .md plugins
tools/gen_npp_themes.py      regenerates themes/notepad++ from the library colors
tools/render_html_screens.js renders plugin pages from the screenshot test in a real browser
```

Adding a language means adding one `Language(...)` entry to `Languages.kt` and listing it in `ALL`. That entry holds its
highlighting rules, its comment syntax and its Function List rules.

## License

Copyright © 2026 Vortex Notepad contributors.

This program is free software: you can redistribute it and/or modify it under the terms of the
GNU General Public License as published by the Free Software Foundation, either version 3 of the
License, or (at your option) any later version. See [LICENSE](LICENSE).
