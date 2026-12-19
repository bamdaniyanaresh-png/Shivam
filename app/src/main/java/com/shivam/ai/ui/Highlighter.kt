package com.shivam.ai.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation

/** Lightweight regex highlighter (comments, strings, numbers, keywords). Not a parser: good enough for reading code. */
object Highlighter {
    private val COMMENT = Color(0xFF7A8594); private val STRING = Color(0xFF9CD67A)
    private val NUMBER = Color(0xFFFFB454); private val KEYWORD = Color(0xFFC792EA)

    private val HASH = setOf("py", "sh", "yml", "yaml", "properties", "toml", "cfg", "ini", "mcfunction")
    private val MARKUP = setOf("xml", "html", "htm")
    private val ALIASES = mapOf("kotlin" to "kt", "javascript" to "js", "typescript" to "ts", "python" to "py", "bash" to "sh",
        "shell" to "sh", "yaml" to "yml", "jsonc" to "json", "glsl" to "glsl")

    private val KEYWORDS = setOf("fun", "val", "var", "class", "object", "interface", "if", "else", "when", "for", "while", "return",
        "import", "package", "private", "public", "protected", "override", "new", "this", "null", "true", "false", "const", "let",
        "function", "def", "from", "as", "in", "is", "try", "catch", "finally", "throw", "throws", "extends", "implements", "static",
        "void", "int", "float", "double", "string", "boolean", "async", "await", "export", "default", "switch", "case", "break",
        "continue", "lambda", "None", "True", "False", "self", "uniform", "varying", "attribute", "vec2", "vec3", "vec4", "mat4",
        "sampler2D", "precision", "highp", "mediump", "lowp", "out", "struct", "enum", "data", "sealed", "suspend", "companion",
        "abstract", "final", "do", "yield", "with", "pass", "raise", "except", "elif", "not", "and", "or", "typeof", "undefined")

    private val SLASH_RE = Regex("(//[^\\n]*|/\\*[\\s\\S]*?\\*/)|(\"(?:\\\\.|[^\"\\\\\\n])*\"|'(?:\\\\.|[^'\\\\\\n])*')|\\b(\\d+(?:\\.\\d+)?)\\b|\\b([A-Za-z_][A-Za-z0-9_]*)\\b")
    private val HASH_RE = Regex("(#[^\\n]*)|(\"(?:\\\\.|[^\"\\\\\\n])*\"|'(?:\\\\.|[^'\\\\\\n])*')|\\b(\\d+(?:\\.\\d+)?)\\b|\\b([A-Za-z_][A-Za-z0-9_]*)\\b")
    private val MARKUP_RE = Regex("(<!--[\\s\\S]*?-->)|(\"[^\"\\n]*\"|'[^'\\n]*')|(\\b\\d+\\b)|(</?[A-Za-z_][\\w:.-]*)")

    fun normalize(lang: String): String { val l = lang.trim().lowercase(); return ALIASES[l] ?: l }

    fun highlight(text: String, lang: String): AnnotatedString {
        if (text.length > 60_000) return AnnotatedString(text)
        val l = normalize(lang)
        val markup = l in MARKUP
        val re = when { markup -> MARKUP_RE; l in HASH -> HASH_RE; else -> SLASH_RE }
        return buildAnnotatedString {
            append(text)
            for (m in re.findAll(text)) {
                val color = when {
                    m.groups[1] != null -> COMMENT
                    m.groups[2] != null -> STRING
                    markup && m.groups[3] != null -> NUMBER
                    markup && m.groups[4] != null -> KEYWORD
                    !markup && m.groups[3] != null -> NUMBER
                    !markup && m.groups[4] != null && m.groups[4]!!.value in KEYWORDS -> KEYWORD
                    else -> null
                } ?: continue
                addStyle(SpanStyle(color = color), m.range.first, m.range.last + 1)
            }
        }
    }
}

class HighlightTransformation(private val lang: String) : VisualTransformation {
    override fun filter(text: AnnotatedString) = TransformedText(Highlighter.highlight(text.text, lang), OffsetMapping.Identity)
}
