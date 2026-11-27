package cz.splnsito.shopais.external

import cz.splnsito.shopais.ui.list.QuickAddParser
import java.text.Normalizer

/**
 * Rozumí pokynům typu
 *   „přidej do nákupu brambory v množství 2 kg a mléko“,
 *   „do seznamu Grilovačka 6 klobás, hořčice“,
 *   nebo prostému seznamu po řádcích (sdílený text).
 * Vrací název cílového seznamu (pokud v textu byl a odpovídá existujícímu) a položky.
 */
object CommandParser {
    data class Command(val listName: String?, val items: List<QuickAddParser.Parsed>)

    private val leadingVerbs = Regex(
        """^(?:prosím\s+)?(?:přidej|přidat|připiš|dej|napiš|zapiš|kup|koupit|add)(?:\s+(?:mi|prosím))*\s+""",
        RegexOption.IGNORE_CASE,
    )
    private val genericTarget = Regex(
        """(?<![\p{L}\p{N}])(?:do|na)\s+(?:(?:nákupního\s+)?seznamu|nákupu|nákup|listu|košíku)(?![\p{L}\p{N}])""",
        RegexOption.IGNORE_CASE,
    )
    private val fillers = Regex("""(?<![\p{L}\p{N}])(?:v\s+)?množství(?![\p{L}\p{N}])|(?<![\p{L}\p{N}])v\s+počtu(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE)
    private val separators = Regex("""\s*(?:[,;\n]|\s+a\s+|\s+a\s+taky\s+|\s+plus\s+)\s*""", RegexOption.IGNORE_CASE)

    fun parse(text: String, existingLists: List<String>): Command {
        var t = text.trim().replace(Regex("[ \\t]+"), " ")
        // Řádky odrážkových seznamů („- mléko“, „• chleba“) a zaškrtávátka
        t = t.lines().joinToString("\n") { it.trim().removePrefix("-").removePrefix("•").removePrefix("*").removePrefix("[ ]").trim() }
        t = t.replace(leadingVerbs, "")

        // Konkrétní seznam: „do seznamu Grilovačka“, „do Grilovačka“, „na Grilovačku“
        var listName: String? = null
        val tn = fold(t)
        for (name in existingLists.sortedByDescending { it.length }) {
            // Tolerance skloňování: u každého slova se odřízne koncová samohláska („grilovačka“ ~ „grilovačku“).
            val n = fold(name).split(Regex("\\s+")).joinToString("\\s+") { w ->
                val stem = if (w.length > 3 && w.last() in "aeiouy") w.dropLast(1) else w
                Regex.escape(stem) + "[\\p{L}\\p{N}]{0,3}"
            }
            val re = Regex("""(?<![\p{L}\p{N}])(?:do|na)\s+(?:(?:nakupniho\s+)?seznamu\s+)?$n(?![\p{L}\p{N}])""")
            val m = re.find(tn) ?: continue
            listName = name
            t = (t.substring(0, m.range.first) + " " + t.substring(m.range.last + 1)).trim()
            break
        }
        t = t.replace(genericTarget, " ").replace(fillers, " ").replace(Regex("[ \\t]+"), " ").trim()
        t = t.trim(',', ';', '.', ' ')

        val items = t.split(separators)
            .map { it.trim().trim('.', ',', ' ') }
            .filter { it.isNotBlank() }
            .map { QuickAddParser.parse(it) }
            .filter { it.name.isNotBlank() }
        return Command(listName, items)
    }

    /** Malá písmena bez diakritiky – pro porovnávání názvů seznamů. */
    fun fold(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
}
