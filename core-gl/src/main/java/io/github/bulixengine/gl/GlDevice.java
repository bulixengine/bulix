package io.github.bulixengine.gl;

import static io.github.bulixengine.gl.Gl.*;

import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.platform.gpu.BufferDesc;
import io.github.bulixengine.platform.gpu.BufferUsage;
import io.github.bulixengine.platform.gpu.CullMode;
import io.github.bulixengine.platform.gpu.GpuBindings;
import io.github.bulixengine.platform.gpu.GpuBuffer;
import io.github.bulixengine.platform.gpu.GpuCaps;
import io.github.bulixengine.platform.gpu.GpuDevice;
import io.github.bulixengine.platform.gpu.GpuFrame;
import io.github.bulixengine.platform.gpu.GpuPass;
import io.github.bulixengine.platform.gpu.GpuPipeline;
import io.github.bulixengine.platform.gpu.GpuTexture;
import io.github.bulixengine.platform.gpu.LoadOp;
import io.github.bulixengine.platform.gpu.PipelineDesc;
import io.github.bulixengine.platform.gpu.TextureDesc;
import io.github.bulixengine.platform.gpu.TextureFormat;
import io.github.bulixengine.platform.gpu.VertexAttr;
import io.github.bulixengine.platform.gpu.VertexFormat;
import io.github.bulixengine.platform.gpu.VertexLayout;
import io.github.bulixengine.platform.gpu.RecordView;
import io.github.bulixengine.platform.gpu.ShaderProgram;
import io.github.bulixengine.platform.gpu.ViewFormat;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * {@link GpuDevice} の OpenGL（3.2 core）実装。GL は口 {@link GlApi} だけで呼ぶ（LWJGL にも FFM にも依らない。計画書 §3.8 M6c ③）。
 *
 * <ul>
 *   <li><b>座標</b>: RHI は左上原点・事前乗算。GL は下端原点なので、領域の y は {@code 高さ - (y + h)} へ写し、行の並びを反転する
 *       （アップロード・読み出し）。コピーとクリアは両端が同じ向きなので、領域だけを写す。</li>
 *   <li><b>状態</b>: {@link #beginFrame} が GL の現在の状態を退避し、{@code end()} が戻す（{@link GlHostState}。ホストのコンテキストに
 *       相乗りしても壊さない）。命令は「現在の GL 状態」に依らない。</li>
 *   <li><b>永続 3 面リング</b>: {@link BufferUsage#RECORD} バッファは対応環境では 3 面の永続コヒーレントマップとして確保し、
 *       フレーム間の同期（フェンス）を {@link #beginFrame()} / {@link GpuFrame#end()} へ集約する。</li>
 * </ul>
 * 呼び出しは GL コンテキストが現在のスレッドで行う。バッファは {@link GlBuffer}、テクスチャは {@link GlTexture}、パイプラインは {@link GlProgram}。
 *
 * <p><b>持ち主</b>（M6a-14）: 装置が作った物は全て装置の {@link OwnedResources} にあり、物を閉じればそれだけを、装置を閉じれば残りの全てを、作った逆順に
 * 1 度だけ消す。使い終わりは待たない: GL は使っている命令が終わるまで、消した名前の中身を残す。作る・描く・閉じる途中のどの GL の呼び出しが投げても、
 * 作りかけの物は残らず、結び付けは元へ戻り、装置は次のフレームを始められる。</p>
 */
public final class GlDevice implements GpuDevice {
    /** 永続マップの面の既定数。CPU は GPU を待たずに 2 フレーム先まで書ける。 */
    public static final int DEFAULT_RING = 3;

    private final GlApi gl;
    private final GpuCaps caps;
    private final int ringSize;
    /** この装置が作った物（GL の名前の持ち主）。 */
    private final OwnedResources mine = new OwnedResources();
    private final GlFences fences;
    /** 開いているバッファ（フレームの終わりに、まだ写していない範囲を写す）。 */
    private final java.util.List<GlBuffer> buffers = new java.util.ArrayList<>();
    private ByteBuffer uboScratch = direct(2048);
    private ByteBuffer scratchUpload;

    private boolean inFrame;
    private int vao;
    private int meshVao;
    private int meshVaoVbo;
    private int meshVaoIbo;
    private VertexLayout meshVaoLayout;
    private VertexAttr[] meshVaoAttrs;

    /** {@code gl} のコンテキストが現在のスレッドにあることが前提。 */
    public GlDevice(GlApi gl) {
        this(gl, true, DEFAULT_RING);
    }

    /** {@code allowPersistent = false} なら対応環境でも {@code glBufferSubData} 経路を使う（テスト・回避用）。 */
    public GlDevice(GlApi gl, boolean allowPersistent, int ringSize) {
        if (ringSize < 1) throw new IllegalArgumentException("ringSize: " + ringSize);
        this.gl = gl;
        this.ringSize = ringSize;
        boolean persistent = allowPersistent && supportsPersistentMapping(gl);
        boolean msaa = gl.version(3, 0) || gl.extension("GL_EXT_framebuffer_multisample");
        int maxSamples = msaa ? Math.max(1, gl.glGetInteger(GL_MAX_SAMPLES)) : 1;
        boolean gl43 = gl.version(4, 3);
        this.caps = new GpuCaps(persistent, gl43, gl43, gl.version(3, 3) || gl.extension("GL_ARB_timer_query"),
                gl.glGetInteger(GL_MAX_TEXTURE_SIZE), msaa && maxSamples > 1, maxSamples, false);
        this.fences = mine.own(new GlFences(gl));
        mine.own(this::leaveFrame);
    }

    /** {@code gl} のコンテキストが永続マップを使えるか。 */
    public static boolean supportsPersistentMapping(GlApi gl) {
        return gl.version(4, 4) || gl.extension("GL_ARB_buffer_storage");
    }

    private static ByteBuffer direct(int bytes) {
        return ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder());
    }

    @Override public GpuCaps caps() { return caps; }

    @Override public GpuBuffer createBuffer(BufferDesc desc) { return newBuffer(desc, null); }

    @Override public GpuBuffer createBuffer(BufferDesc desc, ByteBuffer memory) { return newBuffer(desc, desc.checked(memory)); }

    private GlBuffer newBuffer(BufferDesc desc, ByteBuffer memory) {
        live();
        boolean ring = desc.usage() == BufferUsage.RECORD && caps.persistentMap();
        GlBuffer b = new GlBuffer(this, gl, desc, memory, ring ? ringSize : 0);
        mine.own(b.names);
        buffers.add(b);
        if (b.persistent) fences.activate(ringSize);
        return b;
    }

    /** {@code b} だけを先に閉じる（もう閉じていれば何もしない）。 */
    void closed(GlBuffer b) {
        buffers.remove(b);
        mine.release(b.names);
    }

    /** GL のバッファ {@code id} が消える: 番号は次のバッファが使い回すので、頂点の配列の結びつきが生きているとみなさない。 */
    void forgetMesh(int id) {
        if (id == meshVaoVbo || id == meshVaoIbo) meshVaoVbo = meshVaoIbo = 0;
    }

    private void live() {
        if (mine.isClosed()) throw new IllegalStateException("closed");
    }

    @Override
    public GpuTexture createTexture(TextureDesc desc) {
        live();
        if (desc.width() > caps.maxTextureSize() || desc.height() > caps.maxTextureSize()) {
            throw new IllegalArgumentException("texture too large: " + desc);
        }
        int samples = desc.samples() <= 1 ? 1 : Math.min(desc.samples(), caps.maxSamples());
        if (samples > 1 && !desc.renderTarget()) {
            throw new IllegalArgumentException("MSAA texture must be a renderTarget: " + desc);
        }
        return new GlTexture(gl, mine, desc, samples);
    }

    @Override public int framesInFlight() { return ringSize; } // 回す同期の環の数だけのフレームが GPU で走りうる（M9-2H）

    @Override
    public GpuTexture createImage(TextureDesc desc, ByteBuffer pixels) {
        live();
        if (!inFrame) throw new IllegalStateException("フレームの外で画像を作った");
        if (desc.width() > caps.maxTextureSize() || desc.height() > caps.maxTextureSize()) throw new IllegalArgumentException("texture too large: " + desc);
        int bytes = GpuTexture.checkImage(desc, pixels);
        return new GlTexture(gl, mine, GlImage.create(gl, desc, directOf(pixels, bytes)));
    }

    @Override
    public GpuTexture shareImage(GpuTexture image) {
        live();
        GlImage of = ((GlTexture) image).image();
        of.share(gl);
        return new GlTexture(gl, mine, of);
    }

    private Object shareGroup = this;

    /** 物（テクスチャ）を分け合う文脈の組の鍵（{@link GlPlatform#shareGroup}）。 */
    void shareGroup(Object group) { shareGroup = group; }

    @Override public Object shareGroup() { return shareGroup; }

    @Override
    public GpuTexture wrapExternal(long nativeHandle, int width, int height) {
        live();
        if (nativeHandle <= 0 || nativeHandle > 0xFFFF_FFFFL) throw new IllegalArgumentException("GL のテクスチャの名前でない: " + nativeHandle);
        return new GlTexture(gl, mine, (int) nativeHandle, width, height);
    }

    @Override
    public GpuPipeline createPipeline(PipelineDesc desc) {
        live();
        return new GlProgram(gl, mine, desc);
    }

    private int vao() {
        if (vao == 0) vao = GlNames.vertexArray(gl, mine);
        return vao;
    }

    private int meshVao() {
        if (meshVao == 0) meshVao = GlNames.vertexArray(gl, mine);
        return meshVao;
    }

    private Frame reusableFrame;

    /**
     * このデバイスの GL コンテキストを、この装置だけが使っているか。真なら、フレームごとの呼び出し元の状態の退避
     * （{@code glGet*} を約 30 回。ドライバとの往復で、短いフレームの CPU 時間の半分近くになる）を、最初の 1 回だけにする。
     * フレームの終わりで状態を元へ戻すので、他の GL 呼び出しが間に入らないかぎり、次のフレームの始まりの状態は同じ。
     * 既定は偽（ホストの状態を毎回退避する）。
     */
    public void setExclusiveContext(boolean exclusive) {
        this.exclusiveContext = exclusive;
    }

    private boolean exclusiveContext;

    @Override
    public GpuFrame beginFrame() {
        live();
        if (inFrame) throw new IllegalStateException("フレームが開いたまま");
        fences.awaitCurrent();
        if (reusableFrame == null) reusableFrame = new Frame();
        reusableFrame.reset();
        inFrame = true; // 待つ・状態を覚えるのに失敗したフレームは開かない（次の呼び出しでまた始められる）
        return reusableFrame;
    }

    /** 装置を閉じるとき、開いたままのフレームがあれば呼び出し元の状態へ戻す。 */
    private void leaveFrame() {
        if (!inFrame) return;
        inFrame = false;
        reusableFrame.ended = true;
        reusableFrame.state.restore(null);
    }

    @Override
    public long nativeHandle(GpuTexture texture) {
        return ((GlTexture) texture).id;
    }

    @Override
    public long maxBufferBytes() {
        return (long) gl.glGetInteger(GL_MAX_TEXTURE_BUFFER_SIZE) * 2L;
    }

    /** テスト・診断用: バッファが永続マップリングで動いているか。 */
    public boolean isPersistent(GpuBuffer buffer) {
        return ((GlBuffer) buffer).persistent;
    }
    int currentSegment() { return fences.current(); }
    int fenceWaits() { return fences.waits(); }
    int fencesPlaced() { return fences.placed(); }

    /** テスト用: パイプラインのサンプラーの値を設定した回数（最初の bind で 1 度だけ）。 */
    public int samplerUniformSets(GpuPipeline pipeline) {
        return ((GlProgram) pipeline).samplerSets;
    }

    /** テスト・診断用: バッファの GPU 側の内容を読む（最後に書き込んだ面）。 */
    public void readBuffer(GpuBuffer buffer, ByteBuffer dst) {
        readBuffer(buffer, dst, ((GlBuffer) buffer).lastFlushedSeg);
    }

    /** テスト・診断用: 指定リング面の GPU 側バッファ内容を読む。 */
    void readBuffer(GpuBuffer buffer, ByteBuffer dst, int seg) {
        int prev = gl.glGetInteger(GL_ARRAY_BUFFER_BINDING);
        try {
            gl.glBindBuffer(GL_ARRAY_BUFFER, ((GlBuffer) buffer).buffers[seg]);
            gl.glGetBufferSubData(GL_ARRAY_BUFFER, 0, dst);
        } finally {
            gl.glBindBuffer(GL_ARRAY_BUFFER, prev);
        }
    }

    int segmentCount(GpuBuffer buffer) { return ((GlBuffer) buffer).buffers.length; }
    void flushBuffersForTest() { int seg = fences.current(); for (GlBuffer b : buffers) b.flushSegment(seg); }
    void bindBufferViewForTest(GpuBuffer buffer, int unit, ViewFormat fmt) { ((GlBuffer) buffer).bindView(unit, fmt, fences.current()); }

    @Override
    public void close() {
        buffers.clear();
        mine.close();
    }

    // ------------------------------------------------------------------ パス

    private final class PassImpl implements GpuPass {
        private final Frame frame;
        private GlProgram boundPipeline;
        private boolean done;
        private boolean bound;
        /** パスの鋏（M3e-8。矩形が 2 つ以上なら描く命令を矩形ごとに繰り返す）。 */
        final GlScissor scissor = new GlScissor(gl);

        PassImpl(Frame frame) {
            this.frame = frame;
        }

        void reset() {
            boundPipeline = null;
            done = false;
            bound = false;
        }

        @Override
        public void bind(GpuPipeline pipeline, GpuBindings bindings) {
            if (done) throw new IllegalStateException("終えたパス");
            GlProgram pl = (GlProgram) pipeline;
            ShaderProgram sh = pl.shader;
            if (bindings.textures().length < sh.samplers().size()) throw new IllegalArgumentException("テクスチャが足りない: " + sh.id());
            if (bindings.records().length < sh.recordBuffers()) throw new IllegalArgumentException("記録列のバッファが足りない: " + sh.id());
            int need = sh.uniformBytes();
            if (need > 0 && (bindings.uniforms() == null || bindings.uniforms().remaining() < need)) {
                throw new IllegalArgumentException("定数が足りない: " + sh.id() + " は " + need + " バイト");
            }
            gl.glUseProgram(pl.program);
            if (pl.desc.premultipliedBlend()) {
                gl.glEnable(GL_BLEND);
                gl.glBlendFuncSeparate(GL_ONE, GL_ONE_MINUS_SRC_ALPHA, GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
            } else {
                gl.glDisable(GL_BLEND);
            }
            if (pl.desc.depthTest()) {
                gl.glEnable(GL_DEPTH_TEST);
                gl.glDepthFunc(GL_LESS);
            } else {
                gl.glDisable(GL_DEPTH_TEST);
            }
            gl.glDepthMask(pl.desc.depthWrite());
            if (pl.desc.cullMode() == CullMode.BACK) {
                gl.glEnable(GL_CULL_FACE);
                gl.glFrontFace(GL_CW); // 描画先の行を上から持つ（クリップ空間の y を返す）ので、GL の窓の座標では巻きが逆（M9-2G）
                gl.glCullFace(GL_BACK);
            } else {
                gl.glDisable(GL_CULL_FACE);
            }

            for (int i = 0; i < sh.samplers().size(); i++) {
                GlTexture tex = (GlTexture) bindings.textures()[i];
                int unit = sh.firstTextureUnit() + i;
                if (frame != null) frame.state.saveUnit2D(unit, exclusiveContext);
                gl.glActiveTexture(GL_TEXTURE0 + unit);
                if (tex == null) {
                    gl.glBindTexture(GL_TEXTURE_2D, 0);
                } else if (tex.id >= 0) {
                    gl.glBindTexture(GL_TEXTURE_2D, tex.id);
                }
                if (!pl.samplersSet) { gl.glUniform1i(pl.samplerLocs[i], unit); pl.samplerSets++; }
            }

            int seg = fences.current();
            for (int i = 0; i < bindings.records().length; i++) {
                if (bindings.records()[i] instanceof GlBuffer buf) {
                    buf.flushSegment(seg);
                }
            }
            for (int i = 0; i < sh.records().size(); i++) {
                RecordView v = sh.records().get(i);
                GlBuffer buf = (GlBuffer) bindings.records()[v.bufferIndex()];
                if (frame != null) frame.state.saveUnitBuf(v.unit(), exclusiveContext);
                buf.bindView(v.unit(), v.format(), seg);
            }
            if (!pl.samplersSet) {
                for (int i = 0; i < sh.records().size(); i++) {
                    gl.glUniform1i(pl.recordLocs[i], sh.records().get(i).unit());
                    pl.samplerSets++;
                }
                pl.samplersSet = true;
            }
            gl.glActiveTexture(frame != null ? frame.state.activeTexture() : GL_TEXTURE0);

            if (need > 0) {
                uploadUbo(pl, bindings.uniforms(), need);
            }
            boundPipeline = pl;
            bound = true;
        }

        private void uploadUbo(GlProgram pl, ByteBuffer src, int activeBytes) {
            if (pl.ubo == 0 || pl.uboBlockBytes <= 0) return;
            int cap = pl.uboBlockBytes;
            if (uboScratch.capacity() < cap) uboScratch = direct(cap);
            uboScratch.clear().limit(cap);
            uboScratch.put(0, src, src.position(), activeBytes); // 描く命令ごとに通る: 位置を指して写し、src の複製を作らない
            for (int i = activeBytes; i < cap; i++) uboScratch.put(i, (byte) 0);
            gl.glBindBuffer(GL_UNIFORM_BUFFER, pl.ubo);
            gl.glBufferData(GL_UNIFORM_BUFFER, uboScratch, GL_STREAM_DRAW);
            gl.glBindBufferBase(GL_UNIFORM_BUFFER, 0, pl.ubo);
        }

        @Override
        public void bindMesh(GpuBuffer vertices, GpuBuffer indices) {
            if (done) throw new IllegalStateException("終えたパス");
            if (!bound) throw new IllegalStateException("パイプラインを結んでいない");
            if (vertices.usage() != BufferUsage.VERTEX || indices.usage() != BufferUsage.INDEX) {
                throw new IllegalArgumentException("頂点・インデックスバッファの種別が違う");
            }
            GlBuffer vb = (GlBuffer) vertices;
            GlBuffer ib = (GlBuffer) indices;
            // VAO の ELEMENT_ARRAY_BUFFER 結合を壊さないよう VAO を切り替える前に転送する
            gl.glBindVertexArray(0);
            vb.flushSegment(0);
            ib.flushSegment(0);

            VertexLayout layout = boundPipeline.desc.vertexLayout();
            int vboId = vb.buffers[0];
            int iboId = ib.buffers[0];
            int mVao = meshVao();
            gl.glBindVertexArray(mVao);
            if (meshVaoVbo != vboId || meshVaoIbo != iboId || !layout.equals(meshVaoLayout)) {
                meshVaoVbo = meshVaoIbo = 0; // 途中で失敗したら、次は全て結び直す
                gl.glBindBuffer(GL_ARRAY_BUFFER, vboId);
                gl.glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, iboId);
                if (!layout.equals(meshVaoLayout)) { // 並びの写しは、並びが替わったときだけ取る
                    meshVaoAttrs = layout.attrs();
                    meshVaoLayout = layout;
                }
                for (VertexAttr attr : meshVaoAttrs) {
                    gl.glEnableVertexAttribArray(attr.location());
                    boolean bytes = attr.format() == VertexFormat.UNORM8;
                    gl.glVertexAttribPointer(attr.location(), attr.components(), bytes ? GL_UNSIGNED_BYTE : GL_FLOAT, bytes,
                            layout.strideBytes(), attr.offsetBytes());
                }
                meshVaoVbo = vboId;
                meshVaoIbo = iboId;
            }
        }

        @Override
        public void drawInstanced(int vertexCount, int instanceCount, int baseInstance) {
            if (done) throw new IllegalStateException("終えたパス");
            if (!bound) throw new IllegalStateException("パイプラインを結んでいない");
            if (baseInstance != 0) throw new UnsupportedOperationException("baseInstance は GL 3.2 に無い（シェーダーの定数で渡す）");
            if (frame != null) gl.glBindVertexArray(vao());
            for (int k = 0, n = scissor.repeats(); k < n; k++) {
                scissor.apply(k);
                gl.glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, vertexCount, instanceCount);
            }
        }

        @Override
        public void drawIndexedInstanced(int indexCount, long indexOffsetBytes, int instanceCount, int baseVertex, int baseInstance) {
            if (done) throw new IllegalStateException("終えたパス");
            if (!bound) throw new IllegalStateException("パイプラインを結んでいない");
            if (baseInstance != 0) throw new UnsupportedOperationException("baseInstance は GL 3.2 に無い（シェーダーの定数で渡す）");
            for (int k = 0, n = scissor.repeats(); k < n; k++) {
                scissor.apply(k);
                if (baseVertex == 0) {
                    gl.glDrawElementsInstanced(GL_TRIANGLES, indexCount, GL_UNSIGNED_INT, indexOffsetBytes, instanceCount);
                } else {
                    gl.glDrawElementsInstancedBaseVertex(GL_TRIANGLES, indexCount, GL_UNSIGNED_INT, indexOffsetBytes, instanceCount, baseVertex);
                }
            }
        }

        @Override
        public void end() {
            if (done) throw new IllegalStateException("終えたパス");
            done = true;
            if (frame != null) frame.passOpen = false;
        }
    }

    /** GL へ渡せる直接のバッファ（{@code src} がヒープなら写す。スクラッチを再利用）。 */
    private ByteBuffer directOf(ByteBuffer src, int total) {
        if (src.isDirect()) return src;
        if (scratchUpload == null || scratchUpload.capacity() < total) scratchUpload = direct(total);
        ByteBuffer out = scratchUpload;
        out.clear().limit(total);
        ByteBuffer s = src.duplicate();
        s.limit(s.position() + total);
        out.put(s).flip();
        return out;
    }

    // ------------------------------------------------------------------ フレーム

    private final class Frame implements GpuFrame {
        final GlHostState state = new GlHostState(gl);
        private final PassImpl reusablePass = new PassImpl(this);
        boolean passOpen;
        boolean ended;

        void reset() {
            passOpen = false;
            ended = false;
            state.capture(exclusiveContext);
        }

        private void live() {
            if (ended) throw new IllegalStateException("提出済みのフレーム");
            if (passOpen) throw new IllegalStateException("パスが開いたまま");
        }

        @Override
        public GpuPass beginPass(GpuTexture target, LoadOp load, int clearArgb, int[] scissor) {
            return beginPass(target, null, load, clearArgb, 1.0f, scissor);
        }

        @Override
        public GpuPass beginPass(GpuTexture colorTarget, GpuTexture depthTarget, LoadOp load,
                                 int clearArgb, float clearDepth, int[] scissor) {
            live();
            GlTexture t = ((GlTexture) colorTarget).writable();
            GlTexture dt = (GlTexture) depthTarget;
            if (dt != null && (dt.format != TextureFormat.DEPTH24 || dt.w != t.w || dt.h != t.h)) {
                throw new IllegalArgumentException("深度ターゲットが一致しない");
            }
            GlScissor s = reusablePass.scissor;
            s.set(scissor, t.uw, t.uh); // 使う範囲の大きさの描画先として（M9-2H。範囲は先頭の行の側）
            gl.glBindFramebuffer(GL_FRAMEBUFFER, t.fbo(dt));
            gl.glViewport(0, 0, t.uw, t.uh);
            if (load == LoadOp.CLEAR) s.clear(clearArgb, dt != null, clearDepth);
            s.open();
            passOpen = true;
            reusablePass.reset();
            return reusablePass;
        }

        @Override
        public void upload(GpuTexture dst, int x, int y, int w, int h, ByteBuffer pixels) {
            live();
            GlTexture t = ((GlTexture) dst).writable();
            GpuTexture.checkContent(t, t.samples);
            GpuTexture.checkRegion(t, x, y, w, h);
            int row = w * t.format.bytesPerPixel;
            if (pixels.remaining() < row * h) throw new IllegalArgumentException("画素が足りない: " + pixels.remaining() + " < " + row * h);
            // 行は上から（GL の装置も描画先とテクスチャの行を上から持つ。上下を返すのはウィンドウへ出す所だけ。M9-2G）
            gl.glBindTexture(GL_TEXTURE_2D, t.id);
            gl.glTexSubImage2D(GL_TEXTURE_2D, 0, x, y, w, h, t.pixelFormat(), GL_UNSIGNED_BYTE, directOf(pixels, row * h));
        }

        @Override
        public void copy(GpuTexture src, GpuTexture dst, int[] region) {
            live();
            GlTexture s = (GlTexture) src, d = ((GlTexture) dst).writable();
            GpuTexture.checkCopyable(s);
            if (s.format != d.format) throw new IllegalArgumentException("形式が違う: " + s.format + " / " + d.format);
            GpuTexture.checkRegion(s, region[0], region[1], region[2], region[3]);
            GpuTexture.checkRegion(d, region[0], region[1], region[2], region[3]);
            gl.glBindFramebuffer(GL_READ_FRAMEBUFFER, s.fbo(null));
            gl.glBindFramebuffer(GL_DRAW_FRAMEBUFFER, d.fbo(null));
            gl.glDisable(GL_SCISSOR_TEST);
            gl.glColorMask(true, true, true, true);
            int y0 = region[1], y1 = region[1] + region[3];
            gl.glBlitFramebuffer(region[0], y0, region[0] + region[2], y1, region[0], y0, region[0] + region[2], y1,
                    GL_COLOR_BUFFER_BIT, GL_NEAREST);
        }

        @Override
        public void readback(GpuTexture src, int[] region, ByteBuffer dst) {
            live();
            GlTexture s = (GlTexture) src;
            GpuTexture.checkContent(s, s.samples);
            GpuTexture.checkRegion(s, region[0], region[1], region[2], region[3]);
            int row = region[2] * s.format.bytesPerPixel;
            if (dst.remaining() < row * region[3]) throw new IllegalArgumentException("出力が足りない");
            ByteBuffer tmp = direct(row * region[3]);
            gl.glBindFramebuffer(GL_READ_FRAMEBUFFER, s.fbo(null));
            gl.glReadPixels(region[0], region[1], region[2], region[3], s.pixelFormat(), GL_UNSIGNED_BYTE, tmp);
            dst.put(tmp);
        }

        @Override
        public void end() {
            if (ended) throw new IllegalStateException("提出済みのフレーム");
            ended = true;
            inFrame = false;
            try {
                int seg = fences.current();
                for (int i = 0; i < buffers.size(); i++) buffers.get(i).flushSegment(seg);
                fences.end();
            } catch (RuntimeException | Error e) {
                state.restore(e);
                throw e;
            }
            state.restore(null);
            if (passOpen) {
                reusablePass.done = true;
                throw new IllegalStateException("パスが開いたまま"); // 終えてから知らせる
            }
        }
    }
}
