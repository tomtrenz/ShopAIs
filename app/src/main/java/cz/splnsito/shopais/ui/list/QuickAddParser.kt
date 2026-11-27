package cz.splnsito.shopais.ui.list

import cz.splnsito.shopais.domain.Units

/**
 * Rychlé zadání: „2 kg mouka“, „mléko 2 l“, „3x rohlík“, „rohlíky 10 ks“ → název + množství + jednotka.
 * Když text nevypadá jako množství, vrátí celý text jako název.
 */
object QuickAddParser {
    data class Parsed(val name: String, val quantity: Double?, val unit: String?)

    private val unitCodes = Units.all.map { it.code } + listOf("x", "×", "kus", "kusy", "kusů", "balení", "litr", "litry")
    private val num = """(\d+(?:[.,]\d+)?)"""
    private val unitRe = unitCodes.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
    private val prefix = Regex("""^$num\s*($unitRe)?\.?\s+(.+)$""", RegexOption.IGNORE_CASE)
    private val suffix = Regex("""^(.+?)\s+$num\s*($unitRe)?\.?$""", RegexOption.IGNORE_CASE)

    fun parse(input: String): Parsed {
        val text = input.trim().replace(Regex("\\s+"), " ")
        prefix.matchEntire(text)?.let { m ->
            return Parsed(m.groupValues[3].trim(), m.groupValues[1].toQty(), normalizeUnit(m.groupValues[2]))
        }
        suffix.matchEntire(text)?.let { m ->
            return Parsed(m.groupValues[1].trim(), m.groupValues[2].toQty(), normalizeUnit(m.groupValues[3]))
        }
        return Parsed(text, null, null)
    }

    private fun String.toQty(): Double? = replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }

    private fun normalizeUnit(u: String): String? = when (u.lowercase()) {
        "" -> null
        "x", "×", "kus", "kusy", "kusů" -> "ks"
        "balení" -> "bal"
        "litr", "litry" -> "l"
        else -> u.lowercase()
    }
}

fun formatQuantity(q: Double?, unit: String?): String {
    if (q == null) return Units.label(unit)
    val n = if (q % 1.0 == 0.0) q.toLong().toString() else q.toString().replace('.', ',')
    return if (unit.isNullOrBlank()) n else "$n ${Units.label(unit)}"
}
