package com.example.sidsmobilescout.khata

import com.example.sidsmobilescout.data.khata.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.UUID

/**
 * EMPIRICAL ADVERSARIAL ORACLE TEST SUITE for Milestone 3:
 * Offline RFC-4180 CSV Export Fuzzing & Financial Total Reconciliation.
 *
 * Verifies:
 * 1. Severe adversarial fuzzing of notes and string fields:
 *    - Embedded commas (,), double quotes ("), newlines (\n), carriage returns (\r), tabs (\t)
 *    - Urdu Nastaliq script (e.g. گلابی سنڈی کا حملہ)
 *    - Special agricultural and mathematical symbols (🌾, 🐛, 🚜, ₨, ±, ½, %, etc.)
 *    - Compound multi-vector stress payloads
 * 2. RFC-4180 escaping compliance ("" for quotes inside quoted fields).
 * 3. Reconstruction of records without column misalignment via stateful line-by-line reader.
 * 4. Exact column count validation across all 5 CSV sections:
 *    - Plots (6 cols), Scouting (13 cols), Treatments (12 cols), Ledger (8 cols), Summary (2 cols).
 * 5. Mathematical financial reconciliation: Total Income - Total Expense == Net Profit/Loss
 *    across profit, loss, zero, fractional decimal, and large volume scenarios.
 */
class KhataCsvAdversarialOracleTest {

    private lateinit var database: SidsDatabase
    private lateinit var repository: KhataRepository

    @Before
    fun setup() {
        database = SidsDatabase.createInMemory()
        repository = KhataRepository.forTest(database)
    }

    /**
     * RFC-4180 compliant stateful record and field parser.
     * Accurately parses CSV streams according to RFC-4180 rules, preserving newlines within quotes
     * and reconstructing unescaped cell contents.
     */
    object Rfc4180Parser {
        fun parseRecords(csvContent: String): List<List<String>> {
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
                                // Escaped double quote
                                currentField.append('"')
                                i++ // skip following quote
                            } else {
                                // Closing quote
                                inQuotes = false
                            }
                        } else {
                            currentField.append(c)
                        }
                    }
                    c == '"' -> {
                        inQuotes = true
                    }
                    c == ',' -> {
                        currentRecord.add(currentField.toString())
                        currentField.setLength(0)
                    }
                    c == '\r' -> {
                        if (i + 1 < len && csvContent[i + 1] == '\n') {
                            i++ // consume \n
                        }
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
                    else -> {
                        currentField.append(c)
                    }
                }
                i++
            }

            if (currentField.isNotEmpty() || currentRecord.isNotEmpty()) {
                currentRecord.add(currentField.toString())
                records.add(currentRecord.toList())
            }

            return records
        }

        /**
         * Parses CSV into sections based on section delimiter headers (--- ... ---)
         */
        fun parseSections(csvContent: String): Map<String, List<List<String>>> {
            val sections = mutableMapOf<String, MutableList<List<String>>>()
            var currentSectionName = "HEADER"
            sections[currentSectionName] = mutableListOf()

            val allRecords = parseRecords(csvContent)
            for (rec in allRecords) {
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
    }

    // -------------------------------------------------------------------------
    // TEST 1: Adversarial CSV Fuzzing with Commas, Quotes, Newlines, Tabs & Urdu
    // -------------------------------------------------------------------------
    @Test
    fun testAdversarialScoutingNotesFuzzingAndPreservation() = runTest {
        val complexFuzzPayload = """
            Alert: "Severe" Pink Bollworm infestation detected!
            Locations: Lower canopy, tender bolls, and stems.
            Details: 15 larvae / 20 bolls inspected (Threshold breached).
            Urdu: گلابی سنڈی کا شدید حملہ - فوری کیمیائی سپرے درکار ہے
            Tabs & Special Chars: Col1	Col2	Col3 | 🌾 Cotton Bt-1 | 🐛 Pest #0 | ₨ 6,500/tank (±5%)
            Trailing quotes: ""End of Notes""
        """.trimIndent()

        val logId = repository.saveObservation(
            SaveObservationRequest(
                plotId = "PLOT-128JB-COTTON",
                primaryTaxonId = 0,
                taxonName = "Cotton Whitefly",
                count = 25,
                isEtlBreached = true,
                prescribedAction = "Pyriproxyfen 10.8% EC @ 500ml/acre",
                scoutMode = "LIVE_CAM",
                notes = complexFuzzPayload
            )
        )

        val csv = repository.exportKhataCsv()
        assertNotNull(csv)

        // 1. Raw text verification: verify RFC-4180 escaping
        assertTrue("Must contain properly escaped internal quotes", csv.contains("\"\"Severe\"\""))
        assertTrue("Must preserve Urdu script in exported CSV", csv.contains("گلابی سنڈی کا شدید حملہ"))
        assertTrue("Must preserve agricultural symbols", csv.contains("🌾 Cotton Bt-1"))
        assertTrue("Must preserve pest emoji and rupee symbol", csv.contains("🐛 Pest #0 | ₨ 6,500"))

        // 2. Parse CSV using RFC-4180 parser and reconstruct data
        val sections = Rfc4180Parser.parseSections(csv)
        val scoutingSection = sections["FIELD SCOUTING LOGS & PEST ENCOUNTERS"]
        assertNotNull("Scouting section must exist in CSV", scoutingSection)
        assertTrue("Must have header + at least 1 record", (scoutingSection?.size ?: 0) >= 2)

        // Header verification
        val header = scoutingSection!![0]
        assertEquals(13, header.size)
        assertEquals("Log ID", header[0])
        assertEquals("Notes", header[12])

        // Record verification: ensure NO column misalignment
        val record = scoutingSection.find { it[0] == logId }
        assertNotNull("Record with logId must be found", record)
        assertEquals("Record must have exactly 13 columns (no misalignment)", 13, record!!.size)
        assertEquals("PLOT-128JB-COTTON", record[1])
        assertEquals("LIVE_CAM", record[3])
        assertEquals("0", record[4]) // Taxon ID
        assertEquals("Cotton Whitefly", record[5])
        assertEquals("true", record[10]) // ETL Breached

        // Verbatim payload reconstruction verification
        val reconstructedNotes = record[12]
        assertEquals("Reconstructed notes must match original adversarial fuzz payload verbatim",
            complexFuzzPayload, reconstructedNotes)
    }

    // -------------------------------------------------------------------------
    // TEST 2: Multi-Vector Adversarial Fuzzing in Farm Ledger and Plots
    // -------------------------------------------------------------------------
    @Test
    fun testAdversarialLedgerAndPlotsFuzzing() = runTest {
        val adversarialPlotName = "Chak 99/A, South Canal \"Elite-Plot\"\n(Sub-division B)"
        val adversarialCropType = "Cotton, G. hirsutum (BT-2026)"
        val adversarialGps = "31.4159, 73.1234, Alt: 184m"

        val customPlot = FarmPlotEntity(
            id = "PLOT-ADV-99",
            name = adversarialPlotName,
            cropType = adversarialCropType,
            acreage = 14.75,
            sowingDate = 1714521600000L,
            gpsCoordinates = adversarialGps
        )
        repository.insertPlot(customPlot)

        val adversarialParty = "M/S Chaudhary & Sons, \"Agro-Chemicals\" (Pvt) Ltd."
        val adversarialLedgerNotes = "Paid ₨ 45,000 for fertilizer: Urea (Sonam), DAP\nReceipt #9921-X,\tApproved by: چوہدری اصغر علی"

        repository.addLedgerEntry(
            FarmLedgerEntity(
                id = "LEDGER-ADV-01",
                plotId = "PLOT-ADV-99",
                timestamp = System.currentTimeMillis(),
                entryType = "EXPENSE",
                category = "FERTILIZER",
                amountPkr = 45000.0,
                partyName = adversarialParty,
                notes = adversarialLedgerNotes
            )
        )

        val csv = repository.exportKhataCsv()
        val sections = Rfc4180Parser.parseSections(csv)

        // Validate Plot Section
        val plotsSection = sections["FARM PLOTS"]
        assertNotNull(plotsSection)
        val plotHeader = plotsSection!![0]
        assertEquals("Plot table must have 6 columns", 6, plotHeader.size)

        val plotRow = plotsSection.find { it[0] == "PLOT-ADV-99" }
        assertNotNull(plotRow)
        assertEquals("Plot row must have exactly 6 columns without misalignment", 6, plotRow!!.size)
        assertEquals("Plot name must be intact with quotes, comma and newline", adversarialPlotName, plotRow[1])
        assertEquals("Crop type must be intact with comma", adversarialCropType, plotRow[2])
        assertEquals("14.8", plotRow[3])
        assertEquals(adversarialGps, plotRow[5])

        // Validate Ledger Section
        val ledgerSection = sections["FARM FINANCIAL LEDGER"]
        assertNotNull(ledgerSection)
        val ledgerHeader = ledgerSection!![0]
        assertEquals("Ledger table must have 8 columns", 8, ledgerHeader.size)

        val ledgerRow = ledgerSection.find { it[0] == "LEDGER-ADV-01" }
        assertNotNull(ledgerRow)
        assertEquals("Ledger row must have exactly 8 columns without misalignment", 8, ledgerRow!!.size)
        assertEquals("PLOT-ADV-99", ledgerRow[1])
        assertEquals("EXPENSE", ledgerRow[3])
        assertEquals("FERTILIZER", ledgerRow[4])
        assertEquals("45000.00", ledgerRow[5])
        assertEquals(adversarialParty, ledgerRow[6])
        assertEquals("Ledger notes must be preserved verbatim", adversarialLedgerNotes, ledgerRow[7])
    }

    // -------------------------------------------------------------------------
    // TEST 3: Extreme Quotation & Newline Edge Cases
    // -------------------------------------------------------------------------
    @Test
    fun testExtremeQuoteAndBlankScenarios() = runTest {
        val testCases = listOf(
            "\"" to "Single quote",
            "\"\"" to "Double quote pair",
            "\"\"\"\"" to "Quadruple quotes",
            "\"Hello \"\"World\"\"!\"" to "Nested quotes with text",
            ",,,," to "Only commas",
            "\n\n\n" to "Only newlines",
            "\r\n\r\n" to "Only CRLFs",
            "\t\t\t" to "Only tabs",
            "   " to "Only spaces",
            "" to "Empty string"
        )

        for ((index, testCase) in testCases.withIndex()) {
            val (payload, description) = testCase
            val entryId = "TEST-ENTRY-$index"
            repository.addLedgerEntry(
                FarmLedgerEntity(
                    id = entryId,
                    plotId = "PLOT-128JB-COTTON",
                    timestamp = System.currentTimeMillis() + index,
                    entryType = "EXPENSE",
                    category = "LABOR",
                    amountPkr = 100.0 + index,
                    partyName = "Party $index",
                    notes = payload
                )
            )
        }

        val csv = repository.exportKhataCsv()
        val sections = Rfc4180Parser.parseSections(csv)
        val ledgerSection = sections["FARM FINANCIAL LEDGER"]!!

        for ((index, testCase) in testCases.withIndex()) {
            val (expectedPayload, description) = testCase
            val entryId = "TEST-ENTRY-$index"
            val row = ledgerSection.find { it[0] == entryId }
            assertNotNull("Row for $description ($entryId) must exist", row)
            assertEquals("Row for $description must have exactly 8 columns", 8, row!!.size)
            assertEquals("Payload for $description must match expected", expectedPayload, row[7])
        }
    }

    // -------------------------------------------------------------------------
    // TEST 4: Financial Total Reconciliation Oracle: Income - Expense == Net
    // -------------------------------------------------------------------------
    @Test
    fun testFinancialTotalReconciliationMathematicalOracle() = runTest {
        // Clear any previous entries
        database.clearAllTables()

        // 1. Insert multiple diverse Income entries
        val incomes = listOf(
            250_000.50, // Major cotton harvest sale
            85_400.75,  // Wheat grain delivery
            45_000.25,  // Canola seed sale
            12_345.60   // Tractor rental income
        )
        for ((idx, amount) in incomes.withIndex()) {
            repository.addLedgerEntry(
                FarmLedgerEntity(
                    id = "INC-$idx",
                    plotId = "PLOT-128JB-COTTON",
                    timestamp = System.currentTimeMillis(),
                    entryType = "INCOME",
                    category = "HARVEST",
                    amountPkr = amount,
                    partyName = "Grain Market Commission Shop",
                    notes = "Sale lot #$idx"
                )
            )
        }

        // 2. Insert multiple diverse Expense entries
        val expenses = listOf(
            18_500.25, // Fertilizer (Urea + DAP)
            7_450.50,  // Automated treatment cascade spray
            32_000.00, // Harvesting labor wages
            14_250.75, // Tube-well electricity / diesel fuel
            3_850.50   // Knapsack spray labor
        )
        for ((idx, amount) in expenses.withIndex()) {
            repository.addLedgerEntry(
                FarmLedgerEntity(
                    id = "EXP-$idx",
                    plotId = "PLOT-128JB-COTTON",
                    timestamp = System.currentTimeMillis(),
                    entryType = "EXPENSE",
                    category = "PESTICIDE",
                    amountPkr = amount,
                    partyName = "Agro Services",
                    notes = "Expense voucher #$idx"
                )
            )
        }

        val expectedTotalIncome = incomes.sum()
        val expectedTotalExpenses = expenses.sum()
        val expectedNetProfitLoss = expectedTotalIncome - expectedTotalExpenses

        // 3. Export CSV and parse Summary Section
        val csv = repository.exportKhataCsv()
        val sections = Rfc4180Parser.parseSections(csv)
        val summarySection = sections["FINANCIAL BALANCE SUMMARY"]
        assertNotNull("Financial Balance Summary section must exist", summarySection)

        var parsedIncome = 0.0
        var parsedExpenses = 0.0
        var parsedNetProfitLoss = 0.0

        for (row in summarySection!!) {
            if (row.size < 2) continue
            val metric = row[0].trim()
            val amount = row[1].trim().toDoubleOrNull() ?: continue
            when (metric) {
                "Total Income" -> parsedIncome = amount
                "Total Expenses" -> parsedExpenses = amount
                "Net Profit / Loss" -> parsedNetProfitLoss = amount
            }
        }

        // 4. Mathematical Reconciliation Assertions
        assertEquals("Total Income in CSV must match sum of income entries",
            expectedTotalIncome, parsedIncome, 0.01)
        assertEquals("Total Expenses in CSV must match sum of expense entries",
            expectedTotalExpenses, parsedExpenses, 0.01)
        assertEquals("Net Profit/Loss in CSV must match exact net calculation",
            expectedNetProfitLoss, parsedNetProfitLoss, 0.01)

        // Core Oracle Theorem: Total Income - Total Expenses == Net Profit/Loss
        val calculatedDiff = parsedIncome - parsedExpenses
        assertEquals("ORACLE THEOREM: Total Income - Total Expenses must EQUAL Net Profit / Loss",
            parsedNetProfitLoss, calculatedDiff, 0.001)

        // Also verify the individual ledger rows sum to the summary totals
        val ledgerSection = sections["FARM FINANCIAL LEDGER"]!!
        val header = ledgerSection[0]
        val dataRows = ledgerSection.drop(1)
        val summedIncomeFromRows = dataRows.filter { it[3] == "INCOME" }.sumOf { it[5].toDouble() }
        val summedExpensesFromRows = dataRows.filter { it[3] == "EXPENSE" }.sumOf { it[5].toDouble() }

        assertEquals("Summed ledger income rows must equal summary income",
            parsedIncome, summedIncomeFromRows, 0.01)
        assertEquals("Summed ledger expense rows must equal summary expenses",
            parsedExpenses, summedExpensesFromRows, 0.01)
    }

    // -------------------------------------------------------------------------
    // TEST 5: Financial Loss Scenario (Expenses > Income)
    // -------------------------------------------------------------------------
    @Test
    fun testFinancialLossScenarioReconciliation() = runTest {
        database.clearAllTables()

        // Low income, high expenses
        repository.addLedgerEntry(
            FarmLedgerEntity(
                plotId = "PLOT-45RB-WHEAT",
                entryType = "INCOME",
                category = "HARVEST",
                amountPkr = 15000.0
            )
        )
        repository.addLedgerEntry(
            FarmLedgerEntity(
                plotId = "PLOT-45RB-WHEAT",
                entryType = "EXPENSE",
                category = "FERTILIZER",
                amountPkr = 45000.0
            )
        )

        val csv = repository.exportKhataCsv()
        val sections = Rfc4180Parser.parseSections(csv)
        val summary = sections["FINANCIAL BALANCE SUMMARY"]!!

        val income = summary.find { it[0] == "Total Income" }!![1].toDouble()
        val expenses = summary.find { it[0] == "Total Expenses" }!![1].toDouble()
        val net = summary.find { it[0] == "Net Profit / Loss" }!![1].toDouble()

        assertEquals(15000.0, income, 0.01)
        assertEquals(45000.0, expenses, 0.01)
        assertEquals(-30000.0, net, 0.01)
        assertTrue("Net must be negative in a loss scenario", net < 0)
        assertEquals("Income - Expenses == Net Loss", net, income - expenses, 0.001)
    }

    // -------------------------------------------------------------------------
    // TEST 6: Zero Transactions Balanced Scenario
    // -------------------------------------------------------------------------
    @Test
    fun testZeroLedgerBalancedReconciliation() = runTest {
        database.clearAllTables()

        val csv = repository.exportKhataCsv()
        val sections = Rfc4180Parser.parseSections(csv)
        val summary = sections["FINANCIAL BALANCE SUMMARY"]!!

        val income = summary.find { it[0] == "Total Income" }!![1].toDouble()
        val expenses = summary.find { it[0] == "Total Expenses" }!![1].toDouble()
        val net = summary.find { it[0] == "Net Profit / Loss" }!![1].toDouble()

        assertEquals(0.0, income, 0.001)
        assertEquals(0.0, expenses, 0.001)
        assertEquals(0.0, net, 0.001)
        assertEquals(0.0, income - expenses, 0.001)
    }

    // -------------------------------------------------------------------------
    // TEST 7: Spray Treatments & PHI Section Integrity
    // -------------------------------------------------------------------------
    @Test
    fun testSprayTreatmentsAndPhiSectionInCsv() = runTest {
        val currentTime = System.currentTimeMillis()
        val treatment = TreatmentLogEntity(
            id = "TRT-ORACLE-01",
            plotId = "PLOT-128JB-COTTON",
            timestamp = currentTime,
            targetTaxonId = 0,
            chemicalName = "Pyriproxyfen, 10.8% EC \"Elite\"",
            iracMoa = "Group 7C - Pyridine",
            acreDose = "500 ml / acre, 20L water",
            tankCount = 5,
            phiDays = 14,
            safeHarvestDate = currentTime + (14 * 86_400_000L),
            costPkr = 3850.50,
            notes = "Adversarial treatment note: spray completed under sunny conditions, no rain expected."
        )

        repository.saveTreatment(treatment)

        val csv = repository.exportKhataCsv()
        val sections = Rfc4180Parser.parseSections(csv)

        val treatmentsSection = sections["SPRAY TREATMENTS & PRE-HARVEST INTERVAL (PHI)"]
        assertNotNull(treatmentsSection)
        val header = treatmentsSection!![0]
        assertEquals("Treatments table must have 12 columns", 12, header.size)

        val trtRow = treatmentsSection.find { it[0] == "TRT-ORACLE-01" }
        assertNotNull(trtRow)
        assertEquals("Treatment row must have exactly 12 columns without misalignment", 12, trtRow!!.size)
        assertEquals("PLOT-128JB-COTTON", trtRow[1])
        assertEquals("Pyriproxyfen, 10.8% EC \"Elite\"", trtRow[3])
        assertEquals("Group 7C - Pyridine", trtRow[4])
        assertEquals("500 ml / acre, 20L water", trtRow[5])
        assertEquals("5", trtRow[6])
        assertEquals("14", trtRow[7])
        assertTrue("Status must indicate active PHI", trtRow[10].contains("PHI ACTIVE"))
        assertEquals("3850.50", trtRow[11])

        // Verify automated cascade to ledger was also exported to CSV
        val ledgerSection = sections["FARM FINANCIAL LEDGER"]!!
        val autoDebitRow = ledgerSection.find { it[5] == "3850.50" && it[4] == "PESTICIDE" }
        assertNotNull("Automated cascade debit must appear in Ledger section of CSV", autoDebitRow)
        assertEquals("EXPENSE", autoDebitRow!![3])
    }
}
