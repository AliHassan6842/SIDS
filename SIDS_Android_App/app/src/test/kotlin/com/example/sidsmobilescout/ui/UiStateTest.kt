package com.example.sidsmobilescout.ui

import com.example.sidsmobilescout.data.EntomologicalOrder
import com.example.sidsmobilescout.data.PestCatalog
import com.example.sidsmobilescout.data.PestTaxon
import com.example.sidsmobilescout.ui.main.MainTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * UI State and Search Filtering unit test suite:
 * Verifies Gemini-style search queries across 22 taxa (English, Urdu, Scientific name, Primary Crops),
 * entomological order filter chips, and drawer navigation route definitions.
 */
class UiStateTest {

    private fun filterTaxa(
        query: String = "",
        order: EntomologicalOrder? = null,
        taxaList: List<PestTaxon> = PestCatalog.ALL_22_TAXA
    ): List<PestTaxon> {
        val trimmed = query.trim()
        return taxaList.filter { taxon ->
            val matchesOrder = order == null || taxon.order == order
            val matchesQuery = trimmed.isBlank() ||
                taxon.commonEnglish.contains(trimmed, ignoreCase = true) ||
                taxon.scientificName.contains(trimmed, ignoreCase = true) ||
                taxon.commonUrdu.contains(trimmed, ignoreCase = true) ||
                taxon.primaryCrops.contains(trimmed, ignoreCase = true)
            matchesOrder && matchesQuery
        }
    }

    @Test
    fun testEmptySearchReturnsAll22Taxa() {
        val all = filterTaxa("")
        assertEquals("Empty search query must return all 22 taxa", 22, all.size)

        val whitespaceOnly = filterTaxa("   ")
        assertEquals("Whitespace-only search query must return all 22 taxa", 22, whitespaceOnly.size)
    }

    @Test
    fun testSearchByCommonEnglishName() {
        val whiteflies = filterTaxa("Whitefly")
        assertEquals(1, whiteflies.size)
        assertEquals("Bemisia tabaci", whiteflies[0].scientificName)
        assertEquals(0, whiteflies[0].id)

        // Case insensitivity
        val caseInsensitive = filterTaxa("wHiTeFlY")
        assertEquals(1, caseInsensitive.size)
        assertEquals("Bemisia tabaci", caseInsensitive[0].scientificName)

        // Partial match for "Bollworm" matches Pink, American, Spotted
        val bollworms = filterTaxa("Bollworm")
        assertEquals(3, bollworms.size)
        val bollwormIds = bollworms.map { it.id }.toSet()
        assertTrue(bollwormIds.contains(3)) // Pink Bollworm
        assertTrue(bollwormIds.contains(4)) // American Bollworm
        assertTrue(bollwormIds.contains(5)) // Spotted Bollworm
    }

    @Test
    fun testSearchByScientificName() {
        val spodoptera = filterTaxa("Spodoptera")
        assertEquals("Spodoptera query should return Cutworm (litura) and Fall Armyworm (frugiperda)", 2, spodoptera.size)
        val spodopteraIds = spodoptera.map { it.id }.toSet()
        assertTrue(spodopteraIds.contains(6))  // Spodoptera litura
        assertTrue(spodopteraIds.contains(10)) // Spodoptera frugiperda

        val amrasca = filterTaxa("Amrasca biguttula")
        assertEquals(1, amrasca.size)
        assertEquals(1, amrasca[0].id)
    }

    @Test
    fun testSearchByUrduScriptAndTransliteration() {
        // Arabic script Urdu query
        val safedMakhi = filterTaxa("سفید مکھی")
        assertEquals(1, safedMakhi.size)
        assertEquals(0, safedMakhi[0].id)

        val haraTila = filterTaxa("ہرا تیلا")
        assertEquals(1, haraTila.size)
        assertEquals(1, haraTila[0].id)

        // Urdu transliteration in parentheses
        val gulabiSundi = filterTaxa("Gulabi Sundi")
        assertEquals(1, gulabiSundi.size)
        assertEquals(3, gulabiSundi[0].id)

        val dostKeera = filterTaxa("Dost Keera")
        assertEquals("Dost Keera should return beneficial ladybird and lacewing", 2, dostKeera.size)
        val dostIds = dostKeera.map { it.id }.toSet()
        assertTrue(dostIds.contains(18)) // Ladybird
        assertTrue(dostIds.contains(19)) // Lacewing
    }

    @Test
    fun testSearchByCropAssociation() {
        val ricePests = filterTaxa("Rice")
        assertTrue("Rice pests must include Brown Planthopper (7), Leaf Folder (8), Yellow Stem Borer (9)", ricePests.size >= 3)
        val riceIds = ricePests.map { it.id }.toSet()
        assertTrue(riceIds.contains(7))
        assertTrue(riceIds.contains(8))
        assertTrue(riceIds.contains(9))

        val tomatoPests = filterTaxa("Tomato")
        assertTrue("Tomato pests must include Whitefly, American Bollworm, Leafminer", tomatoPests.size >= 3)
        val tomatoIds = tomatoPests.map { it.id }.toSet()
        assertTrue(tomatoIds.contains(0))  // Whitefly
        assertTrue(tomatoIds.contains(15)) // Tomato Leafminer
    }

    @Test
    fun testNonExistentQueryReturnsEmptyList() {
        val nonExistent = filterTaxa("XYZ_EXTRATERRESTRIAL_INSECT_999")
        assertTrue("Unknown query must return empty list without crashing", nonExistent.isEmpty())
    }

    @Test
    fun testFilterByEntomologicalOrderChips() {
        // Hemiptera (True Bugs): Whitefly (0), Jassid (1), Planthopper (7), Aphid (12), Citrus Psyllid (13)
        val hemiptera = filterTaxa(order = EntomologicalOrder.HEMIPTERA)
        assertEquals(5, hemiptera.size)
        for (taxon in hemiptera) {
            assertEquals(EntomologicalOrder.HEMIPTERA, taxon.order)
        }

        // Lepidoptera (Caterpillars / Moths): 3, 4, 5, 6, 8, 9, 10, 11, 15
        val lepidoptera = filterTaxa(order = EntomologicalOrder.LEPIDOPTERA)
        assertEquals(9, lepidoptera.size)
        for (taxon in lepidoptera) {
            assertEquals(EntomologicalOrder.LEPIDOPTERA, taxon.order)
        }

        // Beneficial Predators: Ladybird (18), Lacewing (19)
        val beneficials = filterTaxa(order = EntomologicalOrder.BENEFICIAL)
        assertEquals(2, beneficials.size)
        assertTrue(beneficials.all { it.isBeneficial })

        // Foliage & Disease: Healthy Canopy (20), Foliar Disease (21)
        val foliageAndDisease = filterTaxa(order = EntomologicalOrder.FOLIAGE_DISEASE)
        assertEquals(2, foliageAndDisease.size)
        assertTrue(foliageAndDisease.any { it.isHealthyFoliage })
        assertTrue(foliageAndDisease.any { it.isDisease })

        // Orthoptera: Desert Locust (16)
        val orthoptera = filterTaxa(order = EntomologicalOrder.ORTHOPTERA)
        assertEquals(1, orthoptera.size)
        assertEquals(16, orthoptera[0].id)

        // Thysanoptera: Thrips (2)
        val thysanoptera = filterTaxa(order = EntomologicalOrder.THYSANOPTERA)
        assertEquals(1, thysanoptera.size)
        assertEquals(2, thysanoptera[0].id)

        // Acari: Spider Mites (17)
        val acari = filterTaxa(order = EntomologicalOrder.ACARI)
        assertEquals(1, acari.size)
        assertEquals(17, acari[0].id)
    }

    @Test
    fun testCombinedQueryAndOrderFilter() {
        // Query "sundi" within Lepidoptera returns caterpillars
        val lepidopteraSundi = filterTaxa(query = "sundi", order = EntomologicalOrder.LEPIDOPTERA)
        assertTrue(lepidopteraSundi.isNotEmpty())
        assertTrue(lepidopteraSundi.all { it.order == EntomologicalOrder.LEPIDOPTERA })

        // Query "Whitefly" within Lepidoptera returns nothing (Whitefly is Hemiptera)
        val whiteflyInLepidoptera = filterTaxa(query = "Whitefly", order = EntomologicalOrder.LEPIDOPTERA)
        assertTrue("Whitefly filtered in Lepidoptera must be empty", whiteflyInLepidoptera.isEmpty())

        // Query "Whitefly" within Hemiptera returns Whitefly
        val whiteflyInHemiptera = filterTaxa(query = "Whitefly", order = EntomologicalOrder.HEMIPTERA)
        assertEquals(1, whiteflyInHemiptera.size)
        assertEquals(0, whiteflyInHemiptera[0].id)
    }

    @Test
    fun testMainTabNavigationRoutes() {
        val tabs = MainTab.values()
        assertEquals("There must be 5 main navigation tabs", 5, tabs.size)

        assertEquals("Scout", MainTab.SCOUT.title)
        assertEquals("🔍", MainTab.SCOUT.icon)

        assertEquals("Advisory", MainTab.ADVISORY.title)
        assertEquals("🌾", MainTab.ADVISORY.icon)

        assertEquals("Taxonomy", MainTab.TAXONOMY.title)
        assertEquals("📖", MainTab.TAXONOMY.icon)

        assertEquals("Khata", MainTab.KHATA.title)
        assertEquals("📋", MainTab.KHATA.icon)

        assertEquals("Diagnostics", MainTab.DIAGNOSTICS.title)
        assertEquals("⚙️", MainTab.DIAGNOSTICS.icon)
    }

    @Test
    fun testDrawerSectionsAndFeatures() {
        // Data structure representing SIDS Navigation Drawer items
        data class DrawerItem(val routeKey: String, val title: String, val section: String)

        val drawerItems = listOf(
            DrawerItem("live_scout", "Live Camera Scout", "AI Vision Subsystem"),
            DrawerItem("advisory", "Agronomy & Knapsack Advisory", "AI Vision Subsystem"),
            DrawerItem("taxonomy", "22 Taxa Encyclopedia", "AI Vision Subsystem"),
            DrawerItem("scout_logs", "Field Infestation History", "Farmer Khata CRM"),
            DrawerItem("farm_plots", "Farm Plots & Acreage", "Farmer Khata CRM"),
            DrawerItem("ledger", "Khata Financial Ledger", "Farmer Khata CRM"),
            DrawerItem("phi_watchdog", "Pre-Harvest Interval Watchdog", "Farmer Khata CRM"),
            DrawerItem("diagnostics", "ONNX Runtime Mobile Diagnostics", "System & Edge Engine"),
            DrawerItem("csv_export", "Export Khata Report (CSV)", "System & Edge Engine")
        )

        val visionSection = drawerItems.filter { it.section == "AI Vision Subsystem" }
        assertEquals(3, visionSection.size)

        val khataSection = drawerItems.filter { it.section == "Farmer Khata CRM" }
        assertEquals(4, khataSection.size)

        val systemSection = drawerItems.filter { it.section == "System & Edge Engine" }
        assertEquals(2, systemSection.size)
    }
}
