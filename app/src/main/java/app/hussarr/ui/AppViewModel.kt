package app.hussarr.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.hussarr.data.ServerRepository
import app.hussarr.data.ServerType
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** Knows which kinds of servers exist, so the menu can leave out what would be empty. */
class AppViewModel(app: Application) : AndroidViewModel(app) {
    /** Null until the database has answered. */
    val types = ServerRepository.from(app).servers
        .map { list -> list.map { it.serverType }.toSet() }
        .stateIn<Set<ServerType>?>(viewModelScope, SharingStarted.Eagerly, null)
}
