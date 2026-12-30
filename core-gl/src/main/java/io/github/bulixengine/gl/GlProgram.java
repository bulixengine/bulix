package io.github.bulixengine.gl;

import io.github.bulixengine.platform.OwnedResources;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * 装置 1 つが使うプログラム（計画書 §3.8 M6c ③ で {@link GlDevice} から分けた）: 組み立てたプログラム（{@link GlSharedProgram}。文脈を分け合う装置と
 * 一緒に使う。M9-12）と、この装置だけの、定数の塊（{@code PassParams}）の UBO。GL の名前は {@link #names} が持ち、装置がその持ち主になる（M6a-14）。
 */
final class GlProgram {
    final OwnedResources names = new OwnedResources();
    final GlSharedProgram shared;
    final int ubo;
    /** UBO へ最後に入れた中身（塊の大きさ。使わない後ろは 0）。 */
    final ByteBuffer uniforms;
    /** この装置の、これを使う描く口の数。 */
    int users;

    /** {@code shared}（この装置の分は数えてある）を使う。作れなければ、数えた分も戻す。 */
    GlProgram(GlApi gl, OwnedResources device, GlSharedProgram shared) {
        this.shared = shared;
        names.own(() -> shared.release(gl));
        int bytes = Math.max(0, shared.shader.uniformBlockBytes());
        this.uniforms = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder());
        try {
            this.ubo = bytes > 0 ? GlNames.buffer(gl, names) : 0;
            device.own(names);
        } catch (RuntimeException | Error e) {
            names.closeAfter(e);
            throw e;
        }
    }
}
