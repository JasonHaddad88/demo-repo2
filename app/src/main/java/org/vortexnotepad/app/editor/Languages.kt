package org.vortexnotepad.app.editor

/** Token classes understood by the highlighter; each maps to a Vortex syntax color. */
enum class Token { KEYWORD, TYPE, STRING, NUMBER, COMMENT, FUNCTION, TAG, ATTR, OPERATOR, HEADING }

/** What a Function List entry is. */
enum class SymbolKind { CLASS, FUNCTION, SECTION, HEADING, VARIABLE }

/** A Function List rule: capturing group 1 of [pattern] is the symbol's name. */
class SymbolRule(val kind: SymbolKind, pattern: String) {
    val pattern: java.util.regex.Pattern = java.util.regex.Pattern.compile(pattern, java.util.regex.Pattern.MULTILINE)
}

/**
 * A language is an ordered list of (token, regex) rules. The rules are joined into a single
 * alternation so that earlier rules (comments, strings) win over later ones (keywords) at the
 * same position. Rule patterns must only use non-capturing groups: `(?:...)`.
 *
 * [lineComment] and [blockComment] drive Toggle Comment; [symbols] drive the Function List.
 */
class Language(
    val id: String,
    val displayName: String,
    val extensions: List<String>,
    rules: List<Pair<Token, String>>,
    val lineComment: String? = null,
    val blockComment: Pair<String, String>? = null,
    val symbols: List<SymbolRule> = emptyList(),
) {
    val tokens: List<Token> = rules.map { it.first }
    val pattern: java.util.regex.Pattern? =
        if (rules.isEmpty()) null
        else java.util.regex.Pattern.compile(
            rules.joinToString("|") { "(${it.second})" },
            java.util.regex.Pattern.MULTILINE,
        )

    override fun toString() = displayName
}

object Languages {
    // ---- Shared building blocks -------------------------------------------------------------
    private const val DQ = "\"(?:[^\"\\\\\\n]|\\\\.)*+\"?"
    private const val SQ = "'(?:[^'\\\\\\n]|\\\\.)*+'?"
    private const val BACKTICK = "`(?:[^`\\\\]|\\\\.)*+`?"
    private const val TRIPLE_DQ = "\"\"\"[\\s\\S]*?(?:\"\"\"|\\z)"
    private const val TRIPLE = TRIPLE_DQ + "|'''[\\s\\S]*?(?:'''|\\z)"
    private const val C_COMMENT = "//[^\\n]*|/\\*[\\s\\S]*?(?:\\*/|\\z)"
    private const val HASH_COMMENT = "#[^\\n]*"
    private const val NUMBER =
        "\\b(?:0[xX][0-9a-fA-F_]+|0[bB][01_]+|\\d[\\d_]*(?:\\.\\d+)?(?:[eE][+-]?\\d+)?)[fFdDlLuU]*\\b"
    private const val FUNCTION = "\\b[A-Za-z_][A-Za-z0-9_]*(?=\\s*\\()"
    private const val CAP_TYPE = "\\b[A-Z][A-Za-z0-9_]*\\b"
    private const val ANNOTATION = "@[A-Za-z_][\\w.]*"
    private const val OPS = "[-+*/%=<>!&|^~?:]+"

    private fun kw(words: String): String =
        "\\b(?:" + words.trim().split(Regex("\\s+")).joinToString("|") + ")\\b"

    private fun kwi(words: String): String = "(?i:" + kw(words) + ")"

    private fun sym(kind: SymbolKind, pattern: String) = SymbolRule(kind, pattern)

    private const val SLASHES = "//"
    private val C_BLOCK = "/*" to "*/"
    private val XML_BLOCK = "<!--" to "-->"

    /** Classes/structs/namespaces and brace-bodied function definitions in C-family languages. */
    private val C_FUNCTION_SYMBOL = sym(
        SymbolKind.FUNCTION,
        "^[ \\t]*(?!(?:if|for|while|switch|return|else|do|case|catch|new|throw|delete|sizeof)\\b)" +
            "[\\w:<>,*&~ \\t]*?\\b([A-Za-z_~][\\w:~]*)\\s*" +
            "\\([^;{}()]*(?:\\([^;{}()]*\\)[^;{}()]*)*\\)\\s*(?:const\\b\\s*)?(?:noexcept\\b\\s*)?" +
            "(?:override\\b\\s*)?(?:throws\\s+[\\w\\s,.]+?)?(?:->\\s*[\\w:<>*& ]+)?\\s*\\{",
    )
    private val C_TYPE_SYMBOL = sym(
        SymbolKind.CLASS,
        "^[ \\t]*(?:(?:public|private|protected|internal|static|abstract|sealed|final|partial|export|typedef)\\s+)*" +
            "(?:class|struct|union|interface|enum(?:\\s+class)?|namespace|record|trait)\\s+([A-Za-z_]\\w*)(?=\\s*(?:[{:<(]|extends\\b|implements\\b|where\\b|$))",
    )
    private val C_SYMBOLS = listOf(C_TYPE_SYMBOL, C_FUNCTION_SYMBOL)

    /** Words that look like calls followed by a block but are never definitions. */
    val NOT_SYMBOLS = setOf(
        "if", "for", "foreach", "while", "switch", "catch", "return", "else", "do", "case", "new",
        "throw", "sizeof", "synchronized", "using", "lock", "fixed", "function", "elif", "when", "with",
    )

    private fun cLike(
        keywords: String,
        types: String = "",
        extra: List<Pair<Token, String>> = emptyList(),
        strings: List<String> = listOf(DQ, SQ),
    ): List<Pair<Token, String>> = buildList {
        add(Token.COMMENT to C_COMMENT)
        strings.forEach { add(Token.STRING to it) }
        addAll(extra)
        add(Token.NUMBER to NUMBER)
        add(Token.KEYWORD to kw(keywords))
        if (types.isNotBlank()) add(Token.TYPE to kw(types))
        add(Token.FUNCTION to FUNCTION)
        add(Token.TYPE to CAP_TYPE)
        add(Token.OPERATOR to OPS)
    }

    private val KOTLIN_SYMBOLS = listOf(
        sym(SymbolKind.CLASS, "^[ \\t]*(?:[a-z]+\\s+)*(?:class|interface|object)\\s+([A-Za-z_]\\w*)"),
        sym(SymbolKind.FUNCTION, "^[ \\t]*(?:[a-z]+\\s+)*fun\\s+(?:<[^>\\n]*>\\s*)?(?:[\\w.<>?, ]+\\.)?([A-Za-z_]\\w*)\\s*\\("),
    )
    private val JS_SYMBOLS = listOf(
        sym(SymbolKind.CLASS, "^[ \\t]*(?:export\\s+)?(?:default\\s+)?(?:abstract\\s+)?class\\s+([A-Za-z_$][\\w$]*)"),
        sym(SymbolKind.FUNCTION, "^[ \\t]*(?:export\\s+)?(?:default\\s+)?(?:async\\s+)?function\\s*\\*?\\s*([A-Za-z_$][\\w$]*)"),
        sym(
            SymbolKind.FUNCTION,
            "^[ \\t]*(?:export\\s+)?(?:const|let|var)\\s+([A-Za-z_$][\\w$]*)\\s*(?::[^=\\n]+)?=\\s*(?:async\\s+)?(?:function\\b|\\([^)\\n]*\\)\\s*(?::[^=\\n]+)?=>|[A-Za-z_$][\\w$]*\\s*=>)",
        ),
        sym(
            SymbolKind.FUNCTION,
            "^[ \\t]+(?:(?:static|async|get|set|public|private|protected|readonly|override|abstract)\\s+)*\\*?([A-Za-z_$][\\w$]*)\\s*(?:<[^>\\n]*>)?\\([^)\\n]*\\)\\s*(?::\\s*[^{\\n]+)?\\{",
        ),
    )
    private val TS_EXTRA_SYMBOLS = listOf(
        sym(SymbolKind.CLASS, "^[ \\t]*(?:export\\s+)?(?:declare\\s+)?(?:interface|enum|type|namespace)\\s+([A-Za-z_$][\\w$]*)"),
    )
    private val GO_SYMBOLS = listOf(
        sym(SymbolKind.CLASS, "^type\\s+([A-Za-z_]\\w*)"),
        sym(SymbolKind.FUNCTION, "^func\\s+(?:\\([^)\\n]*\\)\\s*)?([A-Za-z_]\\w*)"),
    )
    private val RUST_SYMBOLS = listOf(
        sym(SymbolKind.CLASS, "^[ \\t]*(?:pub(?:\\([^)\\n]*\\))?\\s+)?(?:struct|enum|trait|mod|union|type)\\s+([A-Za-z_]\\w*)"),
        sym(SymbolKind.CLASS, "^[ \\t]*impl(?:<[^>\\n]*>)?\\s+(?:[\\w:<>, ]+\\s+for\\s+)?([A-Za-z_][\\w:]*)"),
        sym(SymbolKind.FUNCTION, "^[ \\t]*(?:pub(?:\\([^)\\n]*\\))?\\s+)?(?:const\\s+)?(?:async\\s+)?(?:unsafe\\s+)?(?:extern\\s+\"[^\"]*\"\\s+)?fn\\s+([A-Za-z_]\\w*)"),
    )
    private val PYTHON_SYMBOLS = listOf(
        sym(SymbolKind.CLASS, "^[ \\t]*class\\s+([A-Za-z_]\\w*)"),
        sym(SymbolKind.FUNCTION, "^[ \\t]*(?:async\\s+)?def\\s+([A-Za-z_]\\w*)"),
    )
    private val SHELL_SYMBOLS = listOf(
        sym(SymbolKind.FUNCTION, "^[ \\t]*(?:function\\s+)?([A-Za-z_][\\w:.-]*)\\s*\\(\\s*\\)"),
        sym(SymbolKind.FUNCTION, "^[ \\t]*function\\s+([A-Za-z_][\\w:.-]*)\\s*(?:\\{|$)"),
    )
    private val SQL_SYMBOLS = listOf(
        sym(
            SymbolKind.CLASS,
            "(?i:^[ \\t]*create\\s+(?:or\\s+replace\\s+)?(?:temp(?:orary)?\\s+)?(?:table|view|function|procedure|trigger|index|schema|database)\\s+(?:if\\s+not\\s+exists\\s+)?([\\w.\"`\\[\\]]+))",
        ),
    )
    private val MARKUP_SYMBOLS = listOf(
        sym(SymbolKind.HEADING, "<h[1-6][^>]*>([^<\\n]+)"),
        sym(SymbolKind.VARIABLE, "<[A-Za-z][\\w:.-]*\\s[^>]*?\\bid\\s*=\\s*[\"']([^\"'\\n]+)"),
    )
    private val CSS_SYMBOLS = listOf(
        sym(SymbolKind.SECTION, "^[ \\t]*(@(?:media|supports|keyframes|font-face|layer|container)[^{\\n]*?)\\s*\\{"),
        sym(SymbolKind.CLASS, "^[ \\t]*([^\\s{}@/;][^{};\\n]*?)\\s*\\{"),
    )
    private val LUA_SYMBOLS = listOf(
        sym(SymbolKind.FUNCTION, "^[ \\t]*(?:local\\s+)?function\\s+([\\w.:]+)"),
        sym(SymbolKind.FUNCTION, "^[ \\t]*(?:local\\s+)?([\\w.]+)\\s*=\\s*function\\b"),
    )

    // ---- Languages ---------------------------------------------------------------------------
    val PLAIN = Language("text", "Normal Text", listOf("txt", "log", "text"), emptyList())

    private val C_TYPES = "void char short int long float double signed unsigned bool size_t " +
        "int8_t int16_t int32_t int64_t uint8_t uint16_t uint32_t uint64_t wchar_t FILE"
    private val C_KW = "auto break case const continue default do else enum extern for goto if " +
        "inline register restrict return sizeof static struct switch typedef union volatile while " +
        "NULL true false"
    private val PREPROC = Token.ATTR to "^[ \\t]*#[ \\t]*[A-Za-z_]+"

    val C = Language("c", "C", listOf("c", "h"), cLike(C_KW, C_TYPES, listOf(PREPROC)), lineComment = SLASHES, blockComment = C_BLOCK, symbols = C_SYMBOLS)

    val CPP = Language(
        "cpp", "C++", listOf("cpp", "cc", "cxx", "hpp", "hh", "hxx", "ino"),
        cLike(
            "$C_KW alignas alignof and asm catch class concept consteval constexpr constinit " +
                "const_cast co_await co_return co_yield decltype delete dynamic_cast explicit export " +
                "friend mutable namespace new noexcept nullptr operator or private protected public " +
                "reinterpret_cast requires static_assert static_cast template this throw try " +
                "typeid typename using virtual override final",
            "$C_TYPES auto std string vector map",
            listOf(PREPROC),
        ), lineComment = SLASHES, blockComment = C_BLOCK, symbols = C_SYMBOLS)

    val CSHARP = Language(
        "cs", "C#", listOf("cs", "csx"),
        cLike(
            "abstract as base break case catch checked class const continue default delegate do " +
                "else enum event explicit extern false finally fixed for foreach goto if implicit in " +
                "interface internal is lock namespace new null operator out override params private " +
                "protected public readonly ref return sealed sizeof stackalloc static struct switch " +
                "this throw true try typeof unchecked unsafe using virtual volatile while var async " +
                "await record init get set yield when where",
            "bool byte char decimal double float int long object sbyte short string uint ulong ushort void dynamic",
            listOf(Token.ATTR to "^[ \\t]*#[ \\t]*[A-Za-z_]+"),
        ), lineComment = SLASHES, blockComment = C_BLOCK, symbols = C_SYMBOLS)

    val JAVA = Language(
        "java", "Java", listOf("java"),
        cLike(
            "abstract assert break case catch class const continue default do else enum extends " +
                "final finally for goto if implements import instanceof interface native new package " +
                "private protected public return static strictfp super switch synchronized this throw " +
                "throws transient try volatile while true false null var record sealed permits yield",
            "boolean byte char double float int long short void",
            listOf(Token.ATTR to ANNOTATION),
        ), lineComment = SLASHES, blockComment = C_BLOCK, symbols = C_SYMBOLS)

    val KOTLIN = Language(
        "kotlin", "Kotlin", listOf("kt", "kts"),
        cLike(
            "as break class continue do else false for fun if in interface is null object package " +
                "return super this throw true try typealias typeof val var when while by catch " +
                "constructor delegate dynamic field file finally get import init param property " +
                "receiver set setparam where actual abstract annotation companion const crossinline " +
                "data enum expect external final infix inline inner internal lateinit noinline open " +
                "operator out override private protected public reified sealed suspend tailrec vararg value it",
            "",
            listOf(Token.ATTR to ANNOTATION),
            listOf(TRIPLE_DQ, DQ, SQ),
        ), lineComment = SLASHES, blockComment = C_BLOCK, symbols = KOTLIN_SYMBOLS)

    private const val JS_KW = "async await break case catch class const continue debugger default " +
        "delete do else export extends false finally for from function get if import in instanceof " +
        "let new null of return set static super switch this throw true try typeof undefined var " +
        "void while with yield"

    val JAVASCRIPT = Language(
        "js", "JavaScript", listOf("js", "mjs", "cjs", "jsx"),
        cLike(JS_KW, "", emptyList(), listOf(DQ, SQ, BACKTICK)), lineComment = SLASHES, blockComment = C_BLOCK, symbols = JS_SYMBOLS)

    val TYPESCRIPT = Language(
        "ts", "TypeScript", listOf("ts", "tsx", "mts"),
        cLike(
            "$JS_KW abstract as declare enum implements interface keyof namespace private protected " +
                "public readonly type satisfies infer is",
            "any boolean never number object string symbol unknown bigint",
            listOf(Token.ATTR to ANNOTATION),
            listOf(DQ, SQ, BACKTICK),
        ), lineComment = SLASHES, blockComment = C_BLOCK, symbols = JS_SYMBOLS + TS_EXTRA_SYMBOLS)

    val GO = Language(
        "go", "Go", listOf("go"),
        cLike(
            "break case chan const continue default defer else fallthrough for func go goto if " +
                "import interface map package range return select struct switch type var nil true false iota",
            "bool byte complex64 complex128 error float32 float64 int int8 int16 int32 int64 rune " +
                "string uint uint8 uint16 uint32 uint64 uintptr any",
            emptyList(),
            listOf(DQ, SQ, BACKTICK),
        ), lineComment = SLASHES, blockComment = C_BLOCK, symbols = GO_SYMBOLS)

    val RUST = Language(
        "rust", "Rust", listOf("rs"),
        cLike(
            "as async await break const continue crate dyn else enum extern false fn for if impl in " +
                "let loop match mod move mut pub ref return self Self static struct super trait true " +
                "type unsafe use where while",
            "bool char f32 f64 i8 i16 i32 i64 i128 isize str u8 u16 u32 u64 u128 usize String Vec Option Result",
            listOf(Token.ATTR to "#!?\\[[^\\]\\n]*\\]", Token.FUNCTION to "\\b[a-z_][a-z0-9_]*!"),
            listOf(DQ),
        ), lineComment = SLASHES, blockComment = C_BLOCK, symbols = RUST_SYMBOLS)

    val PYTHON = Language(
        "python", "Python", listOf("py", "pyw", "pyi"),
        listOf(
            Token.STRING to TRIPLE,
            Token.COMMENT to HASH_COMMENT,
            Token.STRING to "[rRbBfFuU]{0,2}(?:$DQ|$SQ)",
            Token.ATTR to "@[A-Za-z_][\\w.]*",
            Token.NUMBER to NUMBER,
            Token.KEYWORD to kw(
                "False None True and as assert async await break class continue def del elif else " +
                    "except finally for from global if import in is lambda nonlocal not or pass raise " +
                    "return try while with yield match case self",
            ),
            Token.TYPE to kw(
                "int float str bool list dict set tuple bytes object type print len range open " +
                    "isinstance super enumerate zip map filter sorted",
            ),
            Token.FUNCTION to FUNCTION,
            Token.TYPE to CAP_TYPE,
            Token.OPERATOR to OPS,
        ), lineComment = "#", symbols = PYTHON_SYMBOLS)

    val SHELL = Language(
        "sh", "Shell", listOf("sh", "bash", "zsh", "ksh"),
        listOf(
            Token.COMMENT to "(?<![\\w$])#[^\\n]*",
            Token.STRING to DQ,
            Token.STRING to "'[^']*'?",
            Token.ATTR to "\\$\\{[^}\\n]*\\}|\\$[A-Za-z_0-9@#?*!$-]\\w*",
            Token.NUMBER to NUMBER,
            Token.KEYWORD to kw(
                "if then else elif fi case esac for select while until do done in function time " +
                    "return exit break continue local export readonly declare unset shift source alias",
            ),
            Token.FUNCTION to kw("echo printf cd ls grep sed awk cat test read set eval exec trap"),
            Token.OPERATOR to "[|&;<>]+",
        ), lineComment = "#", symbols = SHELL_SYMBOLS)

    val BATCH = Language(
        "bat", "Batch", listOf("bat", "cmd"),
        listOf(
            Token.COMMENT to "(?i:^[ \\t]*(?:rem\\b|::)[^\\n]*)",
            Token.STRING to DQ,
            Token.ATTR to "%[^%\\s]+%|%~?\\w|![^!\\s]+!",
            Token.FUNCTION to "^[ \\t]*:[A-Za-z_]\\w*",
            Token.KEYWORD to kwi(
                "echo set if else goto call exit for in do not exist defined errorlevel setlocal " +
                    "endlocal pause shift cd pushd popd start choice",
            ),
            Token.NUMBER to NUMBER,
        ), lineComment = "REM", symbols = listOf(sym(SymbolKind.FUNCTION, "^[ \\t]*:([A-Za-z_][\\w.-]*)")))

    val SQL = Language(
        "sql", "SQL", listOf("sql"),
        listOf(
            Token.COMMENT to "--[^\\n]*|/\\*[\\s\\S]*?(?:\\*/|\\z)",
            Token.STRING to "'(?:[^']|'')*+'?",
            Token.ATTR to DQ + "|`[^`\\n]*`?",
            Token.NUMBER to NUMBER,
            Token.KEYWORD to kwi(
                "select from where and or not insert into values update set delete create alter drop " +
                    "table view index trigger procedure function database schema primary key foreign " +
                    "references join inner left right full outer cross on as group by order having " +
                    "limit offset union all distinct case when then else end is null like in between " +
                    "exists begin commit rollback transaction with returning default unique check " +
                    "constraint if replace asc desc",
            ),
            Token.TYPE to kwi(
                "int integer bigint smallint tinyint decimal numeric float real double boolean bool " +
                    "char varchar text blob date time timestamp datetime serial json jsonb uuid",
            ),
            Token.FUNCTION to FUNCTION,
        ), lineComment = "--", blockComment = C_BLOCK, symbols = SQL_SYMBOLS)

    val JSON = Language(
        "json", "JSON", listOf("json", "jsonc", "geojson", "webmanifest"),
        listOf(
            Token.COMMENT to C_COMMENT,
            Token.ATTR to "$DQ(?=\\s*:)",
            Token.STRING to DQ,
            Token.NUMBER to "-?\\b\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?\\b",
            Token.KEYWORD to kw("true false null"),
            Token.OPERATOR to "[{}\\[\\],:]",
        ), symbols = listOf(sym(SymbolKind.VARIABLE, "^ {0,4}\"([^\"\\n]+)\"\\s*:")))

    val YAML = Language(
        "yaml", "YAML", listOf("yaml", "yml"),
        listOf(
            Token.COMMENT to "(?<!\\S)#[^\\n]*",
            Token.OPERATOR to "^(?:---|\\.\\.\\.)\\s*$",
            Token.ATTR to "^[ \\t]*(?:- )?[\\w./-]+(?=\\s*:(?:\\s|$))",
            Token.STRING to DQ,
            Token.STRING to "'(?:[^']|'')*+'?",
            Token.TYPE to "[&*][\\w-]+|![\\w!]+",
            Token.NUMBER to NUMBER,
            Token.KEYWORD to kw("true false null yes no on off True False Null"),
        ), lineComment = "#", symbols = listOf(sym(SymbolKind.VARIABLE, "^(?:  )?([A-Za-z_][\\w./-]*)\\s*:(?:[ \\t]|$)")))

    private val MARKUP_RULES = listOf(
        Token.COMMENT to "<!--[\\s\\S]*?(?:-->|\\z)",
        Token.STRING to "<!\\[CDATA\\[[\\s\\S]*?(?:\\]\\]>|\\z)",
        Token.KEYWORD to "<[?!][A-Za-z]*|\\?>",
        Token.TAG to "</?[A-Za-z][\\w:.-]*|/?>",
        Token.STRING to "(?<==)\\s*(?:\"[^\"]*\"|'[^']*')",
        Token.ATTR to "\\b[A-Za-z_:][\\w:.-]*(?=\\s*=)",
        Token.NUMBER to "&#?\\w+;",
    )

    val XML = Language("xml", "XML", listOf("xml", "xsd", "xsl", "xslt", "svg", "plist", "csproj", "pom"), MARKUP_RULES, blockComment = XML_BLOCK, symbols = MARKUP_SYMBOLS)
    val HTML = Language("html", "HTML", listOf("html", "htm", "xhtml", "vue"), MARKUP_RULES, blockComment = XML_BLOCK, symbols = MARKUP_SYMBOLS)

    val CSS = Language(
        "css", "CSS", listOf("css", "scss", "less"),
        listOf(
            Token.COMMENT to C_COMMENT,
            Token.STRING to DQ,
            Token.STRING to SQ,
            Token.KEYWORD to "@[\\w-]+|!important",
            Token.NUMBER to "#[0-9a-fA-F]{3,8}\\b|-?\\b\\d+(?:\\.\\d+)?(?:px|em|rem|vh|vw|%|s|ms|deg|fr|pt|ch|ex)?\\b",
            Token.ATTR to "[\\w-]+(?=\\s*:[^:{;]*[;}\\n])",
            Token.FUNCTION to "[\\w-]+(?=\\()",
            Token.TAG to "[.#][\\w-]+|::?[\\w-]+",
            Token.TYPE to "\\$[\\w-]+|--[\\w-]+",
        ), blockComment = C_BLOCK, symbols = CSS_SYMBOLS)

    val MARKDOWN = Language(
        "md", "Markdown", listOf("md", "markdown", "mdown", "mkd"),
        listOf(
            Token.STRING to "^```[\\s\\S]*?(?:^```|\\z)",
            Token.HEADING to "^#{1,6}[ \\t][^\\n]*|^[^\\n]+\\n(?:=+|-+)[ \\t]*$",
            Token.COMMENT to "^>[^\\n]*|<!--[\\s\\S]*?(?:-->|\\z)",
            Token.STRING to "`[^`\\n]+`",
            Token.KEYWORD to "\\*\\*[^*\\n]+\\*\\*|__[^_\\n]+__",
            Token.TYPE to "(?<![\\w*])\\*[^*\\n]+\\*(?!\\*)|(?<!\\w)_[^_\\n]+_(?!\\w)",
            Token.ATTR to "!?\\[[^\\]\\n]*\\]\\([^)\\n]*\\)|<https?://[^>\\n]+>",
            Token.OPERATOR to "^[ \\t]*(?:[-*+]|\\d+[.)])[ \\t]|^(?:\\*{3,}|-{3,}|_{3,})[ \\t]*$",
        ), blockComment = XML_BLOCK, symbols = listOf(sym(SymbolKind.HEADING, "^#{1,6}[ \\t]+(.+?)[ \\t#]*$")))

    val INI = Language(
        "ini", "INI / Properties", listOf("ini", "cfg", "conf", "properties", "env", "editorconfig", "gitconfig"),
        listOf(
            Token.COMMENT to "^[ \\t]*[;#!][^\\n]*",
            Token.TAG to "^[ \\t]*\\[[^\\]\\n]*\\]",
            Token.ATTR to "^[ \\t]*[^=:\\s\\[][^=:\\n]*?(?=\\s*[=:])",
            Token.STRING to DQ,
            Token.STRING to SQ,
            Token.NUMBER to NUMBER,
            Token.KEYWORD to kw("true false yes no on off null"),
        ), lineComment = "#", symbols = listOf(sym(SymbolKind.SECTION, "^[ \\t]*\\[([^\\]\\n]+)\\]")))

    val LUA = Language(
        "lua", "Lua", listOf("lua"),
        listOf(
            Token.COMMENT to "--\\[=*\\[[\\s\\S]*?(?:\\]=*\\]|\\z)|--[^\\n]*",
            Token.STRING to "\\[\\[[\\s\\S]*?(?:\\]\\]|\\z)",
            Token.STRING to DQ,
            Token.STRING to SQ,
            Token.NUMBER to NUMBER,
            Token.KEYWORD to kw(
                "and break do else elseif end false for function goto if in local nil not or repeat " +
                    "return then true until while self",
            ),
            Token.FUNCTION to FUNCTION,
            Token.OPERATOR to "[-+*/%^#=<>~.:]+",
        ), lineComment = "--", blockComment = "--[[" to "]]", symbols = LUA_SYMBOLS)

    val PHP = Language(
        "php", "PHP", listOf("php", "phtml", "php3", "php4", "php5", "phps"),
        listOf(
            Token.COMMENT to "$C_COMMENT|#(?!\\[)[^\\n]*",
            Token.STRING to DQ,
            Token.STRING to SQ,
            Token.KEYWORD to "<\\?(?:php|=)?|\\?>",
            Token.ATTR to "\\$[A-Za-z_]\\w*|#\\[[^\\]\\n]*\\]",
            Token.NUMBER to NUMBER,
            Token.KEYWORD to kwi(
                "abstract and array as break callable case catch class clone const continue declare default do " +
                    "echo else elseif empty enddeclare endfor endforeach endif endswitch endwhile enum extends final " +
                    "finally fn for foreach function global goto if implements include include_once instanceof " +
                    "insteadof interface isset list match namespace new or print private protected public readonly " +
                    "require require_once return static switch throw trait try unset use var while xor yield true " +
                    "false null self parent",
            ),
            Token.TYPE to kwi("int float bool string void mixed object iterable never"),
            Token.FUNCTION to FUNCTION,
            Token.TYPE to CAP_TYPE,
            Token.OPERATOR to OPS,
        ),
        lineComment = SLASHES, blockComment = C_BLOCK,
        symbols = listOf(
            sym(SymbolKind.CLASS, "^[ \\t]*(?:(?:abstract|final|readonly)\\s+)*(?:class|interface|trait|enum)\\s+([A-Za-z_]\\w*)"),
            sym(SymbolKind.FUNCTION, "^[ \\t]*(?:(?:public|private|protected|static|abstract|final)\\s+)*function\\s+&?([A-Za-z_]\\w*)"),
        ),
    )

    val RUBY = Language(
        "ruby", "Ruby", listOf("rb", "rbw", "rake", "gemspec", "ru", "erb"),
        listOf(
            Token.COMMENT to "^=begin[\\s\\S]*?(?:^=end[^\\n]*|\\z)|#[^\\n]*",
            Token.STRING to DQ,
            Token.STRING to SQ,
            Token.STRING to "%[qQwWiI]?\\{[^}\\n]*\\}?",
            Token.TYPE to "(?<![:\\w]):[A-Za-z_]\\w*[?!]?",
            Token.ATTR to "@@?[A-Za-z_]\\w*|\\$[A-Za-z_]\\w*",
            Token.NUMBER to NUMBER,
            Token.KEYWORD to kw(
                "BEGIN END alias and begin break case class def do else elsif end ensure false for if in module " +
                    "next nil not or redo rescue retry return self super then true undef unless until when while " +
                    "yield require require_relative include extend attr_accessor attr_reader attr_writer private " +
                    "protected public lambda proc raise puts",
            ),
            Token.FUNCTION to FUNCTION,
            Token.TYPE to CAP_TYPE,
            Token.OPERATOR to OPS,
        ),
        lineComment = "#",
        symbols = listOf(
            sym(SymbolKind.CLASS, "^[ \\t]*(?:class|module)\\s+([A-Z][\\w:]*)"),
            sym(SymbolKind.FUNCTION, "^[ \\t]*def\\s+((?:self\\.)?[\\w?!=\\[\\]+\\-*/<>]+)"),
        ),
    )

    val SWIFT = Language(
        "swift", "Swift", listOf("swift"),
        cLike(
            "associatedtype class deinit enum extension fileprivate func import init inout internal let open " +
                "operator private protocol public rethrows static struct subscript typealias var break case continue " +
                "default defer do else fallthrough for guard if in repeat return switch where while as catch false " +
                "is nil super self Self throw throws true try async await actor some any mutating nonmutating " +
                "override final lazy weak unowned required convenience get set willSet didSet",
            "Int Int8 Int16 Int32 Int64 UInt Double Float Bool String Character Void Any AnyObject Array Dictionary Set Optional",
            listOf(Token.ATTR to "@[A-Za-z_]\\w*|#(?:if|elseif|else|endif|available|selector|keyPath)\\b"),
            listOf(TRIPLE_DQ, DQ),
        ),
        lineComment = SLASHES, blockComment = C_BLOCK,
        symbols = listOf(
            sym(SymbolKind.CLASS, "^[ \\t]*(?:(?:public|private|fileprivate|internal|open|final|indirect)\\s+)*(?:class|struct|enum|protocol|extension|actor)\\s+([A-Za-z_][\\w.]*)"),
            sym(SymbolKind.FUNCTION, "^[ \\t]*(?:(?:@\\w+\\s+)|(?:public|private|fileprivate|internal|open|final|static|class|override|mutating|nonmutating|convenience|required)\\s+)*func\\s+([^\\s(<]+)"),
        ),
    )

    val DART = Language(
        "dart", "Dart", listOf("dart"),
        cLike(
            "abstract as assert async await break case catch class const continue covariant default deferred do " +
                "dynamic else enum export extends extension external factory false final finally for get hide if " +
                "implements import in interface is late library mixin new null on operator part required rethrow " +
                "return sealed set show static super switch sync this throw true try typedef var void when while " +
                "with yield base",
            "int double num bool String List Map Set Future Stream Object Never Iterable",
            listOf(Token.ATTR to ANNOTATION),
            listOf(TRIPLE, DQ, SQ),
        ),
        lineComment = SLASHES, blockComment = C_BLOCK,
        symbols = listOf(
            sym(SymbolKind.CLASS, "^[ \\t]*(?:(?:abstract|base|final|sealed|interface|mixin)\\s+)*(?:class|mixin|enum|extension)\\s+([A-Za-z_]\\w*)"),
            C_FUNCTION_SYMBOL,
        ),
    )

    val GROOVY = Language(
        "groovy", "Groovy / Gradle", listOf("groovy", "gradle", "gvy", "gy"),
        cLike(
            "abstract as assert break case catch class const continue def default do else enum extends false " +
                "final finally for goto if implements import in instanceof interface native new null package " +
                "private protected public return static super switch synchronized this throw throws trait " +
                "transient true try var void volatile while",
            "boolean byte char double float int long short String Object",
            listOf(Token.ATTR to ANNOTATION),
            listOf(TRIPLE, DQ, SQ),
        ),
        lineComment = SLASHES, blockComment = C_BLOCK,
        symbols = C_SYMBOLS + sym(SymbolKind.FUNCTION, "^[ \\t]*(?:(?:public|private|protected|static)\\s+)*def\\s+([A-Za-z_]\\w*)\\s*\\("),
    )

    val PERL = Language(
        "perl", "Perl", listOf("pl", "pm", "t", "pod", "cgi"),
        listOf(
            Token.COMMENT to "^=[a-zA-Z][\\s\\S]*?(?:^=cut\\b[^\\n]*|\\z)|(?<!\\$)#[^\\n]*",
            Token.STRING to DQ,
            Token.STRING to SQ,
            Token.ATTR to "[$@%]\\{?\\^?[A-Za-z_][\\w:]*\\}?|\\$[0-9_&]",
            Token.NUMBER to NUMBER,
            Token.KEYWORD to kw(
                "my our local sub package use require no if elsif else unless while until for foreach do last " +
                    "next redo return and or not xor eq ne lt gt le ge cmp qw q qq given when default BEGIN END " +
                    "print say die warn eval defined undef ref bless shift push pop scalar exists delete keys " +
                    "values each wantarray chomp split join map grep sort open close",
            ),
            Token.FUNCTION to FUNCTION,
            Token.OPERATOR to "[-+*/%=<>!&|^~?:.]+",
        ),
        lineComment = "#",
        symbols = listOf(
            sym(SymbolKind.CLASS, "^[ \\t]*package\\s+([\\w:]+)"),
            sym(SymbolKind.FUNCTION, "^[ \\t]*sub\\s+([\\w:]+)"),
        ),
    )

    val POWERSHELL = Language(
        "ps1", "PowerShell", listOf("ps1", "psm1", "psd1"),
        listOf(
            Token.COMMENT to "<#[\\s\\S]*?(?:#>|\\z)|#[^\\n]*",
            Token.STRING to DQ,
            Token.STRING to "'(?:[^']|'')*+'?",
            Token.ATTR to "\\$(?:\\{[^}\\n]*\\}|[A-Za-z_][\\w:]*)",
            Token.TYPE to "\\[[A-Za-z_][\\w.]*(?:\\[\\])?\\]",
            Token.OPERATOR to "(?i:-(?:eq|ne|gt|ge|lt|le|like|notlike|match|notmatch|contains|notcontains|in|notin|replace|and|or|not|xor|is|isnot|as|split|join|f)\\b)",
            Token.KEYWORD to kwi(
                "begin break catch class continue data define do dynamicparam else elseif end enum exit filter " +
                    "finally for foreach from function hidden if in param process return static switch throw trap " +
                    "try until using var while workflow",
            ),
            Token.FUNCTION to "\\b[A-Za-z]+-[A-Za-z]+\\b",
            Token.NUMBER to NUMBER,
        ),
        lineComment = "#", blockComment = "<#" to "#>",
        symbols = listOf(
            sym(SymbolKind.CLASS, "(?i:^[ \\t]*(?:class|enum)\\s+([\\w-]+))"),
            sym(SymbolKind.FUNCTION, "(?i:^[ \\t]*(?:function|filter|workflow)\\s+([\\w:-]+))"),
        ),
    )

    val R = Language(
        "r", "R", listOf("r", "rmd"),
        listOf(
            Token.COMMENT to HASH_COMMENT,
            Token.STRING to DQ,
            Token.STRING to SQ,
            Token.ATTR to "`[^`\\n]*`",
            Token.NUMBER to "\\b0[xX][0-9a-fA-F]+L?\\b|\\b\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?[Li]?\\b",
            Token.KEYWORD to kw(
                "if else repeat while function for in next break TRUE FALSE NULL Inf NaN NA NA_integer_ " +
                    "NA_real_ NA_character_ return library require",
            ),
            Token.FUNCTION to "\\b[A-Za-z_.][\\w.]*(?=\\s*\\()",
            Token.OPERATOR to "<<?-|->>?|%[^%\\n]*%|[-+*/^=<>!&|~$@:?]+",
        ),
        lineComment = "#",
        symbols = listOf(sym(SymbolKind.FUNCTION, "^[ \\t]*([\\w.]+)\\s*(?:<-|=)\\s*function\\b")),
    )

    val DOCKERFILE = Language(
        "dockerfile", "Dockerfile", listOf("dockerfile", "containerfile"),
        listOf(
            Token.COMMENT to "^[ \\t]*#[^\\n]*",
            Token.KEYWORD to "(?i:^[ \\t]*(?:FROM|RUN|CMD|LABEL|MAINTAINER|EXPOSE|ENV|ADD|COPY|ENTRYPOINT|VOLUME|USER|WORKDIR|ARG|ONBUILD|STOPSIGNAL|HEALTHCHECK|SHELL)\\b|\\bAS\\b)",
            Token.STRING to DQ,
            Token.STRING to SQ,
            Token.ATTR to "\\$\\{[^}\\n]*\\}|\\$[A-Za-z_]\\w*",
            Token.TAG to "--[a-z][\\w-]*",
            Token.NUMBER to NUMBER,
            Token.OPERATOR to "&&|\\|\\||\\\\$",
        ),
        lineComment = "#",
        symbols = listOf(sym(SymbolKind.SECTION, "(?i:^[ \\t]*FROM\\s+(\\S+(?:\\s+AS\\s+\\S+)?))")),
    )

    val MAKEFILE = Language(
        "makefile", "Makefile", listOf("mk", "mak", "make"),
        listOf(
            Token.COMMENT to HASH_COMMENT,
            Token.KEYWORD to "^[ \\t]*(?:-?include|sinclude|ifeq|ifneq|ifdef|ifndef|else|endif|define|endef|export|unexport|override|vpath)\\b|\\.PHONY|\\.SUFFIXES|\\.DEFAULT|\\.ONESHELL",
            Token.ATTR to "\\$\\([^)\\n]*\\)|\\$\\{[^}\\n]*\\}|\\$[@<^?*%+|]",
            Token.TYPE to "^[ \\t]*[A-Za-z_][\\w.]*(?=\\s*(?:[:+?!]?=))",
            Token.FUNCTION to "^[^\\s:#=][^:#=\\n]*?(?=\\s*::?(?!=))",
            Token.STRING to DQ,
            Token.STRING to SQ,
            Token.OPERATOR to "[:+?!]?=|::?",
        ),
        lineComment = "#",
        symbols = listOf(sym(SymbolKind.FUNCTION, "^([^\\s:#=.][^:#=\\n]*?)\\s*::?(?!=)")),
    )

    val TOML = Language(
        "toml", "TOML", listOf("toml", "lock"),
        listOf(
            Token.COMMENT to HASH_COMMENT,
            Token.TAG to "^[ \\t]*\\[\\[?[^\\]\\n]*\\]\\]?",
            Token.STRING to TRIPLE,
            Token.STRING to DQ,
            Token.STRING to "'[^'\\n]*'?",
            Token.ATTR to "^[ \\t]*[A-Za-z0-9_.\"'-]+(?=\\s*=)",
            Token.NUMBER to "\\b\\d{4}-\\d{2}-\\d{2}(?:[T ]\\d{2}:\\d{2}:\\d{2}(?:\\.\\d+)?(?:Z|[+-]\\d{2}:\\d{2})?)?|$NUMBER|[+-]?\\b(?:inf|nan)\\b",
            Token.KEYWORD to kw("true false"),
        ),
        lineComment = "#",
        symbols = listOf(sym(SymbolKind.SECTION, "^[ \\t]*\\[\\[?([^\\]\\n]+)\\]\\]?")),
    )

    val DIFF = Language(
        "diff", "Diff / Patch", listOf("diff", "patch", "rej"),
        listOf(
            Token.KEYWORD to "^(?:diff|index|similarity|rename|new file|deleted file|old mode|new mode|Binary files)\\b[^\\n]*",
            Token.HEADING to "^(?:\\+\\+\\+|---)[ \\t][^\\n]*",
            Token.FUNCTION to "^@@[^\\n]*",
            Token.STRING to "^\\+[^\\n]*",
            Token.NUMBER to "^-[^\\n]*",
            Token.COMMENT to "^\\\\[^\\n]*|^Only in[^\\n]*",
        ),
        symbols = listOf(
            sym(SymbolKind.CLASS, "^\\+\\+\\+[ \\t](?:b/)?([^\\t\\n]+)"),
            sym(SymbolKind.FUNCTION, "^(@@[^@\\n]*@@)"),
        ),
    )

    val CSV = Language(
        "csv", "CSV / TSV", listOf("csv", "tsv", "tab"),
        listOf(
            Token.STRING to "\"(?:[^\"]|\"\")*+\"?",
            Token.OPERATOR to "[,;\\t|]",
            Token.NUMBER to "(?<![^,;\\t|\\n])[-+]?\\d+(?:[.,]\\d+)?(?:[eE][+-]?\\d+)?(?![^,;\\t|\\n])",
        ),
    )

    val ALL: List<Language> = listOf(
        PLAIN, BATCH, C, CPP, CSHARP, CSS, CSV, DART, DIFF, DOCKERFILE, GO, GROOVY, HTML, INI, JAVA,
        JAVASCRIPT, JSON, KOTLIN, LUA, MAKEFILE, MARKDOWN, PERL, PHP, POWERSHELL, PYTHON, R, RUBY, RUST,
        SHELL, SQL, SWIFT, TOML, TYPESCRIPT, XML, YAML,
    )

    /** Languages contributed by enabled plugins; they take precedence for file detection. */
    @Volatile
    var pluginLanguages: List<Language> = emptyList()

    /** Built-in plus plugin languages, for menus. */
    val all: List<Language> get() = ALL + pluginLanguages.filter { p -> ALL.none { it.id == p.id } }

    fun byId(id: String?): Language =
        pluginLanguages.firstOrNull { it.id == id } ?: ALL.firstOrNull { it.id == id } ?: PLAIN

    fun forFileName(name: String?): Language {
        if (name.isNullOrBlank()) return PLAIN
        val lower = name.lowercase()
        val pluginExt = lower.substringAfterLast('.', "")
        pluginLanguages.firstOrNull { pluginExt.isNotEmpty() && pluginExt in it.extensions }?.let { return it }
        when (lower) {
            "makefile", "gnumakefile", "bsdmakefile" -> return MAKEFILE
            "dockerfile", "containerfile" -> return DOCKERFILE
            "gemfile", "rakefile", "podfile", "vagrantfile", "fastfile", "appfile" -> return RUBY
            "jenkinsfile" -> return GROOVY
            ".bashrc", ".zshrc", ".profile", ".bash_profile", "gradlew", "cmakelists.txt" -> return SHELL
            ".gitignore", ".dockerignore", ".npmrc" -> return INI
        }
        if (lower.startsWith("dockerfile.") || lower.endsWith(".dockerfile")) return DOCKERFILE
        val ext = lower.substringAfterLast('.', "")
        return ALL.firstOrNull { ext in it.extensions } ?: PLAIN
    }
}
