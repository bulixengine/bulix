package io.github.bulixengine.gl;

import static io.github.bulixengine.gl.Gl.*;

import io.github.bulixengine.spi.gpu.description.BlendOp;
import io.github.bulixengine.spi.gpu.description.CompareOp;
import io.github.bulixengine.spi.gpu.description.CullMode;
import io.github.bulixengine.spi.gpu.description.PipelineDesc;
import io.github.bulixengine.spi.gpu.description.ViewFormat;
import java.nio.ByteBuffer;
import java.util.Arrays;

/**
 * 開いているパスが GL へもう設定した状態（{@link GlDevice} の部品）。続く描く命令では、前の命令から変わったものだけを設定する: 同じ材質の物が並ぶと
 * 変わるのは定数の数バイトだけで、状態を全て設定し直す GL の呼び出しが、命令の費用のほとんどになるため。覚えるのは 1 つのパスの間だけで、パスを
 * 開くたびに忘れる（パスの外の GL の呼び出しは、この状態を気にしなくてよい）。
 */
final class GlPassState {
    private static final int UNITS = 32;

    private final GlApi gl;
    private final GlHostState host;
    private final GlSlotZero zero;
    private GlPipeline pipeline;
    private GlProgram program;
    /** 定数の塊を結んであるプログラムと、開いたパスの数。 */
    private GlProgram filled;
    private long pass;
    private final GlTexture[] images = new GlTexture[UNITS];
    /** {@link #images} が分かっているユニット（null の画像を結んだことと区別する）。 */
    private int knownImages;
    private final GlBuffer[] records = new GlBuffer[UNITS];
    private final ViewFormat[] formats = new ViewFormat[UNITS];
    /** 求められた奥行きのずらしと、設定したずらし（設定していなければ NaN）。 */
    private float wantedFactor, wantedUnits, factor, units;
    /** 設定した {@code baseInstance}（設定していなければ -1）。 */
    private int base;
    /** テクスチャのユニットを、呼び出し元のユニットから動かしたか。 */
    private boolean moved;

    GlPassState(GlApi gl, GlSlotZero zero, GlHostState host) {
        this.gl = gl;
        this.zero = zero;
        this.host = host;
    }

    /** パスを開いた: 全て忘れる。 */
    void reset() {
        pass++;
        pipeline = null;
        program = filled = null;
        Arrays.fill(images, null);
        Arrays.fill(records, null);
        knownImages = 0;
        wantedFactor = wantedUnits = 0f;
        factor = units = Float.NaN;
        base = -1;
    }

    GlPipeline pipeline() { return pipeline; }

    void depthBias(float factor, float units) {
        wantedFactor = factor;
        wantedUnits = units;
    }

    /** プログラムと、混ぜ方・奥行き・色の書き込み・裏の面の設定。 */
    void pipeline(GlPipeline next) {
        PipelineDesc was = pipeline == null ? null : pipeline.desc, d = next.desc;
        pipeline = null; // 途中で失敗したら、次は全て設定し直す
        if (program != next.program) {
            gl.glUseProgram(next.program.shared.id);
            program = next.program;
        }
        if (was != d) {
            if (was == null || was.blend() != d.blend()) blend(d.blend());
            if (was == null || was.depthCompare() != d.depthCompare()) depth(d.depthCompare());
            if (was == null || was.depthWrite() != d.depthWrite()) gl.glDepthMask(d.depthWrite());
            if (was == null || was.colorWrite() != d.colorWrite()) zero.colorMask(d.colorWrite(), d.colorWrite(), d.colorWrite(), d.colorWrite());
            if (was == null || was.cullMode() != d.cullMode()) cull(d.cullMode());
        }
        if (d.depthCompare() != null && (factor != wantedFactor || units != wantedUnits)) offset();
        pipeline = next;
    }

    private void blend(BlendOp mode) {
        if (mode == BlendOp.NONE) {
            zero.blend(false);
            return;
        }
        zero.blend(true);
        switch (mode) {
            case ADDITIVE -> zero.blendFunc(GL_ONE, GL_ONE, GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
            case MULTIPLY -> zero.blendFunc(GL_DST_COLOR, GL_ONE_MINUS_SRC_ALPHA, GL_ZERO, GL_ONE);
            default -> zero.blendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA, GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
        }
    }

    private void depth(CompareOp op) {
        if (op == null) {
            gl.glDisable(GL_DEPTH_TEST);
        } else {
            gl.glEnable(GL_DEPTH_TEST);
            gl.glDepthFunc(GL_NEVER + op.ordinal()); // 並びは同じ
        }
    }

    private void cull(CullMode mode) {
        // 描画先の行を上から持つ（クリップ空間の y を返す）ので、GL の窓の座標では巻きが逆（BX-313G）。裏の面も描くときも、シェーダーが gl_FrontFacing で法線を選ぶ
        gl.glFrontFace(GL_CW);
        if (mode == CullMode.BACK) {
            gl.glEnable(GL_CULL_FACE);
            gl.glCullFace(GL_BACK);
        } else {
            gl.glDisable(GL_CULL_FACE);
        }
    }

    private void offset() {
        host.saveOffset();
        if (wantedFactor == 0f && wantedUnits == 0f) {
            gl.glDisable(GL_POLYGON_OFFSET_FILL);
        } else {
            gl.glEnable(GL_POLYGON_OFFSET_FILL);
            gl.glPolygonOffset(wantedFactor, wantedUnits);
        }
        factor = wantedFactor;
        units = wantedUnits;
    }

    /** 次に描く命令の {@code baseInstance}。 */
    void baseInstance(int first) {
        if (!program.shared.readsBaseInstance) {
            if (first != 0) throw new UnsupportedOperationException("baseInstance を読まないシェーダー: " + program.shared.shader.id());
            return;
        }
        if (base == first) return;
        host.saveBaseInstance();
        gl.glVertexAttribI4i(GlSharedProgram.BASE_INSTANCE, first, 0, 0, 1);
        base = first;
    }

    void image(int unit, GlTexture image) {
        if ((knownImages & 1 << unit) != 0 && images[unit] == image) return;
        host.saveUnit2D(unit);
        gl.glActiveTexture(GL_TEXTURE0 + unit);
        moved = true;
        gl.glBindTexture(GL_TEXTURE_2D, image == null ? 0 : image.id);
        images[unit] = image;
        knownImages |= 1 << unit;
    }

    void record(int unit, GlBuffer buffer, ViewFormat format, int seg) {
        if (records[unit] == buffer && formats[unit] == format) return;
        host.saveUnitBuf(unit);
        moved = true;
        buffer.bindView(unit, format, seg);
        records[unit] = buffer;
        formats[unit] = format;
    }

    /** ユニットを結び終えた: パスの中で作るテクスチャのために、呼び出し元のユニットへ戻す。 */
    void unitsBound() {
        if (moved) gl.glActiveTexture(host.activeTexture());
        moved = false;
    }

    /** 今のプログラムの定数 {@code src}（位置から {@code bytes} バイト）を結ぶ。このパスでもう書いたプログラムなら、前と違う範囲だけを送る。 */
    void uniforms(ByteBuffer src, int bytes) {
        boolean bound = filled == program;
        filled = null; // 途中で失敗したら、次は結び直す
        program.constants.write(src, bytes, pass, bound);
        filled = program;
    }
}
