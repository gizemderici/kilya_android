package app.kilya.data.remote

import app.kilya.api.model.UserResponseDto
import kotlinx.serialization.json.JsonObject
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.PATCH

/**
 * `PATCH /me` için elle yazılmış ikinci yol (Ek C #21). Üretilen [app.kilya.api.endpoint.MeApi]
 * `null` alanları göndermiyor (`ApiJson`, `explicitNulls = false`); backend ise `null`'u
 * "alanı temizle" sayıyor. Bir alan silinecekse gövde `JsonObject` olarak, açık `null`'la gider.
 */
interface ProfileClearApi {
    @PATCH("api/v1/me")
    suspend fun updateProfile(@Body body: JsonObject): Response<UserResponseDto>
}
