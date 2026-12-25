package com.prismui

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.prismui.hct.Hct
import com.prismui.theme.AppShape
import com.prismui.theme.ColorStyle
import com.prismui.theme.GlyphTone
import com.prismui.theme.PrismColorScheme
import com.prismui.theme.SurfaceLevel
import com.prismui.theme.computeSuperellipseCorner
import com.prismui.theme.toHex
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class PrismColorSchemeTest {

    @Test
    fun hctRoundTripMatchesStandardColors() {
        val blue = 0xFF007AFF.toInt()
        val hct = Hct.fromInt(blue)
        val reconstructed = Hct.from(hct.hue, hct.chroma, hct.tone).toInt()
        assertEquals(blue, reconstructed)

        val white = Hct.from(200.0, 40.0, 100.0).toInt()
        assertEquals(0xFFFFFFFF.toInt(), white)

        val black = Hct.from(200.0, 40.0, 0.0).toInt()
        assertEquals(0xFF000000.toInt(), black)
    }

    @Test
    fun seededColorSchemesProduceDistinctStylesAndModes() {
        val seed = Color(0xFF4F6DF5)
        for (style in ColorStyle.entries) {
            val light = PrismColorScheme.fromSeed(seed, isDark = false, style = style)
            val dark = PrismColorScheme.fromSeed(seed, isDark = true, style = style)

            assertTrue(!light.isDark)
            assertTrue(dark.isDark)
            assertNotEquals(light.surface, dark.surface)
            assertNotEquals(light.onSurface, dark.onSurface)

            // Page vs Card contrast is clearly visible in both light and dark modes across all styles
            val lightPage = SurfaceLevel.Page.colorOf(light)
            val lightCard = SurfaceLevel.Card.colorOf(light)
            assertNotEquals(lightPage, lightCard, "Light Page and Card must contrast in $style")
            val darkPage = SurfaceLevel.Page.colorOf(dark)
            val darkCard = SurfaceLevel.Card.colorOf(dark)
            assertNotEquals(darkPage, darkCard, "Dark Page and Card must contrast in $style")

            // Every glyph tone resolves to an opaque fill & icon color
            for (tone in GlyphTone.entries) {
                val fill = light.glyphFills.of(tone)
                assertEquals(1f, fill.plate.alpha)
                assertEquals(1f, fill.ink.alpha)
            }
        }
    }

    @Test
    fun monochromeStyleDropsChroma() {
        val mono = PrismColorScheme.fromSeed(Color(0xFF007AFF), isDark = false, style = ColorStyle.Monochrome)
        val hct = Hct.fromInt(mono.primary.value.toInt().let {
            // Convert Compose Color to ARGB int
            val a = (mono.primary.alpha * 255f + 0.5f).toInt() and 0xFF
            val r = (mono.primary.red * 255f + 0.5f).toInt() and 0xFF
            val g = (mono.primary.green * 255f + 0.5f).toInt() and 0xFF
            val b = (mono.primary.blue * 255f + 0.5f).toInt() and 0xFF
            (a shl 24) or (r shl 16) or (g shl 8) or b
        })
        assertTrue(abs(hct.chroma) < 2.0, "Expected near-zero chroma for Monochrome, got ${hct.chroma}")
    }

    @Test
    fun elevatedAndPureBlackTransformSurfaceHierarchy() {
        val dark = PrismColorScheme.fromSeed(Color(0xFF007AFF), isDark = true)
        val pureBlack = dark.toPureBlack(true)
        assertEquals(Color.Black, pureBlack.surface)

        val elevated = dark.elevated
        assertEquals(dark.surfaceContainer, elevated.surface)
        assertEquals(dark.surfaceContainerHigh, elevated.surfaceContainer)

        // SurfaceLevel ladder steps cleanly
        assertEquals(SurfaceLevel.Card, SurfaceLevel.Page.next)
        assertEquals(SurfaceLevel.Block, SurfaceLevel.Card.next)
        assertEquals(SurfaceLevel.Inset, SurfaceLevel.Block.next)
        assertEquals(SurfaceLevel.Inset, SurfaceLevel.Inset.next)
        assertTrue(dark.primary.toHex().startsWith("#"))
    }

    @Test
    fun forestGreenSeedKeepsGreenHueInDarkMode() {
        val forest = Color(0xFF315C4A)
        val dark = PrismColorScheme.fromSeed(forest, isDark = true, style = ColorStyle.Vivid)
        assertTrue(
            dark.primary.green > dark.primary.blue && dark.primary.green > dark.primary.red,
            "Expected ForestGreen dark primary to stay greenish, got ${dark.primary.toHex()}",
        )
    }

    @Test
    fun superellipseOutlinesUseRoundedCapsuleAndConvexCorners() {
        val density = Density(3f)
        val pillOutline = AppShape.Full.createOutline(Size(900f, 120f), LayoutDirection.Ltr, density)
        assertTrue(pillOutline is Outline.Rounded, "Full capsule shape should emit Outline.Rounded")

        val cardCorner = computeSuperellipseCorner(radius = 78f, halfWidth = 450f, halfHeight = 300f, smoothing = 0.6f)
        assertTrue(cardCorner.hx > 0f && cardCorner.hx < cardCorner.px && cardCorner.px <= 450f)
        assertTrue(cardCorner.hy > 0f && cardCorner.hy < cardCorner.py && cardCorner.py <= 300f)

        val tightCorner = computeSuperellipseCorner(radius = 60f, halfWidth = 450f, halfHeight = 60f, smoothing = 0.6f)
        assertEquals(60f, tightCorner.py, 0.01f)
        assertTrue(tightCorner.hy > 0f && tightCorner.hy < tightCorner.py)
    }
}
