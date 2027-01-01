package io.github.bulixengine.spi.gpu;

import io.github.bulixengine.spi.gpu.description.BufferDesc;
import io.github.bulixengine.spi.gpu.description.BufferUsage;
import io.github.bulixengine.spi.gpu.description.LoadOp;
import io.github.bulixengine.spi.gpu.description.PipelineDesc;
import io.github.bulixengine.spi.gpu.description.TextureDesc;
import io.github.bulixengine.spi.gpu.description.TextureFormat;
import io.github.bulixengine.test_support.Faults;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * 失敗を注入する GPU の装置と面の偽物（BX-389）: 物を作る・消す・描く呼び出しを 1 つずつ {@link Faults} に数えさせ、番が来たら投げる。画素は持たない
 * （読み戻しは 0）。閉じた物を使う・作ってから 1 度も書いていない RGBA の画像を読むと、使い方の誤りとして覚える。
 *
 * <p>本物の装置と違い、自分が作った物の持ち主にはならない（{@link #close} は何も消さない）: 描画器の部品が、自分の作った物を全て自分で閉じることを
 * 見るため。</p>
 */
public final class FaultyGpuDevice implements GpuDevice, GpuSurface {
    private final Faults faults;
    private final Object group;
    /** この装置が作った物（面の文脈ごと消えたら、これだけが無くなる）。 */
    private final java.util.List<String> made = new java.util.ArrayList<>();
    private final GpuCaps caps = new GpuCaps(true, false, false, false, 16384, true, 4);
    private boolean inFrame;
    private int entered;
    /** 最後に文脈へ入れなかった（別の文脈で消してはならないので、描画器は物を残し、面が文脈ごと捨てる）。 */
    private boolean lost;
    /** 面を閉じた回数。 */
    public int surfaceCloses;

    public FaultyGpuDevice(Faults faults) {
        this(faults, new Object());
    }

    /** 組 {@code group} の装置（同じ組の装置は、テクスチャとシェーダーを分け合える）。 */
    public FaultyGpuDevice(Faults faults, Object group) {
        this.faults = faults;
        this.group = group;
    }

    private int make(String kind) {
        int id = faults.make(kind);
        made.add(kind + ":" + id);
        return id;
    }

    /** フレームが閉じ、面の文脈から出ていることを確かめる。 */
    public void assertIdle(String when) {
        if (inFrame) throw new AssertionError(when + ": フレームが開いたまま");
        if (entered != 0) throw new AssertionError(when + ": 面の文脈に入ったまま " + entered);
    }

    // ---- 面

    @Override public GpuDevice device() { return this; }

    @Override
    public void enter() {
        lost = true;
        faults.step("enter", true, () -> entered++);
        lost = false;
    }

    @Override public void exit() { faults.step("exit", false, () -> entered--); }

    /** 面と装置を閉じる（どちらも同じ物なので、面として閉じた回数だけを数える）。 */
    @Override
    public void close() {
        if (lost) faults.gone(made);
        faults.step("面を閉じる", false, () -> surfaceCloses++);
    }

    // ---- 装置

    @Override public GpuCaps caps() { return caps; }
    @Override public int framesInFlight() { return 1; }
    @Override public Object shareGroup() { return group; }
    @Override public long nativeHandle(GpuTexture texture) { return ((Texture) texture).id; }
    @Override public GpuBuffer createBuffer(BufferDesc desc) { return createBuffer(desc, ByteBuffer.allocateDirect((int) desc.size()).order(ByteOrder.nativeOrder())); }
    @Override public GpuBuffer createBuffer(BufferDesc desc, ByteBuffer memory) { return new Buffer(make("Buffer"), desc, memory); }
    @Override public GpuTexture createTexture(TextureDesc desc) { return new Texture(make("Texture"), desc.width(), desc.height(), desc.format(), desc.samples(), true); }
    @Override public GpuTexture shareTexture(GpuTexture texture) {
        Texture of = ((Texture) texture).write();
        Texture t = new Texture(make("Texture"), of.pw, of.ph, of.format, 1, false);
        t.filled = of.filled;
        return t;
    }
    @Override public GpuTexture createImage(TextureDesc desc, ByteBuffer pixels) {
        if (!inFrame) faults.misuse("フレームの外で画像を作った");
        return new Texture(make("Texture"), desc.width(), desc.height(), desc.format(), 1, false);
    }
    @Override public GpuTexture wrapExternal(long handle, int w, int h) { return new Texture(make("Texture"), w, h, TextureFormat.RGBA8, 1, false); }
    @Override public GpuPipeline createPipeline(PipelineDesc desc) { return new Pipeline(make("Pipeline"), desc); }
    @Override public GpuPipeline sharePipeline(PipelineDesc desc, GpuPipeline of) {
        GpuPipeline.checkSharable(desc, of);
        if (!faults.alive("Pipeline", ((Pipeline) of).id)) faults.misuse("閉じた描く口を分け合った: " + desc.shader().id());
        return createPipeline(desc);
    }

    @Override
    public GpuFrame beginFrame() {
        if (inFrame) throw new IllegalStateException("フレームが開いたまま");
        faults.step("beginFrame", true, () -> inFrame = true);
        return new Frame();
    }

    private final class Buffer implements GpuBuffer {
        final int id;
        final BufferDesc desc;
        final ByteBuffer data;

        Buffer(int id, BufferDesc desc, ByteBuffer data) {
            this.id = id;
            this.desc = desc;
            this.data = data;
        }

        @Override public long size() { return desc.size(); }
        @Override public BufferUsage usage() { return desc.usage(); }
        @Override public ByteBuffer map() { return data; }
        @Override public void close() { faults.delete("Buffer", id); }
    }

    private final class Pipeline implements GpuPipeline {
        final int id;
        final PipelineDesc desc;

        Pipeline(int id, PipelineDesc desc) {
            this.id = id;
            this.desc = desc;
        }

        @Override public PipelineDesc desc() { return desc; }
        @Override public void close() { faults.delete("Pipeline", id); }
    }

    private final class Texture implements GpuTexture {
        final int id, pw, ph, samples;
        final TextureFormat format;
        int w, h;
        /** 中身が決まっているか（消した・書いた・ホストの物。分け合う物どうしで 1 つ）。 */
        boolean[] filled;

        Texture(int id, int w, int h, TextureFormat format, int samples, boolean blank) {
            this.id = id;
            this.pw = this.w = w;
            this.ph = this.h = h;
            this.format = format;
            this.samples = samples;
            this.filled = new boolean[] {!blank};
        }

        Texture write() {
            if (!faults.alive("Texture", id)) faults.misuse("閉じたテクスチャへ書いた: " + id);
            return this;
        }

        Texture read() {
            if (!faults.alive("Texture", id)) faults.misuse("閉じたテクスチャを読んだ: " + id);
            if (!filled[0] && format != TextureFormat.R8) faults.misuse("書いていないテクスチャを読んだ: " + id + " " + format + " " + pw + "x" + ph);
            return this;
        }

        @Override public int width() { return pw; }
        @Override public int height() { return ph; }
        @Override public int usedWidth() { return w; }
        @Override public int usedHeight() { return h; }
        @Override public TextureFormat format() { return format; }
        @Override public void use(int w, int h) { this.w = w; this.h = h; }
        @Override public void close() { faults.delete("Texture", id); }
    }

    private final class Frame implements GpuFrame {
        private boolean passOpen, ended;

        private void live() {
            if (ended) throw new IllegalStateException("提出済みのフレーム");
            if (passOpen) throw new IllegalStateException("パスが開いたまま");
        }

        @Override
        public GpuPass beginPass(GpuTexture target, LoadOp load, int clearArgb, int[] scissor) {
            return beginPass(target, null, load, clearArgb, 1f, scissor);
        }

        @Override
        public GpuPass beginPass(GpuTexture color, GpuTexture depth, LoadOp load, int clearArgb, float clearDepth, int[] scissor) {
            live();
            Texture t = ((Texture) color).write();
            if (depth != null) ((Texture) depth).write();
            faults.step("beginPass", true, () -> passOpen = true);
            if (load == LoadOp.CLEAR) t.filled[0] = true;
            else t.read();
            return new Pass();
        }

        @Override
        public void upload(GpuTexture dst, int level, int x, int y, int w, int h, ByteBuffer pixels) {
            live();
            Texture t = ((Texture) dst).write();
            faults.step("upload", true, () -> t.filled[0] = true);
        }

        @Override
        public void copy(GpuTexture src, GpuTexture dst, int[] region) {
            live();
            Texture s = ((Texture) src).read(), t = ((Texture) dst).write();
            faults.step("copy", true, () -> t.filled[0] = s.filled[0]);
        }

        @Override
        public void readback(GpuTexture src, int[] region, ByteBuffer dst) {
            live();
            int bytes = region[2] * region[3] * ((Texture) src).read().format.bytesPerPixel;
            faults.step("readback", true, () -> dst.put(new byte[bytes]));
        }

        @Override
        public void end() {
            if (ended) throw new IllegalStateException("提出済みのフレーム");
            boolean open = passOpen;
            passOpen = false;
            ended = true;
            faults.step("endFrame", false, () -> inFrame = false);
            if (open) throw new IllegalStateException("パスが開いたまま");
        }

        private final class Pass implements GpuPass {
            private boolean bound, done;

            private void drawable() {
                if (done || !bound) throw new IllegalStateException(done ? "終えたパス" : "パイプラインを結んでいない");
            }

            @Override
            public void bind(GpuPipeline pipeline, GpuBindings b) {
                if (done) throw new IllegalStateException("終えたパス");
                Pipeline p = (Pipeline) pipeline;
                if (!faults.alive("Pipeline", p.id)) faults.misuse("閉じたパイプラインを結んだ: " + p.id);
                for (int i = 0, n = p.desc.shader().samplers().size(); i < n; i++) if (b.textures()[i] != null) ((Texture) b.textures()[i]).read();
                for (int i = 0, n = p.desc.shader().recordBuffers(); i < n; i++) use(b.records()[i]);
                faults.step("bind", false, () -> bound = true);
            }

            private void use(GpuBuffer b) {
                if (!faults.alive("Buffer", ((Buffer) b).id)) faults.misuse("閉じたバッファを読んだ: " + ((Buffer) b).id);
            }

            @Override
            public void depthBias(float factor, float units) {
                if (done) throw new IllegalStateException("終えたパス");
                faults.step("depthBias");
            }

            @Override
            public void bindMesh(GpuBuffer vertices, GpuBuffer indices) {
                use(vertices);
                use(indices);
                faults.step("bindMesh");
            }

            @Override
            public void drawInstanced(int vertexCount, int instanceCount, int baseInstance) {
                drawable();
                faults.step("draw");
            }

            @Override
            public void drawIndexedInstanced(int indexCount, long offset, int instanceCount, int baseVertex, int baseInstance) {
                drawable();
                faults.step("drawIndexed");
            }

            @Override
            public void end() {
                if (done) throw new IllegalStateException("終えたパス");
                done = true;
                faults.step("endPass", false, () -> passOpen = false);
            }
        }
    }
}
