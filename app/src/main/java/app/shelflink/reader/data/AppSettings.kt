package app.shelflink.reader.data

import kotlinx.serialization.Serializable

/** How the app itself looks. The page of a book has its own [ReadingSettings]. */
@Serializable
data class AppSettings(
    val mode: AppMode = AppMode.SYSTEM,
    val accent: Accent = Accent.FOREST,
    val shelf: ShelfSettings = ShelfSettings(),
    /** Minutes to read each day. Zero means no goal. */
    val dailyGoal: Int = 20,
    /** The language that was last chosen for a translation. */
    val translateTo: String? = null,
    val backup: AutoBackupSettings = AutoBackupSettings(),
)

@Serializable
enum class AppMode { SYSTEM, LIGHT, DARK, BLACK }

@Serializable
enum class Accent { FOREST, OCEAN, PLUM, EMBER, GRAPHITE, PHONE }

@Serializable
data class ShelfSettings(
    val layout: ShelfLayout = ShelfLayout.GRID,
    val sort: ShelfSort = ShelfSort.RECENT,
    val reversed: Boolean = false,
    val showContinue: Boolean = true,
    val background: ShelfBackground = ShelfBackground.AUTOMATIC,
    /** Shows the books of a series as one stack. */
    val groupSeries: Boolean = true,
)

/** What the books stand on. AUTOMATIC is natural wood in a light app and black wood in a dark one. */
@Serializable
enum class ShelfBackground { AUTOMATIC, NATURAL, BLACK, PLAIN }

@Serializable
enum class ShelfLayout { GRID, COVERS, LIST }

@Serializable
enum class ShelfSort { RECENT, ADDED, TITLE, AUTHOR, PROGRESS }
