package com.example.sidsmobilescout.khata

import com.example.sidsmobilescout.data.khata.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Unit test suite specifically testing Room database engine persistence,
 * synchronized mutating DAO methods, ID-based deletions, and multi-threaded concurrency safety.
 */
class KhataRoomPersistenceTest {

    private lateinit var database: SidsDatabase
    private lateinit var engine: SidsDatabaseEngine

    @Before
    fun setup() {
        database = SidsDatabase.createInMemory()
        engine = database as SidsDatabaseEngine
    }

    @Test
    fun testPrepopulatedPlotsInitialization() = runTest {
        val plots = engine.farmPlotDao().getAllPlots().first()
        assertEquals("Must initialize 3 default Pakistani farm plots", 3, plots.size)
        assertTrue(plots.any { it.id == "PLOT-128JB-COTTON" })
        assertTrue(plots.any { it.id == "PLOT-45RB-WHEAT" })
        assertTrue(plots.any { it.id == "PLOT-10ML-SUGARCANE" })
    }

    @Test
    fun testPlotInsertUpdateAndDeleteById() = runTest {
        val newPlot = FarmPlotEntity(
            id = "PLOT-TEST-99",
            name = "Test Orchard Plot",
            cropType = "Citrus",
            acreage = 3.5,
            sowingDate = System.currentTimeMillis(),
            gpsCoordinates = "31.4000, 73.1000"
        )

        // Insert
        engine.insertPlot(newPlot)
        var plots = engine.farmPlotDao().getAllPlots().first()
        assertEquals(4, plots.size)
        assertEquals(newPlot, engine.farmPlotDao().getPlotById("PLOT-TEST-99"))

        // Update
        val updatedPlot = newPlot.copy(acreage = 4.2)
        engine.insertPlot(updatedPlot)
        plots = engine.farmPlotDao().getAllPlots().first()
        assertEquals(4, plots.size)
        assertEquals(4.2, engine.farmPlotDao().getPlotById("PLOT-TEST-99")?.acreage ?: 0.0, 0.001)

        // Delete by ID
        engine.deletePlot("PLOT-TEST-99")
        plots = engine.farmPlotDao().getAllPlots().first()
        assertEquals(3, plots.size)
        assertNull(engine.farmPlotDao().getPlotById("PLOT-TEST-99"))
    }

    @Test
    fun testScoutingLogAndEncountersAtomicPersistence() = runTest {
        val logId = "LOG-PERSIST-101"
        val log = ScoutingLogEntity(
            id = logId,
            plotId = "PLOT-128JB-COTTON",
            timestamp = System.currentTimeMillis(),
            scoutMode = "LIVE_CAM",
            primaryTaxonId = 0,
            confidence = 0.94f,
            infestationCoveragePct = 2.5f,
            etlBreached = true,
            prescribedAction = "Pyriproxyfen 10.8% EC",
            notes = "Persistent scouting unit test"
        )

        val encounters = listOf(
            PestEncounterEntity(
                id = "ENC-101-1",
                scoutingLogId = logId,
                taxonId = 0,
                taxonNameUrdu = "سفید مکھی",
                specimenCount = 15,
                severityLevel = "CRITICAL"
            ),
            PestEncounterEntity(
                id = "ENC-101-2",
                scoutingLogId = logId,
                taxonId = 18,
                taxonNameUrdu = "لیڈی برڈ",
                specimenCount = 2,
                severityLevel = "BENEFICIAL"
            )
        )

        engine.insertScoutingLog(log)
        engine.insertEncounters(encounters)

        val allLogs = engine.scoutingDao().getAllScoutingLogs().first()
        assertEquals(1, allLogs.size)
        assertEquals(logId, allLogs[0].id)

        val plotLogs = engine.scoutingDao().getScoutingLogsForPlot("PLOT-128JB-COTTON").first()
        assertEquals(1, plotLogs.size)

        val retrievedEncounters = engine.scoutingDao().getEncountersForLog(logId).first()
        assertEquals(2, retrievedEncounters.size)

        // Delete scouting log by ID cascades to remove associated encounters
        engine.deleteScoutingLog(logId)
        val afterDeleteLogs = engine.scoutingDao().getAllScoutingLogs().first()
        val afterDeleteEncounters = engine.scoutingDao().getEncountersForLog(logId).first()
        assertTrue("Scouting logs must be empty after deletion", afterDeleteLogs.isEmpty())
        assertTrue("Encounters must be cleaned up on log deletion", afterDeleteEncounters.isEmpty())
    }

    @Test
    fun testTreatmentAndLedgerAtomicPersistence() = runTest {
        val trtId = "TRT-PERSIST-202"
        val treatment = TreatmentLogEntity(
            id = trtId,
            plotId = "PLOT-128JB-COTTON",
            timestamp = System.currentTimeMillis(),
            targetTaxonId = 4,
            chemicalName = "Chlorantraniliprole 18.5% SC",
            iracMoa = "Group 28",
            acreDose = "50ml/acre",
            tankCount = 5,
            phiDays = 14,
            costPkr = 3200.0,
            notes = "Persistence test treatment"
        )

        val entryId = "LEDGER-PERSIST-303"
        val entry = FarmLedgerEntity(
            id = entryId,
            plotId = "PLOT-128JB-COTTON",
            timestamp = System.currentTimeMillis(),
            entryType = "EXPENSE",
            category = "PESTICIDE",
            amountPkr = 3200.0,
            notes = "Auto-debit for treatment $trtId"
        )

        engine.insertTreatment(treatment)
        engine.insertEntry(entry)

        val treatments = engine.treatmentDao().getAllTreatments().first()
        assertEquals(1, treatments.size)
        assertEquals(trtId, treatments[0].id)

        val entries = engine.farmLedgerDao().getAllEntries().first()
        assertEquals(1, entries.size)
        assertEquals(entryId, entries[0].id)

        val expenses = engine.farmLedgerDao().getTotalExpenses("PLOT-128JB-COTTON").first()
        assertEquals(3200.0, expenses ?: 0.0, 0.001)

        // Delete treatment and entry by ID
        engine.deleteTreatment(trtId)
        engine.deleteEntry(entryId)

        assertTrue(engine.treatmentDao().getAllTreatments().first().isEmpty())
        assertTrue(engine.farmLedgerDao().getAllEntries().first().isEmpty())
    }

    @Test
    fun testClearAllTables() = runTest {
        engine.insertScoutingLog(
            ScoutingLogEntity(
                id = "LOG-CLEAR-1",
                plotId = "PLOT-128JB-COTTON",
                timestamp = System.currentTimeMillis(),
                scoutMode = "LIVE_CAM",
                primaryTaxonId = 0,
                confidence = 0.9f,
                infestationCoveragePct = 1.0f,
                etlBreached = false,
                prescribedAction = "Conserve"
            )
        )
        engine.insertTreatment(
            TreatmentLogEntity(
                id = "TRT-CLEAR-1",
                plotId = "PLOT-128JB-COTTON",
                timestamp = System.currentTimeMillis(),
                targetTaxonId = 0,
                chemicalName = "Test",
                iracMoa = "Test",
                acreDose = "100ml",
                tankCount = 1,
                phiDays = 7,
                costPkr = 500.0
            )
        )
        engine.insertEntry(
            FarmLedgerEntity(
                id = "LEDGER-CLEAR-1",
                plotId = "PLOT-128JB-COTTON",
                timestamp = System.currentTimeMillis(),
                entryType = "INCOME",
                category = "HARVEST",
                amountPkr = 25000.0
            )
        )

        assertFalse(engine.scoutingDao().getAllScoutingLogs().first().isEmpty())
        assertFalse(engine.treatmentDao().getAllTreatments().first().isEmpty())
        assertFalse(engine.farmLedgerDao().getAllEntries().first().isEmpty())

        engine.clearAllTables()

        assertTrue(engine.scoutingDao().getAllScoutingLogs().first().isEmpty())
        assertTrue(engine.treatmentDao().getAllTreatments().first().isEmpty())
        assertTrue(engine.farmLedgerDao().getAllEntries().first().isEmpty())
    }

    @Test
    fun testMultiThreadedDatabaseEngineConcurrencyLock() = runTest {
        val totalOperations = 50
        val insertedLogIds = ConcurrentLinkedQueue<String>()
        val insertedTrtIds = ConcurrentLinkedQueue<String>()

        withContext(Dispatchers.Default) {
            coroutineScope {
                val jobs = mutableListOf<Job>()
                repeat(totalOperations) { i ->
                    jobs += launch {
                        val logId = "LOG-CONC-$i-${UUID.randomUUID()}"
                        engine.insertScoutingLog(
                            ScoutingLogEntity(
                                id = logId,
                                plotId = "PLOT-128JB-COTTON",
                                timestamp = System.currentTimeMillis() + i,
                                scoutMode = "LIVE_CAM",
                                primaryTaxonId = i % 22,
                                confidence = 0.85f,
                                infestationCoveragePct = 1.0f + (i % 10),
                                etlBreached = (i % 2 == 0),
                                prescribedAction = "Protocol $i"
                            )
                        )
                        insertedLogIds.add(logId)
                    }

                    jobs += launch {
                        val trtId = "TRT-CONC-$i-${UUID.randomUUID()}"
                        engine.insertTreatment(
                            TreatmentLogEntity(
                                id = trtId,
                                plotId = "PLOT-128JB-COTTON",
                                timestamp = System.currentTimeMillis() + i,
                                targetTaxonId = i % 22,
                                chemicalName = "Chem-$i",
                                iracMoa = "Moa-$i",
                                acreDose = "100ml",
                                tankCount = 2,
                                phiDays = 7,
                                costPkr = 1000.0 + i
                            )
                        )
                        insertedTrtIds.add(trtId)
                    }
                }
                jobs.joinAll()
            }
        }

        val allLogs = engine.scoutingDao().getAllScoutingLogs().first()
        val allTreatments = engine.treatmentDao().getAllTreatments().first()

        assertEquals("All concurrent scouting logs must be deterministically preserved", totalOperations, allLogs.size)
        assertEquals("All concurrent treatments must be deterministically preserved", totalOperations, allTreatments.size)
        assertEquals(insertedLogIds.toSet(), allLogs.map { it.id }.toSet())
        assertEquals(insertedTrtIds.toSet(), allTreatments.map { it.id }.toSet())
    }
}
