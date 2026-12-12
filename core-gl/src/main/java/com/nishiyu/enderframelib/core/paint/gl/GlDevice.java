package com.nishiyu.enderframelib.core.paint.gl;

import static com.nishiyu.enderframelib.core.paint.gl.Gl.*;

import com.nishiyu.enderframelib.core.kernel.gpu.rhi.BufferDesc;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.BufferUsage;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.CullMode;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.GpuBindings;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.GpuBuffer;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.GpuCaps;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.GpuDevice;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.GpuFrame;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.GpuPass;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.GpuPipeline;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.GpuTexture;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.LoadOp;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.PipelineDesc;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.TextureDesc;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.TextureFormat;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.VertexAttr;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.VertexLayout;
import com.nishiyu.enderframelib.core.kernel.gpu.shader.RecordView;
import com.nishiyu.enderframelib.core.kernel.gpu.shader.ShaderProgram;
import com.nishiyu.enderframelib.core.kernel.gpu.shader.ShaderPrograms;
import com.nishiyu.enderframelib.core.kernel.gpu.shader.ViewFormat;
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
 * 呼び出しは GL コンテキストが現在のスレッドで行う。テクスチャは {@link GlTexture}、パイプラインは {@link GlProgram}。
 */
public final class GlDevice implements GpuDevice {
    /** 永続マップの面の既定数。CPU は GPU を待たずに 2 フレーム先まで書ける。 */
    public static final int DEFAULT_RING = 3;

    private static final int PERSISTENT_FLAGS = GL_MAP_WRITE_BIT | GL_MAP_PERSISTENT_BIT | GL_MAP_COHERENT_BIT;

    private final GlApi gl;
    private final GpuCaps caps;
    private final boolean allowPersistent;
    private final int ringSize;
    private final FenceRing fences = new FenceRing();
    private final java.util.List<Buffer> buffers = new java.util.ArrayList<>();
    private ByteBuffer uboScratch = direct(2048);
    private ByteBuffer scratchFlipBuf;
    private byte[] scratchFlipRow;

    private boolean inFrame;
    private boolean closed;
    private int vao;
    private int meshVao;
    private int meshVaoVbo;
    private int meshVaoIbo;
    private VertexLayout meshVaoLayout;

    /** {@code gl} のコンテキストが現在のスレッドにあることが前提。 */
    public GlDevice(GlApi gl) {
        this(gl, true, DEFAULT_RING);
    }

    /** {@code allowPersistent = false} なら対応環境でも {@code glBufferSubData} 経路を使う（テスト・回避用）。 */
    public GlDevice(GlApi gl, boolean allowPersistent, int ringSize) {
        if (ringSize < 1) throw new IllegalArgumentException("ringSize: " + ringSize);
        this.gl = gl;
        this.allowPersistent = allowPersistent;
        this.ringSize = ringSize;
        boolean persistent = allowPersistent && supportsPersistentMapping(gl);
        boolean msaa = gl.version(3, 0) || gl.extension("GL_EXT_framebuffer_multisample");
        int maxSamples = msaa ? Math.max(1, gl.glGetInteger(GL_MAX_SAMPLES)) : 1;
        boolean gl43 = gl.version(4, 3);
        this.caps = new GpuCaps(persistent, gl43, gl43, gl.version(3, 3) || gl.extension("GL_ARB_timer_query"),
                gl.glGetInteger(GL_MAX_TEXTURE_SIZE), msaa && maxSamples > 1, maxSamples, true, false);
    }

    /** {@code gl} のコンテキストが永続マップを使えるか。 */
    public static boolean supportsPersistentMapping(GlApi gl) {
        return gl.version(4, 4) || gl.extension("GL_ARB_buffer_storage");
    }

    private static ByteBuffer direct(int bytes) {
        return ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder());
    }

    @Override public GpuCaps caps() { return caps; }

    @Override
    public GpuBuffer createBuffer(BufferDesc desc) {
        if (closed) throw new IllegalStateException("closed");
        Buffer b = new Buffer(desc);
        buffers.add(b);
        return b;
    }

    @Override
    public GpuTexture createTexture(TextureDesc desc) {
        if (closed) throw new IllegalStateException("closed");
        if (desc.width() > caps.maxTextureSize() || desc.height() > caps.maxTextureSize()) {
            throw new IllegalArgumentException("texture too large: " + desc);
        }
        int samples = desc.samples() <= 1 ? 1 : Math.min(desc.samples(), caps.maxSamples());
        if (samples > 1 && !desc.renderTarget()) {
            throw new IllegalArgumentException("MSAA texture must be a renderTarget: " + desc);
        }
        return GlTexture.create(gl, desc, samples);
    }

    @Override public int framesInFlight() { return ringSize; } // 回す同期の環の数だけのフレームが GPU で走りうる（M9-2H）

    @Override
    public GpuTexture wrapExternal(long nativeHandle, int width, int height) {
        return new GlTexture(gl, (int) nativeHandle, 0, width, height, TextureFormat.RGBA8, 1, false, false);
    }

    @Override
    public GpuPipeline createPipeline(PipelineDesc desc) {
        if (closed) throw new IllegalStateException("closed");
        return new GlProgram(gl, desc, ShaderPrograms.byId(desc.shaderId()));
    }

    private int vao() {
        if (vao == 0) vao = gl.glGenVertexArrays();
        return vao;
    }

    private int meshVao() {
        if (meshVao == 0) meshVao = gl.glGenVertexArrays();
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
        if (closed) throw new IllegalStateException("closed");
        if (inFrame) throw new IllegalStateException("フレームが開いたまま");
        inFrame = true;
        fences.await(fences.current());
        if (reusableFrame == null) {
            reusableFrame = new Frame();
        } else {
            reusableFrame.reset();
        }
        return reusableFrame;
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
        return ((Buffer) buffer).persistent;
    }
    int currentSegment() { return fences.current(); }
    int fenceWaits() { return fences.waits(); }
    int fencesPlaced() { return fences.fencesPlaced(); }

    /** テスト用: パイプラインのサンプラーの値を設定した回数（最初の bind で 1 度だけ）。 */
    public int samplerUniformSets(GpuPipeline pipeline) {
        return ((GlProgram) pipeline).samplerSets;
    }

    /** テスト・診断用: バッファの GPU 側の内容を読む（最後に書き込んだ面）。 */
    public void readBuffer(GpuBuffer buffer, ByteBuffer dst) {
        readBuffer(buffer, dst, ((Buffer) buffer).lastFlushedSeg);
    }

    /** テスト・診断用: 指定リング面の GPU 側バッファ内容を読む。 */
    void readBuffer(GpuBuffer buffer, ByteBuffer dst, int seg) {
        Buffer b = (Buffer) buffer;
        int prev = gl.glGetInteger(GL_ARRAY_BUFFER_BINDING);
        gl.glBindBuffer(GL_ARRAY_BUFFER, b.buffers[seg]);
        gl.glGetBufferSubData(GL_ARRAY_BUFFER, 0, dst);
        gl.glBindBuffer(GL_ARRAY_BUFFER, prev);
    }

    int segmentCount(GpuBuffer buffer) { return ((Buffer) buffer).buffers.length; }
    void flushBuffersForTest() { int seg = fences.current(); for (Buffer b : buffers) if (!b.closed) b.flushSegment(seg); }
    void bindBufferViewForTest(GpuBuffer buffer, int unit, ViewFormat fmt) { ((Buffer) buffer).bindView(unit, fmt, fences.current()); }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        fences.close();
        for (Buffer b : buffers) b.close();
        buffers.clear();
        if (vao != 0) { gl.glDeleteVertexArrays(vao); vao = 0; }
        if (meshVao != 0) { gl.glDeleteVertexArrays(meshVao); meshVao = 0; }
    }

    // ------------------------------------------------------------------ 永続リングのフェンス

    private final class FenceRing {
        private long[] fences = new long[1];
        private int cur;
        private boolean active;
        private int waits, fencesPlaced;

        void activate(int size) {
            if (active) return;
            fences = new long[size];
            cur = 0;
            active = true;
        }

        int current() { return cur; }
        int waits() { return waits; }
        int fencesPlaced() { return fencesPlaced; }

        void await(int i) {
            if (!active || i >= fences.length || fences[i] == 0L) return;
            int r = gl.glClientWaitSync(fences[i], GL_SYNC_FLUSH_COMMANDS_BIT, 1_000_000_000L);
            if (r == GL_TIMEOUT_EXPIRED) throw new IllegalStateException("GPU が 1 秒以内に前フレームを読み終えない");
            gl.glDeleteSync(fences[i]);
            fences[i] = 0L;
            waits++;
        }

        void end() {
            if (!active) return;
            if (fences[cur] != 0L) gl.glDeleteSync(fences[cur]);
            fences[cur] = gl.glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
            fencesPlaced++;
            cur = (cur + 1) % fences.length;
        }

        void close() {
            for (int i = 0; i < fences.length; i++) {
                if (fences[i] != 0L) { gl.glDeleteSync(fences[i]); fences[i] = 0L; }
            }
        }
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
                gl.glFrontFace(GL_CCW);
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
                if (bindings.records()[i] instanceof Buffer buf) {
                    buf.flushSegment(seg);
                }
            }
            for (RecordView v : sh.records()) {
                Buffer buf = (Buffer) bindings.records()[v.bufferIndex()];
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
            ByteBuffer dup = src.duplicate();
            dup.limit(dup.position() + activeBytes);
            uboScratch.put(dup);
            while (uboScratch.hasRemaining()) uboScratch.put((byte) 0);
            uboScratch.flip();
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
            Buffer vb = (Buffer) vertices;
            Buffer ib = (Buffer) indices;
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
                gl.glBindBuffer(GL_ARRAY_BUFFER, vboId);
                gl.glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, iboId);
                for (VertexAttr attr : layout.attrs()) {
                    gl.glEnableVertexAttribArray(attr.location());
                    gl.glVertexAttribPointer(attr.location(), attr.components(), GL_FLOAT, false,
                            layout.strideBytes(), attr.offsetBytes());
                }
                meshVaoVbo = vboId;
                meshVaoIbo = iboId;
                meshVaoLayout = layout;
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

    // ------------------------------------------------------------------ バッファ（永続 3 面リング統合）

    private final class Buffer implements GpuBuffer {
        final BufferDesc desc;
        final ByteBuffer shadow;
        final int[] buffers;
        final ByteBuffer[] maps;
        final boolean persistent;
        final int[] dirtyLo, dirtyHi;
        final int[] floatViews, intViews, halfViews, rgbaFloatViews, rgbaIntViews;
        boolean explicitDirty;
        int lastFlushedSeg;
        boolean closed;

        Buffer(BufferDesc desc) {
            if (desc.size() > Integer.MAX_VALUE - 64) throw new IllegalArgumentException("size: " + desc.size());
            this.desc = desc;
            int bytes = (int) desc.size();
            ByteBuffer raw = direct(bytes + 64);
            int off = (64 - raw.alignmentOffset(0, 64)) & 63;
            this.shadow = raw.slice(off, bytes).order(ByteOrder.nativeOrder());

            int prev = gl.glGetInteger(GL_ARRAY_BUFFER_BINDING);
            boolean useRing = desc.usage() == BufferUsage.RECORD && allowPersistent && supportsPersistentMapping(gl);
            int[] bufs = null;
            ByteBuffer[] mapped = null;
            boolean ok = false;
            if (useRing) {
                bufs = new int[ringSize];
                mapped = new ByteBuffer[ringSize];
                ok = true;
                for (int i = 0; i < ringSize; i++) {
                    bufs[i] = gl.glGenBuffers();
                    gl.glBindBuffer(GL_ARRAY_BUFFER, bufs[i]);
                    gl.glBufferStorage(GL_ARRAY_BUFFER, bytes, PERSISTENT_FLAGS);
                    ByteBuffer m = gl.glMapBufferRange(GL_ARRAY_BUFFER, 0, bytes, PERSISTENT_FLAGS);
                    if (m == null) { ok = false; break; }
                    for (int k = 0; k < bytes; k++) m.put(k, (byte) 0);
                    mapped[i] = m;
                }
                if (!ok) {
                    for (int i = 0; i < ringSize; i++) {
                        if (bufs[i] == 0) continue;
                        if (mapped[i] != null) { gl.glBindBuffer(GL_ARRAY_BUFFER, bufs[i]); gl.glUnmapBuffer(GL_ARRAY_BUFFER); }
                        gl.glDeleteBuffers(bufs[i]);
                    }
                }
            }
            if (ok) {
                this.persistent = true;
                this.buffers = bufs;
                this.maps = mapped;
                fences.activate(ringSize);
            } else {
                this.persistent = false;
                this.buffers = new int[]{gl.glGenBuffers()};
                this.maps = null;
                gl.glBindBuffer(GL_ARRAY_BUFFER, this.buffers[0]);
                gl.glBufferData(GL_ARRAY_BUFFER, shadow.duplicate(), GL_DYNAMIC_DRAW);
            }
            gl.glBindBuffer(GL_ARRAY_BUFFER, prev);

            int n = this.buffers.length;
            this.dirtyLo = new int[n];
            this.dirtyHi = new int[n];
            java.util.Arrays.fill(this.dirtyLo, Integer.MAX_VALUE);
            this.floatViews = new int[n];
            this.intViews = new int[n];
            this.halfViews = new int[n];
            this.rgbaFloatViews = new int[n];
            this.rgbaIntViews = new int[n];
        }

        @Override
        public void markDirty(long offset, long length) {
            if (offset < 0 || length < 0 || offset + length > desc.size()) {
                throw new IllegalArgumentException("dirty range out of bounds: " + offset + " + " + length + " > " + desc.size());
            }
            explicitDirty = true;
            if (length == 0) return;
            int lo = (int) offset;
            int hi = (int) (offset + length);
            for (int s = 0; s < dirtyLo.length; s++) {
                if (lo < dirtyLo[s]) dirtyLo[s] = lo;
                if (hi > dirtyHi[s]) dirtyHi[s] = hi;
            }
        }

        void flushSegment(int cur) {
            int seg = persistent ? cur : 0;
            if (!explicitDirty) {
                copyToGpu(seg, 0, (int) desc.size());
                lastFlushedSeg = seg;
                return;
            }
            int lo = dirtyLo[seg], hi = dirtyHi[seg];
            if (hi <= lo) return;
            copyToGpu(seg, lo, hi - lo);
            dirtyLo[seg] = Integer.MAX_VALUE;
            dirtyHi[seg] = 0;
            lastFlushedSeg = seg;
        }

        private void copyToGpu(int seg, int offset, int length) {
            if (persistent) {
                maps[seg].put(offset, shadow, offset, length);
            } else {
                int prev = gl.glGetInteger(GL_ARRAY_BUFFER_BINDING);
                gl.glBindBuffer(GL_ARRAY_BUFFER, buffers[seg]);
                ByteBuffer view = shadow.duplicate().order(shadow.order());
                view.limit(offset + length).position(offset);
                gl.glBufferSubData(GL_ARRAY_BUFFER, offset, view);
                gl.glBindBuffer(GL_ARRAY_BUFFER, prev);
            }
        }

        void bindView(int unit, ViewFormat format, int cur) {
            int seg = persistent ? cur : 0;
            int tex = switch (format) {
                case FLOAT32 -> floatViews[seg] != 0 ? floatViews[seg] : (floatViews[seg] = newView(GL_R32F, seg));
                case INT32 -> intViews[seg] != 0 ? intViews[seg] : (intViews[seg] = newView(GL_R32I, seg));
                case HALF16 -> halfViews[seg] != 0 ? halfViews[seg] : (halfViews[seg] = newView(GL_R16F, seg));
                case RGBA_FLOAT32 -> rgbaFloatViews[seg] != 0 ? rgbaFloatViews[seg] : (rgbaFloatViews[seg] = newView(GL_RGBA32F, seg));
                case RGBA_INT32 -> rgbaIntViews[seg] != 0 ? rgbaIntViews[seg] : (rgbaIntViews[seg] = newView(GL_RGBA32I, seg));
            };
            gl.glActiveTexture(GL_TEXTURE0 + unit);
            gl.glBindTexture(GL_TEXTURE_BUFFER, tex);
        }

        private int newView(int internalFormat, int seg) {
            int prevTex = gl.glGetInteger(GL_TEXTURE_BINDING_BUFFER);
            int tex = gl.glGenTextures();
            gl.glBindTexture(GL_TEXTURE_BUFFER, tex);
            gl.glTexBuffer(GL_TEXTURE_BUFFER, internalFormat, buffers[seg]);
            gl.glBindTexture(GL_TEXTURE_BUFFER, prevTex);
            return tex;
        }

        @Override public long size() { return desc.size(); }
        @Override public BufferUsage usage() { return desc.usage(); }
        @Override public ByteBuffer map() { return shadow; }

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            int prev = gl.glGetInteger(GL_ARRAY_BUFFER_BINDING);
            for (int i = 0; i < buffers.length; i++) {
                if (floatViews[i] != 0) gl.glDeleteTextures(floatViews[i]);
                if (intViews[i] != 0) gl.glDeleteTextures(intViews[i]);
                if (halfViews[i] != 0) gl.glDeleteTextures(halfViews[i]);
                if (rgbaFloatViews[i] != 0) gl.glDeleteTextures(rgbaFloatViews[i]);
                if (rgbaIntViews[i] != 0) gl.glDeleteTextures(rgbaIntViews[i]);
                if (buffers[i] != 0) {
                    if (persistent) {
                        gl.glBindBuffer(GL_ARRAY_BUFFER, buffers[i]);
                        gl.glUnmapBuffer(GL_ARRAY_BUFFER);
                    }
                    gl.glDeleteBuffers(buffers[i]);
                    buffers[i] = 0;
                }
            }
            gl.glBindBuffer(GL_ARRAY_BUFFER, prev);
        }
    }

    /** 行を逆順に並べ替えたコピー（左上原点 ⇔ GL の下端原点。スクラッチを再利用）。 */
    private ByteBuffer flipRows(ByteBuffer src, int rowBytes, int rows) {
        int total = rowBytes * rows;
        if (scratchFlipBuf == null || scratchFlipBuf.capacity() < total) {
            scratchFlipBuf = direct(total);
        }
        if (scratchFlipRow == null || scratchFlipRow.length < rowBytes) {
            scratchFlipRow = new byte[rowBytes];
        }
        ByteBuffer out = scratchFlipBuf;
        out.clear().limit(total);
        ByteBuffer s = src.duplicate();
        int base = s.position();
        for (int r = 0; r < rows; r++) {
            s.position(base + (rows - 1 - r) * rowBytes);
            s.get(scratchFlipRow, 0, rowBytes);
            out.put(scratchFlipRow, 0, rowBytes);
        }
        out.flip();
        return out;
    }

    // ------------------------------------------------------------------ フレーム

    private final class Frame implements GpuFrame {
        final GlHostState state = new GlHostState(gl);
        private final PassImpl reusablePass = new PassImpl(this);
        boolean passOpen;
        private boolean ended;

        Frame() {
            reset();
        }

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
            GlTexture t = (GlTexture) colorTarget;
            GlTexture dt = (GlTexture) depthTarget;
            if (dt != null && (dt.format != TextureFormat.DEPTH24 || dt.w != t.w || dt.h != t.h)) {
                throw new IllegalArgumentException("深度ターゲットが一致しない");
            }
            GlScissor s = reusablePass.scissor;
            s.set(scissor, t.uw, t.uh); // 使う範囲の大きさの描画先として（M9-2H。範囲は下端の原点の側）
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
            GlTexture t = (GlTexture) dst;
            t.contentOk();
            t.checkRegion(x, y, w, h);
            int row = w * t.format.bytesPerPixel;
            if (pixels.remaining() < row * h) throw new IllegalArgumentException("画素が足りない: " + pixels.remaining() + " < " + row * h);
            ByteBuffer flipped = flipRows(pixels, row, h);
            gl.glBindTexture(GL_TEXTURE_2D, t.id);
            gl.glTexSubImage2D(GL_TEXTURE_2D, 0, x, t.uh - (y + h), w, h, t.pixelFormat(), GL_UNSIGNED_BYTE, flipped);
        }

        @Override
        public void copy(GpuTexture src, GpuTexture dst, int[] region) {
            live();
            GlTexture s = (GlTexture) src, d = (GlTexture) dst;
            s.copyableOk();
            if (s.format != d.format) throw new IllegalArgumentException("形式が違う: " + s.format + " / " + d.format);
            s.checkRegion(region[0], region[1], region[2], region[3]);
            d.checkRegion(region[0], region[1], region[2], region[3]);
            gl.glBindFramebuffer(GL_READ_FRAMEBUFFER, s.fbo(null));
            gl.glBindFramebuffer(GL_DRAW_FRAMEBUFFER, d.fbo(null));
            gl.glDisable(GL_SCISSOR_TEST);
            gl.glColorMask(true, true, true, true);
            int sy0 = s.uh - (region[1] + region[3]), sy1 = s.uh - region[1];
            int dy0 = d.uh - (region[1] + region[3]), dy1 = d.uh - region[1];
            gl.glBlitFramebuffer(region[0], sy0, region[0] + region[2], sy1, region[0], dy0, region[0] + region[2], dy1,
                    GL_COLOR_BUFFER_BIT, GL_NEAREST);
        }

        @Override
        public void readback(GpuTexture src, int[] region, ByteBuffer dst) {
            live();
            GlTexture s = (GlTexture) src;
            s.contentOk();
            s.checkRegion(region[0], region[1], region[2], region[3]);
            int row = region[2] * s.format.bytesPerPixel;
            if (dst.remaining() < row * region[3]) throw new IllegalArgumentException("出力が足りない");
            ByteBuffer tmp = direct(row * region[3]);
            gl.glBindFramebuffer(GL_READ_FRAMEBUFFER, s.fbo(null));
            gl.glReadPixels(region[0], s.uh - (region[1] + region[3]), region[2], region[3], s.pixelFormat(), GL_UNSIGNED_BYTE, tmp);
            dst.put(flipRows(tmp, row, region[3]));
        }

        @Override
        public void end() {
            live();
            ended = true;
            inFrame = false;
            int seg = fences.current();
            for (Buffer b : buffers) if (!b.closed) b.flushSegment(seg);
            fences.end();
            state.restore();
        }
    }
}
