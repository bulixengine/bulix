package io.github.bulixengine.core.l1_base.primitives.gpu_buffers;

import io.github.bulixengine.spi.gpu.*;
import io.github.bulixengine.spi.gpu.description.*;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * GL を使わない {@link GpuDevice} の実装。命令の列を記録し、RGBA8 / R8 のテクスチャは CPU 側の画像として持つ
 * （クリア・アップロード・コピー・読み出しはその画像に対して実際に働く。{@code drawInstanced} は記録するだけで画素は変えない）。
 *
 * <p>使い道: ①GL の無い CI で「描画側が RHI をどう呼んだか」を検証する（呼び出し数が図形の数に比例しないこと、など）
 * ②本物のデバイスが満たすべき振る舞いの基準（{@code GpuDeviceContractTest} が同じ検査をこれと GL に通す）。</p>
 */
public final class RecordingGpuDevice implements GpuDevice {
    /** 記録する命令。 */
    public sealed interface Command {
        record CreateBuffer(long size, BufferUsage usage) implements Command { }
        record CreateTexture(int width, int height, TextureFormat format, boolean renderTarget) implements Command { }
        record CreatePipeline(String shaderId) implements Command { }
        record SharePipeline(String shaderId) implements Command { }
        record BeginFrame(int frame) implements Command { }
        /** {@code scissor} は鋏の矩形の列（{@code {x, y, 幅, 高さ}} を 1 つ以上。全面なら描画先の大きさの 1 つ）。 */
        record BeginPass(int targetWidth, int targetHeight, LoadOp load, int clearArgb, int[] scissor) implements Command { }
        record Bind(String shaderId, int recordBuffers, int textures) implements Command { }
        record DepthBias(float factor, float units) implements Command { }
        record BindMesh() implements Command { }
        record Draw(int vertexCount, int instanceCount, int baseInstance) implements Command { }
        record DrawIndexed(int indexCount, long indexOffsetBytes, int instanceCount, int baseVertex, int baseInstance) implements Command { }
        record EndPass() implements Command { }
        record Upload(int level, int x, int y, int w, int h) implements Command { }
        record Copy(int[] region) implements Command { }
        record Readback(int[] region) implements Command { }
        record EndFrame(int frame) implements Command { }
    }

    private final GpuCaps caps;
    private final List<Command> log = new ArrayList<>();
    private int frames;
    private boolean inFrame;
    private boolean closed;
    /** 作って閉じていないテクスチャの数（BX-313H。閉じ忘れと二重に閉じるのを試験で見る）。 */
    private int liveTextures;
    private Object group = this;

    public RecordingGpuDevice() {
        this(new GpuCaps(true, false, false, false, 16384, true, 4));
    }

    public RecordingGpuDevice(GpuCaps caps) {
        this.caps = caps;
    }

    /** これまでに記録した命令（読み取り専用）。 */
    public List<Command> commands() {
        return Collections.unmodifiableList(log);
    }

    public int commandCount() {
        return log.size();
    }

    public int framesBegun() {
        return frames;
    }

    /** {@link #createTexture} で作って、まだ閉じていないテクスチャの数（{@link #wrapExternal} は数えない）。 */
    public int liveTextures() {
        return liveTextures;
    }

    /** GPU が無いので、フレームを終えれば使い終えている（BX-313H の会計は次のフレームで解ける）。 */
    @Override
    public int framesInFlight() {
        return 1;
    }

    /** 記録を空にする（フレームの数は保つ）。 */
    public void clearLog() {
        log.clear();
    }

    /** 指定した種類の命令の数。 */
    public long count(Class<? extends Command> type) {
        return log.stream().filter(type::isInstance).count();
    }

    @Override
    public GpuCaps caps() {
        return caps;
    }

    @Override
    public GpuBuffer createBuffer(BufferDesc desc) {
        if (desc.size() > Integer.MAX_VALUE - 64) throw new IllegalArgumentException("size: " + desc.size());
        log.add(new Command.CreateBuffer(desc.size(), desc.usage()));
        return new Buffer(desc);
    }

    @Override
    public GpuBuffer createBuffer(BufferDesc desc, ByteBuffer memory) {
        log.add(new Command.CreateBuffer(desc.size(), desc.usage()));
        return new Buffer(desc, desc.checked(memory));
    }

    @Override
    public GpuTexture createTexture(TextureDesc desc) {
        if (desc.width() > caps.maxTextureSize() || desc.height() > caps.maxTextureSize()) {
            throw new IllegalArgumentException("texture too large: " + desc);
        }
        log.add(new Command.CreateTexture(desc.width(), desc.height(), desc.format(), desc.renderTarget()));
        liveTextures++;
        return new Texture(desc.width(), desc.height(), desc.format(), 0, desc.samples(), desc.mipLevels(), desc.renderTarget(), true);
    }

    /** 物を分け合う組を決める（試験: 2 つの装置に同じ鍵を渡す）。 */
    public RecordingGpuDevice shareGroup(Object group) {
        this.group = group;
        return this;
    }

    @Override
    public Object shareGroup() {
        return group;
    }

    @Override
    public GpuTexture createImage(TextureDesc desc, ByteBuffer pixels) {
        if (!inFrame) throw new IllegalStateException("フレームの外で画像を作った");
        GpuTexture.checkImage(desc, pixels);
        Texture t = (Texture) createTexture(desc);
        pixels.get(pixels.position(), t.contents());
        t.image = true;
        log.add(new Command.Upload(0, 0, 0, desc.width(), desc.height()));
        return t;
    }

    @Override
    public GpuTexture shareTexture(GpuTexture texture) {
        Texture of = (Texture) texture;
        of.open();
        if (!of.image && (!of.renderTarget || of.samples > 1 || of.format == TextureFormat.DEPTH24)) throw new IllegalArgumentException("分け合えないテクスチャ");
        liveTextures++;
        Texture t = new Texture(of);
        t.image = of.image;
        return t;
    }

    @Override
    public GpuTexture wrapExternal(long nativeHandle, int width, int height) {
        return new Texture(width, height, TextureFormat.RGBA8, nativeHandle, 1, 1, false, false);
    }

    @Override
    public GpuPipeline createPipeline(PipelineDesc desc) {
        log.add(new Command.CreatePipeline(desc.shader().id()));
        return new Pipeline(desc);
    }

    @Override
    public GpuPipeline sharePipeline(PipelineDesc desc, GpuPipeline of) {
        GpuPipeline.checkSharable(desc, of);
        log.add(new Command.SharePipeline(desc.shader().id()));
        return new Pipeline(desc);
    }

    @Override
    public GpuFrame beginFrame() {
        if (inFrame) throw new IllegalStateException("フレームが開いたまま");
        inFrame = true;
        log.add(new Command.BeginFrame(++frames));
        return new Frame();
    }

    @Override
    public long nativeHandle(GpuTexture texture) {
        return ((Texture) texture).handle;
    }

    @Override
    public void close() {
        closed = true;
    }

    public boolean isClosed() {
        return closed;
    }

    // ------------------------------------------------------------------

    private static final class Buffer implements GpuBuffer {
        private final BufferDesc desc;
        private final ByteBuffer data;

        Buffer(BufferDesc desc) {
            this.desc = desc;
            ByteBuffer raw = ByteBuffer.allocateDirect((int) desc.size() + 64);
            int off = (64 - raw.alignmentOffset(0, 64)) & 63;
            this.data = raw.slice(off, (int) desc.size()).order(java.nio.ByteOrder.nativeOrder());
        }

        Buffer(BufferDesc desc, ByteBuffer memory) {
            this.desc = desc;
            this.data = memory;
        }

        @Override public long size() { return desc.size(); }
        @Override public BufferUsage usage() { return desc.usage(); }
        @Override public ByteBuffer map() { return data; }
        @Override public void close() { }
    }

    private final class Texture implements GpuTexture {
        /** 物理寸法の幅（画素の行の長さ）と高さ。 */
        final int pw, ph, samples;
        private final int levels;
        /** 使う範囲（BX-313H。{@link GpuTexture#use}。上端の原点の側。命令はこの大きさのテクスチャとして扱う）。 */
        int w, h;
        final boolean renderTarget, counted;
        final TextureFormat format;
        final long handle;
        /** RGBA8 / R8（非 MSAA）の画素（左上原点・行は物理寸法の幅で詰める）。それ以外の形式・MSAA は null（内容の命令は使えない）。 */
        final byte[] pixels;
        boolean closed;
        /** 書き換えない画像（{@link #createImage}）。 */
        boolean image;

        /** 画像か描画先 {@code of} と同じ中身を見る物。 */
        Texture(Texture of) {
            this.pw = this.w = of.pw;
            this.ph = this.h = of.ph;
            this.counted = true;
            this.samples = 1;
            this.levels = 1;
            this.renderTarget = of.renderTarget;
            this.format = of.format;
            this.handle = of.handle;
            this.pixels = of.pixels;
        }

        Texture(int w, int h, TextureFormat format, long handle, int samples, int levels, boolean renderTarget, boolean counted) {
            this.pw = this.w = w;
            this.ph = this.h = h;
            this.counted = counted;
            this.samples = samples;
            this.levels = levels;
            this.renderTarget = renderTarget;
            this.format = format;
            this.handle = handle;
            this.pixels = ((format == TextureFormat.RGBA8 || format == TextureFormat.RGBA8_SRGB || format == TextureFormat.R8) && samples == 1)
                    ? new byte[w * h * format.bytesPerPixel] : null;
        }

        Texture writable() {
            if (image) throw new IllegalArgumentException("書き換えない画像へは描けない");
            return this;
        }

        byte[] contents() {
            if (pixels == null) throw new UnsupportedOperationException("内容を読み書きできない形式: " + format);
            return pixels;
        }

        void open() {
            if (closed) throw new IllegalStateException("閉じたテクスチャを使った");
        }

        @Override public int width() { return pw; }
        @Override public int height() { return ph; }
        @Override public int usedWidth() { return w; }
        @Override public int usedHeight() { return h; }
        @Override public TextureFormat format() { return format; }
        @Override public int mipLevels() { return levels; }

        @Override
        public void use(int w, int h) {
            GpuTexture.checkUse(this, w, h);
            open();
            this.w = w;
            this.h = h;
        }

        /** 二重に閉じるのは誤り（BX-313H。作業用の層の置き場が同じテクスチャを 2 度返さないことを試験で見る）。 */
        @Override
        public void close() {
            if (closed) throw new IllegalStateException("テクスチャを二重に閉じた");
            closed = true;
            if (counted) liveTextures--;
        }
    }

    private static final class Pipeline implements GpuPipeline {
        private final PipelineDesc desc;

        Pipeline(PipelineDesc desc) { this.desc = desc; }

        @Override public PipelineDesc desc() { return desc; }
        @Override public void close() { }
    }

    private final class Frame implements GpuFrame {
        /** 閉じていないパス（無ければ null）。 */
        private Pass open;
        private boolean ended;

        private void live() {
            if (ended) throw new IllegalStateException("提出済みのフレーム");
            if (open != null) throw new IllegalStateException("パスが開いたまま");
        }

        @Override
        public GpuPass beginPass(GpuTexture target, LoadOp load, int clearArgb, int[] scissor) {
            return beginPass(target, null, load, clearArgb, 1.0f, scissor);
        }

        @Override
        public GpuPass beginPass(GpuTexture colorTarget, GpuTexture depthTarget, LoadOp load,
                                 int clearArgb, float clearDepth, int[] scissor) {
            live();
            Texture t = ((Texture) colorTarget).writable();
            t.open();
            if (depthTarget != null) {
                Texture dt = (Texture) depthTarget;
                if (dt.format != TextureFormat.DEPTH24 || dt.w != t.w || dt.h != t.h || dt.samples != t.samples) {
                    throw new IllegalArgumentException("深度ターゲットが一致しない");
                }
            }
            int[] sc = scissor == null ? new int[]{0, 0, t.w, t.h} : scissor.clone();
            int rects = GpuFrame.scissorRects(sc, t.w, t.h);
            log.add(new Command.BeginPass(t.w, t.h, load, clearArgb, sc));
            if (load == LoadOp.CLEAR && t.pixels != null) {
                int bpp = t.format.bytesPerPixel;
                byte r = (byte) (clearArgb >> 16), g = (byte) (clearArgb >> 8), b = (byte) clearArgb, a = (byte) (clearArgb >>> 24);
                for (int k = 0; k < 4 * rects; k += 4) for (int yy = sc[k + 1]; yy < sc[k + 1] + sc[k + 3]; yy++) {
                    for (int xx = sc[k]; xx < sc[k] + sc[k + 2]; xx++) {
                        int o = (yy * t.pw + xx) * bpp;
                        if (bpp == 4) {
                            t.pixels[o] = r;
                            t.pixels[o + 1] = g;
                            t.pixels[o + 2] = b;
                            t.pixels[o + 3] = a;
                        } else {
                            t.pixels[o] = r;
                        }
                    }
                }
            }
            return open = new Pass();
        }

        @Override
        public void upload(GpuTexture dst, int level, int x, int y, int w, int h, ByteBuffer src) {
            live();
            Texture t = ((Texture) dst).writable();
            t.open();
            GpuTexture.checkRegion(t, level, x, y, w, h);
            int bpp = t.format.bytesPerPixel, row = w * bpp;
            if (src.remaining() < row * h) throw new IllegalArgumentException("画素が足りない: " + src.remaining() + " < " + row * h);
            byte[] px = t.contents();
            ByteBuffer s = src.duplicate();
            for (int yy = 0; level == 0 && yy < h; yy++) { // 縮小した段は、命令だけを記録する
                s.get(px, ((y + yy) * t.pw + x) * bpp, row);
            }
            log.add(new Command.Upload(level, x, y, w, h));
        }

        @Override
        public void copy(GpuTexture src, GpuTexture dst, int[] region) {
            live();
            Texture s = (Texture) src, d = ((Texture) dst).writable();
            s.open();
            d.open();
            GpuTexture.checkCopyable(s);
            if (s.format != d.format) throw new IllegalArgumentException("形式が違う: " + s.format + " / " + d.format);
            GpuTexture.checkRegion(s, region[0], region[1], region[2], region[3]);
            GpuTexture.checkRegion(d, region[0], region[1], region[2], region[3]);
            if (s.pixels != null && d.pixels != null) {
                int bpp = s.format.bytesPerPixel, row = region[2] * bpp;
                byte[] sp = s.pixels, dp = d.pixels;
                for (int yy = region[1]; yy < region[1] + region[3]; yy++) {
                    System.arraycopy(sp, (yy * s.pw + region[0]) * bpp, dp, (yy * d.pw + region[0]) * bpp, row);
                }
            }
            log.add(new Command.Copy(region.clone()));
        }

        @Override
        public void readback(GpuTexture src, int[] region, ByteBuffer dst) {
            live();
            Texture s = (Texture) src;
            s.open();
            GpuTexture.checkRegion(s, region[0], region[1], region[2], region[3]);
            int bpp = s.format.bytesPerPixel, row = region[2] * bpp;
            if (dst.remaining() < row * region[3]) throw new IllegalArgumentException("出力が足りない");
            byte[] sp = s.contents();
            for (int yy = region[1]; yy < region[1] + region[3]; yy++) {
                dst.put(sp, (yy * s.pw + region[0]) * bpp, row);
            }
            log.add(new Command.Readback(region.clone()));
        }

        @Override
        public void end() {
            if (ended) throw new IllegalStateException("提出済みのフレーム");
            ended = true;
            inFrame = false;
            boolean left = open != null;
            if (left) open.end();
            log.add(new Command.EndFrame(frames));
            if (left) throw new IllegalStateException("パスが開いたまま"); // 終えてから知らせる
        }

        private final class Pass implements GpuPass {
            private boolean bound;
            private boolean done;

            @Override
            public void depthBias(float factor, float units) {
                if (done) throw new IllegalStateException("終えたパス");
                log.add(new Command.DepthBias(factor, units));
            }

            @Override
            public void bind(GpuPipeline pipeline, GpuBindings bindings) {
                if (done) throw new IllegalStateException("終えたパス");
                var program = pipeline.desc().shader();
                if (bindings.textures().length < program.samplers().size()) throw new IllegalArgumentException("テクスチャが足りない: " + program.id());
                if (bindings.records().length < program.recordBuffers()) throw new IllegalArgumentException("記録列のバッファが足りない: " + program.id());
                if (program.uniformBytes() > 0 && (bindings.uniforms() == null || bindings.uniforms().remaining() < program.uniformBytes())) {
                    throw new IllegalArgumentException("定数が足りない: " + program.id() + " は " + program.uniformBytes() + " バイト");
                }
                bound = true;
                log.add(new Command.Bind(pipeline.desc().shader().id(), bindings.records().length, bindings.textures().length));
            }

            @Override
            public void bindMesh(GpuBuffer vertices, GpuBuffer indices) {
                if (done) throw new IllegalStateException("終えたパス");
                if (vertices.usage() != BufferUsage.VERTEX || indices.usage() != BufferUsage.INDEX) {
                    throw new IllegalArgumentException("頂点・インデックスバッファの種別が違う");
                }
                log.add(new Command.BindMesh());
            }

            @Override
            public void drawInstanced(int vertexCount, int instanceCount, int baseInstance) {
                if (done) throw new IllegalStateException("終えたパス");
                if (!bound) throw new IllegalStateException("パイプラインを結んでいない");
                log.add(new Command.Draw(vertexCount, instanceCount, baseInstance));
            }

            @Override
            public void drawIndexedInstanced(int indexCount, long indexOffsetBytes, int instanceCount, int baseVertex, int baseInstance) {
                if (done) throw new IllegalStateException("終えたパス");
                if (!bound) throw new IllegalStateException("パイプラインを結んでいない");
                log.add(new Command.DrawIndexed(indexCount, indexOffsetBytes, instanceCount, baseVertex, baseInstance));
            }

            @Override
            public void end() {
                if (done) throw new IllegalStateException("終えたパス");
                done = true;
                open = null;
                log.add(new Command.EndPass());
            }
        }
    }
}
