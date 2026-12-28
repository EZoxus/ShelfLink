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
)

@Serializable
enum class ShelfLayout { GRID, COVERS, LIST }

@Serializable
enum class ShelfSort { RECENT, ADDED, TITLE, AUTHOR, PROGRESS }
