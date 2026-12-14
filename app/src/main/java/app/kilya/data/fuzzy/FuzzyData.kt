package app.kilya.data.fuzzy

import android.content.Context
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import app.kilya.data.local.prefsDataStore
import app.kilya.domain.fuzzy.FuzzyModel
import app.kilya.domain.fuzzy.FuzzyPipeline
import app.kilya.domain.fuzzy.ThetaMax
import app.kilya.domain.model.AppResult
import app.kilya.domain.repository.UserRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/*
 * Fuzzy modelin telefondaki verisi (Ek C #40): kişiye özel θmax'ın yerel kopyası
 * ve izlemeye verilen hazır boru hattı.
 */

/** θmax'ın yerel kopyası: izleme çevrimdışı da başlayabilsin. Tam değilse `null`. */
interface ThetaMaxStore {
    val thetaMax: Flow<ThetaMax?>
    suspend fun save(value: ThetaMax?)
}

@Singleton
class DataStoreThetaMaxStore @Inject constructor(@ApplicationContext context: Context) : ThetaMaxStore {
    private val store = context.prefsDataStore
    private val forward = doublePreferencesKey("theta_max_forward")
    private val backward = doublePreferencesKey("theta_max_backward")
    private val right = doublePreferencesKey("theta_max_right")
    private val left = doublePreferencesKey("theta_max_left")

    override val thetaMax: Flow<ThetaMax?> = store.data.map {
        ThetaMax(it[forward], it[backward], it[right], it[left]).takeIf { t -> t.complete }
    }

    override suspend fun save(value: ThetaMax?) {
        store.edit {
            val complete = value?.takeIf { v -> v.complete }
            if (complete == null) {
                listOf(forward, backward, right, left).forEach { k -> it.remove(k) }
            } else {
                it[forward] = complete.forward!!
                it[backward] = complete.backward!!
                it[right] = complete.right!!
                it[left] = complete.left!!
            }
        }
    }
}

/** Sunucudaki θmax (`/me/theta-max`) ile yerel kopyayı birlikte yönetir. */
@Singleton
class ThetaMaxRepository @Inject constructor(
    private val users: UserRepository,
    private val store: ThetaMaxStore,
) {
    val thetaMax: Flow<ThetaMax?> = store.thetaMax

    /** Sunucudakini yerele alır (başka telefonda ölçülmüş ya da hesap değişmiş olabilir). */
    suspend fun refresh(): AppResult<ThetaMax> =
        users.getThetaMax().also { if (it is AppResult.Ok) store.save(it.value.takeIf { t -> t.complete }) }

    /** Yeni ölçüm: önce sunucuya, başarılıysa yerele. */
    suspend fun save(value: ThetaMax): AppResult<ThetaMax> =
        users.setThetaMax(value).also { if (it is AppResult.Ok) store.save(it.value) }
}

/** İzlemeye verilen fuzzy boru hattı; θmax yoksa `null` (bölge değeri üretilmez). */
fun interface FuzzySource {
    fun pipelines(): Flow<FuzzyPipeline?>

    companion object {
        val NONE = FuzzySource { flowOf(null) }
    }
}

@Singleton
class ThetaMaxFuzzySource @Inject constructor(
    private val model: FuzzyModel,
    private val thetaMax: ThetaMaxRepository,
) : FuzzySource {
    /** İzleme başlarken sunucudan da tazelenir; çevrimdışıysa yerel kopya kullanılır. */
    override fun pipelines(): Flow<FuzzyPipeline?> = channelFlow {
        launch { thetaMax.refresh() }
        thetaMax.thetaMax.distinctUntilChanged().collect { t -> send(t?.let { FuzzyPipeline(model, it) }) }
    }
}

/** PC'deki `config/` dosyalarının kopyası: `assets/fuzzy/`. */
fun loadFuzzyModel(context: Context): FuzzyModel {
    fun read(name: String) = context.assets.open("fuzzy/$name").bufferedReader(Charsets.UTF_8).use { it.readText() }
    return FuzzyModel.fromJson(read("fuzzy_params.json"), read("fuzzy_rules.json"))
}
