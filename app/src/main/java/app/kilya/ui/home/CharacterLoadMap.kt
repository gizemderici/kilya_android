package app.kilya.ui.home

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.kilya.R
import app.kilya.domain.fuzzy.BodyRegion
import app.kilya.domain.fuzzy.RegionSide
import app.kilya.domain.fuzzy.Side
import app.kilya.domain.home.LoadLevel
import app.kilya.domain.model.Gender
import app.kilya.ui.theme.Error
import app.kilya.ui.theme.InkMuted
import app.kilya.ui.theme.Success
import app.kilya.ui.theme.Warning

/*
 * Kas yükü haritası, Drive'daki karakterlerle (Ek C #40'taki 8 bölge):
 *  - Önden: renksiz karakter; karın ön ve karın yan, sağ/sol.
 *  - İki yandan: sağa bakan karakter kişinin sol yanını, aynalanmışı sağ yanını
 *    gösterir; sırt tarafında orta bel ve yan bel.
 * Bölge maskeleri karakterle aynı boyutta beyaz/saydam görseller
 * (`loadmap_*_<bölge>.webp`); düzey rengiyle boyanır, koyuluk katılımla artar.
 * Arkadan görünüm gelince yandan görünümlerin yerini alacak.
 */

private enum class MapView { FRONT, SIDE }

private data class RegionMask(val region: RegionSide, val view: MapView, @DrawableRes val female: Int, @DrawableRes val male: Int)

private fun rs(r: BodyRegion, s: Side) = RegionSide(r, s)

private val FRONT_MASKS = listOf(
    RegionMask(rs(BodyRegion.FRONT_ABDOMEN, Side.RIGHT), MapView.FRONT, R.drawable.loadmap_front_female_karin_on_sag, R.drawable.loadmap_front_male_karin_on_sag),
    RegionMask(rs(BodyRegion.FRONT_ABDOMEN, Side.LEFT), MapView.FRONT, R.drawable.loadmap_front_female_karin_on_sol, R.drawable.loadmap_front_male_karin_on_sol),
    RegionMask(rs(BodyRegion.SIDE_ABDOMEN, Side.RIGHT), MapView.FRONT, R.drawable.loadmap_front_female_karin_yan_sag, R.drawable.loadmap_front_male_karin_yan_sag),
    RegionMask(rs(BodyRegion.SIDE_ABDOMEN, Side.LEFT), MapView.FRONT, R.drawable.loadmap_front_female_karin_yan_sol, R.drawable.loadmap_front_male_karin_yan_sol),
)

/** Yandan görünümün iki bel maskesi; hangi yan olduğu çağıran tarafından verilir. */
private fun sideMasks(side: Side) = listOf(
    RegionMask(rs(BodyRegion.MID_BACK, side), MapView.SIDE, R.drawable.loadmap_side_female_orta_bel, R.drawable.loadmap_side_male_orta_bel),
    RegionMask(rs(BodyRegion.SIDE_BACK, side), MapView.SIDE, R.drawable.loadmap_side_female_yan_bel, R.drawable.loadmap_side_male_yan_bel),
)

/** Haritadaki 8 bölgenin kimlikleri (test için). */
internal val LOAD_MAP_REGION_IDS: List<String> =
    (FRONT_MASKS + sideMasks(Side.RIGHT) + sideMasks(Side.LEFT)).map { it.region.id }

private val LoadLevel.mapColor: Color
    get() = when (this) {
        LoadLevel.LOW -> Success
        LoadLevel.MEDIUM -> Warning
        LoadLevel.HIGH -> Error
    }

private val NoData = Color(0xFF9AA5B1)

/** Bölgenin boyası: veri yoksa soluk gri; varsa düzey rengi, katılım arttıkça koyu. */
internal fun regionTint(load: Double?): Color =
    if (load == null) {
        NoData.copy(alpha = 0.25f)
    } else {
        LoadLevel.of(load).mapColor.copy(alpha = (MIN_ALPHA + (MAX_ALPHA - MIN_ALPHA) * load.toFloat()).coerceIn(MIN_ALPHA, MAX_ALPHA))
    }

private const val MIN_ALPHA = 0.35f
private const val MAX_ALPHA = 0.8f

@Composable
fun CharacterLoadMap(gender: Gender?, regionLoads: Map<String, Double>, modifier: Modifier = Modifier) {
    val description = stringResource(R.string.home_map_cd)
    val male = gender == Gender.MALE
    Column(modifier.semantics { contentDescription = description }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().height(MAP_HEIGHT), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            // Kişinin sağ yanı (aynalı), önü, sol yanı
            MapColumn(R.string.home_map_right_side, Modifier.weight(0.8f)) {
                Layered(if (male) R.drawable.loadmap_side_male else R.drawable.loadmap_side_female, sideMasks(Side.RIGHT), male, regionLoads, mirrored = true)
            }
            MapColumn(R.string.home_map_front, Modifier.weight(1.2f)) {
                Layered(if (male) R.drawable.loadmap_front_male else R.drawable.loadmap_front_female, FRONT_MASKS, male, regionLoads)
            }
            MapColumn(R.string.home_map_left_side, Modifier.weight(0.8f)) {
                Layered(if (male) R.drawable.loadmap_side_male else R.drawable.loadmap_side_female, sideMasks(Side.LEFT), male, regionLoads)
            }
        }
        Legend()
    }
}

private val MAP_HEIGHT = 240.dp

@Composable
private fun MapColumn(label: Int, modifier: Modifier, content: @Composable () -> Unit) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) { content() }
        Text(stringResource(label), style = MaterialTheme.typography.labelSmall, color = InkMuted)
    }
}

@Composable
private fun Layered(@DrawableRes base: Int, masks: List<RegionMask>, male: Boolean, loads: Map<String, Double>, mirrored: Boolean = false) {
    Box(Modifier.fillMaxSize().graphicsLayer { if (mirrored) scaleX = -1f }) {
        Image(painterResource(base), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit, alignment = Alignment.BottomCenter)
        masks.forEach { m ->
            Image(
                painter = painterResource(if (male) m.male else m.female),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
                alignment = Alignment.BottomCenter,
                colorFilter = ColorFilter.tint(regionTint(loads[m.region.id])),
            )
        }
    }
}

@Composable
private fun Legend() {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        LoadLevel.entries.forEach { level ->
            Box(Modifier.size(10.dp).clip(CircleShape).background(level.mapColor))
            Text(stringResource(level.mapLabel), style = MaterialTheme.typography.labelSmall, color = InkMuted, modifier = Modifier.padding(start = 4.dp, end = 12.dp))
        }
        Box(Modifier.size(10.dp).clip(CircleShape).background(NoData.copy(alpha = 0.5f)))
        Text(stringResource(R.string.home_map_no_data), style = MaterialTheme.typography.labelSmall, color = InkMuted, modifier = Modifier.padding(start = 4.dp))
    }
}

private val LoadLevel.mapLabel: Int
    get() = when (this) {
        LoadLevel.LOW -> R.string.home_load_low
        LoadLevel.MEDIUM -> R.string.home_load_medium
        LoadLevel.HIGH -> R.string.home_load_high
    }
