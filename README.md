# Vortex Notepad

**A free & open-source tabbed code editor for Android, inspired by Notepad++, with Vortex theming.**

| Deep Vortex (dark) | Event Horizon (light) |
|---|---|
| <img src="docs/screenshot-dark.png" width="300"> | <img src="docs/screenshot-light.png" width="300"> |

## About the "fork"

Notepad++ is a Win32 application built on Scintilla and the Windows API, so its code can't
run on Android. Vortex Notepad is a native Kotlin reimplementation of the Notepad++ workflow
(tabs, session snapshots, highlighting, find/replace, encodings, EOL conversion, keyboard shortcuts),
released under the same license family: **GPL-3.0-or-later**.

It is an independent project and is not affiliated with or endorsed by the Notepad++ project.
It does not use the Notepad++ name, logo or artwork.

## Features

- **Tabs and session snapshot.** Every tab, including unsaved and untitled ones (`new 1`, `new 2`, …), is restored after the app restarts or is killed.
- **Syntax highlighting** for Batch, C, C++, C#, CSS, Go, HTML, INI/Properties, Java, JavaScript, JSON,
  Kotlin, Lua, Markdown, Python, Rust, Shell, SQL, TypeScript, XML and YAML. The language is detected from the file extension and can be changed from the **Language** menu.
- **Editor**: line-number gutter, current-line glow, word wrap, pinch-to-zoom, auto-indent, Tab and Shift+Tab for block indent and outdent.
- **Find / Replace** with match case, whole word, regular expressions and Replace All.
- **Encodings**: auto-detects UTF-8, UTF-8-BOM, UTF-16 LE/BE (BOM) and ANSI (Windows-1252), and can convert between them.
- **EOL conversion**: CRLF / LF / CR. The original line endings are kept on save.
- **Line operations**: duplicate, delete, UPPER/lower case, trim trailing whitespace, go to line.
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

## The Vortex theme

| Token | Deep Vortex | Event Horizon |
|---|---|---|
| Background | `#0E0C20` void | `#FBFAFF` |
| Accent | `#7C4DFF` violet → `#00E5FF` cyan | `#6A3DF0` |
| Keywords | `#C792FF` | `#7B1FA2` |
| Strings | `#5EF2D6` | `#00796B` |
| Numbers | `#FF7AB8` | `#C2185B` |
| Functions | `#FFCB6B` | `#B25E00` |

The app bar uses an event-horizon gradient (void → indigo → violet) with a magenta → violet → cyan
glow line. The three-armed swirl launcher icon is an adaptive icon and supports Android 13+ themed (monochrome) icons.
All colors are in `app/src/main/res/values*/colors.xml`.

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
├── editor/EditHistory.kt    coalescing per-tab undo/redo
├── io/TextCodec.kt          encoding + EOL detection/conversion
└── model/                   Document, SessionStore (session snapshot)
```

Adding a language means adding one `Language(...)` entry to `Languages.kt` and listing it in `ALL`.

## License

Copyright © 2026 Vortex Notepad contributors.

This program is free software: you can redistribute it and/or modify it under the terms of the
GNU General Public License as published by the Free Software Foundation, either version 3 of the
License, or (at your option) any later version. See [LICENSE](LICENSE).
