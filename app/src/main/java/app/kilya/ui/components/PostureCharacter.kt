package app.kilya.ui.components

import androidx.annotation.DrawableRes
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
import kotlin.math.abs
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
 * Duruş karakteri, kadın ve erkek (`res/drawable-nodpi`). Kareler "rig v1"den
 * (tools/characters/rig_v1): aynı orijinal çizim kalçadan sabitlenerek 3°'lik
 * adımlarla bükülmüş; karakter her karede aynı, kalça yerinden oynamaz. Görünüm
 * başına tek sabit kadraj (tools/characters/rig_frames.py).
 *  - Yandan: −30° (geriye) … 0 … +45° (öne), 26 kare; karakter sağa bakar.
 *  - Önden: −30° (kişinin soluna) … 0 … +30° (sağına), 21 kare; renksiz. Karakter
 *    bize baktığı için kişinin sağı ekranın solunda.
 * Kare, karttan gelen gerçek açıya en yakın 3°'lik pozdur. Cinsiyet seçilmediyse
 * kadın gösterilir (tasarımdaki gibi).
 */

private val SIDE_FEMALE = intArrayOf(
    R.drawable.posture_side_female_00, R.drawable.posture_side_female_01, R.drawable.posture_side_female_02, R.drawable.posture_side_female_03,
    R.drawable.posture_side_female_04, R.drawable.posture_side_female_05, R.drawable.posture_side_female_06, R.drawable.posture_side_female_07,
    R.drawable.posture_side_female_08, R.drawable.posture_side_female_09, R.drawable.posture_side_female_10, R.drawable.posture_side_female_11,
    R.drawable.posture_side_female_12, R.drawable.posture_side_female_13, R.drawable.posture_side_female_14, R.drawable.posture_side_female_15,
    R.drawable.posture_side_female_16, R.drawable.posture_side_female_17, R.drawable.posture_side_female_18, R.drawable.posture_side_female_19,
    R.drawable.posture_side_female_20, R.drawable.posture_side_female_21, R.drawable.posture_side_female_22, R.drawable.posture_side_female_23,
    R.drawable.posture_side_female_24, R.drawable.posture_side_female_25,
)

private val SIDE_MALE = intArrayOf(
    R.drawable.posture_side_male_00, R.drawable.posture_side_male_01, R.drawable.posture_side_male_02, R.drawable.posture_side_male_03,
    R.drawable.posture_side_male_04, R.drawable.posture_side_male_05, R.drawable.posture_side_male_06, R.drawable.posture_side_male_07,
    R.drawable.posture_side_male_08, R.drawable.posture_side_male_09, R.drawable.posture_side_male_10, R.drawable.posture_side_male_11,
    R.drawable.posture_side_male_12, R.drawable.posture_side_male_13, R.drawable.posture_side_male_14, R.drawable.posture_side_male_15,
    R.drawable.posture_side_male_16, R.drawable.posture_side_male_17, R.drawable.posture_side_male_18, R.drawable.posture_side_male_19,
    R.drawable.posture_side_male_20, R.drawable.posture_side_male_21, R.drawable.posture_side_male_22, R.drawable.posture_side_male_23,
    R.drawable.posture_side_male_24, R.drawable.posture_side_male_25,
)

private val FRONT_FEMALE = intArrayOf(
    R.drawable.posture_front_female_00, R.drawable.posture_front_female_01, R.drawable.posture_front_female_02, R.drawable.posture_front_female_03,
    R.drawable.posture_front_female_04, R.drawable.posture_front_female_05, R.drawable.posture_front_female_06, R.drawable.posture_front_female_07,
    R.drawable.posture_front_female_08, R.drawable.posture_front_female_09, R.drawable.posture_front_female_10, R.drawable.posture_front_female_11,
    R.drawable.posture_front_female_12, R.drawable.posture_front_female_13, R.drawable.posture_front_female_14, R.drawable.posture_front_female_15,
    R.drawable.posture_front_female_16, R.drawable.posture_front_female_17, R.drawable.posture_front_female_18, R.drawable.posture_front_female_19,
    R.drawable.posture_front_female_20,
)

private val FRONT_MALE = intArrayOf(
    R.drawable.posture_front_male_00, R.drawable.posture_front_male_01, R.drawable.posture_front_male_02, R.drawable.posture_front_male_03,
    R.drawable.posture_front_male_04, R.drawable.posture_front_male_05, R.drawable.posture_front_male_06, R.drawable.posture_front_male_07,
    R.drawable.posture_front_male_08, R.drawable.posture_front_male_09, R.drawable.posture_front_male_10, R.drawable.posture_front_male_11,
    R.drawable.posture_front_male_12, R.drawable.posture_front_male_13, R.drawable.posture_front_male_14, R.drawable.posture_front_male_15,
    R.drawable.posture_front_male_16, R.drawable.posture_front_male_17, R.drawable.posture_front_male_18, R.drawable.posture_front_male_19,
    R.drawable.posture_front_male_20,
)

/** Kareler arası açı farkı (derece). */
const val POSE_STEP_DEG = 3

const val SIDE_MIN_DEG = -30
const val SIDE_MAX_DEG = 45
const val FRONT_MAX_DEG = 30

/** Dik (0°) karelerin sırası. */
const val SIDE_NEUTRAL = -SIDE_MIN_DEG / POSE_STEP_DEG
const val FRONT_NEUTRAL = FRONT_MAX_DEG / POSE_STEP_DEG

/** Karakterin o anki pozu: yandan ve önden kare sırası (açı = 3° × (sıra − nötr)). */
data class CharacterPose(val side: Int = SIDE_NEUTRAL, val front: Int = FRONT_NEUTRAL) {
    val sideDeg: Int get() = (side - SIDE_NEUTRAL) * POSE_STEP_DEG
    val frontDeg: Int get() = (front - FRONT_NEUTRAL) * POSE_STEP_DEG

    companion object {
        val UPRIGHT = CharacterPose()

        /**
         * Açıya en yakın 3°'lik kareler. [pitch] öne eğilme (+) / geriye (−);
         * [roll] kişinin sağına (+) / soluna (−). Sınır dışı açılar uca sıkışır.
         */
        fun of(pitch: Double?, roll: Double?): CharacterPose = CharacterPose(
            side = SIDE_NEUTRAL + nearestStep(pitch, SIDE_MIN_DEG, SIDE_MAX_DEG),
            front = FRONT_NEUTRAL + nearestStep(roll, -FRONT_MAX_DEG, FRONT_MAX_DEG),
        )

        internal fun nearestStep(deg: Double?, min: Int, max: Int): Int {
            if (deg == null || deg.isNaN()) return 0
            return (deg.coerceIn(min.toDouble(), max.toDouble()) / POSE_STEP_DEG).roundToInt()
        }
    }
}

/**
 * Kare sınırında titremeyi önler: açı mevcut karenin açısından yarım adım +
 * [marginDeg] kadar uzaklaşmadan kare değişmez. Saf Kotlin.
 */
class PoseSelector(private val marginDeg: Double = 0.8) {
    private var pose = CharacterPose.UPRIGHT

    fun next(pitch: Double, roll: Double): CharacterPose {
        val target = CharacterPose.of(pitch, roll)
        val limit = POSE_STEP_DEG / 2.0 + marginDeg
        val side = if (abs(pitch.coerceIn(SIDE_MIN_DEG.toDouble(), SIDE_MAX_DEG.toDouble()) - pose.sideDeg) > limit) target.side else pose.side
        val front = if (abs(roll.coerceIn(-FRONT_MAX_DEG.toDouble(), FRONT_MAX_DEG.toDouble()) - pose.frontDeg) > limit) target.front else pose.front
        pose = CharacterPose(side, front)
        return pose
    }

    fun reset() {
        pose = CharacterPose.UPRIGHT
    }
}

@DrawableRes
internal fun sideDrawable(gender: Gender?, frame: Int): Int =
    (if (gender == Gender.MALE) SIDE_MALE else SIDE_FEMALE)[frame.coerceIn(0, SIDE_FEMALE.size - 1)]

@DrawableRes
internal fun frontDrawable(gender: Gender?, frame: Int): Int =
    (if (gender == Gender.MALE) FRONT_MALE else FRONT_FEMALE)[frame.coerceIn(0, FRONT_FEMALE.size - 1)]

/** Yandan görünüm; [frame] 0 … 25, nötr [SIDE_NEUTRAL]. */
@Composable
fun SideCharacter(gender: Gender?, frame: Int, modifier: Modifier = Modifier) =
    CharacterImage(sideDrawable(gender, frame), modifier)

/** Önden görünüm; [frame] 0 … 20, nötr [FRONT_NEUTRAL]. */
@Composable
fun FrontCharacter(gender: Gender?, frame: Int, modifier: Modifier = Modifier) =
    CharacterImage(frontDrawable(gender, frame), modifier)

@Composable
private fun CharacterImage(@DrawableRes drawable: Int, modifier: Modifier) {
    // Kareler arası fark 3° ve kalça sabit; doğrudan değiştirmek yeterince akıcı
    Image(
        painter = painterResource(drawable),
        // Anlam metinde (skor, anlık durum) veriliyor; görsel süs
        contentDescription = null,
        contentScale = ContentScale.Fit,
        alignment = Alignment.BottomCenter,
        modifier = modifier,
    )
}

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
                    SideCharacter(gender, frame = SIDE_NEUTRAL, modifier = Modifier.height(96.dp))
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
