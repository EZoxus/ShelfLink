package app.shelflink.reader.browse

import android.app.Application
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.shelflink.reader.R
import app.shelflink.reader.ShelfLinkApp
import app.shelflink.reader.catalog.FindResult
import app.shelflink.reader.catalog.Library
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The "Add library" dialog. */
data class AddLibraryState(
    val searching: Boolean = false,
    @StringRes val problem: Int? = null,
)

class LibrariesViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as ShelfLinkApp
    private val _adding = MutableStateFlow<AddLibraryState?>(null)
    private var search: Job? = null

    val libraries = app.libraries.libraries

    /** Null while the dialog is closed. */
    val adding: StateFlow<AddLibraryState?> = _adding.asStateFlow()

    init {
        viewModelScope.launch { app.libraries.load() }
    }

    fun startAdding() {
        _adding.value = AddLibraryState()
    }

    fun stopAdding() {
        search?.cancel()
        _adding.value = null
    }

    fun add(address: String) {
        search?.cancel()
        _adding.value = AddLibraryState(searching = true)
        search = viewModelScope.launch {
            val problem = when (val result = app.catalogs.find(address)) {
                is FindResult.Found -> {
                    app.libraries.add(result.library)
                    _adding.value = null
                    return@launch
                }
                FindResult.InvalidAddress -> R.string.find_invalid
                FindResult.NeedsSignIn -> R.string.find_sign_in
                FindResult.NoCatalog -> R.string.find_no_catalog
                FindResult.Unreachable -> R.string.find_unreachable
            }
            _adding.value = AddLibraryState(problem = problem)
        }
    }

    fun remove(library: Library) {
        app.scope.launch { app.libraries.remove(library) }
    }
}
