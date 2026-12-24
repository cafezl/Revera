package com.music.spotui.ui.immersive.shell.backdrop

import android.app.Application
import com.music.spotui.ui.immersive.shell.backdrop.internal.AmbientHighlightShaderString
import com.music.spotui.ui.immersive.shell.backdrop.internal.DefaultHighlightShaderString
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Regression test for PR #122: each [RuntimeShaderCacheImpl] node owns isolated [RuntimeShader]
 * instances so concurrent glass/highlight modifiers never overwrite one another's mutable uniforms.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RuntimeShaderCacheIsolationTest {

    @Test fun perNodeCachesIsolateShadersWhileReusingWithinSameNode() {
        val nodeA = RuntimeShaderCacheImpl()
        val nodeB = RuntimeShaderCacheImpl()

        val aFirst = nodeA.obtainRuntimeShader("Default", DefaultHighlightShaderString)
        val aSecond = nodeA.obtainRuntimeShader("Default", DefaultHighlightShaderString)
        val aAmbient = nodeA.obtainRuntimeShader("Ambient", AmbientHighlightShaderString)
        val bFirst = nodeB.obtainRuntimeShader("Default", DefaultHighlightShaderString)

        assertSame("Same node must reuse cached shader for the same key", aFirst, aSecond)
        assertNotSame("Different keys on the same node must return distinct shaders", aFirst, aAmbient)
        assertNotSame("Distinct nodes must never share mutable RuntimeShader instances", aFirst, bFirst)

        nodeA.clear()
        val aAfterClear = nodeA.obtainRuntimeShader("Default", DefaultHighlightShaderString)
        assertNotSame("Clearing node cache must allocate a fresh shader instance", aFirst, aAfterClear)
        assertSame("Clearing node A must not evict node B's cache", bFirst, nodeB.obtainRuntimeShader("Default", DefaultHighlightShaderString))
    }
}
