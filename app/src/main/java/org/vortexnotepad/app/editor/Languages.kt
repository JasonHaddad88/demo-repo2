package org.vortexnotepad.app.editor

/** Token classes understood by the highlighter; each maps to a Vortex syntax color. */
enum class Token { KEYWORD, TYPE, STRING, NUMBER, COMMENT, FUNCTION, TAG, ATTR, OPERATOR, HEADING }

/**
 * A language is an ordered list of (token, regex) rules. The rules are joined into a single
 * alternation so that earlier rules (comments, strings) win over later ones (keywords) at the
 * same position. Rule patterns must only use non-capturing groups: `(?:...)`.
 */
class Language(
    val id: String,
    val displayName: String,
    val extensions: List<String>,
    rules: List<Pair<Token, String>>,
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

    // ---- Languages ---------------------------------------------------------------------------
    val PLAIN = Language("text", "Normal Text", listOf("txt", "log", "text"), emptyList())

    private val C_TYPES = "void char short int long float double signed unsigned bool size_t " +
        "int8_t int16_t int32_t int64_t uint8_t uint16_t uint32_t uint64_t wchar_t FILE"
    private val C_KW = "auto break case const continue default do else enum extern for goto if " +
        "inline register restrict return sizeof static struct switch typedef union volatile while " +
        "NULL true false"
    private val PREPROC = Token.ATTR to "^[ \\t]*#[ \\t]*[A-Za-z_]+"

    val C = Language("c", "C", listOf("c", "h"), cLike(C_KW, C_TYPES, listOf(PREPROC)))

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
        ),
    )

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
        ),
    )

    val JAVA = Language(
        "java", "Java", listOf("java"),
        cLike(
            "abstract assert break case catch class const continue default do else enum extends " +
                "final finally for goto if implements import instanceof interface native new package " +
                "private protected public return static strictfp super switch synchronized this throw " +
                "throws transient try volatile while true false null var record sealed permits yield",
            "boolean byte char double float int long short void",
            listOf(Token.ATTR to ANNOTATION),
        ),
    )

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
        ),
    )

    private const val JS_KW = "async await break case catch class const continue debugger default " +
        "delete do else export extends false finally for from function get if import in instanceof " +
        "let new null of return set static super switch this throw true try typeof undefined var " +
        "void while with yield"

    val JAVASCRIPT = Language(
        "js", "JavaScript", listOf("js", "mjs", "cjs", "jsx"),
        cLike(JS_KW, "", emptyList(), listOf(DQ, SQ, BACKTICK)),
    )

    val TYPESCRIPT = Language(
        "ts", "TypeScript", listOf("ts", "tsx", "mts"),
        cLike(
            "$JS_KW abstract as declare enum implements interface keyof namespace private protected " +
                "public readonly type satisfies infer is",
            "any boolean never number object string symbol unknown bigint",
            listOf(Token.ATTR to ANNOTATION),
            listOf(DQ, SQ, BACKTICK),
        ),
    )

    val GO = Language(
        "go", "Go", listOf("go"),
        cLike(
            "break case chan const continue default defer else fallthrough for func go goto if " +
                "import interface map package range return select struct switch type var nil true false iota",
            "bool byte complex64 complex128 error float32 float64 int int8 int16 int32 int64 rune " +
                "string uint uint8 uint16 uint32 uint64 uintptr any",
            emptyList(),
            listOf(DQ, SQ, BACKTICK),
        ),
    )

    val RUST = Language(
        "rust", "Rust", listOf("rs"),
        cLike(
            "as async await break const continue crate dyn else enum extern false fn for if impl in " +
                "let loop match mod move mut pub ref return self Self static struct super trait true " +
                "type unsafe use where while",
            "bool char f32 f64 i8 i16 i32 i64 i128 isize str u8 u16 u32 u64 u128 usize String Vec Option Result",
            listOf(Token.ATTR to "#!?\\[[^\\]\\n]*\\]", Token.FUNCTION to "\\b[a-z_][a-z0-9_]*!"),
            listOf(DQ),
        ),
    )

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
        ),
    )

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
        ),
    )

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
        ),
    )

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
        ),
    )

    val JSON = Language(
        "json", "JSON", listOf("json", "jsonc", "geojson", "webmanifest"),
        listOf(
            Token.COMMENT to C_COMMENT,
            Token.ATTR to "$DQ(?=\\s*:)",
            Token.STRING to DQ,
            Token.NUMBER to "-?\\b\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?\\b",
            Token.KEYWORD to kw("true false null"),
            Token.OPERATOR to "[{}\\[\\],:]",
        ),
    )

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
        ),
    )

    private val MARKUP_RULES = listOf(
        Token.COMMENT to "<!--[\\s\\S]*?(?:-->|\\z)",
        Token.STRING to "<!\\[CDATA\\[[\\s\\S]*?(?:\\]\\]>|\\z)",
        Token.KEYWORD to "<[?!][A-Za-z]*|\\?>",
        Token.TAG to "</?[A-Za-z][\\w:.-]*|/?>",
        Token.STRING to "(?<==)\\s*(?:\"[^\"]*\"|'[^']*')",
        Token.ATTR to "\\b[A-Za-z_:][\\w:.-]*(?=\\s*=)",
        Token.NUMBER to "&#?\\w+;",
    )

    val XML = Language("xml", "XML", listOf("xml", "xsd", "xsl", "xslt", "svg", "plist", "csproj", "pom"), MARKUP_RULES)
    val HTML = Language("html", "HTML", listOf("html", "htm", "xhtml", "vue"), MARKUP_RULES)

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
        ),
    )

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
        ),
    )

    val INI = Language(
        "ini", "INI / Properties", listOf("ini", "cfg", "conf", "properties", "toml", "env", "editorconfig", "gitconfig"),
        listOf(
            Token.COMMENT to "^[ \\t]*[;#!][^\\n]*",
            Token.TAG to "^[ \\t]*\\[[^\\]\\n]*\\]",
            Token.ATTR to "^[ \\t]*[^=:\\s\\[][^=:\\n]*?(?=\\s*[=:])",
            Token.STRING to DQ,
            Token.STRING to SQ,
            Token.NUMBER to NUMBER,
            Token.KEYWORD to kw("true false yes no on off null"),
        ),
    )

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
        ),
    )

    val ALL: List<Language> = listOf(
        PLAIN, BATCH, C, CPP, CSHARP, CSS, GO, HTML, INI, JAVA, JAVASCRIPT, JSON, KOTLIN, LUA,
        MARKDOWN, PYTHON, RUST, SHELL, SQL, TYPESCRIPT, XML, YAML,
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
            "makefile", "dockerfile", ".bashrc", ".zshrc", ".profile", "gradlew" -> return SHELL
            "cmakelists.txt" -> return SHELL
        }
        val ext = lower.substringAfterLast('.', "")
        return ALL.firstOrNull { ext in it.extensions } ?: PLAIN
    }
}
