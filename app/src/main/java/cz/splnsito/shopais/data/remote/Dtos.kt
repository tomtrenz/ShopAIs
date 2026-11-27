package cz.splnsito.shopais.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ProfileDto(
    val id: String,
    @SerialName("display_name") val displayName: String,
)

@Serializable
data class TeamDto(
    val id: String,
    val name: String,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class MemberProfileDto(@SerialName("display_name") val displayName: String? = null)

@Serializable
data class MemberDto(
    @SerialName("team_id") val teamId: String,
    @SerialName("user_id") val userId: String,
    val role: String,
    @SerialName("joined_at") val joinedAt: String,
    val profiles: MemberProfileDto? = null,
)

@Serializable
data class ListDto(
    val id: String,
    @SerialName("team_id") val teamId: String,
    val name: String,
    @SerialName("created_by") val createdBy: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
    @SerialName("deleted_at") val deletedAt: String? = null,
)

@Serializable
data class ItemDto(
    val id: String,
    @SerialName("list_id") val listId: String,
    @SerialName("team_id") val teamId: String,
    val name: String,
    val quantity: Double? = null,
    val unit: String? = null,
    val category: String? = null,
    val note: String? = null,
    @SerialName("is_bought") val isBought: Boolean = false,
    @SerialName("bought_by") val boughtBy: String? = null,
    @SerialName("bought_at") val boughtAt: String? = null,
    @SerialName("created_by") val createdBy: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
    @SerialName("deleted_at") val deletedAt: String? = null,
)
