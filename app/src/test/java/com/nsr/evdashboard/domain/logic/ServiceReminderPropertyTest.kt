package com.nsr.evdashboard.domain.logic

import com.nsr.evdashboard.domain.model.ServiceStatus
import com.nsr.evdashboard.testutil.odometerKm
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.doubles.plusOrMinus
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.double
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.long
import io.kotest.property.checkAll

private const val SERVICE_ODO_MAX_TENTHS = 9_999_999L

/** One Service_Reminder input, with values also kept in exact 0.1 km units. */
private data class ServiceReminderCase(
    val lastServiceOdo: Double,
    val intervalKm: Int,
    val odometer: Double,
    val lastServiceTenths: Long,
    val odometerTenths: Long,
)

/** Converts an odometer value with 0.1 km resolution to an exact count of tenths. */
private fun serviceKmToTenths(km: Double): Long = Math.round(km * 10.0)

/**
 * Inputs in the valid ranges (odometer values 0.0..999999.9 via [odometerKm], interval
 * 500..20000 as allowed by Settings). Most cases place the odometer so that the remaining
 * distance lands near the status boundaries (around 0 km, between 0 and 2 km, around
 * 200 km) or in a wide realistic band; the rest use an independent odometer value.
 */
private fun Arb.Companion.serviceReminderCase(): Arb<ServiceReminderCase> = arbitrary {
    val lastServiceOdo = Arb.odometerKm().bind()
    val intervalKm = Arb.int(500..20000).bind()
    val lastTenths = serviceKmToTenths(lastServiceOdo)
    val nearBoundary = Arb.int(0..9).bind() < 8
    val odometerTenths = if (nearBoundary) {
        val remainingTenths = Arb.choice(
            Arb.long(-30L..30L),
            Arb.long(0L..20L),
            Arb.long(1990L..2010L),
            Arb.long(-50_000L..250_000L),
        ).bind()
        (lastTenths + intervalKm * 10L - remainingTenths).coerceIn(0L, SERVICE_ODO_MAX_TENTHS)
    } else {
        serviceKmToTenths(Arb.odometerKm().bind())
    }
    ServiceReminderCase(
        lastServiceOdo = lastServiceOdo,
        intervalKm = intervalKm,
        odometer = odometerTenths / 10.0,
        lastServiceTenths = lastTenths,
        odometerTenths = odometerTenths,
    )
}

/**
 * Remaining distances fed straight into status(): explicit boundary values (including
 * the 0 < r < 1 gap and -0.0), a dense band around the thresholds, and a wide band.
 */
private fun Arb.Companion.serviceRemainingKm(): Arb<Double> = Arb.choice(
    Arb.element(
        -1000.0, -1.0, -1e-9, -0.0, 0.0, Double.MIN_VALUE, 0.1, 0.5, 0.9999999,
        1.0, 1.0000001, 100.0, 199.9999999, 200.0, 200.0000001, 201.0, 20000.0,
    ),
    Arb.double(min = -5.0, max = 205.0, includeNonFiniteEdgeCases = false),
    Arb.double(min = -1_000_000.0, max = 1_000_000.0, includeNonFiniteEdgeCases = false),
)

/** Status rule exactly as stated in Property 14. */
private fun expectedServiceStatus(remainingKm: Double): ServiceStatus = when {
    remainingKm <= 0.0 -> ServiceStatus.OVERDUE
    remainingKm >= 1.0 && remainingKm <= 200.0 -> ServiceStatus.DUE_SOON
    else -> ServiceStatus.OK
}

class ServiceReminderPropertyTest : FunSpec({

    // Feature: ev-motor-dashboard, Property 14: Perhitungan sisa jarak servis dan status - For all `lastServiceOdo`, `intervalKm`, dan `odometer`, `remainingKm` sama dengan `lastServiceOdo + intervalKm − odometer`, dan `status(remainingKm)` bernilai OVERDUE ketika `remainingKm ≤ 0`, DUE_SOON ketika `1 ≤ remainingKm ≤ 200`, serta OK selain itu.
    // **Validates: Requirements 17.2, 17.3, 17.4**
    test("Property 14: remainingKm = lastServiceOdo + intervalKm - odometer, status OVERDUE <= 0, DUE_SOON 1..200, otherwise OK") {
        checkAll(
            PropTestConfig(iterations = 100),
            Arb.serviceReminderCase(),
            Arb.serviceRemainingKm(),
        ) { case, directRemaining ->
            // Remaining distance against an exact computation in 0.1 km units.
            val expectedRemaining =
                (case.lastServiceTenths + case.intervalKm * 10L - case.odometerTenths) / 10.0
            val remaining = ServiceReminderCalculator.remainingKm(
                case.lastServiceOdo,
                case.intervalKm,
                case.odometer,
            )
            withClue(
                "remainingKm(lastServiceOdo=${case.lastServiceOdo}, " +
                    "intervalKm=${case.intervalKm}, odometer=${case.odometer})",
            ) {
                remaining shouldBe (expectedRemaining plusOrMinus 1e-6)
            }

            // Status of the computed remaining distance.
            withClue("status($remaining) for computed remaining distance") {
                ServiceReminderCalculator.status(remaining) shouldBe expectedServiceStatus(remaining)
            }

            // Status of a directly generated remaining distance (boundaries and gaps).
            withClue("status($directRemaining)") {
                ServiceReminderCalculator.status(directRemaining) shouldBe
                    expectedServiceStatus(directRemaining)
            }
        }
    }
})
