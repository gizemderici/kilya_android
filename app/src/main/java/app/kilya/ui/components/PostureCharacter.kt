package app.kilya.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.kilya.R
import app.kilya.domain.model.Gender
import app.kilya.ui.theme.KilyaBlue
import kotlin.math.roundToInt
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.kilya.data.session.Session
import app.kilya.data.session.SessionManager
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/*
 * Duruş karakteri, kadın ve erkek çizimi (`res/drawable-nodpi`):
 *  - Yandan: 10 kare, dik → kambur (öne eğilme, pitch).
 *  - Önden: 5 kademe, sola yük yüksek → dengeli → sağa yük yüksek (yana eğilme,
 *    roll). Kas renkleri görselin içinde ve temsili; gerçek bölge yükü vücut
 *    haritasında. Karakter bize baktığı için kişi sağa eğilince sol taraf yük alır
 *    ("Sol yük" kareleri), fuzzy modeldeki karşı taraf kuralıyla aynı.
 * Kareler görünüm başına aynı kadraja hizalı; kare değişince karakter yerinden
 * oynamaz. Cinsiyet seçilmediyse kadın gösterilir (tasarımdaki gibi). Geriye
 * eğilme için kare yok; yandan karakter dik durur.
 */

private val SIDE_FEMALE = intArrayOf(
    R.drawable.posture_side_female_00, R.drawable.posture_side_female_01, R.drawable.posture_side_female_02,
    R.drawable.posture_side_female_03, R.drawable.posture_side_female_04, R.drawable.posture_side_female_05,
    R.drawable.posture_side_female_06, R.drawable.posture_side_female_07, R.drawable.posture_side_female_08,
    R.drawable.posture_side_female_09,
)

private val SIDE_MALE = intArrayOf(
    R.drawable.posture_side_male_00, R.drawable.posture_side_male_01, R.drawable.posture_side_male_02,
    R.drawable.posture_side_male_03, R.drawable.posture_side_male_04, R.drawable.posture_side_male_05,
    R.drawable.posture_side_male_06, R.drawable.posture_side_male_07, R.drawable.posture_side_male_08,
    R.drawable.posture_side_male_09,
)

private val FRONT_FEMALE = intArrayOf(
    R.drawable.posture_front_female_0, R.drawable.posture_front_female_1, R.drawable.posture_front_female_2,
    R.drawable.posture_front_female_3, R.drawable.posture_front_female_4,
)

private val FRONT_MALE = intArrayOf(
    R.drawable.posture_front_male_0, R.drawable.posture_front_male_1, R.drawable.posture_front_male_2,
    R.drawable.posture_front_male_3, R.drawable.posture_front_male_4,
)

const val SIDE_FRAMES = 10
const val FRONT_LEVELS = 5

/** Önden dengeli kademe (ortadaki kare). */
const val FRONT_BALANCED = FRONT_LEVELS / 2

/** Karakterin o anki pozu: yandan kare ve önden kademe. */
data class CharacterPose(val side: Int = 0, val front: Int = FRONT_BALANCED) {
    companion object {
        val UPRIGHT = CharacterPose()

        /**
         * Açılardan poz. Kötü duruş eşiği ortaya, eşiğin iki katı ve üstü uca düşer.
         * [pitch] öne eğilme (+), [roll] sağa eğilme (+); açı yoksa dik.
         */
        fun of(pitch: Double?, roll: Double?, thresholdDeg: Double): CharacterPose {
            if (thresholdDeg <= 0.0) return UPRIGHT
            val forward = ((pitch ?: 0.0) / (2 * thresholdDeg)).coerceIn(0.0, 1.0)
            val lateral = ((roll ?: 0.0) / (2 * thresholdDeg)).coerceIn(-1.0, 1.0)
            return CharacterPose(
                side = (forward * (SIDE_FRAMES - 1)).roundToInt(),
                // Sağa eğilme → sol taraf yüklenir → "Sol yük" kareleri (baştaki)
                front = FRONT_BALANCED - (lateral * FRONT_BALANCED).roundToInt(),
            )
        }
    }
}

@DrawableRes
internal fun sideDrawable(gender: Gender?, frame: Int): Int =
    (if (gender == Gender.MALE) SIDE_MALE else SIDE_FEMALE)[frame.coerceIn(0, SIDE_FRAMES - 1)]

@DrawableRes
internal fun frontDrawable(gender: Gender?, level: Int): Int =
    (if (gender == Gender.MALE) FRONT_MALE else FRONT_FEMALE)[level.coerceIn(0, FRONT_LEVELS - 1)]

/** Yandan görünüm (öne eğilme). Kareler arası kısa geçişle değişir. */
@Composable
fun SideCharacter(gender: Gender?, frame: Int, modifier: Modifier = Modifier) =
    CharacterImage(sideDrawable(gender, frame), modifier)

/** Önden görünüm (yana eğilme). */
@Composable
fun FrontCharacter(gender: Gender?, level: Int, modifier: Modifier = Modifier) =
    CharacterImage(frontDrawable(gender, level), modifier)

@Composable
private fun CharacterImage(@DrawableRes drawable: Int, modifier: Modifier) {
    Crossfade(targetState = drawable, animationSpec = tween(CROSSFADE_MS), modifier = modifier, label = "karakter") { res ->
        Image(
            painter = painterResource(res),
            // Anlam metinde (skor, anlık durum) veriliyor; görsel süs
            contentDescription = null,
            contentScale = ContentScale.Fit,
            alignment = Alignment.BottomCenter,
        )
    }
}

private const val CROSSFADE_MS = 250

/** Kadın / Erkek seçimi; her seçenekte dik duran karakter (yandan). */
@Composable
fun GenderSelector(selected: Gender?, onSelect: (Gender) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        for (gender in Gender.entries) {
            val isSelected = gender == selected
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .selectable(selected = isSelected, role = Role.RadioButton, onClick = { onSelect(gender) }),
                shape = MaterialTheme.shapes.large,
                color = if (isSelected) KilyaBlue.copy(alpha = 0.08f) else MaterialTheme.colorScheme.surface,
                border = BorderStroke(if (isSelected) 2.dp else 1.dp, if (isSelected) KilyaBlue else MaterialTheme.colorScheme.outline),
            ) {
                Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    SideCharacter(gender, frame = 0, modifier = Modifier.height(96.dp))
                    Text(stringResource(gender.label), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

val Gender.label: Int
    get() = when (this) {
        Gender.FEMALE -> R.string.gender_female
        Gender.MALE -> R.string.gender_male
    }

/** Oturumdaki kullanıcının karakter seçimi; karakter gösteren her ekran kullanır. */
@HiltViewModel
class CharacterGenderViewModel @Inject constructor(
    session: SessionManager,
) : ViewModel() {
    val gender: StateFlow<Gender?> = session.session
        .map { (it as? Session.SignedIn)?.user?.gender }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            (session.session.value as? Session.SignedIn)?.user?.gender,
        )
}
