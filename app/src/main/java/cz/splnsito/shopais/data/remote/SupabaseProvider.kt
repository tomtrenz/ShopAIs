package cz.splnsito.shopais.data.remote

import cz.splnsito.shopais.BuildConfig
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.realtime.Realtime

object SupabaseProvider {
    /** false, pokud v local.properties chybí SUPABASE_URL / SUPABASE_PUBLISHABLE_KEY. */
    val isConfigured: Boolean =
        BuildConfig.SUPABASE_URL.startsWith("https://") && BuildConfig.SUPABASE_KEY.isNotBlank()

    /**
     * Klient používá jen veřejný (publishable/anon) klíč. Veškerá oprávnění vynucuje server
     * pomocí RLS a funkcí v supabase/migrations – aplikace nemá žádný privilegovaný klíč.
     */
    fun create(): SupabaseClient = createSupabaseClient(
        supabaseUrl = BuildConfig.SUPABASE_URL.ifBlank { "https://not-configured.invalid" },
        supabaseKey = BuildConfig.SUPABASE_KEY.ifBlank { "missing" },
    ) {
        install(Auth) {
            // Připraveno pro budoucí potvrzovací/obnovovací e-maily přes odkaz do aplikace.
            scheme = "shopais"
            host = "auth-callback"
        }
        install(Postgrest)
        install(Realtime)
    }
}
