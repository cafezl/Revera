package com.music.spotui.ui.immersive.shell.backdrop

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.HardwareRenderer
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.media.ImageReader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.music.spotui.ui.immersive.shell.backdrop.internal.AmbientHighlightShaderString
import com.music.spotui.ui.immersive.shell.backdrop.internal.DefaultHighlightShaderString
import com.music.spotui.ui.immersive.shell.backdrop.internal.RoundedRectRefractionShaderString
import com.music.spotui.ui.immersive.shell.backdrop.internal.RoundedRectRefractionWithDispersionShaderString
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

@RunWith(AndroidJUnit4::class)
class BackdropShaderABTest {

    private companion object {
        const val TAG = "BackdropShaderABTest"

        const val OLD_ROUNDED_RECT_SDF = """
float radiusAt(float2 coord, float4 radii) {
    if (coord.x >= 0.0) {
        if (coord.y <= 0.0) return radii.y;
        else return radii.z;
    } else {
        if (coord.y <= 0.0) return radii.x;
        else return radii.w;
    }
}

float sdRoundedRect(float2 coord, float2 halfSize, float radius) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));
    float outside = length(max(cornerCoord, 0.0)) - radius;
    float inside = min(max(cornerCoord.x, cornerCoord.y), 0.0);
    return outside + inside;
}

float2 gradSdRoundedRect(float2 coord, float2 halfSize, float radius) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));
    if (cornerCoord.x >= 0.0 || cornerCoord.y >= 0.0) {
        return sign(coord) * normalize(max(cornerCoord, 0.0));
    } else {
        float gradX = step(cornerCoord.y, cornerCoord.x);
        return sign(coord) * float2(gradX, 1.0 - gradX);
    }
}"""

        const val OLD_REFRACTION = """
uniform shader content;

uniform float2 size;
uniform float2 offset;
uniform float4 cornerRadii;
uniform float refractionHeight;
uniform float refractionAmount;
uniform float depthEffect;

$OLD_ROUNDED_RECT_SDF

float circleMap(float x) {
    return 1.0 - sqrt(1.0 - x * x);
}

half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 centeredCoord = (coord + offset) - halfSize;
    float radius = radiusAt(coord, cornerRadii);

    float sd = sdRoundedRect(centeredCoord, halfSize, radius);
    if (-sd >= refractionHeight) {
        return content.eval(coord);
    }
    sd = min(sd, 0.0);

    float d = circleMap(1.0 - -sd / refractionHeight) * refractionAmount;
    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
    float2 grad = normalize(gradSdRoundedRect(centeredCoord, halfSize, gradRadius) + depthEffect * normalize(centeredCoord));

    float2 refractedCoord = coord + d * grad;
    return content.eval(refractedCoord);
}"""

        const val OLD_REFRACTION_WITH_DISPERSION = """
uniform shader content;

uniform float2 size;
uniform float2 offset;
uniform float4 cornerRadii;
uniform float refractionHeight;
uniform float refractionAmount;
uniform float depthEffect;
uniform float chromaticAberration;

$OLD_ROUNDED_RECT_SDF

float circleMap(float x) {
    return 1.0 - sqrt(1.0 - x * x);
}

half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 centeredCoord = (coord + offset) - halfSize;
    float radius = radiusAt(coord, cornerRadii);

    float sd = sdRoundedRect(centeredCoord, halfSize, radius);
    if (-sd >= refractionHeight) {
        return content.eval(coord);
    }
    sd = min(sd, 0.0);

    float d = circleMap(1.0 - -sd / refractionHeight) * refractionAmount;
    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
    float2 grad = normalize(gradSdRoundedRect(centeredCoord, halfSize, gradRadius) + depthEffect * normalize(centeredCoord));

    float2 refractedCoord = coord + d * grad;
    float dispersionIntensity = chromaticAberration * ((centeredCoord.x * centeredCoord.y) / (halfSize.x * halfSize.y));
    float2 dispersedCoord = d * grad * dispersionIntensity;

    half4 color = half4(0.0);

    half4 red = content.eval(refractedCoord + dispersedCoord);
    color.r += red.r / 3.5;
    color.a += red.a / 7.0;

    half4 orange = content.eval(refractedCoord + dispersedCoord * (2.0 / 3.0));
    color.r += orange.r / 3.5;
    color.g += orange.g / 7.0;
    color.a += orange.a / 7.0;

    half4 yellow = content.eval(refractedCoord + dispersedCoord * (1.0 / 3.0));
    color.r += yellow.r / 3.5;
    color.g += yellow.g / 3.5;
    color.a += yellow.a / 7.0;

    half4 green = content.eval(refractedCoord);
    color.g += green.g / 3.5;
    color.a += green.a / 7.0;

    half4 cyan = content.eval(refractedCoord - dispersedCoord * (1.0 / 3.0));
    color.g += cyan.g / 3.5;
    color.b += cyan.b / 3.0;
    color.a += cyan.a / 7.0;

    half4 blue = content.eval(refractedCoord - dispersedCoord * (2.0 / 3.0));
    color.b += blue.b / 3.0;
    color.a += blue.a / 7.0;

    half4 purple = content.eval(refractedCoord - dispersedCoord);
    color.r += purple.r / 7.0;
    color.b += purple.b / 3.0;
    color.a += purple.a / 7.0;

    return color;
}"""

        const val OLD_DEFAULT_HIGHLIGHT = """
uniform float2 size;
uniform float4 cornerRadii;
layout(color) uniform half4 color;
uniform float angle;
uniform float falloff;

$OLD_ROUNDED_RECT_SDF

half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 centeredCoord = coord - halfSize;
    float radius = radiusAt(coord, cornerRadii);

    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
    float2 grad = gradSdRoundedRect(centeredCoord, halfSize, gradRadius);
    float2 normal = float2(cos(angle), sin(angle));
    float d = dot(grad, normal);
    float intensity = pow(abs(d), falloff);
    return color * intensity;
}"""

        const val OLD_AMBIENT_HIGHLIGHT = """
uniform float2 size;
uniform float4 cornerRadii;
uniform float angle;
uniform float falloff;

$OLD_ROUNDED_RECT_SDF

half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 centeredCoord = coord - halfSize;
    float radius = radiusAt(coord, cornerRadii);

    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
    float2 grad = gradSdRoundedRect(centeredCoord, halfSize, gradRadius);
    float2 normal = float2(cos(angle), sin(angle));
    float d = dot(grad, normal);
    float intensity = pow(abs(d), falloff);
    float t = step(0.0, d);
    return half4(t, t, t, 1.0) * intensity;
}"""
    }

    private data class DiffStats(val maxDiff: Int, val meanDiff: Double, val nonZeroCount: Long)

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun renderPixels(width: Int, height: Int, record: (Canvas) -> Unit): IntArray {
        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        val renderer = HardwareRenderer()
        val node = RenderNode("test")
        try {
            renderer.setSurface(reader.surface)
            node.setPosition(0, 0, width, height)
            val canvas = node.beginRecording(width, height)
            try {
                record(canvas)
            } finally {
                node.endRecording()
            }
            renderer.setContentRoot(node)
            val result = renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw()
            assertTrue("HardwareRenderer syncAndDraw failed: $result", result >= 0)
            val image = reader.acquireLatestImage() ?: error("No image produced")
            try {
                val plane = image.planes[0]
                val buf = plane.buffer
                val rowStride = plane.rowStride
                val pixelStride = plane.pixelStride
                val out = IntArray(width * height)
                val rowBytes = ByteArray(rowStride)
                var idx = 0
                for (y in 0 until height) {
                    buf.position(y * rowStride)
                    buf.get(rowBytes, 0, min(rowStride, buf.remaining()))
                    var xOff = 0
                    for (x in 0 until width) {
                        val r = rowBytes[xOff].toInt() and 0xFF
                        val g = rowBytes[xOff + 1].toInt() and 0xFF
                        val b = rowBytes[xOff + 2].toInt() and 0xFF
                        val a = rowBytes[xOff + 3].toInt() and 0xFF
                        out[idx++] = (a shl 24) or (r shl 16) or (g shl 8) or b
                        xOff += pixelStride
                    }
                }
                return out
            } finally {
                image.close()
            }
        } finally {
            renderer.destroy()
            reader.close()
        }
    }

    private fun makeTestBackdrop(width: Int, height: Int): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(
            0f, 0f, width.toFloat(), height.toFloat(),
            intArrayOf(0xFF1A2A6C.toInt(), 0xFFB21F1F.toInt(), 0xFFFDBB2D.toInt(), 0xFF00C9FF.toInt()),
            floatArrayOf(0f, 0.35f, 0.7f, 1f),
            Shader.TileMode.CLAMP,
        )
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p)
        p.shader = null
        val step = maxOf(16, min(width, height) / 10)
        for (y in 0 until height step step) {
            for (x in 0 until width step step) {
                p.color = if (((x / step) + (y / step)) % 2 == 0) 0x55FFFFFF else 0x55000000
                c.drawRect(x.toFloat(), y.toFloat(), (x + step / 2).toFloat(), (y + step / 2).toFloat(), p)
            }
        }
        return bmp
    }

    private fun comparePixels(a: IntArray, b: IntArray): DiffStats {
        var maxDiff = 0
        var sumDiff = 0L
        var nonZero = 0L
        for (i in a.indices) {
            val pa = a[i]
            val pb = b[i]
            val dr = abs(((pa ushr 16) and 0xFF) - ((pb ushr 16) and 0xFF))
            val dg = abs(((pa ushr 8) and 0xFF) - ((pb ushr 8) and 0xFF))
            val db = abs((pa and 0xFF) - (pb and 0xFF))
            val da = abs(((pa ushr 24) and 0xFF) - ((pb ushr 24) and 0xFF))
            val m = maxOf(dr, dg, db, da)
            if (m > maxDiff) maxDiff = m
            if (m > 0) nonZero++
            sumDiff += (dr + dg + db + da)
        }
        val mean = sumDiff.toDouble() / (a.size.toDouble() * 4.0)
        return DiffStats(maxDiff, mean, nonZero)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun configureOldRefraction(
        shader: RuntimeShader,
        width: Float,
        height: Float,
        radius: Float,
        refractionHeight: Float,
        refractionAmount: Float,
        depthEffect: Boolean,
        dispersion: Boolean,
    ) {
        shader.setFloatUniform("size", width, height)
        shader.setFloatUniform("offset", 0f, 0f)
        shader.setFloatUniform("cornerRadii", radius, radius, radius, radius)
        shader.setFloatUniform("refractionHeight", refractionHeight)
        shader.setFloatUniform("refractionAmount", -refractionAmount)
        shader.setFloatUniform("depthEffect", if (depthEffect) 1f else 0f)
        if (dispersion) shader.setFloatUniform("chromaticAberration", 1f)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun configureNewRefraction(
        shader: RuntimeShader,
        width: Float,
        height: Float,
        radii: FloatArray,
        refractionHeight: Float,
        refractionAmount: Float,
        depthEffect: Boolean,
        dispersion: Boolean,
        brightness: Float = 0f,
        saturation: Float = 1f,
    ) {
        val halfW = width * 0.5f
        val halfH = height * 0.5f
        shader.setFloatUniform("halfSize", halfW, halfH)
        shader.setFloatUniform("minHalfSize", min(halfW, halfH))
        shader.setFloatUniform("coordShift", -halfW, -halfH)
        shader.setFloatUniform("cornerRadii", radii[0], radii[1], radii[2], radii[3])
        shader.setFloatUniform("refractionHeight", refractionHeight)
        shader.setFloatUniform("invRefractionHeight", 1f / refractionHeight)
        shader.setFloatUniform("refractionAmount", -refractionAmount)
        shader.setFloatUniform("depthEffect", if (depthEffect) 1f else 0f)
        val hasCC = brightness != 0f || saturation != 1f
        shader.setFloatUniform("hasColorControls", if (hasCC) 1f else 0f)
        shader.setFloatUniform("colorSaturation", saturation)
        shader.setFloatUniform("colorBrightness", brightness)
        if (dispersion) {
            shader.setFloatUniform("dispersionScale", if (halfW * halfH > 0f) 1f / (halfW * halfH) else 0f)
        }
    }

    private fun colorControlsFilter(brightness: Float, saturation: Float): ColorMatrixColorFilter {
        val invSat = 1f - saturation
        val r = 0.213f * invSat
        val g = 0.715f * invSat
        val b = 0.072f * invSat
        val t = brightness * 255f
        val matrix = ColorMatrix(
            floatArrayOf(
                r + saturation, g, b, 0f, t,
                r, g + saturation, b, 0f, t,
                r, g, b + saturation, 0f, t,
                0f, 0f, 0f, 1f, 0f,
            )
        )
        return ColorMatrixColorFilter(matrix)
    }

    @Test fun refractionParity_fhdPlusAndWidgets() {
        assumeTrue(Build.VERSION.SDK_INT >= 33)
        val cases = listOf(
            Triple(1080, 2400, 84f),
            Triple(1008, 168, 84f),
            Triple(144, 144, 72f),
        )
        for ((w, h, r) in cases) {
            val bmp = makeTestBackdrop(w, h)
            try {
                for (depth in listOf(false, true)) {
                    val rh = min(66f, min(w, h) * 0.42f)
                    val ra = rh * 1.5f
                    val oldShader = RuntimeShader(OLD_REFRACTION).also {
                        configureOldRefraction(it, w.toFloat(), h.toFloat(), r, rh, ra, depth, false)
                    }
                    val newShader = RuntimeShader(RoundedRectRefractionShaderString).also {
                        configureNewRefraction(it, w.toFloat(), h.toFloat(), floatArrayOf(r, r, r, r), rh, ra, depth, false)
                    }
                    val oldPx = renderPixels(w, h) { c ->
                        val inner = RenderNode("inner").apply {
                            setPosition(0, 0, w, h)
                            beginRecording(w, h).apply { drawBitmap(bmp, 0f, 0f, null) }.also { endRecording() }
                            setRenderEffect(RenderEffect.createRuntimeShaderEffect(oldShader, "content"))
                        }
                        c.drawRenderNode(inner)
                    }
                    val newPx = renderPixels(w, h) { c ->
                        val inner = RenderNode("inner").apply {
                            setPosition(0, 0, w, h)
                            beginRecording(w, h).apply { drawBitmap(bmp, 0f, 0f, null) }.also { endRecording() }
                            setRenderEffect(RenderEffect.createRuntimeShaderEffect(newShader, "content"))
                        }
                        c.drawRenderNode(inner)
                    }
                    val diff = comparePixels(oldPx, newPx)
                    Log.i(TAG, "PARITY refraction ${w}x${h} depth=$depth: max=${diff.maxDiff} mean=${"%.5f".format(diff.meanDiff)} nonzero=${diff.nonZeroCount}")
                    assertTrue("refraction ${w}x${h} depth=$depth maxDiff=${diff.maxDiff}", diff.maxDiff <= 1)
                    assertTrue("refraction ${w}x${h} depth=$depth meanDiff=${diff.meanDiff}", diff.meanDiff < 0.05)
                }
            } finally {
                bmp.recycle()
            }
        }
    }

    @Test fun refractionDispersionParity_fhdPlusAndWidgets() {
        assumeTrue(Build.VERSION.SDK_INT >= 33)
        val cases = listOf(
            Triple(1080, 2400, 84f),
            Triple(1008, 168, 84f),
            Triple(144, 144, 72f),
        )
        for ((w, h, r) in cases) {
            val bmp = makeTestBackdrop(w, h)
            try {
                for (depth in listOf(false, true)) {
                    val rh = min(66f, min(w, h) * 0.42f)
                    val ra = rh * 1.5f
                    val oldShader = RuntimeShader(OLD_REFRACTION_WITH_DISPERSION).also {
                        configureOldRefraction(it, w.toFloat(), h.toFloat(), r, rh, ra, depth, true)
                    }
                    val newShader = RuntimeShader(RoundedRectRefractionWithDispersionShaderString).also {
                        configureNewRefraction(it, w.toFloat(), h.toFloat(), floatArrayOf(r, r, r, r), rh, ra, depth, true)
                    }
                    val oldPx = renderPixels(w, h) { c ->
                        val inner = RenderNode("inner").apply {
                            setPosition(0, 0, w, h)
                            beginRecording(w, h).apply { drawBitmap(bmp, 0f, 0f, null) }.also { endRecording() }
                            setRenderEffect(RenderEffect.createRuntimeShaderEffect(oldShader, "content"))
                        }
                        c.drawRenderNode(inner)
                    }
                    val newPx = renderPixels(w, h) { c ->
                        val inner = RenderNode("inner").apply {
                            setPosition(0, 0, w, h)
                            beginRecording(w, h).apply { drawBitmap(bmp, 0f, 0f, null) }.also { endRecording() }
                            setRenderEffect(RenderEffect.createRuntimeShaderEffect(newShader, "content"))
                        }
                        c.drawRenderNode(inner)
                    }
                    val diff = comparePixels(oldPx, newPx)
                    Log.i(TAG, "PARITY dispersion ${w}x${h} depth=$depth: max=${diff.maxDiff} mean=${"%.5f".format(diff.meanDiff)} nonzero=${diff.nonZeroCount}")
                    assertTrue("dispersion ${w}x${h} depth=$depth maxDiff=${diff.maxDiff}", diff.maxDiff <= 1)
                    assertTrue("dispersion ${w}x${h} depth=$depth meanDiff=${diff.meanDiff}", diff.meanDiff < 0.05)
                }
            } finally {
                bmp.recycle()
            }
        }
    }

    @Test fun highlightParity_defaultAndAmbient() {
        assumeTrue(Build.VERSION.SDK_INT >= 33)
        val cases = listOf(
            Triple(1008, 168, 84f),
            Triple(1080, 2400, 84f),
        )
        val angleRad = 45.0 * PI / 180.0
        for ((w, h, r) in cases) {
            // Default
            val oldDef = RuntimeShader(OLD_DEFAULT_HIGHLIGHT).apply {
                setFloatUniform("size", w.toFloat(), h.toFloat())
                setFloatUniform("cornerRadii", r, r, r, r)
                setColorUniform("color", Color.WHITE)
                setFloatUniform("angle", angleRad.toFloat())
                setFloatUniform("falloff", 1f)
            }
            val newDef = RuntimeShader(DefaultHighlightShaderString).apply {
                val hw = w * 0.5f
                val hh = h * 0.5f
                setFloatUniform("halfSize", hw, hh)
                setFloatUniform("minHalfSize", min(hw, hh))
                setFloatUniform("cornerRadii", r, r, r, r)
                setColorUniform("color", Color.WHITE)
                setFloatUniform("lightNormal", cos(angleRad).toFloat(), sin(angleRad).toFloat())
                setFloatUniform("falloff", 1f)
            }
            val oldDefPx = renderPixels(w, h) { c ->
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = oldDef })
            }
            val newDefPx = renderPixels(w, h) { c ->
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = newDef })
            }
            val defDiff = comparePixels(oldDefPx, newDefPx)
            Log.i(TAG, "PARITY highlightDefault ${w}x${h}: max=${defDiff.maxDiff} mean=${"%.5f".format(defDiff.meanDiff)}")
            assertTrue("highlightDefault ${w}x${h} maxDiff=${defDiff.maxDiff}", defDiff.maxDiff <= 1)
            assertTrue("highlightDefault ${w}x${h} meanDiff=${defDiff.meanDiff}", defDiff.meanDiff < 0.02)

            // Ambient
            val oldAmb = RuntimeShader(OLD_AMBIENT_HIGHLIGHT).apply {
                setFloatUniform("size", w.toFloat(), h.toFloat())
                setFloatUniform("cornerRadii", r, r, r, r)
                setFloatUniform("angle", angleRad.toFloat())
                setFloatUniform("falloff", 1f)
            }
            val newAmb = RuntimeShader(AmbientHighlightShaderString).apply {
                val hw = w * 0.5f
                val hh = h * 0.5f
                setFloatUniform("halfSize", hw, hh)
                setFloatUniform("minHalfSize", min(hw, hh))
                setFloatUniform("cornerRadii", r, r, r, r)
                setFloatUniform("lightNormal", cos(angleRad).toFloat(), sin(angleRad).toFloat())
                setFloatUniform("falloff", 1f)
            }
            val oldAmbPx = renderPixels(w, h) { c ->
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = oldAmb })
            }
            val newAmbPx = renderPixels(w, h) { c ->
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = newAmb })
            }
            val ambDiff = comparePixels(oldAmbPx, newAmbPx)
            Log.i(TAG, "PARITY highlightAmbient ${w}x${h}: max=${ambDiff.maxDiff} mean=${"%.5f".format(ambDiff.meanDiff)}")
            assertTrue("highlightAmbient ${w}x${h} maxDiff=${ambDiff.maxDiff}", ambDiff.maxDiff <= 1)
            assertTrue("highlightAmbient ${w}x${h} meanDiff=${ambDiff.meanDiff}", ambDiff.meanDiff < 0.02)
        }
    }

    @Test fun fusedColorControlsVsSeparatePassParity() {
        assumeTrue(Build.VERSION.SDK_INT >= 33)
        val w = 360
        val h = 64
        val r = 32f
        val rh = 18f
        val ra = 28f
        val bmp = makeTestBackdrop(w, h)
        try {
            val oldShader = RuntimeShader(OLD_REFRACTION_WITH_DISPERSION).also {
                configureOldRefraction(it, w.toFloat(), h.toFloat(), r, rh, ra, true, true)
            }
            val newShader = RuntimeShader(RoundedRectRefractionWithDispersionShaderString).also {
                configureNewRefraction(it, w.toFloat(), h.toFloat(), floatArrayOf(r, r, r, r), rh, ra, true, true, -0.03f, 1.6f)
            }
            val cf = colorControlsFilter(-0.03f, 1.6f)
            val oldEffect = RenderEffect.createChainEffect(
                RenderEffect.createRuntimeShaderEffect(oldShader, "content"),
                RenderEffect.createBlurEffect(
                    4f, 4f,
                    RenderEffect.createColorFilterEffect(cf),
                    Shader.TileMode.CLAMP,
                ),
            )
            val newEffect = RenderEffect.createChainEffect(
                RenderEffect.createRuntimeShaderEffect(newShader, "content"),
                RenderEffect.createBlurEffect(4f, 4f, Shader.TileMode.CLAMP),
            )
            val oldPx = renderPixels(w, h) { c ->
                val inner = RenderNode("oldGlass").apply {
                    setPosition(0, 0, w, h)
                    beginRecording(w, h).apply { drawBitmap(bmp, 0f, 0f, null) }.also { endRecording() }
                    setRenderEffect(oldEffect)
                }
                c.drawRenderNode(inner)
            }
            val newPx = renderPixels(w, h) { c ->
                val inner = RenderNode("newGlass").apply {
                    setPosition(0, 0, w, h)
                    beginRecording(w, h).apply { drawBitmap(bmp, 0f, 0f, null) }.also { endRecording() }
                    setRenderEffect(newEffect)
                }
                c.drawRenderNode(inner)
            }
            val diff = comparePixels(oldPx, newPx)
            Log.i(TAG, "PARITY fusedColorControls ${w}x${h}: max=${diff.maxDiff} mean=${"%.4f".format(diff.meanDiff)} nonzero=${diff.nonZeroCount}")
            assertTrue("fusedColorControls meanDiff=${diff.meanDiff}", diff.meanDiff < 1.5)
        } finally {
            bmp.recycle()
        }
    }

    @Test fun asymmetricSheetShape_topCornersCurved() {
        assumeTrue(Build.VERSION.SDK_INT >= 33)
        val w = 360
        val h = 240
        val radii = floatArrayOf(84f, 84f, 0f, 0f)
        val bmp = makeTestBackdrop(w, h)
        try {
            val oldShader = RuntimeShader(OLD_REFRACTION).also {
                it.setFloatUniform("size", w.toFloat(), h.toFloat())
                it.setFloatUniform("offset", 0f, 0f)
                it.setFloatUniform("cornerRadii", radii[0], radii[1], radii[2], radii[3])
                it.setFloatUniform("refractionHeight", 40f)
                it.setFloatUniform("refractionAmount", -50f)
                it.setFloatUniform("depthEffect", 0f)
            }
            val newShader = RuntimeShader(RoundedRectRefractionShaderString).also {
                configureNewRefraction(it, w.toFloat(), h.toFloat(), radii, 40f, 50f, false, false)
            }
            val oldPx = renderPixels(w, h) { c ->
                val inner = RenderNode("oldSheet").apply {
                    setPosition(0, 0, w, h)
                    beginRecording(w, h).apply { drawBitmap(bmp, 0f, 0f, null) }.also { endRecording() }
                    setRenderEffect(RenderEffect.createRuntimeShaderEffect(oldShader, "content"))
                }
                c.drawRenderNode(inner)
            }
            val newPx = renderPixels(w, h) { c ->
                val inner = RenderNode("newSheet").apply {
                    setPosition(0, 0, w, h)
                    beginRecording(w, h).apply { drawBitmap(bmp, 0f, 0f, null) }.also { endRecording() }
                    setRenderEffect(RenderEffect.createRuntimeShaderEffect(newShader, "content"))
                }
                c.drawRenderNode(inner)
            }
            val diff = comparePixels(oldPx, newPx)
            Log.i(TAG, "FIX asymmetricSheetShape top=[84,84,0,0]: max=${diff.maxDiff} mean=${"%.4f".format(diff.meanDiff)} nonzero=${diff.nonZeroCount}")
            assertTrue("Expected asymmetric top corners to differ from buggy radius=0 shader", diff.nonZeroCount > 100 && diff.maxDiff > 10)
        } finally {
            bmp.recycle()
        }
    }

    @Test fun sharedRuntimeShader_multiNodeIsolation() {
        assumeTrue(Build.VERSION.SDK_INT >= 33)
        val w = 200
        val h = 100
        val px = renderPixels(w, h) { c ->
            val shared = SharedRuntimeShaderCache.obtainRuntimeShader("Default", DefaultHighlightShaderString)
            val paint = Paint()

            shared.setFloatUniform("halfSize", 50f, 50f)
            shared.setFloatUniform("minHalfSize", 50f)
            shared.setFloatUniform("cornerRadii", 0f, 0f, 0f, 0f)
            shared.setColorUniform("color", androidx.compose.ui.graphics.Color.Red)
            shared.setFloatUniform("lightNormal", 1f, 0f)
            shared.setFloatUniform("falloff", 1f)
            paint.shader = shared.asAndroidRuntimeShader()
            c.drawRect(0f, 0f, 100f, 100f, paint)

            shared.setFloatUniform("halfSize", 50f, 50f)
            shared.setFloatUniform("minHalfSize", 50f)
            shared.setFloatUniform("cornerRadii", 0f, 0f, 0f, 0f)
            shared.setColorUniform("color", androidx.compose.ui.graphics.Color.Blue)
            shared.setFloatUniform("lightNormal", 1f, 0f)
            shared.setFloatUniform("falloff", 1f)
            paint.shader = shared.asAndroidRuntimeShader()
            c.save()
            c.translate(100f, 0f)
            c.drawRect(0f, 0f, 100f, 100f, paint)
            c.restore()
        }
        val left = px[50 * w + 90]
        val right = px[50 * w + 190]
        val lr = (left ushr 16) and 0xFF
        val lb = left and 0xFF
        val rr = (right ushr 16) and 0xFF
        val rb = right and 0xFF
        Log.i(TAG, "ISOLATION sharedRuntimeShader: left=($lr,$lb) right=($rr,$rb)")
        assertTrue("Left region should be red (r=$lr, b=$lb)", lr > 150 && lb < 50)
        assertTrue("Right region should be blue (r=$rr, b=$rb)", rb > 150 && rr < 50)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun benchmarkInterleaved(
        name: String,
        width: Int,
        height: Int,
        drawA: (Canvas, Int) -> Unit,
        drawB: (Canvas, Int) -> Unit,
        blocks: Int = 5,
        framesPerBlock: Int = 30,
    ) {
        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3)
        val renderer = HardwareRenderer()
        val root = RenderNode("bench")
        try {
            renderer.setSurface(reader.surface)
            renderer.setContentRoot(root)

            fun runFrame(draw: (Canvas, Int) -> Unit, frameIdx: Int): Double {
                val c = root.beginRecording(width, height)
                try {
                    draw(c, frameIdx)
                } finally {
                    root.endRecording()
                }
                val t0 = System.nanoTime()
                renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw()
                val t1 = System.nanoTime()
                reader.acquireLatestImage()?.close()
                return (t1 - t0) / 1e6
            }

            // Warm up GPU clocks.
            repeat(15) {
                runFrame(drawA, it)
                runFrame(drawB, it)
            }

            val samplesA = ArrayList<Double>(blocks * framesPerBlock)
            val samplesB = ArrayList<Double>(blocks * framesPerBlock)
            for (b in 0 until blocks) {
                if (b % 2 == 0) {
                    repeat(framesPerBlock) { samplesA.add(runFrame(drawA, b * framesPerBlock + it)) }
                    repeat(framesPerBlock) { samplesB.add(runFrame(drawB, b * framesPerBlock + it)) }
                } else {
                    repeat(framesPerBlock) { samplesB.add(runFrame(drawB, b * framesPerBlock + it)) }
                    repeat(framesPerBlock) { samplesA.add(runFrame(drawA, b * framesPerBlock + it)) }
                }
            }

            samplesA.sort()
            samplesB.sort()
            val medA = samplesA[samplesA.size / 2]
            val medB = samplesB[samplesB.size / 2]
            val p95A = samplesA[(samplesA.size * 95) / 100]
            val p95B = samplesB[(samplesB.size * 95) / 100]
            val deltaPct = ((medB - medA) / medA) * 100.0
            Log.i(
                TAG,
                "BENCH $name: OLD med=${"%.3f".format(medA)}ms p95=${"%.3f".format(p95A)}ms | " +
                    "NEW med=${"%.3f".format(medB)}ms p95=${"%.3f".format(p95B)}ms | " +
                    "delta=${"%+.1f".format(deltaPct)}%"
            )
        } finally {
            renderer.destroy()
            reader.close()
        }
    }

    @Test fun gpuBenchmarkAB_refractionHighlightGlassAndCaches() {
        assumeTrue(Build.VERSION.SDK_INT >= 33)

        // 1. RefractionWithDispersion (depth=false) 450x180 & 1080x2400
        for ((w, h, r) in listOf(Triple(450, 180, 90f), Triple(1080, 2400, 84f))) {
            val bmp = makeTestBackdrop(w, h)
            val rh = min(66f, min(w, h) * 0.42f)
            val ra = rh * 1.5f
            val oldShader = RuntimeShader(OLD_REFRACTION_WITH_DISPERSION)
            val newShader = RuntimeShader(RoundedRectRefractionWithDispersionShaderString)
            val child = RenderNode("src")
            child.setPosition(0, 0, w, h)
            child.beginRecording(w, h).apply { drawBitmap(bmp, 0f, 0f, null) }.also { child.endRecording() }
            try {
                benchmarkInterleaved(
                    name = "Dispersion_${w}x${h}_depthFalse",
                    width = w,
                    height = h,
                    drawA = { c, i ->
                        configureOldRefraction(oldShader, w.toFloat(), h.toFloat(), r, rh, ra + (i % 2) * 0.01f, false, true)
                        child.setRenderEffect(RenderEffect.createRuntimeShaderEffect(oldShader, "content"))
                        c.drawRenderNode(child)
                    },
                    drawB = { c, i ->
                        configureNewRefraction(newShader, w.toFloat(), h.toFloat(), floatArrayOf(r, r, r, r), rh, ra + (i % 2) * 0.01f, false, true)
                        child.setRenderEffect(RenderEffect.createRuntimeShaderEffect(newShader, "content"))
                        c.drawRenderNode(child)
                    },
                )
            } finally {
                bmp.recycle()
            }
        }

        // 2. RefractionWithDispersion (depth=true) 1080x2400
        run {
            val w = 1080; val h = 2400; val r = 84f
            val bmp = makeTestBackdrop(w, h)
            val rh = 66f; val ra = 99f
            val oldShader = RuntimeShader(OLD_REFRACTION_WITH_DISPERSION)
            val newShader = RuntimeShader(RoundedRectRefractionWithDispersionShaderString)
            val child = RenderNode("srcDepth")
            child.setPosition(0, 0, w, h)
            child.beginRecording(w, h).apply { drawBitmap(bmp, 0f, 0f, null) }.also { child.endRecording() }
            try {
                benchmarkInterleaved(
                    name = "Dispersion_1080x2400_depthTrue",
                    width = w,
                    height = h,
                    drawA = { c, i ->
                        configureOldRefraction(oldShader, w.toFloat(), h.toFloat(), r, rh, ra + (i % 2) * 0.01f, true, true)
                        child.setRenderEffect(RenderEffect.createRuntimeShaderEffect(oldShader, "content"))
                        c.drawRenderNode(child)
                    },
                    drawB = { c, i ->
                        configureNewRefraction(newShader, w.toFloat(), h.toFloat(), floatArrayOf(r, r, r, r), rh, ra + (i % 2) * 0.01f, true, true)
                        child.setRenderEffect(RenderEffect.createRuntimeShaderEffect(newShader, "content"))
                        c.drawRenderNode(child)
                    },
                )
            } finally {
                bmp.recycle()
            }
        }

        // 3. DefaultHighlight 1008x168 & 1080x2400
        for ((w, h, r) in listOf(Triple(1008, 168, 84f), Triple(1080, 2400, 84f))) {
            val oldShader = RuntimeShader(OLD_DEFAULT_HIGHLIGHT)
            val newShader = RuntimeShader(DefaultHighlightShaderString)
            val paint = Paint()
            val angleRad = (45.0 * PI / 180.0)
            val nx = cos(angleRad).toFloat()
            val ny = sin(angleRad).toFloat()
            benchmarkInterleaved(
                name = "DefaultHighlight_${w}x${h}",
                width = w,
                height = h,
                drawA = { c, _ ->
                    oldShader.setFloatUniform("size", w.toFloat(), h.toFloat())
                    oldShader.setFloatUniform("cornerRadii", r, r, r, r)
                    oldShader.setColorUniform("color", Color.WHITE)
                    oldShader.setFloatUniform("angle", angleRad.toFloat())
                    oldShader.setFloatUniform("falloff", 1f)
                    paint.shader = oldShader
                    c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
                },
                drawB = { c, _ ->
                    val hw = w * 0.5f; val hh = h * 0.5f
                    newShader.setFloatUniform("halfSize", hw, hh)
                    newShader.setFloatUniform("minHalfSize", min(hw, hh))
                    newShader.setFloatUniform("cornerRadii", r, r, r, r)
                    newShader.setColorUniform("color", Color.WHITE)
                    newShader.setFloatUniform("lightNormal", nx, ny)
                    newShader.setFloatUniform("falloff", 1f)
                    paint.shader = newShader
                    c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
                },
            )
        }

        // 4. Full 4-surface ImmersiveGlass chain at 0.33x (3-pass OLD vs 2-pass NEW)
        run {
            val w = 360; val h = 64; val r = 32f
            val rh = 20f; val ra = 30f
            val bmp = makeTestBackdrop(w, h)
            val oldShaders = List(4) { RuntimeShader(OLD_REFRACTION_WITH_DISPERSION) }
            val newShaders = List(4) { RuntimeShader(RoundedRectRefractionWithDispersionShaderString) }
            val nodesOld = List(4) { idx ->
                RenderNode("gOld$idx").apply {
                    setPosition(0, 0, w, h)
                    beginRecording(w, h).apply { drawBitmap(bmp, 0f, 0f, null) }.also { endRecording() }
                }
            }
            val nodesNew = List(4) { idx ->
                RenderNode("gNew$idx").apply {
                    setPosition(0, 0, w, h)
                    beginRecording(w, h).apply { drawBitmap(bmp, 0f, 0f, null) }.also { endRecording() }
                }
            }
            val cachedCf = colorControlsFilter(-0.03f, 1.6f)
            try {
                benchmarkInterleaved(
                    name = "Glass4Surfaces_0.33x",
                    width = w,
                    height = h * 4,
                    drawA = { c, i ->
                        for (idx in 0 until 4) {
                            configureOldRefraction(oldShaders[idx], w.toFloat(), h.toFloat(), r, rh, ra + (i % 2) * 0.01f, true, true)
                            val cf = colorControlsFilter(-0.03f, 1.6f)
                            nodesOld[idx].setRenderEffect(
                                RenderEffect.createChainEffect(
                                    RenderEffect.createRuntimeShaderEffect(oldShaders[idx], "content"),
                                    RenderEffect.createBlurEffect(4f, 4f, RenderEffect.createColorFilterEffect(cf), Shader.TileMode.CLAMP),
                                )
                            )
                            c.save()
                            c.translate(0f, (idx * h).toFloat())
                            c.drawRenderNode(nodesOld[idx])
                            c.restore()
                        }
                    },
                    drawB = { c, i ->
                        for (idx in 0 until 4) {
                            configureNewRefraction(newShaders[idx], w.toFloat(), h.toFloat(), floatArrayOf(r, r, r, r), rh, ra + (i % 2) * 0.01f, true, true, -0.03f, 1.6f)
                            nodesNew[idx].setRenderEffect(
                                RenderEffect.createChainEffect(
                                    RenderEffect.createRuntimeShaderEffect(newShaders[idx], "content"),
                                    RenderEffect.createBlurEffect(4f, 4f, Shader.TileMode.CLAMP),
                                )
                            )
                            c.save()
                            c.translate(0f, (idx * h).toFloat())
                            c.drawRenderNode(nodesNew[idx])
                            c.restore()
                        }
                        // Ensure cachedCf stays referenced.
                        check(cachedCf != null)
                    },
                )
            } finally {
                bmp.recycle()
            }
        }

        // 5. Steady-state 4-surface Highlight + Shadow (OLD re-record every frame vs NEW cached RenderNode blit)
        run {
            val w = 1008; val h = 168; val r = 84f
            val totalH = h * 4
            val hlShaderOld = RuntimeShader(OLD_DEFAULT_HIGHLIGHT)
            val hlShaderNew = RuntimeShader(DefaultHighlightShaderString).apply {
                val hw = w * 0.5f; val hh = h * 0.5f
                val angleRad = 45.0 * PI / 180.0
                setFloatUniform("halfSize", hw, hh)
                setFloatUniform("minHalfSize", min(hw, hh))
                setFloatUniform("cornerRadii", r, r, r, r)
                setColorUniform("color", Color.WHITE)
                setFloatUniform("lightNormal", cos(angleRad).toFloat(), sin(angleRad).toFloat())
                setFloatUniform("falloff", 1f)
            }
            val shadowNodes = List(4) { RenderNode("sh$it") }
            val hlNodes = List(4) { RenderNode("hl$it") }
            val cachedShadowNodes = List(4) { idx ->
                RenderNode("cSh$idx").apply {
                    setPosition(0, 0, w, h)
                    val rec = beginRecording(w, h)
                    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = 0x38000000
                        maskFilter = android.graphics.BlurMaskFilter(36f, android.graphics.BlurMaskFilter.Blur.NORMAL)
                    }
                    rec.drawRoundRect(0f, 0f, w.toFloat(), h.toFloat(), r, r, p)
                    endRecording()
                }
            }
            val cachedHlNodes = List(4) { idx ->
                RenderNode("cHl$idx").apply {
                    setPosition(0, 0, w, h)
                    val rec = beginRecording(w, h)
                    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = 4f
                        shader = hlShaderNew
                    }
                    rec.drawRoundRect(0f, 0f, w.toFloat(), h.toFloat(), r, r, p)
                    endRecording()
                }
            }
            val angleRad = 45.0 * PI / 180.0
            benchmarkInterleaved(
                name = "HighlightShadow4_SteadyState",
                width = w,
                height = totalH,
                drawA = { c, _ ->
                    for (idx in 0 until 4) {
                        val sh = shadowNodes[idx]
                        sh.setPosition(0, 0, w, h)
                        val sr = sh.beginRecording(w, h)
                        sr.drawRoundRect(0f, 0f, w.toFloat(), h.toFloat(), r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = 0x38000000
                            maskFilter = android.graphics.BlurMaskFilter(36f, android.graphics.BlurMaskFilter.Blur.NORMAL)
                        })
                        sh.endRecording()

                        hlShaderOld.setFloatUniform("size", w.toFloat(), h.toFloat())
                        hlShaderOld.setFloatUniform("cornerRadii", r, r, r, r)
                        hlShaderOld.setColorUniform("color", Color.WHITE)
                        hlShaderOld.setFloatUniform("angle", angleRad.toFloat())
                        hlShaderOld.setFloatUniform("falloff", 1f)
                        val hl = hlNodes[idx]
                        hl.setPosition(0, 0, w, h)
                        val hr = hl.beginRecording(w, h)
                        hr.drawRoundRect(0f, 0f, w.toFloat(), h.toFloat(), r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            style = Paint.Style.STROKE
                            strokeWidth = 4f
                            shader = hlShaderOld
                        })
                        hl.endRecording()

                        c.save()
                        c.translate(0f, (idx * h).toFloat())
                        c.drawRenderNode(sh)
                        c.drawRenderNode(hl)
                        c.restore()
                    }
                },
                drawB = { c, _ ->
                    for (idx in 0 until 4) {
                        c.save()
                        c.translate(0f, (idx * h).toFloat())
                        c.drawRenderNode(cachedShadowNodes[idx])
                        c.drawRenderNode(cachedHlNodes[idx])
                        c.restore()
                    }
                },
            )
        }
    }
}
