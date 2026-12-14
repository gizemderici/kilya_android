package app.kilya.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.kilya.R
import app.kilya.domain.fuzzy.BodyRegion
import app.kilya.domain.fuzzy.RegionSide
import app.kilya.domain.fuzzy.Side
import app.kilya.domain.home.LoadLevel
import app.kilya.ui.theme.Error
import app.kilya.ui.theme.InkMuted
import app.kilya.ui.theme.Success
import app.kilya.ui.theme.Warning

/*
 * 8 bölgeli vücut haritası (Ek C #40). Çizim PC istemcisindeki
 * `kilya_client/regions.py` ve `body_map.py` ile aynı: görünüm başına 220×400
 * tuval, sol yarı çizilir, sağ yarı aynalanır (x → 220 − x).
 *
 * Önden bakışta kişinin sağı ekranın solunda, arkadan bakışta sağında.
 * PC haritası anlık kasılma tipini renklendirir; telefon yalnızca dakikalık
 * ortalama katılımı sakladığı için burada günün ortalaması gösterilir: renk
 * düzey (düşük/orta/yüksek), koyuluk katılım.
 */

/** Haritanın iki görünümü. */
enum class BodyView { FRONT, BACK }

data class RegionShape(val region: RegionSide, val view: BodyView, val points: List<Float>)

internal object BodyMapGeometry {
    const val WIDTH = 220f
    const val HEIGHT = 400f

    fun mirror(points: List<Float>): List<Float> = points.mapIndexed { i, v -> if (i % 2 == 0) WIDTH - v else v }

    // Tuvalin sol yarısında çizilen çokgenler (regions.py)
    private val KARIN_ON = listOf(92f, 150f, 108f, 150f, 108f, 290f, 92f, 290f) // önden, kişinin sağı
    private val KARIN_YAN = listOf(60f, 148f, 89f, 150f, 89f, 290f, 64f, 293f, 57f, 258f, 61f, 200f) // önden, kişinin sağı
    private val ORTA_BEL = listOf(93f, 150f, 107f, 150f, 107f, 295f, 91f, 295f) // arkadan, kişinin solu
    private val YAN_BEL = listOf(60f, 148f, 90f, 150f, 89f, 295f, 62f, 293f, 57f, 258f, 61f, 200f) // arkadan, kişinin solu

    // Silüet (body_map.py)
    val ARM = listOf(45f, 82f, 28f, 96f, 17f, 200f, 28f, 262f, 42f, 260f, 42f, 200f, 51f, 132f)
    val LEG = listOf(60f, 300f, 106f, 300f, 101f, 395f, 70f, 395f)
    val TORSO = listOf(45f, 80f, 175f, 80f, 170f, 130f, 160f, 200f, 165f, 260f, 160f, 300f, 60f, 300f, 55f, 260f, 60f, 200f, 50f, 130f)

    private fun rs(region: BodyRegion, side: Side) = RegionSide(region, side)

    val REGIONS: List<RegionShape> = listOf(
        // Önden: kişinin sağı tuvalin solunda
        RegionShape(rs(BodyRegion.FRONT_ABDOMEN, Side.RIGHT), BodyView.FRONT, KARIN_ON),
        RegionShape(rs(BodyRegion.FRONT_ABDOMEN, Side.LEFT), BodyView.FRONT, mirror(KARIN_ON)),
        RegionShape(rs(BodyRegion.SIDE_ABDOMEN, Side.RIGHT), BodyView.FRONT, KARIN_YAN),
        RegionShape(rs(BodyRegion.SIDE_ABDOMEN, Side.LEFT), BodyView.FRONT, mirror(KARIN_YAN)),
        // Arkadan: kişinin solu tuvalin solunda
        RegionShape(rs(BodyRegion.MID_BACK, Side.RIGHT), BodyView.BACK, mirror(ORTA_BEL)),
        RegionShape(rs(BodyRegion.MID_BACK, Side.LEFT), BodyView.BACK, ORTA_BEL),
        RegionShape(rs(BodyRegion.SIDE_BACK, Side.RIGHT), BodyView.BACK, mirror(YAN_BEL)),
        RegionShape(rs(BodyRegion.SIDE_BACK, Side.LEFT), BodyView.BACK, YAN_BEL),
    )
}

private val Skin = Color(0xFFF8EFE9)
private val SkinLine = Color(0xFFC9ADA0)
private val Limb = Color(0xFFECEFF1)
private val RegionLine = Color(0xFF8F7A70)
private val Neutral = Color(0xFFE9ECEF)

private val LoadLevel.mapColor: Color
    get() = when (this) {
        LoadLevel.LOW -> Success
        LoadLevel.MEDIUM -> Warning
        LoadLevel.HIGH -> Error
    }

/** Bölgenin dolgusu: verisi yoksa nötr; varsa düzey rengi, koyuluk katılımla. */
internal fun regionFill(load: Double?): Color =
    if (load == null) Neutral else lerp(Neutral, LoadLevel.of(load).mapColor, (MIN_TINT + (1 - MIN_TINT) * load.toFloat()).coerceIn(0f, 1f))

/** Hiç katılım olmasa da düzey rengi seçilebilsin (PC'deki gibi). */
private const val MIN_TINT = 0.2f

@Composable
fun BodyMap(regionLoads: Map<String, Double>, modifier: Modifier = Modifier) {
    val description = stringResource(R.string.home_map_cd)
    Column(modifier.semantics { contentDescription = description }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BodyViewColumn(BodyView.FRONT, regionLoads, Modifier.weight(1f))
            BodyViewColumn(BodyView.BACK, regionLoads, Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            LoadLevel.entries.forEach { level ->
                Box(Modifier.size(10.dp).clip(CircleShape).background(level.mapColor))
                Text(
                    stringResource(level.mapLabel),
                    style = MaterialTheme.typography.labelSmall,
                    color = InkMuted,
                    modifier = Modifier.padding(start = 4.dp, end = 12.dp),
                )
            }
            Box(Modifier.size(10.dp).clip(CircleShape).background(Neutral))
            Text(stringResource(R.string.home_map_no_data), style = MaterialTheme.typography.labelSmall, color = InkMuted, modifier = Modifier.padding(start = 4.dp))
        }
    }
}

private val LoadLevel.mapLabel: Int
    get() = when (this) {
        LoadLevel.LOW -> R.string.home_load_low
        LoadLevel.MEDIUM -> R.string.home_load_medium
        LoadLevel.HIGH -> R.string.home_load_high
    }

@Composable
private fun BodyViewColumn(view: BodyView, regionLoads: Map<String, Double>, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.fillMaxWidth().aspectRatio(BodyMapGeometry.WIDTH / BodyMapGeometry.HEIGHT)) {
            val scale = size.width / BodyMapGeometry.WIDTH
            drawSilhouette(view, scale)
            BodyMapGeometry.REGIONS.filter { it.view == view }.forEach { shape ->
                val path = shape.points.toPath(scale)
                drawPath(path, regionFill(regionLoads[shape.region.id]))
                drawPath(path, RegionLine, style = Stroke(width = 1.5f * scale))
            }
        }
        Text(
            stringResource(if (view == BodyView.FRONT) R.string.home_map_front else R.string.home_map_back),
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
        )
        // Kişinin hangi tarafı ekranın hangi yanında
        Row(Modifier.fillMaxWidth()) {
            val (left, right) = if (view == BodyView.FRONT) R.string.home_map_right to R.string.home_map_left else R.string.home_map_left to R.string.home_map_right
            Text(stringResource(left), style = MaterialTheme.typography.labelSmall, color = InkMuted, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(4.dp))
            Text(stringResource(right), style = MaterialTheme.typography.labelSmall, color = InkMuted, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
        }
    }
}

private fun List<Float>.toPath(scale: Float) = Path().apply {
    moveTo(this@toPath[0] * scale, this@toPath[1] * scale)
    for (i in 2 until size step 2) lineTo(this@toPath[i] * scale, this@toPath[i + 1] * scale)
    close()
}

private fun DrawScope.drawSilhouette(view: BodyView, scale: Float) {
    val g = BodyMapGeometry
    for (part in listOf(g.ARM, g.mirror(g.ARM), g.LEG, g.mirror(g.LEG))) {
        val p = part.toPath(scale)
        drawPath(p, Limb)
        drawPath(p, SkinLine, style = Stroke(width = scale))
    }
    val torso = g.TORSO.toPath(scale)
    drawPath(torso, Skin)
    drawPath(torso, SkinLine, style = Stroke(width = 1.5f * scale))
    // Boyun ve baş
    drawRect(Skin, Offset(100 * scale, 56 * scale), Size(20 * scale, 26 * scale))
    drawRect(SkinLine, Offset(100 * scale, 56 * scale), Size(20 * scale, 26 * scale), style = Stroke(width = scale))
    drawOval(Skin, Offset(88 * scale, 8 * scale), Size(44 * scale, 52 * scale))
    drawOval(SkinLine, Offset(88 * scale, 8 * scale), Size(44 * scale, 52 * scale), style = Stroke(width = scale))
    val dash = PathEffect.dashPathEffect(floatArrayOf(3 * scale, 3 * scale))
    if (view == BodyView.BACK) {
        drawLine(SkinLine, Offset(110 * scale, 84 * scale), Offset(110 * scale, 298 * scale), strokeWidth = scale, pathEffect = dash) // omurga
    } else {
        drawCircle(SkinLine, 3 * scale, Offset(110 * scale, 253 * scale), style = Stroke(width = scale)) // göbek
        drawLine(SkinLine, Offset(110 * scale, 84 * scale), Offset(110 * scale, 148 * scale), strokeWidth = scale, pathEffect = dash) // göğüs kemiği
    }
}
