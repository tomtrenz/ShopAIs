package cz.splnsito.shopais.ui.list

import cz.splnsito.shopais.domain.Units

/**
 * Rychlé zadání: „2 kg mouka“, „mléko 2 l“, „3x rohlík“, „rohlíky 10 ks“ → název + množství + jednotka.
 * Když text nevypadá jako množství, vrátí celý text jako název.
 */
object QuickAddParser {
    data class Parsed(val name: String, val quantity: Double?, val unit: String?)

    // Hovorové tvary z hlasového zadání: „2 kila“, „půl kila“, „15 deka“, „3 kusy“…
    private val spoken = mapOf(
        "kila" to "kg", "kilo" to "kg", "kil" to "kg", "kilogram" to "kg", "kilogramy" to "kg", "kilogramů" to "kg",
        "gram" to "g", "gramy" to "g", "gramů" to "g", "deka" to "dkg", "deko" to "dkg", "dekagramů" to "dkg",
        "litr" to "l", "litry" to "l", "litrů" to "l", "litru" to "l", "mililitrů" to "ml", "decilitry" to "dl", "deci" to "dl",
        "x" to "ks", "×" to "ks", "kus" to "ks", "kusy" to "ks", "kusů" to "ks",
        "balení" to "bal", "balíky" to "bal", "balík" to "bal", "krabice" to "bal", "krabic" to "bal",
    )
    private val unitCodes = Units.all.map { it.code } + spoken.keys
    private val num = """(\d+(?:[.,]\d+)?)"""
    private val unitRe = unitCodes.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
    private val prefix = Regex("""^$num\s*($unitRe)?\.?\s+(.+)$""", RegexOption.IGNORE_CASE)
    private val suffix = Regex("""^(.+?)\s+$num\s*($unitRe)?\.?$""", RegexOption.IGNORE_CASE)

    fun parse(input: String): Parsed {
        val text = input.trim().replace(Regex("\\s+"), " ")
            .replace(Regex("""(?<![\p{L}\p{N}])půl(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE), "0,5")
            .replace(Regex("""(?<![\p{L}\p{N}])jeden(?![\p{L}\p{N}])|(?<![\p{L}\p{N}])jedno(?![\p{L}\p{N}])|(?<![\p{L}\p{N}])jedna(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE), "1")
            .replace(Regex("""(?<![\p{L}\p{N}])dva(?![\p{L}\p{N}])|(?<![\p{L}\p{N}])dvě(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE), "2")
            .replace(Regex("""(?<![\p{L}\p{N}])tři(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE), "3")
            .replace(Regex("""(?<![\p{L}\p{N}])čtyři(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE), "4")
            .replace(Regex("""(?<![\p{L}\p{N}])pět(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE), "5")
            .replace(Regex("""(?<![\p{L}\p{N}])šest(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE), "6")
        prefix.matchEntire(text)?.let { m ->
            return Parsed(m.groupValues[3].trim(), m.groupValues[1].toQty(), normalizeUnit(m.groupValues[2]))
        }
        suffix.matchEntire(text)?.let { m ->
            return Parsed(m.groupValues[1].trim(), m.groupValues[2].toQty(), normalizeUnit(m.groupValues[3]))
        }
        return Parsed(text, null, null)
    }

    private fun String.toQty(): Double? = replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }

    private fun normalizeUnit(u: String): String? {
        val k = u.lowercase()
        return if (k.isEmpty()) null else spoken[k] ?: k
    }
}

fun formatQuantity(q: Double?, unit: String?): String {
    if (q == null) return Units.label(unit)
    val n = if (q % 1.0 == 0.0) q.toLong().toString() else q.toString().replace('.', ',')
    return if (unit.isNullOrBlank()) n else "$n ${Units.label(unit)}"
}
