package knes.emulator.utils

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.awt.Color

class HsbTest : FunSpec({

    test("colours convert exactly as java.awt.Color converts them") {
        val ours = FloatArray(3)
        val theirs = FloatArray(3)
        var different = 0
        for (r in 0..255 step 3) for (g in 0..255 step 3) for (b in 0..255 step 3) {
            Hsb.fromRgb(r, g, b, ours)
            Color.RGBtoHSB(r, g, b, theirs)
            if (!ours.contentEquals(theirs)) different++
        }
        different shouldBe 0
    }

    test("every hue, saturation and lightness the palette can ask for matches too") {
        var different = 0
        for (h in 0..255) for (s in 0..255 step 3) for (l in 0..255 step 3) {
            val hue = h / 255.0f
            val saturation = s / 255.0f
            val lightness = l / 255.0f
            if (Hsb.toRgb(hue, saturation, lightness) != Color.HSBtoRGB(hue, saturation, lightness)) different++
        }
        different shouldBe 0
    }
})
