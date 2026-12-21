# Vortex Notepad plugins

Open the plugin palette with **Ctrl+Shift+P**, the puzzle-piece key in the key bar, or **⋮ › Plugins**.
Manage plugins in **⋮ › Plugins › Plugin Manager**: turn each one on or off, remove it, or install a new one.

## Why Windows `.dll` plugins can't run

Notepad++ plugins are native Windows DLLs. They are compiled for x86/x64 and call the Win32 and Scintilla APIs.
Android runs on ARM, has no Win32 layer and has no Scintilla, so those binaries can't be loaded.
Vortex Notepad rejects `.dll`, `.exe` and `.zip` files (and anything that starts with an `MZ` header)
and explains why.

Vortex Notepad covers the same ground in two ways:

1. **Built-in plugins** that do what the most popular Windows plugins do.
2. **Declarative plugins** written as `.xml`, `.json` or `.md` files. They describe highlighting,
   colors, find/replace commands, snippets and keys. They never execute code, so installing one is safe.

## Built-in plugins

| Plugin | Commands | Similar Windows plugin |
|---|---|---|
| Markdown Viewer | Preview, Export as HTML | MarkdownViewer++ |
| XML Tools | Pretty print, Linearize, Check XML syntax, Evaluate XPath… | XML Tools |
| JSON Tools | Format, Minify, Validate, Tree view | JSTool / JSON Viewer |
| Text Tools | Sort A→Z / Z→A / naturally / by length, Shuffle, Remove duplicate / empty lines, Collapse blank lines, Trim, Number lines, Reverse, Join, Base64 and URL encode/decode, Hashes (MD5 / SHA-1 / SHA-256), Statistics, Word frequency, Insert date/time | TextFX, MIME Tools |
| Compare | Compare with open tab…, Compare with clipboard, Compare with last save, Unified diff with open tab… | Compare |
| CSV Tools | Table view, Align columns, Trim columns, Convert CSV → JSON, Convert JSON → CSV | CSV Lint, CSVQuery |
| Change Case | UPPERCASE, lowercase, Title Case, Sentence case, iNVERT cASE, camelCase, PascalCase, snake_case, CONSTANT_CASE, kebab-case, dot.case | TextFX |
| Converter | HTML encode/decode, Escape/Unescape string, Unicode escape/unescape, Text ↔ hex, Decode JWT, Number bases, Timestamp ↔ date | NppConverter, MIME Tools |
| Generators | Insert UUID, random password, Lorem ipsum, Unix timestamp, ISO 8601 date-time | Various |
| Code Alignment | Align on `=`, `:`, `,` or any token | Code alignment |
| Hex Viewer | Hex view of the document's bytes, as they would be saved | HEX-Editor |
| Export | Export as colored HTML, Copy as colored HTML, Print / Save as PDF | NppExport |

A command works on the selection if there is one, otherwise on the whole document. Code Alignment works on the
selected lines, or on the paragraph around the caret.

Compare shows changes side by side on wide screens and stacked on phones. Changed characters are marked inside
changed lines, and long unchanged stretches are folded.
The Markdown preview escapes raw HTML, allows only `http`, `https`, `mailto`, `ftp` and relative links,
and runs with JavaScript disabled.

## Installable plugin formats

Install from **Plugin Manager › Install plugin…**, or open the file in a tab and choose
**Install current document as plugin** at the bottom of the Plugins palette. Files can be up to 2 MiB.
If you install a plugin with the same id as an existing one, the new file replaces it.

### 1. Notepad++ User Defined Language (`.xml`)

Exports from Notepad++'s *Language › User Defined Language › Export* work as they are.
Supported features:

- line and block comments
- delimiters (strings)
- keyword groups 1–8
- operators and numbers
- the "ignore case" setting

Extensions are taken from the `ext` attribute. The language appears in the **Language** menu and is
picked automatically for its extensions. Example: [`examples/plugins/TOML.udl.xml`](../examples/plugins/TOML.udl.xml).

### 2. Notepad++ theme (`.xml`)

Any Notepad++ theme file (`<NotepadPlus><LexerStyles>…<GlobalStyles>`) becomes an editor color scheme
under **⋮ › Editor Colors**.

- These global styles are read: *Default Style*, *Line number margin*, *Caret colour*, *Current line background colour* and *Selected text colour*.
- Lexer style names such as `INSTRUCTION WORD`, `STRING`, `COMMENT` and `NUMBER` are mapped to Vortex tokens.

The Vortex themes are also available for Notepad++ on Windows; see [themes/notepad++](../themes/notepad++).

### 3. Vortex plugin manifest (`.json`)

```jsonc
{
  "vortexPlugin": 1,
  "id": "example.logtools",          // optional; defaults to json.<name>
  "name": "Log Tools",
  "version": "1.0.0",
  "author": "You",
  "description": "What it does",

  "languages": [{
    "id": "example.log",              // optional
    "name": "Log file",
    "extensions": ["log", "out"],
    "caseInsensitive": false,
    "lineComment": "#",              // used by Toggle Comment (Ctrl+Q)
    "blockComment": ["/*", "*/"],     // used by Toggle Block Comment (Ctrl+Shift+Q)
    "symbols": [                      // Function List; capturing group 1 is the name
      { "kind": "section", "pattern": "^#\\s*=+\\s*(.+?)\\s*=*$" }
    ],
    "rules": [                        // earlier rules win
      { "token": "comment", "pattern": "^\\s*#.*" },
      { "token": "keyword", "pattern": "\\b(ERROR|FATAL)\\b" }
    ]
  }],

  "commands": [{
    "title": "Keep only ERROR lines",
    "steps": [                        // run in order on the selection or the whole document
      { "find": "^(?!.*ERROR).*\\n?", "replace": "", "regex": true, "matchCase": true },
      { "action": "removeEmptyLines" }
    ]
  }],

  "snippets": [{ "title": "Separator", "text": "# ----\n" }],
  "keys": ["=>", "->", "::"],         // added to the coding key bar

  "schemes": [{                       // editor color schemes; any field may be omitted
    "name": "Amber Terminal",
    "background": "#0A0700", "text": "#FFB000",
    "gutterBackground": "#0A0700", "gutterText": "#806020", "gutterTextActive": "#FFD866",
    "gutterDivider": "#221A00", "currentLine": "#221A00", "selection": "#55FFB000", "cursor": "#FFD866",
    "tokens": { "keyword": "#FF5555", "comment": "#806020" }
  }]
}
```

The real file is plain JSON, without the `//` comments above. Notes on the fields:

- **Tokens:** `keyword`, `type`, `string`, `number`, `comment`, `function`, `tag`, `attr` (or `attribute`), `operator`, `heading`.
- **Actions:**
  - Lines: `sortLines`, `sortLinesDesc`, `sortLinesNatural`, `sortLinesByLength`, `uniqueLines`, `removeEmptyLines`,
    `collapseBlankLines`, `reverseLines`, `trimLines`, `trimBothEnds`, `numberLines`, `joinLines`
  - Case: `uppercase`, `lowercase`, `titleCase`, `sentenceCase`, `invertCase`, `camelCase`, `pascalCase`, `snakeCase`,
    `constantCase`, `kebabCase`
  - Encoding: `base64Encode`, `base64Decode`, `urlEncode`, `urlDecode`, `htmlEncode`, `htmlDecode`, `stringEscape`,
    `stringUnescape`, `unicodeEscape`, `unicodeUnescape`, `hexEncode`, `hexDecode`
  - Formats: `formatJson`, `minifyJson`, `prettyPrintXml`, `linearizeXml`, `csvAlign`, `csvTrim`
- **Symbol kinds:** `class`, `function`, `section`, `heading`, `variable`. Matches inside strings are ignored, and
  so are matches inside comments, except for `section`.
- **Colors:** `#RGB`, `#RRGGBB` or `#AARRGGBB`.
- **Patterns:** Java regular expressions. Capturing groups are allowed; they are converted to non-capturing groups internally.

Example: [`examples/plugins/log-tools.vxplugin.json`](../examples/plugins/log-tools.vxplugin.json).

### 4. Markdown snippet pack (`.md`)

Each `## Heading` followed by a fenced code block becomes an insertable snippet. Optional front matter
sets the plugin's details and adds key-bar keys:

````markdown
---
name: Kotlin Snippets
author: You
version: 1.0
description: Everyday Kotlin boilerplate.
keys: -> ?: !!
---

## main function

```kotlin
fun main() = println("Hello, Vortex!")
```
````

Example: [`examples/plugins/kotlin-snippets.md`](../examples/plugins/kotlin-snippets.md).

## For developers

- Plugins live in `app/src/main/java/org/vortexnotepad/app/plugins/`.
- Loaders are in `loaders/`, built-ins in `builtin/` and the pure-Kotlin tools (JSON, XML, Markdown, text) in `tools/`.
- Plugins reach the editor only through the `PluginHost` interface.
- Installed files are kept in the app's private `files/plugins/` directory.
- Tests are in `app/src/test/.../Plugin*Test.kt`.
