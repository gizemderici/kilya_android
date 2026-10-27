package app.kilya.domain.model

/** Form alanı hatası; metni arayüz katmanında (`strings.xml`). */
enum class FieldError { REQUIRED, INVALID_EMAIL, PASSWORD_TOO_SHORT, PASSWORD_TOO_LONG, INVALID_CODE }

/**
 * Kimlik formlarının doğrulaması; kurallar backend DTO'larıyla aynı (İş 3.2, 3.4).
 * Sunucu yine doğrular; burada amaç kullanıcıya hatayı istek göndermeden göstermek.
 */
object AuthValidation {
    const val PASSWORD_MIN = 8
    const val PASSWORD_MAX = 128
    const val RESET_CODE_LENGTH = 6

    /** Sade bir kontrol: `ad@alan.uzantı`. Kesin doğrulama sunucuda. */
    private val EMAIL = Regex("""^[^\s@]+@[^\s@]+\.[^\s@]{2,}$""")

    fun email(value: String): FieldError? = when {
        value.isBlank() -> FieldError.REQUIRED
        !EMAIL.matches(value.trim()) -> FieldError.INVALID_EMAIL
        else -> null
    }

    /** Yeni parola (kayıt, sıfırlama, hesap oluşturma). */
    fun newPassword(value: String): FieldError? = when {
        value.isEmpty() -> FieldError.REQUIRED
        value.length < PASSWORD_MIN -> FieldError.PASSWORD_TOO_SHORT
        value.length > PASSWORD_MAX -> FieldError.PASSWORD_TOO_LONG
        else -> null
    }

    /**
     * Girişte yalnızca boş olup olmadığına bakılır: uzunluk kuralı söylenirse
     * hatalı parolanın ipucu verilmiş olur (sunucu da hep aynı mesajı döner).
     */
    fun loginPassword(value: String): FieldError? = if (value.isEmpty()) FieldError.REQUIRED else null

    fun resetCode(value: String): FieldError? = when {
        value.isBlank() -> FieldError.REQUIRED
        !value.trim().matches(Regex("""\d{$RESET_CODE_LENGTH}""")) -> FieldError.INVALID_CODE
        else -> null
    }
}
