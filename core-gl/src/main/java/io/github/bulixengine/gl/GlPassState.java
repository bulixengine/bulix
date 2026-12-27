package io.github.bulixengine.gl;

import static io.github.bulixengine.gl.Gl.*;

import io.github.bulixengine.platform.gpu.BlendOp;
import io.github.bulixengine.platform.gpu.CompareOp;
import io.github.bulixengine.platform.gpu.CullMode;
import io.github.bulixengine.platform.gpu.PipelineDesc;
import io.github.bulixengine.platform.gpu.ViewFormat;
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
    private GlPipeline pipeline;
    private GlProgram program;
    /** 定数を GL のバッファへ入れ、結んであるプログラム。 */
    private GlProgram filled;
    private final GlTexture[] images = new GlTexture[UNITS];
    /** {@link #images} が分かっているユニット（null の画像を結んだことと区別する）。 */
    private int knownImages;
    private final GlBuffer[] records = new GlBuffer[UNITS];
    private final ViewFormat[] formats = new ViewFormat[UNITS];
    /** 求められた奥行きのずらしと、設定したずらし（設定していなければ NaN）。 */
    private float wantedFactor, wantedUnits, factor, units;
    /** テクスチャのユニットを、呼び出し元のユニットから動かしたか。 */
    private boolean moved;

    GlPassState(GlApi gl, GlHostState host) {
        this.gl = gl;
        this.host = host;
    }

    /** パスを開いた: 全て忘れる。 */
    void reset() {
        pipeline = null;
        program = filled = null;
        Arrays.fill(images, null);
        Arrays.fill(records, null);
        knownImages = 0;
        wantedFactor = wantedUnits = 0f;
        factor = units = Float.NaN;
    }

    GlPipeline pipeline() { return pipeline; }

    void depthBias(float factor, float units) {
        wantedFactor = factor;
        wantedUnits = units;
    }

    /** プログラムと、混ぜ方・奥行き・色の書き込み・裏の面の設定。 */
    void pipeline(GlPipeline next, boolean exclusive) {
        PipelineDesc was = pipeline == null ? null : pipeline.desc, d = next.desc;
        pipeline = null; // 途中で失敗したら、次は全て設定し直す
        if (program != next.program) {
            gl.glUseProgram(next.program.program);
            program = next.program;
            program.setSamplers(gl);
        }
        if (was != d) {
            if (was == null || was.blend() != d.blend()) blend(d.blend());
            if (was == null || was.depthCompare() != d.depthCompare()) depth(d.depthCompare());
            if (was == null || was.depthWrite() != d.depthWrite()) gl.glDepthMask(d.depthWrite());
            if (was == null || was.colorWrite() != d.colorWrite()) gl.glColorMask(d.colorWrite(), d.colorWrite(), d.colorWrite(), d.colorWrite());
            if (was == null || was.cullMode() != d.cullMode()) cull(d.cullMode());
        }
        if (d.depthCompare() != null && (factor != wantedFactor || units != wantedUnits)) offset(exclusive);
        pipeline = next;
    }

    private void blend(BlendOp mode) {
        if (mode == BlendOp.NONE) {
            gl.glDisable(GL_BLEND);
            return;
        }
        gl.glEnable(GL_BLEND);
        switch (mode) {
            case ADDITIVE -> gl.glBlendFuncSeparate(GL_ONE, GL_ONE, GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
            case MULTIPLY -> gl.glBlendFuncSeparate(GL_DST_COLOR, GL_ONE_MINUS_SRC_ALPHA, GL_ZERO, GL_ONE);
            default -> gl.glBlendFuncSeparate(GL_ONE, GL_ONE_MINUS_SRC_ALPHA, GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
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
        if (mode == CullMode.BACK) {
            gl.glEnable(GL_CULL_FACE);
            gl.glFrontFace(GL_CW); // 描画先の行を上から持つ（クリップ空間の y を返す）ので、GL の窓の座標では巻きが逆（M9-2G）
            gl.glCullFace(GL_BACK);
        } else {
            gl.glDisable(GL_CULL_FACE);
        }
    }

    private void offset(boolean exclusive) {
        host.saveOffset(exclusive);
        if (wantedFactor == 0f && wantedUnits == 0f) {
            gl.glDisable(GL_POLYGON_OFFSET_FILL);
        } else {
            gl.glEnable(GL_POLYGON_OFFSET_FILL);
            gl.glPolygonOffset(wantedFactor, wantedUnits);
        }
        factor = wantedFactor;
        units = wantedUnits;
    }

    void image(int unit, GlTexture image, boolean exclusive) {
        if ((knownImages & 1 << unit) != 0 && images[unit] == image) return;
        host.saveUnit2D(unit, exclusive);
        gl.glActiveTexture(GL_TEXTURE0 + unit);
        moved = true;
        gl.glBindTexture(GL_TEXTURE_2D, image == null ? 0 : image.id);
        images[unit] = image;
        knownImages |= 1 << unit;
    }

    void record(int unit, GlBuffer buffer, ViewFormat format, int seg, boolean exclusive) {
        if (records[unit] == buffer && formats[unit] == format) return;
        host.saveUnitBuf(unit, exclusive);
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

    /**
     * 今のプログラムの定数 {@code src}（位置から {@code bytes} バイト）を GL のバッファへ入れる。このパスでもう入れたプログラムなら、前の中身と違う範囲だけを
     * 送る。描く命令ごとに通るので、何も確保しない（{@code src} の複製も作らず、位置を指して読む）。
     */
    void uniforms(ByteBuffer src, int bytes) {
        GlProgram p = program;
        ByteBuffer last = p.uniforms;
        if (p.ubo == 0) return;
        int at = src.position(), from = 0, to = bytes;
        boolean again = filled == p;
        if (again && src.order() == last.order()) {
            while (from < to && last.getInt(from) == src.getInt(at + from)) from += Integer.BYTES;
            if (from == to) return;
            while (last.getInt(to - Integer.BYTES) == src.getInt(at + to - Integer.BYTES)) to -= Integer.BYTES;
        }
        filled = null; // 途中で失敗したら、次は全て送る
        last.put(from, src, at + from, to - from);
        if (again) {
            gl.glBufferSubData(GL_UNIFORM_BUFFER, from, last.limit(to).position(from));
            last.clear();
        } else {
            gl.glBindBufferBase(GL_UNIFORM_BUFFER, 0, p.ubo); // GL_UNIFORM_BUFFER にも結ぶ
            gl.glBufferData(GL_UNIFORM_BUFFER, last, GL_STREAM_DRAW);
        }
        filled = p;
    }
}
