package dev.ilgax.venus.protocol

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * How Events texts and conditions are worked out. The server's real runs and the client's dry run both
 * use this, so they can't disagree. Random numbers are passed in by the caller.
 */
object EventValues {
    private const val NAME_PATTERN = "[a-z][a-z0-9_]*(?:\\.[a-z][a-z0-9_]*)?"
    private const val MAX_TOKENS = 64

    private val BRACES = Regex("\\{([^{}]*)\\}")
    private val NAME = Regex(NAME_PATTERN)
    private val TOKEN = token("[.,]")

    /** [TOKEN] where a comma separates arguments rather than marking decimals. */
    private val WHOLE_COMMA_TOKEN = token("\\.")

    /** Functions by name, with how many arguments each takes. */
    private val FUNCTIONS = mapOf("random" to 2, "round" to 1, "floor" to 1, "ceil" to 1, "abs" to 1, "min" to 2, "max" to 2)

    private fun token(decimal: String) = Regex("\\s*(?:(\\d+(?:$decimal\\d+)?)|($NAME_PATTERN)|([-+*/%(),]))")

    /**
     * [text] with each `{name}` that [lookup] knows replaced, and each `{…}` holding maths replaced by its
     * result; the rest is left as typed. [random] gives a whole number from its first to its second argument,
     * both included.
     */
    fun fill(
        text: String,
        lookup: (String) -> String?,
        random: (Int, Int) -> Int,
    ): String =
        BRACES.replace(text) { match ->
            val inside = match.groupValues[1]
            if (NAME.matches(inside)) {
                lookup(inside) ?: match.value
            } else {
                val expression = parse(inside)
                if (expression == null) match.value else formatNumber(finite(expression(Scope(lookup, random))))
            }
        }

    /** Whether [text] has a `{…}` that is worked out as maths rather than a plain name or left as typed. */
    fun hasExpression(text: String): Boolean =
        BRACES.findAll(text).any { !NAME.matches(it.groupValues[1]) && parse(it.groupValues[1]) != null }

    /** A number as a variable holds it: whole numbers without ".0". */
    fun formatNumber(value: Double): String = if (value % 1.0 == 0.0 && abs(value) < 1e15) value.toLong().toString() else value.toString()

    /** Numbers compare as numbers when both sides are numbers; anything else compares as text, ignoring case. */
    fun compare(
        left: String,
        op: String,
        right: String,
    ): Boolean {
        val a = left.replace(',', '.').toDoubleOrNull()
        val b = right.replace(',', '.').toDoubleOrNull()
        val order =
            if (a != null && b != null) {
                a.compareTo(b)
            } else {
                left.compareTo(right, ignoreCase = true)
            }
        return when (op) {
            "=" -> order == 0
            "!=" -> order != 0
            ">" -> order > 0
            "<" -> order < 0
            ">=" -> order >= 0
            "<=" -> order <= 0
            "contains" -> left.contains(right, ignoreCase = true)
            else -> false
        }
    }

    /**
     * Whether [condition] and its [EventCondition.more] tests hold, with their sides filled in by [fill].
     * [isOperator] answers "is this player an operator"; [random] gives a number from 0 (inclusive) to 100
     * (exclusive).
     */
    fun holds(
        condition: EventCondition,
        fill: (String) -> String,
        isOperator: (String) -> Boolean,
        random: () -> Double,
    ): Boolean {
        val test = { it: EventCondition ->
            val result =
                when (it.kind) {
                    EVENT_CONDITION_COMPARE -> compare(fill(it.left).trim(), it.op, fill(it.right).trim())
                    EVENT_CONDITION_OP -> fill(it.left).trim().let { name -> name.isNotEmpty() && isOperator(name) }
                    EVENT_CONDITION_CHANCE -> random() < (it.right.trim().toDoubleOrNull() ?: 0.0)
                    else -> false
                }
            result != it.not
        }
        val tests = listOf(condition) + condition.more
        return if (condition.join == EVENT_JOIN_OR) tests.any(test) else tests.all(test)
    }

    private class Scope(
        val lookup: (String) -> String?,
        val random: (Int, Int) -> Int,
    )

    private fun interface Expression {
        operator fun invoke(scope: Scope): Double
    }

    private fun finite(value: Double): Double = if (value.isFinite()) value else 0.0

    /** Halves round up, as in Scratch. */
    private fun roundHalfUp(value: Double): Double = floor(value + 0.5)

    /** [source] as an expression, or null when it isn't one. */
    private fun parse(source: String): Expression? {
        val text = source.trimEnd()
        val tokens = mutableListOf<MatchResult>()
        // For each open parenthesis, whether it holds several arguments: there `1,5` is two of them, while
        // elsewhere it is one and a half.
        val separating = ArrayDeque<Boolean>()
        var at = 0
        while (at < text.length) {
            val pattern = if (separating.lastOrNull() == true) WHOLE_COMMA_TOKEN else TOKEN
            val token = pattern.matchAt(text, at) ?: return null
            when (token.groupValues[3]) {
                "(" -> separating.addLast((FUNCTIONS[tokens.lastOrNull()?.groupValues?.get(2)] ?: 0) > 1)
                ")" -> separating.removeLastOrNull()
            }
            tokens += token
            if (tokens.size > MAX_TOKENS) return null
            at = token.range.last + 1
        }
        return Parser(tokens).whole()
    }

    private class Parser(
        private val tokens: List<MatchResult>,
    ) {
        private var next = 0

        fun whole(): Expression? = expr()?.takeIf { next == tokens.size }

        private fun symbol(): String =
            tokens
                .getOrNull(next)
                ?.groupValues
                ?.get(3)
                .orEmpty()

        private fun take(symbol: String): Boolean {
            if (symbol() != symbol) return false
            next++
            return true
        }

        private fun expr(): Expression? {
            var left = term() ?: return null
            while (symbol() == "+" || symbol() == "-") {
                val minus = symbol() == "-"
                next++
                val a = left
                val b = term() ?: return null
                left = Expression { if (minus) a(it) - b(it) else a(it) + b(it) }
            }
            return left
        }

        private fun term(): Expression? {
            var left = unary() ?: return null
            while (symbol() == "*" || symbol() == "/" || symbol() == "%") {
                val op = symbol()
                next++
                val a = left
                val b = unary() ?: return null
                left =
                    Expression {
                        val x = a(it)
                        val y = b(it)
                        when {
                            op == "*" -> x * y
                            y == 0.0 -> 0.0
                            op == "/" -> x / y
                            else -> x % y
                        }
                    }
            }
            return left
        }

        private fun unary(): Expression? {
            if (!take("-")) return atom()
            val value = unary() ?: return null
            return Expression { -value(it) }
        }

        private fun atom(): Expression? {
            if (take("(")) return expr()?.takeIf { take(")") }
            val token = tokens.getOrNull(next) ?: return null
            val number = token.groupValues[1]
            val name = token.groupValues[2]
            next++
            if (number.isNotEmpty()) {
                val value = number.replace(',', '.').toDouble()
                return Expression { value }
            }
            if (name.isEmpty()) return null
            if (take("(")) return call(name)
            return Expression { scope ->
                finite(
                    scope
                        .lookup(name)
                        ?.trim()
                        ?.replace(',', '.')
                        ?.toDoubleOrNull() ?: 0.0,
                )
            }
        }

        private fun call(name: String): Expression? {
            val arity = FUNCTIONS[name] ?: return null
            val arguments = mutableListOf<Expression>()
            do {
                arguments += expr() ?: return null
            } while (take(","))
            if (!take(")") || arguments.size != arity) return null
            return function(name, arguments)
        }

        private fun function(
            name: String,
            arguments: List<Expression>,
        ): Expression {
            val a = arguments.first()
            val b = arguments.last()
            return when (name) {
                "random" ->
                    Expression {
                        val x = roundHalfUp(finite(a(it))).toInt()
                        val y = roundHalfUp(finite(b(it))).toInt()
                        it.random(min(x, y), max(x, y)).toDouble()
                    }
                "round" -> Expression { roundHalfUp(a(it)) }
                "floor" -> Expression { floor(a(it)) }
                "ceil" -> Expression { ceil(a(it)) }
                "abs" -> Expression { abs(a(it)) }
                "min" -> Expression { min(a(it), b(it)) }
                else -> Expression { max(a(it), b(it)) }
            }
        }
    }
}
