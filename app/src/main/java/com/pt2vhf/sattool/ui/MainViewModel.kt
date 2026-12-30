package com.pt2vhf.sattool.ui

import com.pt2vhf.sattool.data.ModeClass
import com.pt2vhf.sattool.data.hasMode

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
import com.pt2vhf.sattool.core.notEnded
import com.pt2vhf.sattool.data.AppSettings
import com.pt2vhf.sattool.data.AmsatRules
import com.pt2vhf.sattool.data.AmsatSnapshot
import com.pt2vhf.sattool.core.Amsat
import com.pt2vhf.sattool.core.AmsatBadge
import com.pt2vhf.sattool.data.LocationHelper
import com.pt2vhf.sattool.data.SiteRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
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
/** Satellites AMSAT confirmed in use (Heard or Crew Active) in the last 30 days. */
const val FILTER_ACTIVE30 = "active30"

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val c = app.container
    val repository = c.repository
    val qsoLog = c.qsoLog
    val amsat = c.amsat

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

    /** Pass list operating-mode filter; null = any mode. */
    private val _passMode = MutableStateFlow<ModeClass?>(null)
    val passMode: StateFlow<ModeClass?> = _passMode.asStateFlow()

    private val _passes = MutableStateFlow<List<Pass>?>(null)

    /** Re-checked every second, so a pass leaves the list right at its LOS (also after the phone slept). */
    private fun dropEnded(list: List<Pass>?) = flow {
        if (list == null) { emit(null); return@flow }
        var left: List<Pass> = list
        while (true) {
            val now = System.currentTimeMillis()
            left = left.notEnded(now)
            emit(left)
            if (left.isEmpty()) break
            delay(1_000L)
        }
    }.distinctUntilChanged { a, b -> a?.size == b?.size }

    /**
     * Predicted passes that are not over yet, without the satellites hidden by the AMSAT "Not Heard" option.
     * A pass disappears at LOS; the satellite comes back with its next pass, already further down the list.
     */
    val passes: StateFlow<List<Pass>?> = combine(_passes, amsat.snapshot, settings) { list, snap, s ->
        list?.filterNot { AmsatRules.hide(s.hideNotHeard, snap, it.catalogNumber, it.satName) }
    }.flatMapLatest { dropEnded(it) }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Bumped every 6 h so the 48 h prediction window keeps moving forward while the app stays open. */
    private val horizonTick = MutableStateFlow(0)

    /** Status badge of a satellite from the last AMSAT copy (null = not in AMSAT's list or no data yet). */
    /** Time of the last "Heard"/"Crew Active" report in 30 days, or null. */
    fun amsatLastInUse(snap: AmsatSnapshot?, norad: Int, name: String): Long? = Amsat.lastInUse(AmsatRules.entries(snap, norad, name))

    fun amsatBadge(snap: AmsatSnapshot?, norad: Int, name: String, s: AppSettings): AmsatBadge? =
        Amsat.badge(AmsatRules.entries(snap, norad, name), AmsatRules.txText(repository.transmitters.value[norad], s.selectedTx[norad]))

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private var passJob: Job? = null

    init {
        // v0.10.0: the default satellites of the Windows app join the favorites once.
        viewModelScope.launch { c.settings.addWindowsDefaultsOnce() }
        // Callsign and e-mail to www.pt2vhf.com, like the other PT2VHF apps; waits for edits in Settings to settle.
        viewModelScope.launch {
            c.settings.settings.map { it.callsign to it.email }.distinctUntilChanged().collectLatest {
                delay(5_000)
                SiteRegistry.sync(c.settings, c.settings.current())
            }
        }
        // AMSAT status: the site refreshes its copy every 10 min, so do we while the app is open.
        viewModelScope.launch {
            while (true) {
                amsat.refreshIfOlder()
                delay(10 * 60_000L)
            }
        }
        viewModelScope.launch {
            repository.loadCache()
            qsoLog.load()
            val stale = System.currentTimeMillis() - c.settings.lastTleUpdate.first() > 24 * 3_600_000L
            val noCategories = repository.categories.value.isEmpty()
            if (!repository.hasData || stale || noCategories) refresh()
        }
        viewModelScope.launch {
            while (true) {
                delay(6 * 3_600_000L)
                horizonTick.value++
            }
        }
        viewModelScope.launch {
            // The AMSAT copy only matters to the "in use (30 d)" filter; other filters ignore its updates.
            val amsatKey = combine(_passFilter, amsat.snapshot) { f, snap -> if (f == FILTER_ACTIVE30) snap else null }
            val modeTx = combine(_passMode, repository.transmitters, horizonTick, amsatKey) { m, tx, h, a -> Triple(m, tx, h to a) }
            combine(repository.tles, observer, settings, _passFilter, modeTx) { t, o, s, f, mt ->
                Quad(t, o.observer, s, f, mt.first, mt.second, mt.third.first, mt.third.second)
            }
                .distinctUntilChanged { a, b ->
                    a.tles === b.tles && a.obs == b.obs && a.s.favorites == b.s.favorites &&
                        a.s.minElevationDeg == b.s.minElevationDeg && a.filter == b.filter && a.mode == b.mode && a.tx === b.tx &&
                        a.horizon == b.horizon && a.amsat === b.amsat
                }
                .collect { q -> recomputePasses(q.tles, q.obs, q.s, q.filter, q.mode) }
        }
    }

    private data class Quad(val tles: List<Tle>, val obs: Observer, val s: AppSettings, val filter: String, val mode: ModeClass?, val tx: Any?, val horizon: Int, val amsat: Any?)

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
            FILTER_ACTIVE30 -> {
                val snap = amsat.snapshot.value
                tles.filter { AmsatRules.inUse30(snap, it.catalogNumber, it.name) }
            }
            else -> tles.filter { cats[it.catalogNumber]?.contains(filter) == true }
        }
    }

    /** Keeps the satellites with an active transmitter in [mode]; null keeps all. */
    fun filterByMode(tles: List<Tle>, mode: ModeClass?): List<Tle> {
        if (mode == null) return tles
        val tx = repository.transmitters.value
        return tles.filter { t -> tx[t.catalogNumber]?.hasMode(mode) == true }
    }

    private fun recomputePasses(tles: List<Tle>, obs: Observer, s: AppSettings, filter: String, mode: ModeClass?) {
        passJob?.cancel()
        passJob = viewModelScope.launch {
            _passes.value = null
            val list = withContext(Dispatchers.Default) {
                val now = System.currentTimeMillis()
                val sats = filterByMode(filterTles(tles, filter, s.favorites), mode)
                sats.flatMap { tle ->
                    runCatching { PassPredictor(Tracker(tle), obs).nextPasses(now - 15 * 60_000L, 48.0, s.minElevationDeg) }
                        .getOrDefault(emptyList())
                }.notEnded(now).sortedBy { it.aosMillis }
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
    fun setPassMode(m: ModeClass?) { _passMode.value = m }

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
