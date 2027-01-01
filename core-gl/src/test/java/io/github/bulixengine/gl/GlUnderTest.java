package io.github.bulixengine.gl;

import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;
import io.github.bulixengine.test_support.GpuUnderTest;
import org.lwjgl.opengl.GL11;

/** 検証する OpenGL の描画器。 */
public final class GlUnderTest {
    private GlUnderTest() { }

    /** 自前の文脈の、窓の無い描画器。 */
    public static final GpuUnderTest GL = new GpuUnderTest("OpenGL", GpuBackends::gl, b -> String.valueOf(GL11.glGetString(GL11.GL_RENDERER)).matches(".*(llvmpipe|softpipe).*"));
}
