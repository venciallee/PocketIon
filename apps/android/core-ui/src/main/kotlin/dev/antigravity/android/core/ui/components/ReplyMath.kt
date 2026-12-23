package dev.antigravity.android.core.ui.components

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.em

/*
 * A formula as readable text: symbols for their commands, raised and lowered parts. Compose has no layout for formulas, so
 * a fraction reads `a/b` and a matrix stays in one line.
 */

private const val SHIFTED_SCALE = 0.7f

private val MATH_SYMBOLS: Map<String, String> = mapOf(
    "sum" to "∑", "prod" to "∏", "int" to "∫", "infty" to "∞", "partial" to "∂", "nabla" to "∇",
    "alpha" to "α", "beta" to "β", "gamma" to "γ", "Gamma" to "Γ", "delta" to "δ", "Delta" to "Δ", "epsilon" to "ε",
    "varepsilon" to "ε", "zeta" to "ζ", "eta" to "η", "theta" to "θ", "Theta" to "Θ", "kappa" to "κ", "lambda" to "λ",
    "Lambda" to "Λ", "mu" to "μ", "nu" to "ν", "xi" to "ξ", "pi" to "π", "Pi" to "Π", "rho" to "ρ", "sigma" to "σ",
    "Sigma" to "Σ", "tau" to "τ", "phi" to "φ", "varphi" to "φ", "Phi" to "Φ", "chi" to "χ", "psi" to "ψ", "Psi" to "Ψ",
    "omega" to "ω", "Omega" to "Ω",
    "le" to "≤", "leq" to "≤", "ge" to "≥", "geq" to "≥", "ne" to "≠", "neq" to "≠", "approx" to "≈", "equiv" to "≡",
    "sim" to "∼", "propto" to "∝", "ll" to "≪", "gg" to "≫", "times" to "×", "cdot" to "·", "div" to "÷", "pm" to "±",
    "mp" to "∓", "ast" to "∗", "circ" to "∘", "cdots" to "⋯", "ldots" to "…", "dots" to "…",
    "rightarrow" to "→", "to" to "→", "leftarrow" to "←", "Rightarrow" to "⇒", "Leftarrow" to "⇐", "iff" to "⇔",
    "leftrightarrow" to "↔", "mapsto" to "↦", "sqrt" to "√", "in" to "∈", "notin" to "∉", "subset" to "⊂", "subseteq" to "⊆",
    "cup" to "∪", "cap" to "∩", "emptyset" to "∅", "forall" to "∀", "exists" to "∃", "neg" to "¬", "land" to "∧", "lor" to "∨",
    "lfloor" to "⌊", "rfloor" to "⌋", "lceil" to "⌈", "rceil" to "⌉", "langle" to "⟨", "rangle" to "⟩", "mid" to "|",
    "quad" to "  ", "qquad" to "    ", "left" to "", "right" to "", "displaystyle" to "", "limits" to "", "big" to "", "Big" to "",
)

/** Upright words inside a formula: their braces go, their content stays. */
private val MATH_WRAPPERS = setOf("text", "mathrm", "operatorname", "mathbf", "mathit", "mathsf", "mathbb", "mathcal", "textbf", "textit")

/** What stands between two things: it gets air on both sides, as TeX gives it. */
private const val MATH_OPERATORS = "=+-−<>≤≥≠≈≡∼∝≪≫×·÷±∓→←⇒⇐⇔↔↦∈∉⊂⊆∪∩∧∨"
private const val MATH_OPENERS = "([{⟨⌊⌈"

/** Goes over the source once. As in TeX, spaces in the source mean nothing except between words. */
internal fun replyMath(latex: String): AnnotatedString {
    val source = latex.trim()
    val out = AnnotatedString.Builder()
    var i = 0
    var last = ' '
    var isAtStart = true
    var isAfterOperator = false
    var isUpright = false

    fun put(text: String) {
        if (text.isEmpty()) return
        out.append(text)
        last = text.last()
        isAtStart = false
        isAfterOperator = false
    }

    fun putOperator(symbol: String, level: Int) {
        val sign = if (symbol == "-") "−" else symbol
        // A sign in front of a number, or in a raised part, stays close.
        if (level > 0 || isAtStart || isAfterOperator || last in MATH_OPENERS) {
            put(sign)
        } else {
            put(if (last == ' ') "$sign " else " $sign ")
            isAfterOperator = true
        }
    }

    fun groupEnd(open: Int): Int {
        var depth = 0
        var at = open
        while (at < source.length) {
            when (source[at]) {
                '\\' -> at += 1
                '{' -> depth += 1
                '}' -> {
                    depth -= 1
                    if (depth == 0) return at
                }
            }
            at += 1
        }
        return source.length
    }

    fun read(until: Int, level: Int) {
        while (i < until) {
            val ch = source[i]
            when {
                ch == '\\' && i + 1 < until && source[i + 1].isLetter() -> {
                    var end = i + 1
                    while (end < until && source[end].isLetter()) end += 1
                    val name = source.substring(i + 1, end)
                    i = end
                    val isGroupNext = i < until && source[i] == '{'
                    when {
                        name in MATH_WRAPPERS && isGroupNext -> {
                            val close = minOf(groupEnd(i), until)
                            i += 1
                            val index = out.pushStyle(SpanStyle(fontStyle = FontStyle.Normal))
                            val wasUpright = isUpright
                            isUpright = true
                            read(close, level)
                            isUpright = wasUpright
                            out.pop(index)
                            i = minOf(close + 1, until)
                        }

                        (name == "frac" || name == "dfrac" || name == "tfrac" || name == "sqrt") && isGroupNext -> {
                            if (name == "sqrt") put("√")
                            repeat(if (name == "sqrt") 1 else 2) { part ->
                                while (i < until && source[i].isWhitespace()) i += 1
                                if (i < until && source[i] == '{') {
                                    val close = minOf(groupEnd(i), until)
                                    if (part == 1) put("/")
                                    val isLong = (i + 1 until close).any { source[it] in "+-=" } ||
                                        source.indexOf("\\cdot", i).let { it in i until close } ||
                                        source.indexOf("\\times", i).let { it in i until close }
                                    i += 1
                                    if (isLong) put("(")
                                    read(close, level)
                                    if (isLong) put(")")
                                    i = minOf(close + 1, until)
                                }
                            }
                        }

                        else -> {
                            val symbol = MATH_SYMBOLS[name]
                            when {
                                symbol == null -> {
                                    // `\sin x`: the name of a function and what it is taken of are two words.
                                    put(name)
                                    while (i < until && source[i].isWhitespace()) i += 1
                                    if (i < until && source[i].isLetterOrDigit()) put(" ")
                                }
                                symbol.length == 1 && symbol in MATH_OPERATORS -> putOperator(symbol, level)
                                else -> put(symbol)
                            }
                        }
                    }
                }

                ch == '\\' && i + 1 < until -> {
                    put(if (source[i + 1] in ",;:! \\") " " else source[i + 1].toString())
                    i += 2
                }

                (ch == '_' || ch == '^') && i + 1 < until && level < 3 -> {
                    i += 1
                    val index = out.pushStyle(
                        SpanStyle(
                            baselineShift = if (ch == '_') LOWERED else RAISED,
                            fontSize = SHIFTED_SCALE.em,
                        ),
                    )
                    if (source[i] == '{') {
                        val close = minOf(groupEnd(i), until)
                        i += 1
                        read(close, level + 1)
                        i = minOf(close + 1, until)
                    } else if (source[i] == '\\') {
                        var end = i + 1
                        while (end < until && source[end].isLetter()) end += 1
                        read(maxOf(end, i + 1), level + 1)
                    } else {
                        put(source[i].toString())
                        i += 1
                    }
                    out.pop(index)
                }

                ch == '{' || ch == '}' -> i += 1

                isUpright -> {
                    put(ch.toString())
                    i += 1
                }

                ch.isWhitespace() -> {
                    val before = i
                    while (i < until && source[i].isWhitespace()) i += 1
                    val isBetweenWords = before > 1 && i + 1 < until && source[before - 1].isLetter() && source[i].isLetter() &&
                        (source[before - 2].isLetter() || source[i + 1].isLetter())
                    // `\Delta t` is one thing; only what is written out as words keeps its space.
                    if (isBetweenWords && last == source[before - 1]) put(" ")
                }

                ch in MATH_OPERATORS -> {
                    putOperator(ch.toString(), level)
                    i += 1
                }

                ch == ',' && level == 0 && !(i + 1 < until && source[i + 1].isDigit() && last.isDigit()) -> {
                    put(", ")
                    isAfterOperator = true
                    i += 1
                }

                else -> {
                    put(if (ch == '\'') "′" else ch.toString())
                    i += 1
                }
            }
        }
    }
    read(source.length, 0)
    return out.toAnnotatedString()
}
