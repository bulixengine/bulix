package io.github.bulixengine.gl;

import io.github.bulixengine.spi.lifetime.OwnedResources;

/**
 * 装置 1 つが使うプログラム（計画書 §3.8 BX-259 ③ で {@link GlDevice} から分けた）: 組み立てたプログラム（{@link GlSharedProgram}。文脈を分け合う装置と
 * 一緒に使う。BX-403）と、この装置だけの、定数の塊のバッファ（{@link GlConstants}）。GL の名前は {@link #names} が持ち、装置がその持ち主になる（BX-389）。
 */
final class GlProgram {
    final OwnedResources names = new OwnedResources();
    final GlSharedProgram shared;
    final GlConstants constants;
    /** この装置の、これを使う描く口の数。 */
    int users;

    /** {@code shared}（この装置の分は数えてある）を使う。作れなければ、数えた分も戻す。 */
    GlProgram(GlApi gl, OwnedResources device, GlFences fences, GlSharedProgram shared) {
        this.shared = shared;
        names.own(() -> shared.release(gl));
        try {
            this.constants = new GlConstants(gl, names, fences, shared.shader.uniformBlockBytes());
            device.own(names);
        } catch (RuntimeException | Error e) {
            names.closeAfter(e);
            throw e;
        }
    }
}
