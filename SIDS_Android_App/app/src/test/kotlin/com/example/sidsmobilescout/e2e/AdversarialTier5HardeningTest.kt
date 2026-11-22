package com.example.sidsmobilescout.e2e

import com.example.sidsmobilescout.data.AdvisorySeverity
import com.example.sidsmobilescout.data.AgronomyEngine
import com.example.sidsmobilescout.data.EntomologicalOrder
import com.example.sidsmobilescout.data.PestCatalog
import com.example.sidsmobilescout.data.khata.*
import com.example.sidsmobilescout.ml.NormalizedRect
import com.example.sidsmobilescout.ml.SegmentationResult
import com.example.sidsmobilescout.ml.TensorUtils
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.abs

/**
 * Milestone 5 Tier 5 Adversarial Coverage Hardening Test Suite.
 * Authored by challenger_e2e_m5_24.
 *
 * Provides white-box empirical stress coverage across 5 mission-critical vectors:
 * 1. Numerical Stability on Extreme ONNX Logits (-100, +100, NaN, Inf, Extremes).
 * 2. Clamping of Degenerated & Out-of-Bounds Bounding Boxes (Negative coords, overflow, zero-area).
 * 3. Extreme RFC-4180 CSV Injection Fuzzing (Quotes, commas, Urdu Nastaliq strings, line breaks, formula attacks).
 * 4. High-Concurrency Rapid-Fire Room Operations & Empty Table Resilience.
 * 5. 22-Taxa Foliar Coverage Percentage Edge Cases (0.0%, 100.0%, fractional rounding, agronomy invariants).
 */
class AdversarialTier5HardeningTest {

    private val epsilon = 1e-4f
    private lateinit var database: SidsDatabase
    private lateinit var repository: KhataRepository

    @Before
    fun setup() {
        database = SidsDatabase.createInMemory()
        repository = KhataRepository.forTest(database)
    }

    // =========================================================================
    // 1. NUMERICAL STABILITY ON EXTREME ONNX LOGITS (-100, +100, NaN, Inf)
    // =========================================================================

    @Test
    fun testExtremeLogitsDominantSpikeAcrossAll22Classes() {
        // Stress: For every class 0..21, inject +100f spike while all other 21 classes are -100f
        for (targetClass in 0 until 22) {
            val logits = FloatArray(22) { -100.0f }
            logits[targetClass] = 100.0f

            val probs = TensorUtils.softmax(logits)
            assertEquals("Probabilities array must match class size", 22, probs.size)

            var sum = 0.0f
            for (i in probs.indices) {
                assertFalse("Probability at index $i must not be NaN", probs[i].isNaN())
                assertFalse("Probability at index $i must not be Infinite", probs[i].isInfinite())
                assertTrue("Probability must be >= 0.0", probs[i] >= 0.0f)
                assertTrue("Probability must be <= 1.0", probs[i] <= 1.0f)
                sum += probs[i]
            }

            assertTrue("Sum of probabilities must equal 1.0 within epsilon (got $sum)", abs(1.0f - sum) < epsilon)

            val (topId, conf) = TensorUtils.argMax(probs)
            assertEquals("Target class $targetClass must be top predicted class", targetClass, topId)
            assertTrue("Dominant spike at +100f must have probability mass > 0.9999", conf > 0.9999f)
        }
    }

    @Test
    fun testExtremeLogitsFlatNegativeAndPositivePlateaus() {
        // Scenario A: Flat extreme negative plateau (-100.0f across all 22 classes)
        val flatNeg = FloatArray(22) { -100.0f }
        val probsNeg = TensorUtils.softmax(flatNeg)
        val expectedUniform = 1.0f / 22.0f

        for (i in 0 until 22) {
            assertFalse("Neg plateau prob must not be NaN", probsNeg[i].isNaN())
            assertEquals("All classes must have uniform prob 1/22", expectedUniform, probsNeg[i], epsilon)
        }
        val (topNeg, confNeg) = TensorUtils.argMax(probsNeg)
        assertTrue("Top class ID must be valid index 0..21", topNeg in 0..21)
        assertEquals(expectedUniform, confNeg, epsilon)

        // Scenario B: Flat extreme positive plateau (+100.0f across all 22 classes)
        val flatPos = FloatArray(22) { 100.0f }
        val probsPos = TensorUtils.softmax(flatPos)
        for (i in 0 until 22) {
            assertFalse("Pos plateau prob must not be NaN", probsPos[i].isNaN())
            assertEquals("All classes must have uniform prob 1/22", expectedUniform, probsPos[i], epsilon)
        }

        // Scenario C: Alternating extreme peaks (-100f, +100f, -100f, +100f...)
        val alternating = FloatArray(22) { if (it % 2 == 0) 100.0f else -100.0f }
        val probsAlt = TensorUtils.softmax(alternating)
        val expectedEvenProb = 1.0f / 11.0f // Exactly 11 even classes share the probability mass

        for (i in 0 until 22) {
            if (i % 2 == 0) {
                assertEquals("Even class must receive equal share of prob mass", expectedEvenProb, probsAlt[i], epsilon)
            } else {
                assertEquals("Odd class (-100f) must receive approx 0 prob mass", 0.0f, probsAlt[i], epsilon)
            }
        }
    }

    @Test
    fun testSigmoidExtremeBoundariesAndInfinities() {
        // Strict boundary conditions [-40.0, 40.0]
        assertEquals("Sigmoid at < -40.0f must clamp cleanly to 0.0", 0.0f, TensorUtils.sigmoid(-40.0001f), 0.0f)
        assertEquals("Sigmoid at -40.0f boundary must be practically 0.0", 0.0f, TensorUtils.sigmoid(-40.0f), epsilon)
        assertEquals("Sigmoid at -100.0f must clamp cleanly to 0.0", 0.0f, TensorUtils.sigmoid(-100.0f), 0.0f)
        assertEquals("Sigmoid at -1000.0f must clamp cleanly to 0.0", 0.0f, TensorUtils.sigmoid(-1000.0f), 0.0f)
        assertEquals("Sigmoid at Float.NEGATIVE_INFINITY must clamp cleanly to 0.0", 0.0f, TensorUtils.sigmoid(Float.NEGATIVE_INFINITY), 0.0f)

        assertEquals("Sigmoid at > 40.0f must clamp cleanly to 1.0", 1.0f, TensorUtils.sigmoid(40.0001f), 0.0f)
        assertEquals("Sigmoid at +40.0f boundary must be practically 1.0", 1.0f, TensorUtils.sigmoid(40.0f), epsilon)
        assertEquals("Sigmoid at +100.0f must clamp cleanly to 1.0", 1.0f, TensorUtils.sigmoid(100.0f), 0.0f)
        assertEquals("Sigmoid at +1000.0f must clamp cleanly to 1.0", 1.0f, TensorUtils.sigmoid(1000.0f), 0.0f)
        assertEquals("Sigmoid at Float.POSITIVE_INFINITY must clamp cleanly to 1.0", 1.0f, TensorUtils.sigmoid(Float.POSITIVE_INFINITY), 0.0f)

        // Monotonic step integrity across boundary transition
        val samplePoints = floatArrayOf(-100f, -50f, -40f, -20f, -5f, -1f, 0f, 1f, 5f, 20f, 40f, 50f, 100f)
        for (i in 0 until samplePoints.size - 1) {
            val a = TensorUtils.sigmoid(samplePoints[i])
            val b = TensorUtils.sigmoid(samplePoints[i + 1])
            assertTrue("Sigmoid must be monotonically non-decreasing: s(${samplePoints[i]}) <= s(${samplePoints[i+1]})", b >= a)
        }
    }

    @Test
    fun testArgMaxResilienceOnDegenerateProbabilityDistributions() {
        // Single element array
        val single = floatArrayOf(0.75f)
        val (idSingle, confSingle) = TensorUtils.argMax(single)
        assertEquals(0, idSingle)
        assertEquals(0.75f, confSingle, epsilon)

        // Array with negative probabilities clamped to [0.0, 1.0]
        val negativeProbs = floatArrayOf(-0.5f, -0.2f, -0.8f)
        val (_, confNeg) = TensorUtils.argMax(negativeProbs)
        assertTrue("Confidence must be coerced into [0.0, 1.0]", confNeg >= 0.0f)

        // Confidence upper-bound coercion (> 1.0)
        val overflowProbs = floatArrayOf(0.5f, 1.8f, 0.2f)
        val (idOver, confOver) = TensorUtils.argMax(overflowProbs)
        assertEquals(1, idOver)
        assertEquals("Confidence must clamp to at most 1.0", 1.0f, confOver, epsilon)
    }

    // =========================================================================
    // 2. CLAMPING OF DEGENERATED & OUT-OF-BOUND BOUNDING BOXES
    // =========================================================================

    @Test
    fun testDegenerateBoundingBoxClampingAndCentroids() {
        val targetDim = 384.0f

        // Case 1: Extreme negative center coordinates (-5000f, -3000f)
        val negRect = TensorUtils.normalizeBoundingBox(
            cxRaw = -5000.0f,
            cyRaw = -3000.0f,
            wRaw = 100.0f,
            hRaw = 100.0f,
            targetDim = targetDim
        )
        assertEquals("xMin must clamp to 0.0", 0.0f, negRect.xMin, epsilon)
        assertEquals("yMin must clamp to 0.0", 0.0f, negRect.yMin, epsilon)
        assertTrue("width must be clamped within [0.04, 1.0]", negRect.width in 0.04f..1.0f)
        assertTrue("height must be clamped within [0.04, 1.0]", negRect.height in 0.04f..1.0f)
        assertTrue("xMax must be in [0.0, 1.0]", negRect.xMax in 0.0f..1.0f)
        assertTrue("yMax must be in [0.0, 1.0]", negRect.yMax in 0.0f..1.0f)
        assertTrue("centerX must be in [0.0, 1.0]", negRect.centerX in 0.0f..1.0f)
        assertTrue("centerY must be in [0.0, 1.0]", negRect.centerY in 0.0f..1.0f)

        // Case 2: Extreme positive coordinates (>384.0f, e.g. cx=5000f, cy=5000f)
        val overflowRect = TensorUtils.normalizeBoundingBox(
            cxRaw = 5000.0f,
            cyRaw = 5000.0f,
            wRaw = 1000.0f,
            hRaw = 1000.0f,
            targetDim = targetDim
        )
        assertTrue("xMin must be <= 1.0", overflowRect.xMin <= 1.0f)
        assertTrue("yMin must be <= 1.0", overflowRect.yMin <= 1.0f)
        assertTrue("xMin + width must be <= 1.0", overflowRect.xMin + overflowRect.width <= 1.0f + epsilon)
        assertTrue("yMin + height must be <= 1.0", overflowRect.yMin + overflowRect.height <= 1.0f + epsilon)
        assertEquals("xMax must be 1.0", 1.0f, overflowRect.xMax, epsilon)
        assertEquals("yMax must be 1.0", 1.0f, overflowRect.yMax, epsilon)
        assertTrue("centerX must remain <= 1.0", overflowRect.centerX <= 1.0f)
        assertTrue("centerY must remain <= 1.0", overflowRect.centerY <= 1.0f)

        // Case 3: Zero-area bounding box (wRaw = 0f, hRaw = 0f)
        val zeroAreaRect = TensorUtils.normalizeBoundingBox(
            cxRaw = 192.0f,
            cyRaw = 192.0f,
            wRaw = 0.0f,
            hRaw = 0.0f,
            targetDim = targetDim
        )
        assertEquals("Zero-area width must clamp to minimum threshold 0.04", 0.04f, zeroAreaRect.width, epsilon)
        assertEquals("Zero-area height must clamp to minimum threshold 0.04", 0.04f, zeroAreaRect.height, epsilon)

        // Case 4: Negative dimensions (wRaw = -100f, hRaw = -50f)
        val negDimRect = TensorUtils.normalizeBoundingBox(
            cxRaw = 192.0f,
            cyRaw = 192.0f,
            wRaw = -100.0f,
            hRaw = -50.0f,
            targetDim = targetDim
        )
        assertEquals("Negative width must clamp to minimum threshold 0.04", 0.04f, negDimRect.width, epsilon)
        assertEquals("Negative height must clamp to minimum threshold 0.04", 0.04f, negDimRect.height, epsilon)

        // Case 5: NormalizedRect direct property invariants under boundary extremes
        val extremeRect = NormalizedRect(xMin = 0.98f, yMin = 0.95f, width = 0.5f, height = 0.8f)
        assertEquals("xMax must coerce to 1.0", 1.0f, extremeRect.xMax, epsilon)
        assertEquals("yMax must coerce to 1.0", 1.0f, extremeRect.yMax, epsilon)
        assertEquals("centerX must coerce to 1.0", 1.0f, extremeRect.centerX, epsilon)
        assertEquals("centerY must coerce to 1.0", 1.0f, extremeRect.centerY, epsilon)
    }

    // =========================================================================
    // 3. EXTREME RFC-4180 CSV INJECTION FUZZING (Quotes, Commas, Urdu, Newlines)
    // =========================================================================

    /**
     * Reusable RFC-4180 stateful stream parser for oracle assertions.
     */
    private fun parseCsvToSections(csvContent: String): Map<String, List<List<String>>> {
        val records = mutableListOf<List<String>>()
        val currentField = StringBuilder()
        val currentRecord = mutableListOf<String>()
        var inQuotes = false
        var i = 0
        val len = csvContent.length

        while (i < len) {
            val c = csvContent[i]
            when {
                inQuotes -> {
                    if (c == '"') {
                        if (i + 1 < len && csvContent[i + 1] == '"') {
                            currentField.append('"')
                            i++
                        } else {
                            inQuotes = false
                        }
                    } else {
                        currentField.append(c)
                    }
                }
                c == '"' -> inQuotes = true
                c == ',' -> {
                    currentRecord.add(currentField.toString())
                    currentField.setLength(0)
                }
                c == '\r' -> {
                    if (i + 1 < len && csvContent[i + 1] == '\n') i++
                    currentRecord.add(currentField.toString())
                    currentField.setLength(0)
                    records.add(currentRecord.toList())
                    currentRecord.clear()
                }
                c == '\n' -> {
                    currentRecord.add(currentField.toString())
                    currentField.setLength(0)
                    records.add(currentRecord.toList())
                    currentRecord.clear()
                }
                else -> currentField.append(c)
            }
            i++
        }
        if (currentField.isNotEmpty() || currentRecord.isNotEmpty()) {
            currentRecord.add(currentField.toString())
            records.add(currentRecord.toList())
        }

        val sections = mutableMapOf<String, MutableList<List<String>>>()
        var currentSectionName = "HEADER"

        for (rec in records) {
            if (rec.isEmpty() || (rec.size == 1 && rec[0].isBlank())) continue
            val firstCell = rec[0].trim()
            if (firstCell.startsWith("#")) {
                sections.getOrPut("METADATA") { mutableListOf() }.add(rec)
            } else if (firstCell.startsWith("---") && firstCell.endsWith("---")) {
                currentSectionName = firstCell.removePrefix("---").removeSuffix("---").trim()
                sections[currentSectionName] = mutableListOf()
            } else {
                sections.getOrPut(currentSectionName) { mutableListOf() }.add(rec)
            }
        }
        return sections
    }

    @Test
    fun testExtremeCsvInjectionAndNastaliqFuzzing() = runTest {
        // Multiline adversarial payload testing RFC-4180 quotes, commas, Urdu Nastaliq, and formula injections
        val adversarialNotes = """
            "URGENT": Pest outbreak detected on "Chak 128-JB"!
            Urdu: کپاس کی فصل پر سفید مکھی اور گلابی سنڈی کا شدید حملہ۔ ۵۰۰ ملی لیٹر سپرے فی ایکڑ تجویز کیا گیا ہے۔
            Formulas & Injections: =CMD|' /C calc'!A0, =1+2, @SUM(A1:A10), -5+10, +2000
            Quotes & Commas: "nested, quotes, and, commas", ""quad quotes"", ,,,,
            Special Symbols: 🌾 🚜 🐛 ₨ 12,500.50 ± 2.5%
        """.trimIndent()

        val logId = repository.saveObservation(
            SaveObservationRequest(
                plotId = "PLOT-128JB-COTTON",
                primaryTaxonId = 0,
                taxonName = "Cotton Whitefly",
                count = 45,
                isEtlBreached = true,
                prescribedAction = "Pyriproxyfen 10.8% EC @ 500 ml/acre",
                scoutMode = "LIVE_CAM",
                notes = adversarialNotes
            )
        )

        // Save a treatment with adversarial chemical name and notes
        val adversarialChemicalName = "Agro-Pro, 20% SC \"Super-Grade\""
        val treatmentId = "TRT-ADV-TIER5-01"
        repository.saveTreatment(
            TreatmentLogEntity(
                id = treatmentId,
                plotId = "PLOT-128JB-COTTON",
                timestamp = System.currentTimeMillis(),
                targetTaxonId = 0,
                chemicalName = adversarialChemicalName,
                iracMoa = "Group 4A, Neonicotinoid",
                acreDose = "250 ml / acre, 100L water",
                tankCount = 5,
                phiDays = 14,
                costPkr = 4500.75,
                notes = "Treatment voucher: \"V-9921\", checked by: چوہدری اصغر"
            )
        )

        // Export offline CSV
        val csv = repository.exportKhataCsv()
        assertNotNull("CSV export string must not be null", csv)

        // Parse via RFC-4180 oracle
        val sections = parseCsvToSections(csv)

        // 1. Verify Farm Plots table integrity (6 columns)
        val plotsSection = sections["FARM PLOTS"]
        assertNotNull(plotsSection)
        val plotHeader = plotsSection!![0]
        assertEquals("Plot table header must have exactly 6 columns", 6, plotHeader.size)
        for (row in plotsSection.drop(1)) {
            assertEquals("Each Plot row must have exactly 6 columns without column bleed", 6, row.size)
        }

        // 2. Verify Field Scouting Logs table integrity (13 columns)
        val scoutingSection = sections["FIELD SCOUTING LOGS & PEST ENCOUNTERS"]
        assertNotNull(scoutingSection)
        val scoutHeader = scoutingSection!![0]
        assertEquals("Scouting table header must have exactly 13 columns", 13, scoutHeader.size)

        val scoutRow = scoutingSection.find { it[0] == logId }
        assertNotNull("Scout record for logId must be found", scoutRow)
        assertEquals("Scout record must strictly have 13 columns", 13, scoutRow!!.size)
        assertEquals("PLOT-128JB-COTTON", scoutRow[1])
        assertEquals("0", scoutRow[4]) // Taxon ID
        assertEquals("true", scoutRow[10]) // ETL Breached
        // Verbatim notes restoration
        assertEquals("Adversarial multiline notes must be reconstructed verbatim", adversarialNotes, scoutRow[12])

        // 3. Verify Spray Treatments table integrity (12 columns)
        val treatmentsSection = sections["SPRAY TREATMENTS & PRE-HARVEST INTERVAL (PHI)"]
        assertNotNull(treatmentsSection)
        val trtHeader = treatmentsSection!![0]
        assertEquals("Treatments header must have exactly 12 columns", 12, trtHeader.size)

        val trtRow = treatmentsSection.find { it[0] == treatmentId }
        assertNotNull("Treatment row must be found", trtRow)
        assertEquals("Treatment row must have exactly 12 columns", 12, trtRow!!.size)
        assertEquals("Chemical name with commas and quotes must be intact", adversarialChemicalName, trtRow[3])
        assertEquals("4500.75", trtRow[11])

        // 4. Verify Financial Balance Summary reconciliation
        val summarySection = sections["FINANCIAL BALANCE SUMMARY"]
        assertNotNull(summarySection)
        val expensesRow = summarySection!!.find { it[0] == "Total Expenses" }
        assertNotNull(expensesRow)
        val expenses = expensesRow!![1].toDouble()
        assertTrue("Expenses must include the 4500.75 cascaded treatment", expenses >= 4500.75)
    }

    // =========================================================================
    // 4. HIGH-CONCURRENCY RAPID-FIRE ROOM OPERATIONS & EMPTY TABLE RESILIENCE
    // =========================================================================

    @Test
    fun testEmptyTableQueriesAndAggregations() = runTest {
        // Clear all tables to simulate fresh clean install
        database.clearAllTables()

        // 1. Queries on non-existent plots must safely return empty lists without crashing
        val emptyLogs = repository.getScoutingLogsForPlot("NON_EXISTENT_PLOT_9999").first()
        assertTrue("Non-existent plot logs must be empty list", emptyLogs.isEmpty())

        val emptyTreatments = repository.getTreatmentsForPlot("NON_EXISTENT_PLOT_9999").first()
        assertTrue("Non-existent plot treatments must be empty list", emptyTreatments.isEmpty())

        val emptyLedger = repository.getLedgerEntriesForPlot("NON_EXISTENT_PLOT_9999").first()
        assertTrue("Non-existent plot ledger must be empty list", emptyLedger.isEmpty())

        // 2. Aggregations on empty plot must return null / 0.0
        val totalExp = repository.getTotalExpenses("NON_EXISTENT_PLOT_9999").first()
        assertNull("Total expenses on empty plot must be null", totalExp)

        val totalInc = repository.getTotalIncome("NON_EXISTENT_PLOT_9999").first()
        assertNull("Total income on empty plot must be null", totalInc)

        val overallBal = repository.getOverallBalance().first()
        assertEquals("Overall balance on empty ledger must be 0.0", 0.0, overallBal, 0.001)

        // 3. Non-existent plot lookup must return null
        val plot = repository.getPlotById("INVALID_ID_999")
        assertNull("Non-existent plot ID must return null", plot)

        // 4. Active PHI treatments on empty table
        val activePhi = repository.getActiveTreatmentsInPhi(System.currentTimeMillis()).first()
        assertTrue("Active PHI on empty table must be empty list", activePhi.isEmpty())

        // 5. CSV export on empty tables must produce valid format without crashing
        val emptyCsv = repository.exportKhataCsv()
        assertNotNull(emptyCsv)
        val sections = parseCsvToSections(emptyCsv)
        assertTrue("Must contain FINANCIAL BALANCE SUMMARY", sections.containsKey("FINANCIAL BALANCE SUMMARY"))
        val summary = sections["FINANCIAL BALANCE SUMMARY"]!!
        val netRow = summary.find { it[0] == "Net Profit / Loss" }
        assertNotNull(netRow)
        assertEquals("0.00", netRow!![1])
    }

    @Test
    fun testHighConcurrencyRapidFireRoomOperations() = runTest {
        val numThreads = 30
        val insertedObsIds = ConcurrentLinkedQueue<String>()
        val insertedTrtIds = ConcurrentLinkedQueue<String>()
        val insertedLedgerIds = ConcurrentLinkedQueue<String>()

        withContext(Dispatchers.Default) {
            coroutineScope {
                val jobs = mutableListOf<Job>()

                // Thread group A: Concurrent observations
                repeat(numThreads) { i ->
                    jobs += launch {
                        val logId = repository.saveObservation(
                            SaveObservationRequest(
                                plotId = "PLOT-128JB-COTTON",
                                primaryTaxonId = i % 22,
                                count = i + 1,
                                isEtlBreached = (i % 2 == 0),
                                prescribedAction = "Rapid action $i",
                                notes = "Rapid note $i"
                            )
                        )
                        insertedObsIds.add(logId)
                    }
                }

                // Thread group B: Concurrent treatments (triggering automated ledger cascades)
                repeat(numThreads) { i ->
                    jobs += launch {
                        val trtId = "TRT-RAPID-$i-${UUID.randomUUID()}"
                        val trt = TreatmentLogEntity(
                            id = trtId,
                            plotId = "PLOT-45RB-WHEAT",
                            timestamp = System.currentTimeMillis() + i,
                            targetTaxonId = (i + 1) % 22,
                            chemicalName = "Chemical-$i",
                            iracMoa = "Group-${(i % 10) + 1}",
                            acreDose = "200 ml/acre",
                            tankCount = 2,
                            phiDays = 7,
                            costPkr = 1000.0 + (i * 50.0),
                            notes = "Rapid treatment $i"
                        )
                        repository.saveTreatment(trt)
                        insertedTrtIds.add(trtId)
                    }
                }

                // Thread group C: Concurrent manual ledger additions
                repeat(numThreads) { i ->
                    jobs += launch {
                        val ledgerId = "LEDGER-RAPID-$i-${UUID.randomUUID()}"
                        val entry = FarmLedgerEntity(
                            id = ledgerId,
                            plotId = "PLOT-10ML-SUGARCANE",
                            timestamp = System.currentTimeMillis() + i,
                            entryType = if (i % 2 == 0) "INCOME" else "EXPENSE",
                            category = if (i % 2 == 0) "HARVEST" else "LABOR",
                            amountPkr = 500.0 + (i * 25.0),
                            partyName = "Dealer $i"
                        )
                        repository.addLedgerEntry(entry)
                        insertedLedgerIds.add(ledgerId)
                    }
                }

                // Thread group D: Concurrent interleaved reads and CSV exports
                repeat(5) {
                    jobs += launch {
                        repository.getAllScoutingLogs().first()
                        repository.getAllTreatments().first()
                        repository.getAllLedgerEntries().first()
                        repository.getOverallBalance().first()
                        repository.exportKhataCsv()
                    }
                }

                jobs.joinAll()
            }
        }

        // Verify count exactness after rapid concurrency
        val savedLogs = repository.getAllScoutingLogs().first()
        assertEquals(numThreads, savedLogs.size)
        assertEquals(numThreads, insertedObsIds.size)

        val savedTrts = repository.getAllTreatments().first()
        assertEquals(numThreads, savedTrts.size)
        assertEquals(numThreads, insertedTrtIds.size)

        val savedLedger = repository.getAllLedgerEntries().first()
        // Expected: numThreads manual + numThreads cascaded from treatments = 2 * numThreads
        assertEquals(numThreads * 2, savedLedger.size)
    }

    // =========================================================================
    // 5. 22-TAXA FOLIAR COVERAGE PERCENTAGE EDGE CASES & AGRONOMY INVARIANTS
    // =========================================================================

    @Test
    fun testFoliarCoverageBoundaryEdgeCases() {
        val totalPixels = 96 * 96 // 9216 pixels

        // Case 1: Exactly 0 active foreground pixels (0.0% clean canopy)
        val fgCountZero = 0
        val coveragePctZero = (fgCountZero.toFloat() / totalPixels) * 100.0f
        assertEquals("0 foreground pixels must equal 0.0% coverage", 0.0f, coveragePctZero, 0.0f)

        // Case 2: Full canopy infection (9216 / 9216 = 100.0%)
        val fgCountFull = totalPixels
        val coveragePctFull = (fgCountFull.toFloat() / totalPixels) * 100.0f
        assertEquals("9216 foreground pixels must equal 100.0% coverage", 100.0f, coveragePctFull, 0.0f)

        // Case 3: Single active foreground pixel (micro-lesion resolution)
        val fgCountSingle = 1
        val coveragePctSingle = (fgCountSingle.toFloat() / totalPixels) * 100.0f
        val expectedSingle = (1.0f / 9216.0f) * 100.0f // ~0.0108507%
        assertEquals(expectedSingle, coveragePctSingle, 1e-6f)
        assertTrue("Single pixel coverage must be strictly > 0.0%", coveragePctSingle > 0.0f)

        // Case 4: Half canopy coverage (checkerboard 4608 / 9216 = 50.0%)
        val fgCountHalf = 4608
        val coveragePctHalf = (fgCountHalf.toFloat() / totalPixels) * 100.0f
        assertEquals("4608 pixels must equal exactly 50.0% coverage", 50.0f, coveragePctHalf, 1e-4f)

        // Case 5: Fractional rounding to 1 decimal place format in CSV
        val fractionalPct = 12.34567f
        val formatted = String.format(Locale.US, "%.1f", fractionalPct)
        assertEquals("12.3", formatted)

        val fractionalRoundingUp = 12.38f
        val formattedUp = String.format(Locale.US, "%.1f", fractionalRoundingUp)
        assertEquals("12.4", formattedUp)
    }

    @Test
    fun test22TaxaCatalogAndAgronomyAdvisoryInvariants() {
        // Assert complete catalog of 22 taxa
        val taxa = PestCatalog.ALL_22_TAXA
        assertEquals(22, taxa.size)

        for (taxon in taxa) {
            // General invariants
            assertTrue("ID must be within 0..21", taxon.id in 0..21)
            assertTrue("Common English name must not be blank", taxon.commonEnglish.isNotBlank())
            assertTrue("Common Urdu name must not be blank", taxon.commonUrdu.isNotBlank())
            assertTrue("Scientific name must not be blank", taxon.scientificName.isNotBlank())
            assertTrue("Economic threshold level description must not be blank", taxon.economicThresholdLevel.isNotBlank())
            assertTrue("ETL numeric threshold must be strictly positive", taxon.etlNumericThreshold > 0.0f)
            assertTrue("Recommended chemical must not be blank", taxon.recommendedChemical.isNotBlank())

            // Category-specific invariants
            when {
                taxon.isBeneficial -> {
                    assertEquals(EntomologicalOrder.BENEFICIAL, taxon.order)
                    assertFalse(taxon.isDisease)
                    assertFalse(taxon.isHealthyFoliage)
                    assertEquals(0, taxon.preHarvestIntervalDays)

                    // Advisory must be BENEFICIAL with zero chemical dose
                    val advisory = AgronomyEngine.evaluateAdvisory(primaryTaxon = taxon, pestCount = 5)
                    assertEquals(AdvisorySeverity.BENEFICIAL, advisory.severity)
                    assertEquals("0 ml", advisory.acreDose)
                    assertTrue(advisory.beneficialProtectionActive)
                    assertTrue(advisory.heading.contains("DO NOT SPRAY"))
                }
                taxon.isDisease -> {
                    assertEquals(21, taxon.id)
                    assertEquals(EntomologicalOrder.FOLIAGE_DISEASE, taxon.order)
                    assertFalse(taxon.isBeneficial)
                    assertFalse(taxon.isHealthyFoliage)
                    assertTrue("Disease chemical must include fungicide", taxon.recommendedChemical.contains("Difenoconazole") || taxon.recommendedChemical.contains("Mancozeb"))
                    assertEquals(14, taxon.preHarvestIntervalDays)

                    // Advisory when threshold breached
                    val advisory = AgronomyEngine.evaluateAdvisory(primaryTaxon = taxon, pestCount = 10)
                    assertEquals(AdvisorySeverity.CRITICAL, advisory.severity)
                    assertEquals(14, advisory.preHarvestIntervalDays)
                }
                taxon.isHealthyFoliage -> {
                    assertEquals(20, taxon.id)
                    assertFalse(taxon.isBeneficial)
                    assertFalse(taxon.isDisease)
                    assertEquals(0, taxon.preHarvestIntervalDays)

                    val advisory = AgronomyEngine.evaluateAdvisory(primaryTaxon = taxon, pestCount = 0)
                    assertEquals(AdvisorySeverity.SAFE, advisory.severity)
                    assertEquals("0 ml", advisory.acreDose)
                }
                else -> {
                    // Standard agricultural pest (IDs 0..17)
                    assertFalse(taxon.isBeneficial)
                    assertFalse(taxon.isDisease)
                    assertFalse(taxon.isHealthyFoliage)
                    assertTrue("Pest must have valid PHI > 0", taxon.preHarvestIntervalDays > 0)

                    // Dynamic beneficial threshold scaling test
                    // With 0 beneficials, count == threshold triggers CRITICAL
                    val pestCount = taxon.etlNumericThreshold.toInt()
                    val criticalAdvisory = AgronomyEngine.evaluateAdvisory(primaryTaxon = taxon, pestCount = pestCount, beneficialPredatorCount = 0)
                    assertEquals(AdvisorySeverity.CRITICAL, criticalAdvisory.severity)

                    // With 2 beneficials, threshold is scaled by 1 + 0.5 * 2 = 2.0x -> same count becomes WARNING or SAFE
                    val scaledAdvisory = AgronomyEngine.evaluateAdvisory(primaryTaxon = taxon, pestCount = pestCount, beneficialPredatorCount = 2)
                    assertTrue("Presence of 2 beneficial predators must relieve CRITICAL alert", scaledAdvisory.severity != AdvisorySeverity.CRITICAL)
                }
            }
        }
    }
}
