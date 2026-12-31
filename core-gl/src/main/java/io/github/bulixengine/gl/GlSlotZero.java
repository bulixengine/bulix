package io.github.bulixengine.gl;

import static io.github.bulixengine.gl.Gl.*;

/**
 * 描画先・視野ごとに番号を持つ GL の状態を、エンジンが使う 0 番だけ変える口（BX-398）。番号の無い関数（{@code glViewport}・{@code glColorMask} など）は
 * 全ての番号を同じ値にしてしまい、{@code glGet*} で読める 0 番の値を戻しても、ホストが 1 番以降に置いた値は戻らない。番号つきの関数が無い版では、
 * その状態に番号も無いので、番号の無い関数で足りる。
 */
final class GlSlotZero {
    private final GlApi gl;
    /** 混ぜ方が描画先ごとか（GL 4.0）・視野と鋏と奥行きの範囲が複数あるか（GL 4.1）。 */
    private final boolean blends, viewports;

    GlSlotZero(GlApi gl) {
        this.gl = gl;
        this.blends = gl.version(4, 0);
        this.viewports = gl.version(4, 1);
    }

    void viewport(float x, float y, float w, float h) {
        if (viewports) gl.glViewportIndexedf(0, x, y, w, h);
        else gl.glViewport((int) x, (int) y, (int) w, (int) h);
    }

    void scissorTest(boolean on) {
        if (viewports) set(GL_SCISSOR_TEST, on);
        else if (on) gl.glEnable(GL_SCISSOR_TEST);
        else gl.glDisable(GL_SCISSOR_TEST);
    }

    void scissor(int x, int y, int w, int h) {
        if (viewports) gl.glScissorIndexed(0, x, y, w, h);
        else gl.glScissor(x, y, w, h);
    }

    void depthRange(double near, double far) {
        if (viewports) gl.glDepthRangeIndexed(0, near, far);
        else gl.glDepthRange(near, far);
    }

    void colorMask(boolean r, boolean g, boolean b, boolean a) { gl.glColorMaski(0, r, g, b, a); }

    void blend(boolean on) { set(GL_BLEND, on); }

    void blendFunc(int srcRgb, int dstRgb, int srcAlpha, int dstAlpha) {
        if (blends) gl.glBlendFuncSeparatei(0, srcRgb, dstRgb, srcAlpha, dstAlpha);
        else gl.glBlendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha);
    }

    void blendEquation(int rgb, int alpha) {
        if (blends) gl.glBlendEquationSeparatei(0, rgb, alpha);
        else gl.glBlendEquationSeparate(rgb, alpha);
    }

    private void set(int cap, boolean on) {
        if (on) gl.glEnablei(cap, 0);
        else gl.glDisablei(cap, 0);
    }
}
