package io.github.bulixengine.core.l4_paint.gpu_renderer.host_lent_device;

import io.github.bulixengine.spi.gpu.GpuBuffer;
import io.github.bulixengine.spi.gpu.GpuCaps;
import io.github.bulixengine.spi.gpu.GpuDevice;
import io.github.bulixengine.spi.gpu.GpuFrame;
import io.github.bulixengine.spi.gpu.GpuPipeline;
import io.github.bulixengine.spi.gpu.GpuTexture;
import io.github.bulixengine.spi.gpu.description.BufferDesc;
import io.github.bulixengine.spi.gpu.description.BufferUsage;
import io.github.bulixengine.spi.gpu.description.PipelineDesc;
import io.github.bulixengine.spi.gpu.description.TextureDesc;
import io.github.bulixengine.spi.gpu.description.TextureFormat;

import java.nio.ByteBuffer;
import java.util.function.Supplier;

/**
 * ホストの場所を借りる面（{@link LentSurface}）の装置（BX-398）: ホストの文脈・装置の上の装置 {@link #real} を包む。作る仕事はその場の番で行い、描く命令は
 * {@link LentFrame} に溜めてフレームの終わりに 1 度で流し、閉じる仕事は番へ渡して待たない。API にも、ホストが渡した装置かどうかにも依らない。
 */
public final class LentDevice implements GpuDevice {
    final LentSurface surface;
    final GpuDevice real;
    private final GpuCaps caps;
    private final int framesInFlight;
    private final long maxBufferBytes;
    private final Object shareGroup;
    private final LentFrame frame;

    /** 番の中で作る（{@code real} に尋ねる値は、変わらないのでここで 1 度だけ読む）。 */
    LentDevice(LentSurface surface, GpuDevice real) {
        this.surface = surface;
        this.real = real;
        this.caps = real.caps();
        this.framesInFlight = real.framesInFlight();
        this.maxBufferBytes = real.maxBufferBytes();
        this.shareGroup = real.shareGroup();
        this.frame = new LentFrame(this);
    }

    /** {@code maker} が番の中で作った物。作った後に番の終わりが失敗したら、作った物を手放して投げる。 */
    private <T extends AutoCloseable> T make(Supplier<T> maker) {
        Object[] made = new Object[1];
        try {
            surface.now(() -> made[0] = maker.get());
        } catch (RuntimeException | Error e) {
            if (made[0] != null) release((AutoCloseable) made[0]);
            throw e;
        }
        @SuppressWarnings("unchecked") T t = (T) made[0];
        return t;
    }

    /** 物 {@code thing} を閉じる: 開いているフレームの命令が使うかもしれないので、それまでに溜めた命令の後に。 */
    private void release(AutoCloseable thing) {
        Runnable close = closing(thing);
        if (!frame.recordClose(close)) surface.release(close);
    }

    /** 溜めた命令が使わないテクスチャ {@code t} を、その装置のビューが描いている途中でも、ほかのビューから閉じる（BX-403）。 */
    public static void closeNow(GpuTexture t) {
        Texture mine = (Texture) t;
        if (mine.closed) return;
        mine.closed = true;
        mine.device().surface.releaseNow(closing(mine.real));
    }

    private static Runnable closing(AutoCloseable thing) {
        return () -> {
            try {
                thing.close();
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };
    }

    boolean recordWait(long fence) { return frame.recordWait(fence); }

    /** {@code t} が包む物（画像なら、中身を送り終えていること）。 */
    static GpuTexture real(GpuTexture t) {
        GpuTexture r = t == null ? null : ((Texture) t).real;
        if (t != null && r == null) throw new IllegalStateException("流せなかったフレームで作った画像");
        return r;
    }

    static GpuBuffer real(GpuBuffer b) { return b == null ? null : ((Buffer) b).real; }

    static GpuPipeline real(GpuPipeline p) { return ((Pipeline) p).real; }

    @Override public GpuCaps caps() { return caps; }

    @Override public int framesInFlight() { return framesInFlight; }

    @Override public long maxBufferBytes() { return maxBufferBytes; }

    @Override public Object shareGroup() { return shareGroup; }

    @Override public GpuBuffer createBuffer(BufferDesc desc) { return new Buffer(make(() -> real.createBuffer(desc))); }

    @Override
    public GpuBuffer createBuffer(BufferDesc desc, ByteBuffer memory) {
        return new Buffer(make(() -> real.createBuffer(desc, memory)));
    }

    @Override
    public GpuTexture createTexture(TextureDesc desc) {
        Texture t = new Texture(desc.width(), desc.height(), desc.format(), desc.samples(), desc.mipLevels());
        t.real = make(() -> real.createTexture(desc));
        return t;
    }

    /** 中身はフレームの命令より先に送る（書き換えないので順は変わらない）。別の装置が先に読むなら、その時に送る（{@link #shareTexture}）。 */
    @Override
    public GpuTexture createImage(TextureDesc desc, ByteBuffer pixels) {
        int bytes = GpuTexture.checkImage(desc, pixels);
        if (desc.width() > caps.maxTextureSize() || desc.height() > caps.maxTextureSize()) throw new IllegalArgumentException("texture too large: " + desc);
        Texture t = new Texture(desc.width(), desc.height(), desc.format(), 1, 1);
        frame.image(t, desc, pixels, bytes);
        return t;
    }

    @Override
    public GpuTexture shareTexture(GpuTexture texture) {
        Texture of = (Texture) texture;
        if (of.real == null) of.device().frame.sendImages(); // 別のビューが、描いている途中（まだ流していない）に作った画像
        Texture t = new Texture(of.w, of.h, of.format, 1, 1);
        t.real = make(() -> real.shareTexture(real(of)));
        return t;
    }

    /** ホストのテクスチャを包むのも、フレームの間なら溜めた命令と一緒に行う（持ち手の誤りは、このフレームの終わりに投げる）。 */
    @Override
    public GpuTexture wrapExternal(long nativeHandle, int width, int height) {
        Texture t = new Texture(width, height, TextureFormat.RGBA8, 1, 1);
        if (!frame.recordWrap(t, nativeHandle)) t.real = make(() -> real.wrapExternal(nativeHandle, width, height));
        return t;
    }

    @Override public GpuPipeline createPipeline(PipelineDesc desc) { return new Pipeline(desc, make(() -> real.createPipeline(desc))); }

    @Override public GpuPipeline sharePipeline(PipelineDesc desc, GpuPipeline of) { return new Pipeline(desc, make(() -> real.sharePipeline(desc, real(of)))); }

    @Override public GpuFrame beginFrame() { return frame.open(); }

    @Override public long nativeHandle(GpuTexture texture) { return real.nativeHandle(real(texture)); }

    /** 溜める画素の置き場を貸す（{@link LentFrame#staging}）。フレームの外なら null。 */
    public ByteBuffer staging(int bytes) { return frame.staging(bytes); }

    /** 何もしない: 包んだ装置は面（{@link LentSurface#close}）が閉じる。ホストが渡した装置はホストのもの。 */
    @Override public void close() { }

    /** {@link #real} のテクスチャの包み。形と使う範囲は自分で持ち、GPU の物は番の中だけで触る。 */
    final class Texture implements GpuTexture {
        /** 包む物（{@link #createImage} の画像と、フレームの間に包んだホストのテクスチャは、流すまで null）。 */
        GpuTexture real;
        final int w, h, samples;
        final TextureFormat format;
        private final int levels;
        private int uw, uh;
        private boolean closed;

        Texture(int w, int h, TextureFormat format, int samples, int levels) {
            this.w = this.uw = w;
            this.h = this.uh = h;
            this.format = format;
            this.samples = samples;
            this.levels = levels;
        }

        LentDevice device() { return LentDevice.this; }

        @Override public int width() { return w; }
        @Override public int height() { return h; }
        @Override public TextureFormat format() { return format; }
        @Override public int mipLevels() { return levels; }
        @Override public int usedWidth() { return uw; }
        @Override public int usedHeight() { return uh; }

        @Override
        public void use(int w, int h) {
            GpuTexture.checkUse(this, w, h);
            if (w == uw && h == uh) return;
            uw = w;
            uh = h;
            if (!frame.recordUse(this, w, h)) real(this).use(w, h);
        }

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            release(() -> {
                if (real != null) real.close();
            });
        }
    }

    /** {@link #real} のバッファの包み。書く場所と印は CPU の側のものなので、そのまま渡す。 */
    private final class Buffer implements GpuBuffer {
        final GpuBuffer real;
        private boolean closed;

        Buffer(GpuBuffer real) { this.real = real; }

        @Override public long size() { return real.size(); }
        @Override public BufferUsage usage() { return real.usage(); }
        @Override public ByteBuffer map() { return real.map(); }
        @Override public void markDirty(long offset, long length) { real.markDirty(offset, length); }

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            release(real);
        }
    }

    private final class Pipeline implements GpuPipeline {
        final GpuPipeline real;
        private final PipelineDesc desc;
        private boolean closed;

        Pipeline(PipelineDesc desc, GpuPipeline real) {
            this.desc = desc;
            this.real = real;
        }

        @Override public PipelineDesc desc() { return desc; }

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            release(real);
        }
    }
}
