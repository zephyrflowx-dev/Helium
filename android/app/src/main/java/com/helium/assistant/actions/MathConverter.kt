package com.helium.assistant.actions

import java.util.Locale
import kotlin.math.pow
import kotlin.math.sqrt

object MathConverter {

    fun evaluate(raw: String): Result<String> {
        val expr = raw.trim()
        if (expr.isEmpty()) return Result.failure(IllegalArgumentException("Empty expression"))

        // 1. Check unit conversions first (e.g., "100 km to miles", "72 F to C", "5 ft 10 in to cm")
        tryConvert(expr)?.let { return Result.success(it) }

        // 2. Pure math expression
        return try {
            val normalized = expr
                .replace("×", "*")
                .replace("÷", "/")
                .replace(",", "")
                .replace(Regex("(?i)sqrt\\(([^)]+)\\)")) { m ->
                    val inner = evalMath(m.groupValues[1])
                    sqrt(inner).toString()
                }
            val value = evalMath(normalized)
            Result.success(formatNumber(value))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun tryConvert(expr: String): String? {
        // Special case: X ft Y in to cm
        val ftIn = Regex("""(?i)^\s*(\d+(?:\.\d+)?)\s*(?:ft|feet|foot|')\s*(\d+(?:\.\d+)?)\s*(?:in|inch|inches|")?\s*(?:to|in)\s*(cm|centimeters?)\s*$""")
            .find(expr)
        if (ftIn != null) {
            val ft = ftIn.groupValues[1].toDouble()
            val inches = ftIn.groupValues[2].toDouble()
            val cm = (ft * 12.0 + inches) * 2.54
            return "${formatNumber(cm)} cm"
        }

        val match = Regex("""(?i)^\s*(-?\d+(?:\.\d+)?)\s*([a-zA-Z°]+)\s*(?:to|in)\s*([a-zA-Z°]+)\s*$""")
            .find(expr) ?: return null

        val value = match.groupValues[1].toDouble()
        val from = normalizeUnit(match.groupValues[2])
        val to = normalizeUnit(match.groupValues[3])

        val converted: Double? = when (from to to) {
            "km" to "mi" -> value * 0.621371
            "mi" to "km" -> value * 1.60934
            "m" to "mi" -> value / 1609.344
            "mi" to "m" -> value * 1609.344
            "m" to "ft" -> value * 3.28084
            "ft" to "m" -> value / 3.28084
            "cm" to "in" -> value / 2.54
            "in" to "cm" -> value * 2.54
            "ft" to "cm" -> value * 30.48
            "cm" to "ft" -> value / 30.48
            "kg" to "lb" -> value * 2.20462
            "lb" to "kg" -> value / 2.20462
            "g" to "oz" -> value / 28.3495
            "oz" to "g" -> value * 28.3495
            "c" to "f" -> value * 9.0 / 5.0 + 32.0
            "f" to "c" -> (value - 32.0) * 5.0 / 9.0
            "cup" to "oz" -> value * 8.0
            "oz" to "cup" -> value / 8.0
            "l" to "gal" -> value * 0.264172
            "gal" to "l" -> value * 3.78541
            "ml" to "oz" -> value * 0.033814
            "oz" to "ml" -> value / 0.033814
            else -> null
        }

        return converted?.let { "${formatNumber(it)} $to" }
    }

    private fun normalizeUnit(u: String): String = when (u.lowercase(Locale.US).replace("°", "")) {
        "km", "kilometer", "kilometers", "kilometre", "kilometres" -> "km"
        "mi", "mile", "miles" -> "mi"
        "m", "meter", "meters", "metre", "metres" -> "m"
        "cm", "centimeter", "centimeters" -> "cm"
        "in", "inch", "inches" -> "in"
        "ft", "foot", "feet" -> "ft"
        "kg", "kilo", "kilos", "kilogram", "kilograms" -> "kg"
        "lb", "lbs", "pound", "pounds" -> "lb"
        "g", "gram", "grams" -> "g"
        "oz", "ounce", "ounces" -> "oz"
        "c", "celsius" -> "c"
        "f", "fahrenheit" -> "f"
        "cup", "cups" -> "cup"
        "l", "liter", "liters", "litre", "litres" -> "l"
        "gal", "gallon", "gallons" -> "gal"
        "ml", "milliliter", "milliliters" -> "ml"
        else -> u.lowercase(Locale.US)
    }

    private fun formatNumber(d: Double): String {
        val rounded = kotlin.math.round(d * 10000.0) / 10000.0
        return if (rounded == rounded.toLong().toDouble()) {
            rounded.toLong().toString()
        } else {
            String.format(Locale.US, "%.2f", rounded).trimEnd('0').trimEnd('.')
        }
    }

    // Recursive-descent math parser (+ - * / % ^ and parentheses)
    private fun evalMath(s: String): Double {
        return object {
            var pos = -1
            var ch = 0

            fun nextChar() {
                ch = if (++pos < s.length) s[pos].code else -1
            }

            fun eat(charToEat: Int): Boolean {
                while (ch == ' '.code) nextChar()
                if (ch == charToEat) {
                    nextChar()
                    return true
                }
                return false
            }

            fun parse(): Double {
                nextChar()
                val x = parseExpression()
                if (pos < s.length) throw IllegalArgumentException("Unexpected: ${ch.toChar()}")
                return x
            }

            fun parseExpression(): Double {
                var x = parseTerm()
                while (true) {
                    when {
                        eat('+'.code) -> x += parseTerm()
                        eat('-'.code) -> x -= parseTerm()
                        else -> return x
                    }
                }
            }

            fun parseTerm(): Double {
                var x = parsePower()
                while (true) {
                    when {
                        eat('*'.code) -> x *= parsePower()
                        eat('/'.code) -> x /= parsePower()
                        eat('%'.code) -> x %= parsePower()
                        else -> return x
                    }
                }
            }

            fun parsePower(): Double {
                var x = parseFactor()
                while (eat('^'.code)) {
                    x = x.pow(parseFactor())
                }
                return x
            }

            fun parseFactor(): Double {
                if (eat('+'.code)) return parseFactor()
                if (eat('-'.code)) return -parseFactor()
                val x: Double
                val startPos = pos
                if (eat('('.code)) {
                    x = parseExpression()
                    if (!eat(')'.code)) throw IllegalArgumentException("Missing ')'")
                } else if ((ch in '0'.code..'9'.code) || ch == '.'.code) {
                    while ((ch in '0'.code..'9'.code) || ch == '.'.code) nextChar()
                    x = s.substring(startPos, pos).toDouble()
                } else {
                    throw IllegalArgumentException("Unexpected character: ${ch.toChar()}")
                }
                return x
            }
        }.parse()
    }
}
