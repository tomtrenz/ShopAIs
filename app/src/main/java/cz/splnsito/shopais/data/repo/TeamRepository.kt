package cz.splnsito.shopais.data.repo

import cz.splnsito.shopais.data.local.AppDatabase
import cz.splnsito.shopais.data.local.MemberEntity
import cz.splnsito.shopais.data.local.TeamEntity
import cz.splnsito.shopais.data.sync.SyncEngine
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Operace s týmy vyžadují připojení – jdou přes serverové funkce (RPC), které hlídají role.
 * Čtení běží z místní databáze, takže seznam týmů je vidět i offline.
 */
class TeamRepository(
    private val supabase: SupabaseClient,
    private val db: AppDatabase,
    private val sync: SyncEngine,
) {
    fun observeTeams(): Flow<List<TeamEntity>> = db.teamDao().observeTeams()
    fun observeTeam(id: String): Flow<TeamEntity?> = db.teamDao().observeTeam(id)
    fun observeMembers(teamId: String): Flow<List<MemberEntity>> = db.teamDao().observeMembers(teamId)

    suspend fun createTeam(name: String): String {
        val id = rpc("create_team", buildJsonObject { put("p_name", name.trim()) }).trim('"')
        sync.refreshTeams()
        return id
    }

    suspend fun renameTeam(teamId: String, name: String) {
        supabase.from("teams").update(buildJsonObject { put("name", name.trim()) }) { filter { eq("id", teamId) } }
        sync.refreshTeams()
    }

    /** Vrátí kód pozvánky (platí 7 dní, max. 20 použití). */
    suspend fun createInvite(teamId: String): String =
        rpc("create_team_invite", buildJsonObject { put("p_team_id", teamId) }).trim('"')

    suspend fun joinWithCode(code: String): String {
        val teamId = rpc("join_team_with_code", buildJsonObject { put("p_code", code) }).trim('"')
        sync.syncNow()
        return teamId
    }

    suspend fun setRole(teamId: String, userId: String, role: String) {
        rpc("set_member_role", buildJsonObject { put("p_team_id", teamId); put("p_user_id", userId); put("p_role", role) })
        sync.refreshTeams()
    }

    suspend fun removeMember(teamId: String, userId: String) {
        rpc("remove_team_member", buildJsonObject { put("p_team_id", teamId); put("p_user_id", userId) })
        sync.refreshTeams()
    }

    suspend fun leaveTeam(teamId: String) {
        rpc("leave_team", buildJsonObject { put("p_team_id", teamId) })
        db.teamDao().purgeTeamData(teamId)
        sync.refreshTeams()
    }

    suspend fun deleteTeam(teamId: String) {
        rpc("delete_team", buildJsonObject { put("p_team_id", teamId) })
        db.teamDao().purgeTeamData(teamId)
        sync.refreshTeams()
    }

    private suspend fun rpc(name: String, params: kotlinx.serialization.json.JsonObject): String =
        supabase.postgrest.rpc(name, params).data
}
