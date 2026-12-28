package app.shelflink.reader.shelf

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shelflink.reader.R
import app.shelflink.reader.data.ReadingLog
import app.shelflink.reader.ui.BookCover
import app.shelflink.reader.ui.GoalDialog
import app.shelflink.reader.ui.readingTime
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun StatsScreen(model: ShelfViewModel, bottomBar: @Composable () -> Unit) {
    val saved by model.readingLog.collectAsStateWithLifecycle()
    val books by model.books.collectAsStateWithLifecycle()
    val settings by model.appSettings.collectAsStateWithLifecycle()
    var choosesGoal by remember { mutableStateOf(false) }
    val today = LocalDate.now()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.your_reading)) },
                actions = {
                    IconButton(onClick = { choosesGoal = true }) { Icon(Icons.Filled.Flag, stringResource(R.string.daily_goal)) }
                },
            )
        },
        bottomBar = bottomBar,
    ) { padding ->
        val log = saved ?: return@Scaffold
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Today(log, today, settings.dailyGoal)
            Week(log, today, settings.dailyGoal)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                val finished = books.orEmpty().count { it.isFinished }
                Fact(readingTime(log.totalSeconds), stringResource(R.string.read_in_all), Modifier.weight(1f))
                Fact(finished.toString(), pluralStringResource(R.plurals.books_finished, finished), Modifier.weight(1f))
            }
            val most = books.orEmpty().map { it to log.secondsIn(it.id) }.filter { it.second >= 60 }
                .sortedByDescending { it.second }.take(5)
            if (most.isNotEmpty()) {
                Text(stringResource(R.string.most_read), style = MaterialTheme.typography.titleLarge)
                for ((book, seconds) in most) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        BookCover(model.cover(book), book.title, book.author, Modifier.width(40.dp))
                        Column {
                            Text(book.title, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                            Text(
                                readingTime(seconds),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            Text(
                stringResource(R.string.stats_private),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (choosesGoal) GoalDialog(settings.dailyGoal, model::setGoal) { choosesGoal = false }
}

@Composable
private fun Today(log: ReadingLog, today: LocalDate, goal: Int) {
    val seconds = log.secondsOn(today)
    val streak = log.streak(today)
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Row(Modifier.padding(20.dp), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
            if (goal > 0) {
                val part = (seconds / 60f / goal).coerceIn(0f, 1f)
                val color = MaterialTheme.colorScheme.primary
                Box(Modifier.size(84.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize().padding(5.dp)) {
                        val line = Stroke(9.dp.toPx(), cap = StrokeCap.Round)
                        drawArc(color.copy(alpha = 0.18f), 0f, 360f, false, style = line)
                        if (part > 0) drawArc(color, -90f, 360f * part, false, style = line)
                    }
                    Text("${(part * 100).toInt()}%", style = MaterialTheme.typography.titleMedium)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.today), style = MaterialTheme.typography.labelLarge)
                Text(readingTime(seconds), style = MaterialTheme.typography.headlineSmall)
                if (goal > 0) Text(stringResource(R.string.of_goal, goal), style = MaterialTheme.typography.bodyMedium)
                if (streak > 0) {
                    Text(pluralStringResource(R.plurals.streak, streak, streak), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

/** One bar for each of the last seven days. */
@Composable
private fun Week(log: ReadingLog, today: LocalDate, goal: Int) {
    val days = (6 downTo 0).map { today.minusDays(it.toLong()) }
    val most = maxOf(days.maxOf { log.secondsOn(it) }, goal * 60, 600)
    val locale = Locale.getDefault()
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.last_seven_days), style = MaterialTheme.typography.titleMedium)
            Box {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    for (day in days) {
                        val seconds = log.secondsOn(day)
                        val label = day.dayOfWeek.getDisplayName(TextStyle.FULL, locale) + ": " + readingTime(seconds)
                        Column(
                            Modifier.weight(1f).semantics(mergeDescendants = true) { contentDescription = label },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                if (seconds >= 60) (seconds / 60).toString() else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Box(Modifier.height(110.dp).width(22.dp), contentAlignment = Alignment.BottomCenter) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .fillMaxHeight((seconds.toFloat() / most).coerceIn(0.03f, 1f))
                                        .background(
                                            MaterialTheme.colorScheme.primary.copy(alpha = if (seconds > 0) 1f else 0.2f),
                                            RoundedCornerShape(5.dp),
                                        )
                                )
                            }
                            Text(
                                day.dayOfWeek.getDisplayName(TextStyle.NARROW, locale),
                                style = MaterialTheme.typography.labelMedium,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Fact(value: String, label: String, modifier: Modifier) {
    Card(modifier) {
        Column(Modifier.padding(16.dp)) {
            Text(value, style = MaterialTheme.typography.headlineSmall)
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
