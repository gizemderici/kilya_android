package app.kilya.domain.home

import app.kilya.domain.model.PostureMinute
import app.kilya.domain.model.TodayStats
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Kas bölgesi grupları; backend `body-regions.ts` ve PC istemcisindeki
 * `regions.py` ile aynı kimlikler. Her grubun sağ (`_R`) ve sol (`_L`) bölgesi var.
 */
enum class RegionGroup(val id: String) {
    PEC("pec"),
    SERR("serr"),
    RECT_UP("rect_up"),
    RECT_LOW("rect_low"),
    OBL_EXT("obl_ext"),
    OBL_INT("obl_int"),
    ES_LUMB("es_lumb"),
    ES_THOR("es_thor"),
    QL("ql"),
    LAT("lat"),
    TRAP("trap");

    companion object {
        /** `es_lumb_R` → [ES_LUMB] ve taraf; bilinmeyen kimlikte `null`. */
        fun parse(regionId: String): Pair<RegionGroup, Side>? {
            val side = when {
                regionId.endsWith("_R") -> Side.RIGHT
                regionId.endsWith("_L") -> Side.LEFT
                else -> return null
            }
            val group = entries.firstOrNull { it.id == regionId.dropLast(2) } ?: return null
            return group to side
        }
    }
}

enum class Side { RIGHT, LEFT }

/** Öneri eşikleriyle aynı (backend `recommendations.ts`: 0,4 / 0,6). */
enum class LoadLevel {
    LOW, MEDIUM, HIGH;

    companion object {
        const val MEDIUM_FROM = 0.4
        const val HIGH_FROM = 0.6

        fun of(load: Double): LoadLevel = when {
            load >= HIGH_FROM -> HIGH
            load >= MEDIUM_FROM -> MEDIUM
            else -> LOW
        }
    }
}

/**
 * Bir grubun bugünkü yükü: backend gibi iki tarafın büyüğü. [heavierSide]:
 * taraflar arasında belirgin fark varsa ([SIDE_DIFFERENCE]) ağır taraf.
 */
data class GroupLoad(
    val group: RegionGroup,
    val load: Double,
    val level: LoadLevel,
    val heavierSide: Side?,
) {
    companion object {
        const val SIDE_DIFFERENCE = 0.2

        /** Yükü en yüksekten düşüğe; verisi olmayan grup listede yok. */
        fun from(regionLoads: Map<String, Double>): List<GroupLoad> {
            val bySide = mutableMapOf<RegionGroup, MutableMap<Side, Double>>()
            regionLoads.forEach { (id, load) ->
                val (group, side) = RegionGroup.parse(id) ?: return@forEach
                bySide.getOrPut(group) { mutableMapOf() }[side] = load.coerceIn(0.0, 1.0)
            }
            return bySide.map { (group, sides) ->
                val right = sides[Side.RIGHT] ?: 0.0
                val left = sides[Side.LEFT] ?: 0.0
                val load = maxOf(right, left)
                val heavier = when {
                    abs(right - left) < SIDE_DIFFERENCE -> null
                    right > left -> Side.RIGHT
                    else -> Side.LEFT
                }
                GroupLoad(group, load, LoadLevel.of(load), heavier)
            }.sortedByDescending { it.load }
        }
    }
}

/**
 * Bugünün sunucuya henüz gitmemiş dakikalarıyla geçici özet (İş 9.1, Ek C #29):
 * sunucu skoru takılı dakikayla, yerel dakikalar kendi süreleriyle ağırlıklı.
 * Kesin değer gönderimden sonra sunucudan gelir; ekranda "eşitlenmedi" işareti.
 */
data class ProvisionalToday(
    val score: Int?,
    val wearMinutes: Int,
    val goodRatio: Double?,
    val unsyncedMinutes: Int,
) {
    companion object {
        fun combine(server: TodayStats?, pending: List<PostureMinute>): ProvisionalToday? {
            if (pending.isEmpty()) return null
            val localSeconds = pending.sumOf { it.goodSeconds + it.badSeconds }
            val localGood = pending.sumOf { it.goodSeconds }
            val serverMinutes = server?.wearMinutes ?: 0
            val serverScore = server?.score
            val localScoreSum = pending.sumOf { it.score.toDouble() * (it.goodSeconds + it.badSeconds) / 60.0 }
            val serverWeight = if (serverScore != null) serverMinutes.toDouble() else 0.0
            val weight = localSeconds / 60.0 + serverWeight
            val score = if (weight <= 0.0) {
                serverScore
            } else {
                ((localScoreSum + (serverScore ?: 0) * serverWeight) / weight).roundToInt()
            }
            val serverGood = (server?.goodRatio ?: 0.0) * serverMinutes * 60
            val totalSeconds = serverMinutes * 60 + localSeconds
            return ProvisionalToday(
                score = score?.coerceIn(0, 100),
                wearMinutes = serverMinutes + (localSeconds / 60.0).roundToInt(),
                goodRatio = if (totalSeconds > 0) (serverGood + localGood) / totalSeconds else server?.goodRatio,
                unsyncedMinutes = pending.size,
            )
        }
    }
}
