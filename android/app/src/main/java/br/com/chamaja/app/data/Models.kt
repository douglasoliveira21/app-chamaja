package br.com.chamaja.app.data

import kotlinx.serialization.Serializable

@Serializable data class Items<T>(val items: List<T> = emptyList(), val hasMore: Boolean = false)
@Serializable data class Message0(val message: String = "", val error: String = "")
@Serializable data class Photo(val id: String, val url: String)
@Serializable data class Category(val id: Int, val name: String, val icon: String)

@Serializable data class User(
    val id: String, val role: String, val name: String, val email: String, val phone: String? = null,
    val avatarUrl: String? = null, val hasPassword: Boolean = true, val professional: ProData? = null,
) { val isPro get() = role == "professional" }

@Serializable data class ProData(
    val document: String? = null, val address: String = "", val city: String = "", val state: String = "",
    val lat: Double = 0.0, val lng: Double = 0.0, val description: String = "", val experience: String = "",
    val hours: String = "", val regions: String = "", val radiusKm: Int = 20, val available: Boolean = true,
    val approval: String = "pending", val rejectionReason: String? = null, val verified: Boolean = false,
    val ratingAvg: Double = 0.0, val ratingCount: Int = 0, val categoryIds: List<Int> = emptyList(),
    val portfolio: List<Photo> = emptyList(),
)

@Serializable data class Tokens(val accessToken: String, val refreshToken: String)
@Serializable data class AuthResult(val accessToken: String, val refreshToken: String, val user: User)

@Serializable data class Professional(
    val id: String, val name: String, val avatarUrl: String? = null, val city: String = "", val state: String = "",
    val available: Boolean = true, val verified: Boolean = false, val ratingAvg: Double = 0.0, val ratingCount: Int = 0,
    val lat: Double = 0.0, val lng: Double = 0.0, val categories: List<String>? = null, val minPriceCents: Int? = null,
    val distanceKm: Double? = null, val phone: String? = null, val description: String = "", val experience: String = "",
    val hours: String = "", val regions: String = "", val radiusKm: Int = 0, val portfolio: List<Photo> = emptyList(),
    val services: List<Service> = emptyList(), val reviews: List<Review> = emptyList(),
)
@Serializable data class Service(
    val id: String, val name: String, val description: String = "", val priceCents: Int? = null,
    val active: Boolean = true, val photos: List<Photo> = emptyList(),
)
@Serializable data class Review(
    val id: String, val rating: Int, val comment: String = "", val createdAt: String = "",
    val authorName: String = "", val authorAvatarUrl: String? = null, val photos: List<Photo> = emptyList(),
)
@Serializable data class Quote(
    val id: String, val amountCents: Int, val description: String = "", val duration: String = "", val status: String = "pending",
)
@Serializable data class ServiceRequest(
    val id: String, val status: String, val description: String, val address: String, val desiredDate: String? = null,
    val acknowledged: Boolean = false, val closeReason: String? = null, val createdAt: String = "", val updatedAt: String = "",
    val clientId: String, val professionalId: String, val categoryName: String? = null,
    val otherId: String, val otherName: String, val otherAvatarUrl: String? = null, val otherDeleted: Boolean = false,
    val otherPhone: String? = null, val quote: Quote? = null, val unreadMessages: Int = 0, val reviewed: Boolean = false,
    val photos: List<Photo> = emptyList(),
)
@Serializable data class ChatMessage(
    val id: Long, val requestId: String, val senderId: String, val body: String = "", val imageUrl: String? = null, val createdAt: String,
)
@Serializable data class AppNotification(
    val id: Long, val type: String, val title: String, val body: String, val requestId: String? = null,
    val read: Boolean = false, val createdAt: String,
)
@Serializable data class Count(val count: Int)
@Serializable data class Dashboard(
    val received: Int = 0, val awaitingQuote: Int = 0, val pendingQuotes: Int = 0, val hired: Int = 0, val completed: Int = 0,
    val profileViews: Int = 0, val ratingAvg: Double = 0.0, val ratingCount: Int = 0,
)

// ---- Corpos de requisição ----
@Serializable data class LoginBody(val email: String, val password: String)
@Serializable data class RegisterBody(val name: String, val email: String, val phone: String, val password: String, val acceptTerms: Boolean)
@Serializable data class NewService(val name: String, val priceCents: Int?)
@Serializable data class ProForm(
    val address: String, val city: String, val state: String, val lat: Double, val lng: Double, val description: String,
    val experience: String, val hours: String, val regions: String, val radiusKm: Int, val categoryIds: List<Int>,
)
@Serializable data class RegisterProBody(
    val name: String, val email: String, val phone: String, val password: String, val acceptTerms: Boolean, val document: String,
    val address: String, val city: String, val state: String, val lat: Double, val lng: Double, val description: String,
    val experience: String, val hours: String, val regions: String, val radiusKm: Int, val categoryIds: List<Int>, val services: List<NewService>,
)
@Serializable data class GoogleBody(val idToken: String, val acceptTerms: Boolean)
@Serializable data class RefreshBody(val refreshToken: String)
@Serializable data class EmailBody(val email: String)
@Serializable data class ResetBody(val email: String, val code: String, val password: String)
@Serializable data class AccountBody(val name: String, val phone: String)
@Serializable data class FileBody(val fileId: String)
@Serializable data class FilesBody(val fileIds: List<String>)
@Serializable data class PasswordBody(val currentPassword: String, val newPassword: String)
@Serializable data class DeleteBody(val password: String)
@Serializable data class DeviceBody(val token: String)
@Serializable data class AvailabilityBody(val available: Boolean)
@Serializable data class ServiceBody(val name: String, val description: String, val priceCents: Int?, val active: Boolean, val photoIds: List<String>)
@Serializable data class NewRequestBody(
    val professionalId: String, val categoryId: Int?, val description: String, val address: String, val desiredDate: String?, val photoIds: List<String>,
)
@Serializable data class QuoteBody(val amountCents: Int, val description: String, val duration: String)
@Serializable data class ActionBody(val action: String, val quoteId: String? = null, val reason: String = "")
@Serializable data class ReviewBody(val rating: Int, val comment: String, val photoIds: List<String>)
@Serializable data class MessageBody(val body: String, val fileId: String? = null)
@Serializable data class ReportBody(val userId: String, val reason: String, val details: String)
