package app.kilya.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.kilya.R

/** Dakikayı okunur süreye çevirir: "45 dk", "4 sa", "3 sa 5 dk". */
@Composable
fun durationText(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h == 0 -> stringResource(R.string.goals_minutes, m)
        m == 0 -> stringResource(R.string.goals_hours, h)
        else -> stringResource(R.string.goals_hours_minutes, h, m)
    }
}
