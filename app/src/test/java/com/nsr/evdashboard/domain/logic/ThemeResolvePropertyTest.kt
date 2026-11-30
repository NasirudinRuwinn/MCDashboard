package com.nsr.evdashboard.domain.logic

import com.nsr.evdashboard.domain.model.BuiltInTheme
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.constant
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.string
import io.kotest.property.checkAll

/**
 * Independent oracle: the theme identities Settings_Store writes (the exact enum names)
 * and the theme each one must resolve to. Written out literally rather than derived from
 * [BuiltInTheme.entries] so the test does not mirror the implementation.
 */
private val themeResolveKnownIds: Map<String, BuiltInTheme> = mapOf(
    "EV_NEON_RGB" to BuiltInTheme.EV_NEON_RGB,
    "CYBER_CYAN" to BuiltInTheme.CYBER_CYAN,
    "STEALTH_AMBER" to BuiltInTheme.STEALTH_AMBER,
)

/** One of the known identities, exactly as stored. */
private fun Arb.Companion.themeResolveKnownId(): Arb<String> =
    Arb.element(themeResolveKnownIds.keys.toList())

/**
 * Identities that look like a known one but are not an exact match: wrong case, padded with
 * whitespace, truncated, or with '-' instead of '_'. All known names contain letters and '_',
 * so every variant below differs from every known name.
 */
private fun Arb.Companion.themeResolveNearMissId(): Arb<String> = arbitrary {
    val name = Arb.themeResolveKnownId().bind()
    when (Arb.int(0..4).bind()) {
        0 -> name.lowercase()
        1 -> " $name"
        2 -> "$name "
        3 -> name.dropLast(1)
        else -> name.replace('_', '-')
    }
}

/** Mix of known, near-miss, arbitrary, empty, and null identities. */
private fun Arb.Companion.themeResolveStoredId(): Arb<String?> = Arb.choice<String?>(
    Arb.themeResolveKnownId(),
    Arb.themeResolveNearMissId(),
    Arb.string(0..32),
    Arb.constant(""),
    Arb.constant(null),
)

class ThemeResolvePropertyTest : FunSpec({

    // Feature: ev-motor-dashboard, Property 18: Pemilihan tema untuk identitas tak dikenal - For all string identitas tema sembarang, ThemeSelector.resolveTheme mengembalikan BuiltInTheme yang cocok bila string dikenal, dan EV_NEON_RGB bila string null, kosong, atau tidak dikenal.
    // **Validates: Requirements 10.8**
    test("Property 18: resolveTheme returns the matching theme for known ids and EV_NEON_RGB otherwise") {
        // Guard: the oracle must cover every built-in theme, so a new enum entry fails here
        // instead of being silently treated as "unknown" by the property below.
        themeResolveKnownIds.keys shouldBe BuiltInTheme.entries.map { it.name }.toSet()

        checkAll(
            PropTestConfig(iterations = 100),
            Arb.themeResolveStoredId(),
        ) { storedId ->
            val expected = storedId?.let { themeResolveKnownIds[it] } ?: BuiltInTheme.EV_NEON_RGB

            ThemeSelector.resolveTheme(storedId) shouldBe expected
        }
    }
})
