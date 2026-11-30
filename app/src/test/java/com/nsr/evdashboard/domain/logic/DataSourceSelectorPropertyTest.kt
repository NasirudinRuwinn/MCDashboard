package com.nsr.evdashboard.domain.logic

import com.nsr.evdashboard.domain.model.ConnectionState
import com.nsr.evdashboard.domain.model.DataSource
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Exhaustive
import io.kotest.property.PropTestConfig
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.collection

/** One combination of inputs to [DataSourceSelector.select]. */
private data class DataSourceSelectorInput(
    val demoMode: Boolean,
    val connectionState: ConnectionState,
    val autoSimulationFallback: Boolean,
)

/** Every combination of demoMode × ConnectionState × autoSimulationFallback (2 × 5 × 2 = 20). */
private val dataSourceSelectorAllInputs: List<DataSourceSelectorInput> =
    listOf(false, true).flatMap { demoMode ->
        ConnectionState.entries.flatMap { connectionState ->
            listOf(false, true).map { autoFallback ->
                DataSourceSelectorInput(demoMode, connectionState, autoFallback)
            }
        }
    }

/**
 * Exhaustive generator over the full input space. With 100 iterations the 20 values
 * are cycled, so every combination is checked at least once.
 */
private fun Exhaustive.Companion.dataSourceSelectorInputs(): Exhaustive<DataSourceSelectorInput> =
    Exhaustive.collection(dataSourceSelectorAllInputs)

/** Expected result written directly from Requirements 21.1–21.4. */
private fun dataSourceSelectorExpected(input: DataSourceSelectorInput): DataSource =
    if (input.demoMode) {
        DataSource.SIMULATION // 21.1
    } else if (input.connectionState == ConnectionState.CONNECTED) {
        DataSource.BLE // 21.2
    } else if (input.autoSimulationFallback) {
        DataSource.SIMULATION // 21.3
    } else {
        DataSource.NONE // 21.4
    }

class DataSourceSelectorPropertyTest : FunSpec({

    // Feature: ev-motor-dashboard, Property 16: Pemilihan Data_Source - For all kombinasi demoMode, connectionState, dan autoSimulationFallback, DataSourceSelector menghasilkan: SIMULATION bila demoMode aktif; selain itu BLE bila CONNECTED; selain itu SIMULATION bila autoSimulationFallback aktif; selain itu NONE.
    // **Validates: Requirements 21.1, 21.2, 21.3, 21.4**
    test("Property 16: DataSourceSelector picks SIMULATION for demo, BLE when connected, SIMULATION on fallback, else NONE") {
        val covered = mutableSetOf<DataSourceSelectorInput>()

        checkAll(
            PropTestConfig(iterations = 100),
            Exhaustive.dataSourceSelectorInputs(),
        ) { input ->
            covered += input

            val actual = DataSourceSelector.select(
                demoMode = input.demoMode,
                connectionState = input.connectionState,
                autoSimulationFallback = input.autoSimulationFallback,
            )

            actual shouldBe dataSourceSelectorExpected(input)
        }

        // The exhaustive generator must have reached every combination.
        covered shouldBe dataSourceSelectorAllInputs.toSet()
    }
})
