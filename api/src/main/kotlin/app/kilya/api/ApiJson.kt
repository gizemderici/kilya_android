package app.kilya.api

import app.kilya.api.infrastructure.Serializer
import kotlinx.serialization.json.Json

/**
 * Backend'le konuşurken kullanılan JSON ayarı (elle yazıldı, üretilmez).
 *
 * Üreticinin ayarına ek olarak `explicitNulls = false`: değeri `null` olan
 * alanlar istekte **hiç yazılmaz**. Backend kısmi güncellemelerde (`PATCH /me`,
 * `PATCH /devices/:id`) gelmeyen alanı atlıyor ama `null` gelen alanı siliyor;
 * bu ayar olmadan yalnızca adı güncellemek boy/kilo/doğum yılını silerdi.
 * Bedeli: bir alanı bilerek boşaltmak bu istemciyle mümkün değil (Ek C #21).
 *
 * Yanıtları çözerken de gevşek: eksik nullable alan `null` sayılır, bilinmeyen
 * alanlar yok sayılır.
 */
val ApiJson: Json = Json(from = Serializer.kotlinxSerializationJson) {
    explicitNulls = false
}
