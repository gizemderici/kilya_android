package app.kilya.data.posture

import app.kilya.data.ble.BleSample
import app.kilya.data.ble.protocol.OrientPacket
import app.kilya.data.ble.protocol.RawPacket
import app.kilya.domain.fuzzy.FuzzyFrame
import app.kilya.domain.fuzzy.FuzzyPipeline
import app.kilya.domain.model.AppClock
import app.kilya.domain.model.PostureMinute
import app.kilya.domain.posture.ClassifiedSample
import app.kilya.domain.posture.MinuteAggregator
import app.kilya.domain.posture.PostureEngine
import app.kilya.domain.posture.PostureInput

/**
 * BLE örneğini motor girdisine çevirir. Sıra numarası olan kartta cihazın
 * zamanı (`tMs`), dummy kartta telefonun monotonik alış anı kullanılır (Ek C #18).
 * Ham (RAW) pakette açı yok; sayılmaz.
 */
fun BleSample.toPostureInput(): PostureInput {
    val timeMs = if (hasSequence) packet.tMs else receivedAtNanos / 1_000_000
    return when (val p = packet) {
        is OrientPacket -> PostureInput(timeMs, p.pitch, p.roll, p.calibrated, p.moving)
        is RawPacket -> PostureInput(timeMs, null, null, p.calibrated, p.moving)
    }
}

/**
 * Örnek akışını dakikalık özetlere çevirir: BLE örneği → [PostureEngine] →
 * [MinuteAggregator] → [onMinute] (Aşama 8'de Room'a yazar). Sahibi ön plan
 * servisi olacak (İş 7.1); bağlantı kopunca ve servis durunca [stop] çağrılır.
 *
 * Kalibre edilmiş her örnek ayrıca [fuzzy] modelden geçer (Ek C #40); dakikanın
 * kas bölgesi değerleri buradan. θmax yoksa [fuzzy] boş, bölge değeri yok.
 */
class PostureTracker(
    private val engine: PostureEngine,
    private val clock: AppClock,
    private val onMinute: suspend (PostureMinute) -> Unit,
    private val aggregator: MinuteAggregator = MinuteAggregator(),
) {
    /** Son örneğin hükmü; arayüz anlık duruşu ve "önce kalibre et" uyarısını buradan gösterir. */
    var last: ClassifiedSample? = null
        private set

    /** θmax değişince yenisi verilir; ω geçmişi yeni modelle baştan başlar. */
    var fuzzy: FuzzyPipeline? = null

    suspend fun onSample(sample: BleSample) {
        val input = sample.toPostureInput()
        val classified = engine.classify(input)
        last = classified
        // Hareketli örnek de girer (duruş için sayılmasa da kas katılımı hareketten gelir)
        val frame: FuzzyFrame? = classified.angles
            ?.takeIf { input.calibrated }
            ?.let { fuzzy?.update(input.timeMs, it.pitch, it.roll) }
        aggregator.add(classified, clock.now(), frame)?.let { onMinute(it) }
    }

    /** Son örnekte uyarı verildi; bu dakikanın uyarı sayısına eklenir. */
    fun recordAlert() = aggregator.recordAlert()

    /** Bağlantı koptu ya da izleme durdu: kısmi dakika gerçek saniyeleriyle yazılır. */
    suspend fun stop() {
        engine.reset()
        fuzzy?.reset()
        last = null
        aggregator.flush()?.let { onMinute(it) }
    }
}
