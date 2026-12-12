package com.pt2vhf.sattool.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pt2vhf.sattool.alarm.RefreshWorker
import com.pt2vhf.sattool.container
import com.pt2vhf.sattool.core.Observer
import com.pt2vhf.sattool.core.Pass
import com.pt2vhf.sattool.core.PassPredictor
import com.pt2vhf.sattool.core.Qso
import com.pt2vhf.sattool.core.Tle
import com.pt2vhf.sattool.core.Tracker
import com.pt2vhf.sattool.data.AppSettings
import com.pt2vhf.sattool.data.LocationHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ObserverInfo(val observer: Observer, val fromGps: Boolean)

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val c = app.container
    val repository = c.repository
    val qsoLog = c.qsoLog

    val settings: StateFlow<AppSettings> = c.settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    val lastTleUpdate: StateFlow<Long> = c.settings.lastTleUpdate.stateIn(viewModelScope, SharingStarted.Eagerly, 0L)

    private val locationPermission = MutableStateFlow(LocationHelper.hasPermission(app))

    val observer: StateFlow<ObserverInfo> = combine(settings, locationPermission) { s, perm -> s to perm }
        .flatMapLatest { (s, perm) ->
            val manual = ObserverInfo(Observer(s.latDeg, s.lonDeg, s.altM), false)
            if (s.useGps && perm) {
                LocationHelper.updates(app).map { ObserverInfo(Observer(it.latitude, it.longitude, if (it.hasAltitude()) it.altitude else s.altM), true) }
            } else flowOf(manual)
        }
        .distinctUntilChanged { a, b ->
            a.fromGps == b.fromGps && Math.abs(a.observer.latDeg - b.observer.latDeg) < 0.005 && Math.abs(a.observer.lonDeg - b.observer.lonDeg) < 0.005
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, ObserverInfo(Observer(-15.7939, -47.8828, 1100.0), false))

    /** Ticks every second; drives live screens. */
    val now: StateFlow<Long> = kotlinx.coroutines.flow.flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(1000)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), System.currentTimeMillis())

    private val _showAllPasses = MutableStateFlow(false)
    val showAllPasses: StateFlow<Boolean> = _showAllPasses.asStateFlow()

    private val _passes = MutableStateFlow<List<Pass>?>(null)
    val passes: StateFlow<List<Pass>?> = _passes.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private var passJob: Job? = null

    init {
        viewModelScope.launch {
            repository.loadCache()
            qsoLog.load()
            val stale = System.currentTimeMillis() - c.settings.lastTleUpdate.first() > 24 * 3_600_000L
            if (!repository.hasData || stale) refresh()
        }
        viewModelScope.launch {
            combine(repository.tles, observer, settings, _showAllPasses) { t, o, s, all -> Quad(t, o.observer, s, all) }
                .distinctUntilChanged { a, b ->
                    a.tles === b.tles && a.obs == b.obs && a.s.favorites == b.s.favorites &&
                        a.s.minElevationDeg == b.s.minElevationDeg && a.all == b.all
                }
                .collect { q -> recomputePasses(q.tles, q.obs, q.s, q.all) }
        }
    }

    private data class Quad(val tles: List<Tle>, val obs: Observer, val s: AppSettings, val all: Boolean)

    private fun recomputePasses(tles: List<Tle>, obs: Observer, s: AppSettings, all: Boolean) {
        passJob?.cancel()
        passJob = viewModelScope.launch {
            _passes.value = null
            val list = withContext(Dispatchers.Default) {
                val now = System.currentTimeMillis()
                val sats = if (all) tles else tles.filter { it.catalogNumber in s.favorites }
                sats.flatMap { tle ->
                    runCatching { PassPredictor(Tracker(tle), obs).nextPasses(now - 15 * 60_000L, 48.0, s.minElevationDeg) }
                        .getOrDefault(emptyList())
                }.filter { it.losMillis > now }.sortedBy { it.aosMillis }
            }
            _passes.value = list
        }
    }

    fun refresh() {
        viewModelScope.launch {
            val err = repository.refresh()
            _message.value = err
            if (err == null) RefreshWorker.runOnce(getApplication(), refreshData = false)
        }
    }

    fun consumeMessage() { _message.value = null }

    fun setShowAllPasses(v: Boolean) { _showAllPasses.value = v }

    fun onLocationPermissionChanged() {
        locationPermission.value = LocationHelper.hasPermission(getApplication())
    }

    fun toggleFavorite(norad: Int) = updateSettings { s ->
        s.copy(favorites = if (norad in s.favorites) s.favorites - norad else s.favorites + norad)
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            c.settings.update(transform)
            RefreshWorker.runOnce(getApplication(), refreshData = false)
        }
    }

    fun tle(norad: Int): Tle? = repository.tles.value.firstOrNull { it.catalogNumber == norad }

    fun addQso(q: Qso) { viewModelScope.launch { qsoLog.add(q) } }
    fun deleteQso(id: Long) { viewModelScope.launch { qsoLog.delete(id) } }
}
