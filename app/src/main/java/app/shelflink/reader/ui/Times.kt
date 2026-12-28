package app.shelflink.reader.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.shelflink.reader.R

/** Writes a length of time as "2 h 5 min", or as minutes if it's less than an hour. */
@Composable
fun readingTime(seconds: Int): String {
    val minutes = seconds / 60
    return if (minutes < 60) {
        stringResource(R.string.minutes, minutes)
    } else {
        stringResource(R.string.hours_minutes, minutes / 60, minutes % 60)
    }
}
