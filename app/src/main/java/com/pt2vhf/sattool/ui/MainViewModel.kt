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

const val FILTER_FAVORITES = "fav"
const val FILTER_ALL = "all"
const val FILTER_SSTV = "sstv"

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val c = app.container
    val repository = c.repository
    val qsoLog = c.qsoLog

    val settings: StateFlow<AppSettings> = c.settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    /** Null until the stored settings have been read (avoids flashing onboarding). */
    val storedSettings: StateFlow<AppSettings?> = c.settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)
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

    /** Pass list filter: [FILTER_FAVORITES], [FILTER_ALL] or a CelesTrak group name. */
    private val _passFilter = MutableStateFlow(FILTER_FAVORITES)
    val passFilter: StateFlow<String> = _passFilter.asStateFlow()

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
            val noCategories = repository.categories.value.isEmpty()
            if (!repository.hasData || stale || noCategories) refresh()
        }
        viewModelScope.launch {
            combine(repository.tles, observer, settings, _passFilter) { t, o, s, f -> Quad(t, o.observer, s, f) }
                .distinctUntilChanged { a, b ->
                    a.tles === b.tles && a.obs == b.obs && a.s.favorites == b.s.favorites &&
                        a.s.minElevationDeg == b.s.minElevationDeg && a.filter == b.filter
                }
                .collect { q -> recomputePasses(q.tles, q.obs, q.s, q.filter) }
        }
    }

    private data class Quad(val tles: List<Tle>, val obs: Observer, val s: AppSettings, val filter: String)

    /** Applies a favorites/all/category filter to a TLE list. */
    fun filterTles(tles: List<Tle>, filter: String, favorites: Set<Int>): List<Tle> {
        val cats = repository.categories.value
        return when (filter) {
            FILTER_ALL -> tles
            FILTER_FAVORITES -> tles.filter { it.catalogNumber in favorites }
            FILTER_SSTV -> {
                val tx = repository.transmitters.value
                tles.filter { t -> tx[t.catalogNumber]?.any { it.isSstv } == true }
            }
            else -> tles.filter { cats[it.catalogNumber]?.contains(filter) == true }
        }
    }

    private fun recomputePasses(tles: List<Tle>, obs: Observer, s: AppSettings, filter: String) {
        passJob?.cancel()
        passJob = viewModelScope.launch {
            _passes.value = null
            val list = withContext(Dispatchers.Default) {
                val now = System.currentTimeMillis()
                val sats = filterTles(tles, filter, s.favorites)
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

    fun setPassFilter(f: String) { _passFilter.value = f }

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
