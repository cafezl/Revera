/*
 * Vendored from Kyant0/backdrop v2.0.0 (io.github.kyant0:backdrop)
 * https://github.com/Kyant0/backdrop — Copyright 2025 Kyant0, Apache License 2.0
 *
 * Vendored so the library ships as source with this app (binary AARs compiled
 * against older Compose broke at runtime) and to add a backdrop resolution
 * scale for cheaper effect rendering. KMP expect/actual declarations were
 * merged into this single Android source set. Package renamed accordingly.
 * Myspoti copy taken from BitChord's vendored tree (github.com/kushagrasinghx/BitChord,
 * app/src/main/java/com/music/bitchord/ui/components/backdrop at edc1e6f), which adds
 * backdropScale and exportedBackdrop to drawBackdrop. Package renamed again for Myspoti.
 */
package com.music.spotui.ui.immersive.shell.backdrop.highlight

import androidx.annotation.FloatRange
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.util.fastCoerceAtMost
import com.music.spotui.ui.immersive.shell.backdrop.RuntimeShader
import com.music.spotui.ui.immersive.shell.backdrop.RuntimeShaderCache
import com.music.spotui.ui.immersive.shell.backdrop.internal.AmbientHighlightShaderString
import com.music.spotui.ui.immersive.shell.backdrop.internal.DefaultHighlightShaderString
import com.music.spotui.ui.immersive.shell.backdrop.isRuntimeShaderSupported
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Immutable
interface HighlightStyle {

    val color: Color

    val blendMode: BlendMode

    fun DrawScope.createShader(
        shape: Shape,
        runtimeShaderCache: RuntimeShaderCache
    ): RuntimeShader?

    @Immutable
    data class Plain(
        override val color: Color = Color.White.copy(alpha = 0.38f),
        override val blendMode: BlendMode = BlendMode.Plus
    ) : HighlightStyle {

        override fun DrawScope.createShader(
            shape: Shape,
            runtimeShaderCache: RuntimeShaderCache
        ): RuntimeShader? = null
    }

    @Immutable
    data class Default(
        override val color: Color = Color.White.copy(alpha = 0.5f),
        override val blendMode: BlendMode = BlendMode.Plus,
        val angle: Float = 45f,
        @param:FloatRange(from = 0.0) val falloff: Float = 1f
    ) : HighlightStyle {

        override fun DrawScope.createShader(
            shape: Shape,
            runtimeShaderCache: RuntimeShaderCache
        ): RuntimeShader? {
            return if (isRuntimeShaderSupported()) {
                runtimeShaderCache.obtainRuntimeShader(
                    "Default",
                    DefaultHighlightShaderString
                ).apply {
                    val halfW = size.width * 0.5f
                    val halfH = size.height * 0.5f
                    val rad = angle * (PI / 180.0)
                    setFloatUniform("halfSize", halfW, halfH)
                    setFloatUniform("minHalfSize", if (halfW < halfH) halfW else halfH)
                    setCornerRadiiUniform(this, shape)
                    setColorUniform("color", color.copy(alpha = 1f))
                    setFloatUniform("lightNormal", cos(rad).toFloat(), sin(rad).toFloat())
                    setFloatUniform("falloff", falloff)
                }
            } else {
                null
            }
        }
    }

    @Immutable
    data class Ambient(
        @param:FloatRange(from = 0.0, to = 1.0) val intensity: Float = 0.38f
    ) : HighlightStyle {

        override val color: Color = Color.White.copy(alpha = intensity)

        override val blendMode: BlendMode = DrawScope.DefaultBlendMode

        override fun DrawScope.createShader(
            shape: Shape,
            runtimeShaderCache: RuntimeShaderCache
        ): RuntimeShader? {
            return if (isRuntimeShaderSupported()) {
                runtimeShaderCache.obtainRuntimeShader(
                    "Ambient",
                    AmbientHighlightShaderString
                ).apply {
                    val halfW = size.width * 0.5f
                    val halfH = size.height * 0.5f
                    setFloatUniform("halfSize", halfW, halfH)
                    setFloatUniform("minHalfSize", if (halfW < halfH) halfW else halfH)
                    setCornerRadiiUniform(this, shape)
                    setFloatUniform("lightNormal", COS_45, COS_45)
                    setFloatUniform("falloff", 1f)
                }
            } else {
                null
            }
        }
    }

    companion object {

        @Stable
        val Default: Default = Default()

        @Stable
        val Ambient: Ambient = Ambient()

        @Stable
        val Plain: Plain = Plain()
    }
}

private const val COS_45 = 0.70710677f

private fun DrawScope.setCornerRadiiUniform(shader: RuntimeShader, shape: Shape) {
    val size = size
    val maxRadius = size.minDimension / 2f
    val cornerShape = shape as? CornerBasedShape
    if (cornerShape == null) {
        shader.setFloatUniform("cornerRadii", maxRadius, maxRadius, maxRadius, maxRadius)
        return
    }
    val isLtr = layoutDirection == LayoutDirection.Ltr
    val topLeft =
        (if (isLtr) cornerShape.topStart.toPx(size, this)
        else cornerShape.topEnd.toPx(size, this)).fastCoerceAtMost(maxRadius)
    val topRight =
        (if (isLtr) cornerShape.topEnd.toPx(size, this)
        else cornerShape.topStart.toPx(size, this)).fastCoerceAtMost(maxRadius)
    val bottomRight =
        (if (isLtr) cornerShape.bottomEnd.toPx(size, this)
        else cornerShape.bottomStart.toPx(size, this)).fastCoerceAtMost(maxRadius)
    val bottomLeft =
        (if (isLtr) cornerShape.bottomStart.toPx(size, this)
        else cornerShape.bottomEnd.toPx(size, this)).fastCoerceAtMost(maxRadius)
    shader.setFloatUniform("cornerRadii", topLeft, topRight, bottomRight, bottomLeft)
}
