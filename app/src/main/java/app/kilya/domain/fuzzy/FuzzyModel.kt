package app.kilya.domain.fuzzy

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.abs

/*
 * Mamdani fuzzy model: literatüre dayalı **beklenen** kas katılımı (Ek C #40).
 * KILYA EMG ölçmez; buradaki her çıktı kural tablosunun bir duruş/hareket için
 * beklediği katılımdır, ölçülen aktivite değildir.
 *
 * PC istemcisindeki `kilya_client/fuzzy/model.py` ile birebir aynı davranır;
 * parametreler ve kurallar kodda değil `assets/fuzzy/` altındaki JSON dosyalarında (PC'deki
 * `config/` dosyalarının kopyası). Referans uygulamayla eşlik testi:
 * `FuzzyModelTest`. Saf Kotlin: Android'e bağlı değil.
 */

/** Hareket yönü; [code] PC'deki adla aynı (kurallarda geçer). */
enum class Direction(val code: String) {
    FORWARD("on"),
    BACKWARD("geri"),
    RIGHT("sag"),
    LEFT("sol"),
    NEUTRAL("notr");

    companion object {
        fun of(code: String): Direction = entries.first { it.code == code }
    }
}

/** Kişinin tarafı (önden bakışta kişinin sağı ekranın solundadır). */
enum class Side(val code: String) {
    RIGHT("sag"),
    LEFT("sol");

    val opposite: Side get() = if (this == RIGHT) LEFT else RIGHT
}

/** Modelin 4 bölgesi; sağ/sol ile 8 kimlik (backend `body-regions.ts`). */
enum class BodyRegion(val code: String) {
    /** Multifidus, longissimus (medial). */
    MID_BACK("orta_bel"),
    /** İliokostalis, quadratus lumborum. */
    SIDE_BACK("yan_bel"),
    /** Rectus abdominis. */
    FRONT_ABDOMEN("karin_on"),
    /** Dış/iç oblik, transversus abdominis. */
    SIDE_ABDOMEN("karin_yan");

    companion object {
        fun of(code: String): BodyRegion = entries.first { it.code == code }
    }
}

/** Bir bölgenin bir tarafı; [id] sunucuya giden kimlik (ör. `orta_bel_sag`). */
data class RegionSide(val region: BodyRegion, val side: Side) {
    val id: String get() = "${region.code}_${side.code}"

    companion object {
        val ALL: List<RegionSide> = BodyRegion.entries.flatMap { r -> Side.entries.map { RegionSide(r, it) } }

        /** `orta_bel_sag` → bölge ve taraf; bilinmeyen (ör. eski 22 bölgeli) kimlikte `null`. */
        fun parse(id: String): RegionSide? = ALL.firstOrNull { it.id == id }
    }
}

enum class ContractionType(val code: String) {
    ECCENTRIC("eksantrik"),
    CONCENTRIC("konsantrik"),
    PASSIVE("pasif");

    companion object {
        fun of(code: String): ContractionType = entries.first { it.code == code }
    }
}

/** Yamuk üyelik fonksiyonu; düz omuzda (a == b ya da c == d) kenar 1 verir. */
data class Trapezoid(val a: Double, val b: Double, val c: Double, val d: Double) {
    fun at(x: Double): Double = when {
        x <= a || x >= d -> if (x in b..c) 1.0 else 0.0
        x < b -> (x - a) / (b - a)
        x <= c -> 1.0
        else -> (d - x) / (d - c)
    }
}

/** `fuzzy_params.json`; değişince `version` artar ve sunucuya giden veriyle eşleşir. */
data class FuzzyParams(
    val version: String,
    /** Protokoldeki iniş süresi (sn); açısal hız normalizasyonunda referans. */
    val tInisS: Double,
    val thetaN: Map<String, Trapezoid>,
    val omegaN: Map<String, Trapezoid>,
    val output: Map<String, Trapezoid>,
    val omegaNClip: Double = 2.0,
    val centroidPoints: Int = 1001,
    /** Bu oranın altındaki açı nötr bölgedir. */
    val neutralThetaN: Double = 0.15,
    /** Nötr fazı için "sıfır" hız üyeliğinin en az değeri. */
    val neutralZeroMin: Double = 0.5,
    /** Yeni yön bu kadar paket üst üste kazanınca kabul edilir. */
    val directionHoldPackets: Int = 2,
    /** Açısal hız bu kadar paketin eğiminden. */
    val omegaWindowPackets: Int = 3,
)

/** Kuralın ateşlenme gücü ifadesi. */
sealed interface Strength {
    /** `t.<küme>` (açı) ya da `w.<küme>` (açısal hız) üyeliği. */
    data class Term(val theta: Boolean, val set: String) : Strength
    data class Const(val value: Double) : Strength
    data class Min(val args: List<Strength>) : Strength
    data class Max(val args: List<Strength>) : Strength
    data class Not(val arg: Strength) : Strength
}

/** Hangi tarafa uygulanır: iki taraf, eğilinen tarafın karşısı ya da kendisi. */
enum class RuleSide { BOTH, OPPOSITE, SAME }

data class FuzzyRule(
    val id: String,
    /** Boşsa her yöne (`"*"`). */
    val directions: Set<Direction>,
    val strength: Strength,
    val regions: List<BodyRegion>,
    val side: RuleSide,
    val type: ContractionType,
    val output: String,
    val source: String = "",
) {
    fun appliesTo(direction: Direction) = directions.isEmpty() || direction in directions

    fun sidesFor(direction: Direction): List<Side> = when (side) {
        RuleSide.BOTH -> Side.entries
        else -> {
            val leaning = when (direction) {
                Direction.RIGHT -> Side.RIGHT
                Direction.LEFT -> Side.LEFT
                else -> return emptyList()
            }
            listOf(if (side == RuleSide.OPPOSITE) leaning.opposite else leaning)
        }
    }
}

data class RegionResult(
    val type: ContractionType,
    /** Seçilen tipin ateşlenme gücü ("tip güveni"). */
    val strength: Double,
    /** Beklenen katılım 0–1 (ağırlık merkezi). */
    val participation: Double,
    val rules: List<String> = emptyList(),
) {
    companion object {
        val NONE = RegionResult(ContractionType.PASSIVE, 0.0, 0.0)
    }
}

data class Inference(
    val thetaN: Double,
    val omegaN: Double,
    /** Geçiş: kasılma tipi atanmaz, [regions] boş. */
    val transition: Boolean,
    val regions: Map<RegionSide, RegionResult>,
)

class FuzzyModel(val params: FuzzyParams, val rules: List<FuzzyRule>, val rulesVersion: String = "") {

    /** Sunucuya / kayda yazılan: parametre ve kural sürümü birlikte (PC ile aynı biçim). */
    val version: String get() = "${params.version}+r$rulesVersion"

    private val y = DoubleArray(params.centroidPoints) { it / (params.centroidPoints - 1.0) }
    private val outputCurves = params.output.mapValues { (_, t) -> DoubleArray(y.size) { t.at(y[it]) } }

    fun thetaMemberships(thetaN: Double): Map<String, Double> = params.thetaN.mapValues { it.value.at(thetaN) }
    fun omegaMemberships(omegaN: Double): Map<String, Double> = params.omegaN.mapValues { it.value.at(omegaN) }

    fun isTransition(mt: Map<String, Double>, mw: Map<String, Double>): Boolean =
        mw.getValue("sifir") >= maxOf(mw.getValue("uzaklasiyor"), mw.getValue("yaklasiyor")) && mt.getValue("notr") < 0.5

    /** [thetaN] 0–1; [omegaN] işaretli, nötrden uzaklaşma pozitif. */
    fun infer(direction: Direction, thetaN: Double, omegaN: Double): Inference {
        val mt = thetaMemberships(thetaN)
        val mw = omegaMemberships(omegaN)
        if (isTransition(mt, mw)) return Inference(thetaN, omegaN, true, emptyMap())

        val fired = RegionSide.ALL.associateWith { mutableListOf<Pair<Double, FuzzyRule>>() }
        for (rule in rules) {
            if (!rule.appliesTo(direction)) continue
            val w = evaluate(rule.strength, mt, mw)
            if (w <= 0) continue
            for (side in rule.sidesFor(direction)) {
                for (region in rule.regions) fired.getValue(RegionSide(region, side)) += w to rule
            }
        }

        val regions = fired.mapValues { (_, items) ->
            if (items.isEmpty()) return@mapValues RegionResult.NONE
            val agg = DoubleArray(y.size)
            // Ekleme sırası = kural sırası: eşit güçte önce gelen kural kazanır (referansla aynı)
            val types = LinkedHashMap<ContractionType, Double>()
            for ((w, rule) in items) {
                val curve = outputCurves.getValue(rule.output)
                for (i in agg.indices) agg[i] = maxOf(agg[i], minOf(w, curve[i]))
                types[rule.type] = maxOf(types[rule.type] ?: 0.0, w)
            }
            var total = 0.0
            var moment = 0.0
            for (i in agg.indices) {
                total += agg[i]
                moment += agg[i] * y[i]
            }
            val type = types.entries.maxBy { it.value }.key
            RegionResult(type, types.getValue(type), if (total > 0) moment / total else 0.0, items.map { it.second.id })
        }
        return Inference(thetaN, omegaN, false, regions)
    }

    /** İşaretli açı ve hız (°, °/s) → (θn, ωn); ωn > 0 nötrden uzaklaşma. */
    fun normalize(thetaDeg: Double, omegaDps: Double, thetaMax: Double): Pair<Double, Double> {
        val thetaN = (abs(thetaDeg) / thetaMax).coerceIn(0.0, 1.0)
        val omegaRef = thetaMax / params.tInisS
        val sign = if (thetaDeg >= 0) 1.0 else -1.0
        val omegaN = (omegaDps * sign / omegaRef).coerceIn(-params.omegaNClip, params.omegaNClip)
        return thetaN to omegaN
    }

    companion object {
        fun evaluate(expr: Strength, mt: Map<String, Double>, mw: Map<String, Double>): Double = when (expr) {
            is Strength.Const -> expr.value
            is Strength.Term -> (if (expr.theta) mt else mw).getValue(expr.set)
            is Strength.Not -> 1.0 - evaluate(expr.arg, mt, mw)
            is Strength.Min -> expr.args.minOf { evaluate(it, mt, mw) }
            is Strength.Max -> expr.args.maxOf { evaluate(it, mt, mw) }
        }

        /** PC'deki `config/fuzzy_params.json` ve `config/fuzzy_rules.json` içeriğinden. */
        fun fromJson(paramsJson: String, rulesJson: String): FuzzyModel {
            val p = Json.parseToJsonElement(paramsJson).jsonObject
            val k = p["kinematik"]?.jsonObject
            val params = FuzzyParams(
                version = p.getValue("version").jsonPrimitive.content,
                tInisS = p.getValue("T_inis_s").jsonPrimitive.doubleValue(),
                thetaN = sets(p.getValue("theta_n")),
                omegaN = sets(p.getValue("omega_n")),
                output = sets(p.getValue("cikti_katilim")),
                omegaNClip = p["omega_n_clip"]?.jsonPrimitive?.doubleValue() ?: 2.0,
                centroidPoints = p["centroid_points"]?.jsonPrimitive?.doubleValue()?.toInt() ?: 1001,
                neutralThetaN = k?.get("notr_theta_n")?.jsonPrimitive?.doubleValue() ?: 0.15,
                neutralZeroMin = k?.get("notr_sifir_min")?.jsonPrimitive?.doubleValue() ?: 0.5,
                directionHoldPackets = k?.get("yon_histerezis_paket")?.jsonPrimitive?.doubleValue()?.toInt() ?: 2,
                omegaWindowPackets = k?.get("omega_pencere_paket")?.jsonPrimitive?.doubleValue()?.toInt() ?: 3,
            )
            val r = Json.parseToJsonElement(rulesJson).jsonObject
            val rules = r.getValue("kurallar").jsonArray.map { e ->
                val o = e.jsonObject
                val dirs = o.getValue("yon").jsonArray.map { it.jsonPrimitive.content }
                FuzzyRule(
                    id = o.getValue("id").jsonPrimitive.content,
                    directions = if ("*" in dirs) emptySet() else dirs.map(Direction::of).toSet(),
                    strength = strength(o.getValue("guc")),
                    regions = o.getValue("bolgeler").jsonArray.map { BodyRegion.of(it.jsonPrimitive.content) },
                    side = when (val s = o.getValue("taraf").jsonPrimitive.content) {
                        "S" -> RuleSide.BOTH
                        "KAR" -> RuleSide.OPPOSITE
                        "AYN" -> RuleSide.SAME
                        else -> error("Bilinmeyen taraf: $s")
                    },
                    type = ContractionType.of(o.getValue("tip").jsonPrimitive.content),
                    output = o.getValue("cikti").jsonPrimitive.content,
                    source = o["kaynak"]?.jsonPrimitive?.content.orEmpty(),
                )
            }
            return FuzzyModel(params, rules, r["version"]?.jsonPrimitive?.content.orEmpty())
        }

        private fun JsonPrimitive.doubleValue(): Double = doubleOrNull ?: error("Sayı bekleniyordu: $content")

        /** `"_not"` gibi alt çizgili anahtarlar açıklamadır. */
        private fun sets(e: JsonElement): Map<String, Trapezoid> = e.jsonObject
            .filterKeys { !it.startsWith("_") }
            .mapValues { (_, v) ->
                val n = v.jsonArray.map { it.jsonPrimitive.doubleValue() }
                Trapezoid(n[0], n[1], n[2], n[3])
            }

        private fun strength(e: JsonElement): Strength = when (e) {
            is JsonPrimitive -> e.doubleOrNull?.let(Strength::Const) ?: run {
                val (kind, set) = e.content.split(".", limit = 2)
                Strength.Term(theta = kind == "t", set = set)
            }
            is JsonObject -> {
                val (op, arg) = e.entries.single()
                when (op) {
                    "not" -> Strength.Not(strength(arg))
                    "min" -> Strength.Min(arg.jsonArray.map(::strength))
                    "max" -> Strength.Max(arg.jsonArray.map(::strength))
                    else -> error("Bilinmeyen işlem: $op")
                }
            }
            is JsonArray -> error("Güç ifadesi dizi olamaz")
        }
    }
}
