package com.example.sidsmobilescout.ui.khata

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.sidsmobilescout.data.khata.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

enum class KhataTab(val title: String, val icon: String) {
    SCOUTING_HISTORY("Scouts", "🔍"),
    TREATMENTS_PHI("Treatments & PHI", "🌾"),
    FARM_LEDGER("Ledger", "💰"),
    FARM_PLOTS("Plots", "🗺️")
}

class FarmerKhataViewModel(
    private val repository: KhataRepositoryContract
) : ViewModel() {

    private val _selectedTab = MutableStateFlow(KhataTab.SCOUTING_HISTORY)
    val selectedTab: StateFlow<KhataTab> = _selectedTab.asStateFlow()

    private val _selectedPlotId = MutableStateFlow<String?>(null) // null = all plots
    val selectedPlotId: StateFlow<String?> = _selectedPlotId.asStateFlow()

    val plots: StateFlow<List<FarmPlotEntity>> = repository.getAllPlots()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val scoutingLogs: StateFlow<List<ScoutingLogEntity>> = combine(
        repository.getAllScoutingLogs(),
        _selectedPlotId
    ) { logs, plotId ->
        if (plotId == null) logs else logs.filter { it.plotId == plotId }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val treatments: StateFlow<List<TreatmentLogEntity>> = combine(
        repository.getAllTreatments(),
        _selectedPlotId
    ) { trts, plotId ->
        if (plotId == null) trts else trts.filter { it.plotId == plotId }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activePhiTreatments: StateFlow<List<TreatmentLogEntity>> = repository.getActiveTreatmentsInPhi()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val ledgerEntries: StateFlow<List<FarmLedgerEntity>> = combine(
        repository.getAllLedgerEntries(),
        _selectedPlotId
    ) { entries, plotId ->
        if (plotId == null) entries else entries.filter { it.plotId == plotId }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val totalExpenses: StateFlow<Double> = ledgerEntries.map { entries ->
        entries.filter { it.entryType == "EXPENSE" }.sumOf { it.amountPkr }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0.0)

    val totalIncome: StateFlow<Double> = ledgerEntries.map { entries ->
        entries.filter { it.entryType == "INCOME" }.sumOf { it.amountPkr }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0.0)

    val netBalance: StateFlow<Double> = combine(totalIncome, totalExpenses) { inc, exp ->
        inc - exp
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0.0)

    fun selectTab(tab: KhataTab) {
        _selectedTab.value = tab
    }

    fun selectPlot(plotId: String?) {
        _selectedPlotId.value = plotId
    }

    fun addPlot(name: String, cropType: String, acreage: Double, gps: String = "31.4504, 73.1350") {
        viewModelScope.launch {
            val plot = FarmPlotEntity(
                name = name,
                cropType = cropType,
                acreage = acreage,
                sowingDate = System.currentTimeMillis(),
                gpsCoordinates = gps
            )
            repository.insertPlot(plot)
        }
    }

    fun addLedgerEntry(plotId: String, entryType: String, category: String, amount: Double, party: String, notes: String?) {
        viewModelScope.launch {
            val entry = FarmLedgerEntity(
                plotId = plotId,
                timestamp = System.currentTimeMillis(),
                entryType = entryType,
                category = category,
                amountPkr = amount,
                partyName = party,
                notes = notes
            )
            repository.addLedgerEntry(entry)
        }
    }

    suspend fun exportCsv(): String {
        return repository.exportKhataCsv()
    }

    companion object {
        fun create(context: Context): FarmerKhataViewModel {
            val repo = KhataRepository.getInstance(context)
            return FarmerKhataViewModel(repo)
        }
    }
}
