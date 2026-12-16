package app.kilya.ui.navigation

import app.kilya.domain.model.StartPoint
import kotlinx.serialization.Serializable

/** Uygulamadaki tüm ekranlar. Tip güvenli Navigation için her biri @Serializable. */
sealed interface Route {
    // Kimlik (Aşama 3)
    @Serializable data object Welcome : Route
    /** [upgrade]: anonim hesabı kalıcı yap (İş 3.7); aynı form, farklı istek. */
    @Serializable data class Register(val upgrade: Boolean = false) : Route
    /** [passwordChanged]: parola sıfırlandıktan sonra bilgi notu gösterilir. */
    @Serializable data class Login(val passwordChanged: Boolean = false) : Route
    @Serializable data class Forgot(val email: String = "") : Route
    @Serializable data class Reset(val email: String = "") : Route

    // Onboarding (Aşama 4–6)
    /** 05 Kayıt tamamlandı; [upgrade]: anonim hesap kalıcı yapıldı, veriler taşındı. */
    @Serializable data class RegistrationComplete(val upgrade: Boolean = false) : Route
    @Serializable data object Goals : Route
    /** Profilden hedef düzenleme: kaydedince profile döner. */
    @Serializable data object GoalsEdit : Route
    @Serializable data object Consent : Route
    /** İsteğe bağlı profil bilgileri (İş 4.3), atlanabilir. */
    @Serializable data object ProfileInfo : Route
    @Serializable data object DeviceConnect : Route
    @Serializable data object Permissions : Route
    /** [setup]: kurulumun parçası; bitince ana ekrana geçilir. Değilse geri dönülür. */
    @Serializable data class Calibration(val setup: Boolean = false) : Route
    /** Hareket aralığı (θmax, Ek C #40); [setup]: kurulumda kalibrasyondan sonra. */
    @Serializable data class ThetaMax(val setup: Boolean = false) : Route

    /** Kurulumun son adımı: arka planda çalışma ayarları (yalnızca eksikse). */
    @Serializable data object BackgroundSetup : Route

    // Alt menüdeki ana bölümler (Aşama 9–10)
    @Serializable data object Home : Route
    @Serializable data object Stats : Route
    @Serializable data object Profile : Route
}

fun StartPoint.toRoute(): Route = when (this) {
    StartPoint.Welcome -> Route.Welcome
    StartPoint.Goals -> Route.Goals
    StartPoint.Consent -> Route.Consent
    StartPoint.DeviceConnect -> Route.DeviceConnect
    StartPoint.Calibration -> Route.Calibration(setup = true)
    StartPoint.Home -> Route.Home
}
