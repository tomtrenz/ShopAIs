package cz.splnsito.shopais.domain

/** Pracovní název na jednom místě – při přejmenování změňte i app_name ve strings.xml. */
object AppInfo {
    const val NAME = "ShopAIs"
    const val INVITE_SCHEME = "shopais"
    const val PRIVACY_URL = "https://tomtrenz.github.io/ShopAIs/privacy/"
}

/**
 * Jednotky. Kódy odpovídají tabulce public.units na serveru.
 * [dimension] určuje, co lze mezi sebou převádět; [toBase] je násobek základní jednotky
 * (ks pro počet, g pro hmotnost, ml pro objem). „bal“ (balení) se na hmotnost/objem
 * převádí až přes velikost balení konkrétního výrobku (budoucí katalog).
 */
enum class Dimension { COUNT, PACKAGE, MASS, VOLUME }

data class UnitDef(val code: String, val label: String, val dimension: Dimension, val toBase: Double)

object Units {
    val all = listOf(
        UnitDef("ks", "ks", Dimension.COUNT, 1.0),
        UnitDef("bal", "bal.", Dimension.PACKAGE, 1.0),
        UnitDef("g", "g", Dimension.MASS, 1.0),
        UnitDef("dkg", "dkg", Dimension.MASS, 10.0),
        UnitDef("kg", "kg", Dimension.MASS, 1000.0),
        UnitDef("ml", "ml", Dimension.VOLUME, 1.0),
        UnitDef("dl", "dl", Dimension.VOLUME, 100.0),
        UnitDef("l", "l", Dimension.VOLUME, 1000.0),
    )
    private val byCode = all.associateBy { it.code }
    fun label(code: String?): String = code?.let { byCode[it]?.label ?: it } ?: ""

    /** Převod v rámci stejné dimenze, jinak null (např. ks -> g bez znalosti výrobku). */
    fun convert(value: Double, from: String, to: String): Double? {
        val a = byCode[from] ?: return null
        val b = byCode[to] ?: return null
        if (a.dimension != b.dimension) return null
        return value * a.toBase / b.toBase
    }
}

data class CategoryDef(val code: String, val label: String, val emoji: String)

/** Kategorie odpovídají tabulce public.categories; pořadí = pořadí v obchodě. */
object Categories {
    val all = listOf(
        CategoryDef("produce", "Ovoce a zelenina", "🥕"),
        CategoryDef("bakery", "Pečivo", "🥖"),
        CategoryDef("dairy", "Mléčné a vejce", "🧀"),
        CategoryDef("meat", "Maso a ryby", "🥩"),
        CategoryDef("frozen", "Mražené", "🧊"),
        CategoryDef("pantry", "Trvanlivé", "🥫"),
        CategoryDef("drinks", "Nápoje", "🧃"),
        CategoryDef("sweets", "Sladkosti a snacky", "🍫"),
        CategoryDef("household", "Drogerie a domácnost", "🧴"),
        CategoryDef("other", "Ostatní", "🛒"),
    )
    private val byCode = all.associateBy { it.code }
    fun get(code: String?): CategoryDef = byCode[code] ?: byCode.getValue("other")
    fun order(code: String?): Int = all.indexOfFirst { it.code == (code ?: "other") }.let { if (it < 0) all.size else it }
}

enum class TeamRole(val code: String, val label: String) {
    ADMIN("admin", "Správce"), MEMBER("member", "Člen");
    companion object { fun of(code: String?) = entries.firstOrNull { it.code == code } ?: MEMBER }
}
