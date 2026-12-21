package org.vortexnotepad.app.plugins.loaders

import org.vortexnotepad.app.editor.Language
import org.vortexnotepad.app.editor.SchemeSpec
import org.vortexnotepad.app.editor.SymbolKind
import org.vortexnotepad.app.editor.SymbolRule
import org.vortexnotepad.app.editor.Token
import org.vortexnotepad.app.editor.parseHexColor
import org.vortexnotepad.app.plugins.Plugin
import org.vortexnotepad.app.plugins.PluginCommand
import org.vortexnotepad.app.plugins.PluginException
import org.vortexnotepad.app.plugins.PluginKind
import org.vortexnotepad.app.plugins.Snippet
import org.vortexnotepad.app.plugins.tools.JsonNode
import org.vortexnotepad.app.plugins.tools.JsonParser
import org.vortexnotepad.app.plugins.tools.JsonSyntaxException
import org.vortexnotepad.app.plugins.tools.CaseTools
import org.vortexnotepad.app.plugins.tools.ConvertTools
import org.vortexnotepad.app.plugins.tools.CsvTools
import org.vortexnotepad.app.plugins.tools.JsonTools
import org.vortexnotepad.app.plugins.tools.TextTools
import org.vortexnotepad.app.plugins.tools.XmlTools
import org.vortexnotepad.app.plugins.transformSelectionOrAll

/**
 * Loads declarative Vortex plugins written in JSON. See docs/PLUGINS.md for the format.
 * Commands are pipelines of regex replacements and built-in text actions; no code runs.
 */
object VortexJsonLoader {

    val ACTIONS: Map<String, (String) -> String> = mapOf(
        "sortLines" to { s -> TextTools.sortLines(s) },
        "sortLinesDesc" to { s -> TextTools.sortLines(s, descending = true) },
        "uniqueLines" to TextTools::uniqueLines,
        "removeEmptyLines" to TextTools::removeEmptyLines,
        "reverseLines" to TextTools::reverseLines,
        "trimLines" to TextTools::trimLines,
        "joinLines" to TextTools::joinLines,
        "uppercase" to { s -> s.uppercase() },
        "lowercase" to { s -> s.lowercase() },
        "base64Encode" to TextTools::base64Encode,
        "base64Decode" to TextTools::base64Decode,
        "urlEncode" to TextTools::urlEncode,
        "urlDecode" to TextTools::urlDecode,
        "sortLinesNatural" to TextTools::sortLinesNatural,
        "sortLinesByLength" to TextTools::sortLinesByLength,
        "numberLines" to TextTools::numberLines,
        "collapseBlankLines" to TextTools::collapseBlankLines,
        "trimBothEnds" to TextTools::trimBothEnds,
        "titleCase" to CaseTools::titleCase,
        "sentenceCase" to CaseTools::sentenceCase,
        "invertCase" to CaseTools::invertCase,
        "camelCase" to CaseTools::camelCase,
        "pascalCase" to CaseTools::pascalCase,
        "snakeCase" to CaseTools::snakeCase,
        "constantCase" to CaseTools::constantCase,
        "kebabCase" to CaseTools::kebabCase,
        "htmlEncode" to { s -> ConvertTools.htmlEncode(s) },
        "htmlDecode" to ConvertTools::htmlDecode,
        "stringEscape" to ConvertTools::stringEscape,
        "stringUnescape" to ConvertTools::stringUnescape,
        "unicodeEscape" to ConvertTools::unicodeEscape,
        "unicodeUnescape" to ConvertTools::unicodeUnescape,
        "hexEncode" to { s -> ConvertTools.hexEncode(s) },
        "hexDecode" to ConvertTools::hexDecode,
        "csvAlign" to { s -> CsvTools.align(s) },
        "csvTrim" to { s -> CsvTools.trim(s) },
        "formatJson" to { s -> JsonTools.format(s) },
        "minifyJson" to JsonTools::minify,
        "prettyPrintXml" to { s -> XmlTools.prettyPrint(s) },
        "linearizeXml" to { s -> XmlTools.linearize(s) },
    )

    private val TOKENS = mapOf(
        "keyword" to Token.KEYWORD, "type" to Token.TYPE, "string" to Token.STRING, "number" to Token.NUMBER,
        "comment" to Token.COMMENT, "function" to Token.FUNCTION, "tag" to Token.TAG, "attr" to Token.ATTR,
        "attribute" to Token.ATTR, "operator" to Token.OPERATOR, "heading" to Token.HEADING,
    )

    fun looksLikePlugin(root: JsonNode) = root is JsonNode.Obj && (root["vortexPlugin"] != null ||
        (root["name"] != null && listOf("languages", "commands", "snippets", "schemes", "keys").any { root[it] != null }))

    fun load(text: String): Plugin {
        val root = try { JsonParser.parse(text) } catch (e: JsonSyntaxException) {
            throw PluginException("Invalid JSON: ${e.message}")
        }
        if (root !is JsonNode.Obj || !looksLikePlugin(root)) {
            throw PluginException("This JSON file isn't a Vortex plugin (expected a \"vortexPlugin\" manifest).")
        }
        val name = root.str("name") ?: throw PluginException("Plugin manifest needs a \"name\"")
        val id = root.str("id") ?: ("json." + slug(name))
        return Plugin(
            id = id,
            name = name,
            kind = PluginKind.VORTEX_JSON,
            version = root.str("version").orEmpty(),
            author = root.str("author").orEmpty(),
            description = root.str("description").orEmpty(),
            languages = root.arr("languages").map { language(it, id) },
            commands = root.arr("commands").map(::command),
            snippets = root.arr("snippets").map {
                Snippet(it.str("title") ?: throw PluginException("Snippet needs a \"title\""), it.str("text").orEmpty())
            },
            keys = root.arr("keys").mapNotNull { (it as? JsonNode.Str)?.value?.takeIf { k -> k.isNotEmpty() } },
            schemes = root.arr("schemes").map(::scheme),
        )
    }

    private fun language(n: JsonNode, pluginId: String): Language {
        val name = n.str("name") ?: throw PluginException("Language needs a \"name\"")
        val ci = (n as JsonNode.Obj)["caseInsensitive"] == JsonNode.Bool(true)
        val rules = n.arr("rules").map { r ->
            val tokenName = r.str("token")?.lowercase() ?: throw PluginException("Rule in \"$name\" needs a \"token\"")
            val token = TOKENS[tokenName] ?: throw PluginException("Unknown token \"$tokenName\" in \"$name\" (use one of ${TOKENS.keys.joinToString()})")
            var pattern = toNonCapturing(r.str("pattern") ?: r.str("regex") ?: throw PluginException("Rule in \"$name\" needs a \"pattern\""))
            if (ci) pattern = "(?i:$pattern)"
            try { java.util.regex.Pattern.compile(pattern) } catch (e: Exception) {
                throw PluginException("Bad pattern in \"$name\": ${e.message?.lineSequence()?.first()}")
            }
            token to pattern
        }
        if (rules.isEmpty()) throw PluginException("Language \"$name\" has no rules")
        val exts = n.arr("extensions").mapNotNull { (it as? JsonNode.Str)?.value?.trimStart('.')?.lowercase() }
        val block = n.arr("blockComment").mapNotNull { (it as? JsonNode.Str)?.value }
        val symbols = n.arr("symbols").map { r ->
            val kindName = r.str("kind")?.uppercase() ?: "FUNCTION"
            val kind = SymbolKind.entries.firstOrNull { it.name == kindName }
                ?: throw PluginException("Unknown symbol kind \"$kindName\" in \"$name\" (use ${SymbolKind.entries.joinToString { it.name.lowercase() }})")
            val pattern = r.str("pattern") ?: throw PluginException("Symbol rule in \"$name\" needs a \"pattern\"")
            val rule = try { SymbolRule(kind, pattern) } catch (e: Exception) {
                throw PluginException("Bad symbol pattern in \"$name\": ${e.message?.lineSequence()?.first()}")
            }
            if (rule.pattern.matcher("").groupCount() < 1) throw PluginException("Symbol pattern in \"$name\" needs a capturing group for the name")
            rule
        }
        return Language(
            n.str("id") ?: "$pluginId.${slug(name)}", name, exts, rules,
            lineComment = n.str("lineComment")?.takeIf { it.isNotEmpty() },
            blockComment = if (block.size == 2 && block[0].isNotEmpty()) block[0] to block[1] else null,
            symbols = symbols,
        )
    }

    private fun command(n: JsonNode): PluginCommand {
        val title = n.str("title") ?: throw PluginException("Command needs a \"title\"")
        val steps: List<(String) -> String> = n.arr("steps").map { s ->
            s.str("action")?.let { a ->
                ACTIONS[a] ?: throw PluginException("Unknown action \"$a\" in \"$title\" (use one of ${ACTIONS.keys.joinToString()})")
            } ?: run {
                val find = s.str("find") ?: throw PluginException("Step in \"$title\" needs \"find\" or \"action\"")
                val replace = s.str("replace").orEmpty()
                val obj = s as JsonNode.Obj
                val isRegex = obj["regex"] == JsonNode.Bool(true)
                val opts = buildSet {
                    add(RegexOption.MULTILINE)
                    if (obj["matchCase"] == JsonNode.Bool(false)) add(RegexOption.IGNORE_CASE)
                }
                val re = try { Regex(if (isRegex) find else Regex.escape(find), opts) } catch (e: Exception) {
                    throw PluginException("Bad regex in \"$title\": ${e.message?.lineSequence()?.first()}")
                }
                val repl = if (isRegex) replace else Regex.escapeReplacement(replace);
                { text: String -> re.replace(text, repl) }
            }
        }
        if (steps.isEmpty()) throw PluginException("Command \"$title\" has no steps")
        return PluginCommand(title) { host -> host.transformSelectionOrAll { src -> steps.fold(src) { acc, f -> f(acc) } } }
    }

    private fun scheme(n: JsonNode): SchemeSpec {
        val o = n as? JsonNode.Obj ?: throw PluginException("Scheme must be an object")
        fun c(key: String) = o.str(key)?.let { parseHexColor(it) ?: throw PluginException("Bad color \"$it\" for $key") }
        val tokens = (o["tokens"] as? JsonNode.Obj)?.members?.associate { (k, v) ->
            val t = TOKENS[k.lowercase()] ?: throw PluginException("Unknown token \"$k\" in scheme")
            t to (parseHexColor((v as? JsonNode.Str)?.value) ?: throw PluginException("Bad color for $k"))
        }.orEmpty()
        return SchemeSpec(
            name = o.str("name") ?: throw PluginException("Scheme needs a \"name\""),
            background = c("background"), text = c("text"),
            gutterBackground = c("gutterBackground"), gutterText = c("gutterText"),
            gutterTextActive = c("gutterTextActive"), gutterDivider = c("gutterDivider"),
            currentLine = c("currentLine"), selection = c("selection"), cursor = c("cursor"),
            tokens = tokens,
        )
    }

    /** Rewrites `(…)` / `(?<name>…)` groups as `(?:…)` so user rules fit the combined highlighter regex. */
    fun toNonCapturing(regex: String): String {
        val sb = StringBuilder(regex.length + 8)
        var i = 0
        var inClass = false
        while (i < regex.length) {
            val c = regex[i]
            when {
                c == '\\' && i + 1 < regex.length -> { sb.append(c).append(regex[i + 1]); i += 2; continue }
                inClass -> { if (c == ']') inClass = false; sb.append(c) }
                c == '[' -> { inClass = true; sb.append(c) }
                c == '(' && regex.startsWith("(?<", i) && i + 3 < regex.length && regex[i + 3] != '=' && regex[i + 3] != '!' -> {
                    val close = regex.indexOf('>', i)
                    sb.append("(?:"); i = if (close < 0) i + 3 else close + 1; continue
                }
                c == '(' && (i + 1 >= regex.length || regex[i + 1] != '?') -> sb.append("(?:")
                else -> sb.append(c)
            }
            i++
        }
        return sb.toString()
    }

    private fun JsonNode.str(key: String): String? = ((this as? JsonNode.Obj)?.get(key) as? JsonNode.Str)?.value
    private fun JsonNode.arr(key: String): List<JsonNode> = ((this as? JsonNode.Obj)?.get(key) as? JsonNode.Arr)?.items.orEmpty()
}
