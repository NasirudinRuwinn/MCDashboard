package com.nsr.evdashboard.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.nsr.evdashboard.domain.model.BuiltInTheme
import com.nsr.evdashboard.domain.model.ThemeVariant
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.doubles.plusOrMinus
import io.kotest.matchers.doubles.shouldBeGreaterThanOrEqual
import io.kotest.matchers.shouldBe
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

private const val THEME_CONTRAST_TEST_TOLERANCE: Double = 1e-6

/**
 * Independent WCAG 2.x reference: works on the 8-bit sRGB channels of [color], linearizes each
 * channel with the 0.03928 threshold, and weights them 0.2126 / 0.7152 / 0.0722.
 */
private fun themeContrastTestReferenceLuminance(color: Color): Double {
    val argb = color.toArgb()
    fun channel(shift: Int): Double {
        val c = ((argb ushr shift) and 0xFF) / 255.0
        return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
}

/** Reference contrast ratio `(L1 + 0.05) / (L2 + 0.05)` with `L1` the lighter luminance. */
private fun themeContrastTestReferenceRatio(a: Color, b: Color): Double {
    val la = themeContrastTestReferenceLuminance(a)
    val lb = themeContrastTestReferenceLuminance(b)
    return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
}

/** Every Built_In_Theme × ThemeVariant combination, resolved through [ThemePalettes.of]. */
private fun themeContrastTestCombinations(): List<Triple<BuiltInTheme, ThemeVariant, ThemeConfig>> =
    BuiltInTheme.entries.flatMap { theme ->
        ThemeVariant.entries.map { variant -> Triple(theme, variant, ThemePalettes.of(theme, variant)) }
    }

class ThemeContrastTest : FunSpec({

    // ---------------------------------------------------------------------------------------
    // Sanity checks of the contrast formula itself.
    // ---------------------------------------------------------------------------------------

    test("reference pair: black on white is 21:1 in both implementations") {
        themeContrastTestReferenceRatio(Color.Black, Color.White) shouldBe
            (21.0 plusOrMinus THEME_CONTRAST_TEST_TOLERANCE)
        ColorContrast.contrastRatio(Color.Black, Color.White) shouldBe
            (21.0 plusOrMinus THEME_CONTRAST_TEST_TOLERANCE)
        ColorContrast.contrastRatio(Color.White, Color.Black) shouldBe
            (21.0 plusOrMinus THEME_CONTRAST_TEST_TOLERANCE)
    }

    test("reference pair: a color against itself is 1:1") {
        val gray = Color(0xFF777777)
        ColorContrast.contrastRatio(gray, gray) shouldBe (1.0 plusOrMinus THEME_CONTRAST_TEST_TOLERANCE)
    }

    test("relative luminance of black is 0 and of white is 1") {
        ColorContrast.relativeLuminance(Color.Black) shouldBe (0.0 plusOrMinus THEME_CONTRAST_TEST_TOLERANCE)
        ColorContrast.relativeLuminance(Color.White) shouldBe (1.0 plusOrMinus THEME_CONTRAST_TEST_TOLERANCE)
    }

    test("minimum speed text contrast is the WCAG AAA 7:1") {
        ColorContrast.MIN_SPEED_TEXT_CONTRAST shouldBe 7.0
    }

    // ---------------------------------------------------------------------------------------
    // Requirement 1.3: speed text contrast ≥ 7:1 for 3 themes × 2 variants.
    // ---------------------------------------------------------------------------------------

    test("ThemePalettes.of covers 3 themes x 2 variants with matching identity") {
        val combinations = themeContrastTestCombinations()
        combinations.size shouldBe 6
        for ((theme, variant, config) in combinations) {
            withClue("$theme/$variant") {
                config.theme shouldBe theme
                config.variant shouldBe variant
            }
        }
        combinations.map { it.third } shouldContainExactlyInAnyOrder ThemePalettes.all
    }

    test("ColorContrast agrees with the independent reference for every palette color pair checked") {
        for ((theme, variant, config) in themeContrastTestCombinations()) {
            withClue("$theme/$variant") {
                for (color in listOf(config.speedText, config.background, config.surface)) {
                    ColorContrast.relativeLuminance(color) shouldBe
                        (themeContrastTestReferenceLuminance(color) plusOrMinus THEME_CONTRAST_TEST_TOLERANCE)
                }
                val expectedVsBackground = themeContrastTestReferenceRatio(config.speedText, config.background)
                val expectedVsSurface = themeContrastTestReferenceRatio(config.speedText, config.surface)
                ColorContrast.contrastRatio(config.speedText, config.background) shouldBe
                    (expectedVsBackground plusOrMinus THEME_CONTRAST_TEST_TOLERANCE)
                ColorContrast.contrastRatio(config.speedText, config.surface) shouldBe
                    (expectedVsSurface plusOrMinus THEME_CONTRAST_TEST_TOLERANCE)
                config.speedTextContrast shouldBe
                    (expectedVsBackground plusOrMinus THEME_CONTRAST_TEST_TOLERANCE)
            }
        }
    }

    test("speed text vs background contrast is at least 7:1 for every theme and variant") {
        for ((theme, variant, config) in themeContrastTestCombinations()) {
            withClue("$theme/$variant speedText vs background") {
                themeContrastTestReferenceRatio(config.speedText, config.background) shouldBeGreaterThanOrEqual
                    ColorContrast.MIN_SPEED_TEXT_CONTRAST
                config.speedTextContrast shouldBeGreaterThanOrEqual ColorContrast.MIN_SPEED_TEXT_CONTRAST
            }
        }
    }

    test("speed text vs surface contrast is at least 7:1 for every theme and variant") {
        for ((theme, variant, config) in themeContrastTestCombinations()) {
            withClue("$theme/$variant speedText vs surface") {
                themeContrastTestReferenceRatio(config.speedText, config.surface) shouldBeGreaterThanOrEqual
                    ColorContrast.MIN_SPEED_TEXT_CONTRAST
                ColorContrast.contrastRatio(config.speedText, config.surface) shouldBeGreaterThanOrEqual
                    ColorContrast.MIN_SPEED_TEXT_CONTRAST
            }
        }
    }

    test("documented Night and Day speed contrasts match the palette values") {
        val expected = mapOf(
            ThemePalettes.EvNeonRgbNight to 18.98,
            ThemePalettes.EvNeonRgbDay to 17.30,
            ThemePalettes.CyberCyanNight to 17.29,
            ThemePalettes.CyberCyanDay to 13.77,
            ThemePalettes.StealthAmberNight to 16.15,
            ThemePalettes.StealthAmberDay to 15.16,
        )
        for ((config, ratio) in expected) {
            withClue("${config.theme}/${config.variant}") {
                themeContrastTestReferenceRatio(config.speedText, config.background) shouldBe (ratio plusOrMinus 0.01)
            }
        }
    }
})
