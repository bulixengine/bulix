package io.github.bulixengine.core.l4_paint.gpu_renderer.host_lent_device;

import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.platform.gpu.GpuBindings;
import io.github.bulixengine.platform.gpu.GpuBuffer;
import io.github.bulixengine.platform.gpu.GpuFrame;
import io.github.bulixengine.platform.gpu.GpuPass;
import io.github.bulixengine.platform.gpu.GpuPipeline;
import io.github.bulixengine.platform.gpu.GpuTexture;
import io.github.bulixengine.platform.gpu.LoadOp;
import io.github.bulixengine.platform.gpu.ShaderProgram;
import io.github.bulixengine.platform.gpu.TextureDesc;
import org.jetbrains.annotations.Nullable;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * {@link LentDevice} の 1 フレーム（BX-398）: 描画器の命令を順のまま詰めて溜め（数は {@link #words}、物は {@link #things}、定数は {@link #constants}、
 * 送る画素は {@link StagedPixels}）、{@link #end} がホストの番の中で、包んだ装置の 1 フレームとして流す。1 件を 1 オブジェクトにせず、フレームごとに
 * 使い回す。
 *
 * <p>途中で流すのは 2 つのときだけ: 描いた画素を読み戻す（{@link #readback}）、送る画素が {@link StagedPixels#LIMIT} を超える（{@link #staging}）。
 * 流したところで包んだ装置のフレームは終わるので、番の外に開いたままのフレームは無い。流し切れなくても（番を断られた・途中の失敗）、溜めた「閉じる」は
 * 必ず番へ渡す。</p>
 */
final class LentFrame implements GpuFrame {
    /** 命令の種類（{@link #words} の頭の下位 8 ビット。上の 12 ビットずつが、続く数と物の数）。 */
    private static final int PASS = 0, BIND = 1, MESH = 2, BIAS = 3, DRAW = 4, DRAW_INDEXED = 5, END_PASS = 6, UPLOAD = 7, COPY = 8, CLOSE = 9, USE = 10, WAIT = 11, WRAP = 12;

    /** これから送る画像 1 枚。 */
    private record NewImage(LentDevice.Texture to, TextureDesc desc, Object chunk, int offset, int bytes) { }

    private final LentDevice device;
    private final LoadOp[] loads = LoadOp.values();
    private final Pass pass = new Pass();
    private final StagedPixels pixels = new StagedPixels();
    private final List<NewImage> images = new ArrayList<>();
    private int[] words = new int[1024];
    private Object[] things = new Object[256];
    private int nWords, nThings;
    /** 流している途中の、読む位置と、今の命令の終わりの位置。 */
    private int atWord, atThing, endWord, endThing;
    private ByteBuffer constants = ByteBuffer.allocateDirect(16 << 10).order(ByteOrder.nativeOrder());
    /** 流すときに渡す束（記録列の数 × テクスチャの数 × 定数の有無ごとに 1 つを使い回す。装置は {@code bind} の間だけ読む）。 */
    private GpuBindings[] shapes = new GpuBindings[0];
    private boolean open, inPass;

    LentFrame(LentDevice device) {
        this.device = device;
    }

    LentFrame open() {
        if (open) throw new IllegalStateException("フレームが開いたまま");
        open = true;
        return this;
    }

    // ------------------------------------------------------------------ 溜める

    private void outsidePass() {
        if (!open) throw new IllegalStateException("提出済みのフレーム");
        if (inPass) throw new IllegalStateException("パスが開いたまま");
    }

    private void head(int kind, int numbers, int objects) {
        if (words.length < nWords + 1 + numbers) words = Arrays.copyOf(words, Math.max(2 * words.length, nWords + 1 + numbers));
        if (things.length < nThings + objects) things = Arrays.copyOf(things, Math.max(2 * things.length, nThings + objects));
        words[nWords++] = kind | numbers << 8 | objects << 20;
    }

    private void word(int v) { words[nWords++] = v; }

    private void thing(@Nullable Object o) { things[nThings++] = o; }

    /** 物を閉じる仕事を、溜めた命令の後に置く。フレームの外なら偽。 */
    boolean recordClose(Runnable close) {
        if (!open) return false;
        head(CLOSE, 0, 1);
        thing(close);
        return true;
    }

    /** 使う範囲の変更を順のまま溜める。フレームの外なら偽。 */
    boolean recordUse(GpuTexture t, int w, int h) {
        if (!open) return false;
        head(USE, 2, 1);
        word(w);
        word(h);
        thing(t);
        return true;
    }

    /** ホストのテクスチャ {@code handle} を {@code t} が包む仕事を溜める（1 枚ごとに番を求めない）。フレームの外なら偽。 */
    boolean recordWrap(LentDevice.Texture t, long handle) {
        if (!open) return false;
        head(WRAP, 2, 1);
        word((int) (handle >>> 32));
        word((int) handle);
        thing(t);
        return true;
    }

    /** ホストの同期 {@code fence} を、続く命令に待たせる。フレームの外なら偽。 */
    boolean recordWait(long fence) {
        if (!open) return false;
        head(WAIT, 2, 0);
        word((int) (fence >>> 32));
        word((int) fence);
        return true;
    }

    /** 書き換えない画像 {@code t} の中身を置く（次に流すとき、最初に送る）。 */
    void image(LentDevice.Texture t, TextureDesc desc, ByteBuffer from, int bytes) {
        outsidePass();
        pixels.put(from, bytes);
        images.add(new NewImage(t, desc, pixels.chunk(), pixels.offset(), bytes));
    }

    /** 送る画素 {@code bytes} バイトを直に書く場所を貸す（そのまま {@link #upload} か {@code createImage} へ渡す）。フレームの外なら null。 */
    @Nullable
    ByteBuffer staging(int bytes) {
        if (!open) return null;
        if (!inPass && pixels.used() > 0 && pixels.used() + bytes > StagedPixels.LIMIT) play(null, null, null);
        return pixels.borrow(bytes);
    }

    @Override
    public GpuPass beginPass(GpuTexture target, LoadOp load, int clearArgb, int[] scissor) {
        return beginPass(target, null, load, clearArgb, 1f, scissor);
    }

    @Override
    public GpuPass beginPass(GpuTexture color, @Nullable GpuTexture depth, LoadOp load, int clearArgb, float clearDepth, int[] scissor) {
        outsidePass();
        int n = scissor == null ? 0 : 4 * GpuFrame.scissorRects(scissor, color.usedWidth(), color.usedHeight());
        head(PASS, 3 + n, 2);
        word(load.ordinal());
        word(clearArgb);
        word(Float.floatToRawIntBits(clearDepth));
        for (int i = 0; i < n; i++) word(scissor[i]);
        thing(color);
        thing(depth);
        inPass = true;
        return pass;
    }

    @Override
    public void upload(GpuTexture dst, int level, int x, int y, int w, int h, ByteBuffer from) {
        outsidePass();
        GpuTexture.checkContent(dst, ((LentDevice.Texture) dst).samples);
        GpuTexture.checkRegion(dst, level, x, y, w, h);
        int bytes = w * h * dst.format().bytesPerPixel;
        if (from.remaining() < bytes) throw new IllegalArgumentException("画素が足りない: " + from.remaining() + " < " + bytes);
        pixels.put(from, bytes);
        head(UPLOAD, 7, 2);
        word(level);
        word(x);
        word(y);
        word(w);
        word(h);
        word(pixels.offset());
        word(bytes);
        thing(dst);
        thing(pixels.chunk());
    }

    @Override
    public void copy(GpuTexture src, GpuTexture dst, int[] region) {
        outsidePass();
        GpuTexture.checkCopyable(src);
        if (src.format() != dst.format()) throw new IllegalArgumentException("形式が違う: " + src.format() + " / " + dst.format());
        GpuTexture.checkRegion(src, region[0], region[1], region[2], region[3]);
        GpuTexture.checkRegion(dst, region[0], region[1], region[2], region[3]);
        head(COPY, 4, 2);
        for (int i = 0; i < 4; i++) word(region[i]);
        thing(src);
        thing(dst);
    }

    /** ここまでの命令を流してから読む（読み終えるまで戻らない）。 */
    @Override
    public void readback(GpuTexture src, int[] region, ByteBuffer dst) {
        outsidePass();
        GpuTexture.checkContent(src, ((LentDevice.Texture) src).samples);
        GpuTexture.checkRegion(src, region[0], region[1], region[2], region[3]);
        if (dst.remaining() < region[2] * region[3] * src.format().bytesPerPixel) throw new IllegalArgumentException("出力が足りない");
        play(src, region, dst);
    }

    @Override
    public void end() {
        if (!open) throw new IllegalStateException("提出済みのフレーム");
        boolean left = inPass;
        if (left) pass.end();
        open = false;
        if (nWords > 0 || !images.isEmpty()) play(null, null, null);
        if (left) throw new IllegalStateException("パスが開いたまま"); // 終えてから知らせる
    }

    /** 開いているパス（1 度に 1 つだけなので使い回す）。 */
    private final class Pass implements GpuPass {
        private void live() {
            if (!inPass) throw new IllegalStateException("終えたパス");
        }

        @Override
        public void bind(GpuPipeline pipeline, GpuBindings b) {
            live();
            ShaderProgram shader = pipeline.desc().shader();
            GpuBuffer[] records = b.records();
            int images = shader.samplers().size();
            if (b.textures().length < images) throw new IllegalArgumentException("テクスチャが足りない: " + shader.id());
            int size = b.uniforms() == null ? 0 : b.uniforms().remaining(), at = constant(b.uniforms(), size);
            head(BIND, 4, 1 + records.length + images);
            word(records.length);
            word(images);
            word(at);
            word(size);
            thing(pipeline);
            for (GpuBuffer r : records) thing(r);
            for (int i = 0; i < images; i++) thing(b.textures()[i]);
        }

        @Override
        public void bindMesh(GpuBuffer vertices, GpuBuffer indices) {
            live();
            head(MESH, 0, 2);
            thing(vertices);
            thing(indices);
        }

        @Override
        public void depthBias(float factor, float units) {
            live();
            head(BIAS, 2, 0);
            word(Float.floatToRawIntBits(factor));
            word(Float.floatToRawIntBits(units));
        }

        @Override
        public void drawInstanced(int vertexCount, int instanceCount, int baseInstance) {
            live();
            head(DRAW, 3, 0);
            word(vertexCount);
            word(instanceCount);
            word(baseInstance);
        }

        @Override
        public void drawIndexedInstanced(int indexCount, long indexOffsetBytes, int instanceCount, int baseVertex, int baseInstance) {
            live();
            head(DRAW_INDEXED, 6, 0);
            word(indexCount);
            word((int) (indexOffsetBytes >>> 32));
            word((int) indexOffsetBytes);
            word(instanceCount);
            word(baseVertex);
            word(baseInstance);
        }

        @Override
        public void end() {
            live();
            inPass = false;
            head(END_PASS, 0, 0);
        }
    }

    /** 定数を写し、その位置（16 バイトに揃える）を返す。 */
    private int constant(@Nullable ByteBuffer from, int size) {
        if (size == 0) return 0;
        int at = constants.position() + 15 & ~15;
        if (constants.capacity() < at + size) {
            ByteBuffer more = ByteBuffer.allocateDirect(Math.max(2 * constants.capacity(), at + size)).order(ByteOrder.nativeOrder());
            more.put(constants.flip());
            constants = more;
            shapes = new GpuBindings[0]; // 前の置き場を指す束を捨てる
        }
        constants.put(at, from, from.position(), size).position(at + size);
        return at;
    }

    // ------------------------------------------------------------------ 流す

    /** 溜めた命令をホストの番の中で流して空にする。{@code read} があれば、最後にその領域を {@code into} へ読む。 */
    private void play(@Nullable GpuTexture read, int @Nullable [] region, @Nullable ByteBuffer into) {
        try {
            device.surface.play(() -> {
                GpuFrame to = device.real.beginFrame();
                OwnedResources undo = new OwnedResources();
                undo.own(to::end);
                try {
                    send(to);
                    run(to, undo);
                    if (read != null) to.readback(LentDevice.real(read), region, into);
                } catch (RuntimeException | Error e) {
                    undo.closeAfter(e);
                    throw e;
                }
                to.end();
            });
        } finally {
            closeRest();
            clear();
        }
    }

    /** 別の装置がこのフレームの画像を先に読む: 画像だけを今送る（溜めた命令は残す。書き換えない画像なので順は変わらない）。 */
    void sendImages() {
        if (images.isEmpty()) return;
        device.surface.now(() -> {
            GpuFrame to = device.real.beginFrame();
            OwnedResources undo = new OwnedResources();
            undo.own(to::end);
            try {
                send(to);
            } catch (RuntimeException | Error e) {
                undo.closeAfter(e);
                throw e;
            }
            to.end();
        });
    }

    /** 溜めた画像を作る（途中で失敗しても、送った分は一覧から外す: 同じ画像を 2 度作らない）。 */
    private void send(GpuFrame to) {
        int sent = 0;
        try {
            for (NewImage n : images) {
                n.to().real = device.real.createImage(n.desc(), StagedPixels.view(n.chunk(), n.offset(), n.bytes()));
                sent++;
            }
        } finally {
            images.subList(0, sent).clear();
        }
    }

    private int next() { return words[atWord++]; }

    private float real() { return Float.intBitsToFloat(next()); }

    private long wide() { return (long) next() << 32 | next() & 0xFFFFFFFFL; }

    private GpuTexture texture() { return LentDevice.real((GpuTexture) things[atThing++]); }

    private GpuBuffer buffer() { return LentDevice.real((GpuBuffer) things[atThing++]); }

    /** 命令を順に流す。開いているパスは {@code undo} が閉じる（途中で失敗したとき）。 */
    private void run(GpuFrame to, OwnedResources undo) {
        GpuPass on = null;
        AutoCloseable closePass = null;
        while (atWord < nWords) {
            int head = next();
            endWord = atWord + (head >>> 8 & 0xFFF);
            endThing = atThing + (head >>> 20);
            switch (head & 0xFF) {
                case PASS -> {
                    LoadOp load = loads[next()];
                    int argb = next();
                    float depth = real();
                    int[] scissor = null;
                    int n = (head >>> 8 & 0xFFF) - 3;
                    if (n > 0) {
                        scissor = Arrays.copyOfRange(words, atWord, atWord + n);
                        atWord += n;
                    }
                    GpuPass opened = on = to.beginPass(texture(), texture(), load, argb, depth, scissor);
                    undo.own(closePass = opened::end);
                }
                case BIND -> bind(on);
                case MESH -> on.bindMesh(buffer(), buffer());
                case BIAS -> on.depthBias(real(), real());
                case DRAW -> on.drawInstanced(next(), next(), next());
                case DRAW_INDEXED -> on.drawIndexedInstanced(next(), wide(), next(), next(), next());
                case END_PASS -> {
                    AutoCloseable done = closePass;
                    closePass = null;
                    undo.release(done);
                }
                case UPLOAD -> {
                    GpuTexture dst = texture();
                    Object chunk = things[atThing++];
                    int level = next(), x = next(), y = next(), w = next(), h = next(), at = next(), bytes = next();
                    to.upload(dst, level, x, y, w, h, StagedPixels.view(chunk, at, bytes));
                }
                case COPY -> to.copy(texture(), texture(), new int[]{next(), next(), next(), next()});
                case CLOSE -> ((Runnable) things[atThing++]).run();
                case USE -> texture().use(next(), next());
                case WAIT -> device.surface.waitInTurn(wide());
                case WRAP -> {
                    LentDevice.Texture t = (LentDevice.Texture) things[atThing++];
                    t.real = device.real.wrapExternal(wide(), t.w, t.h);
                }
                default -> throw new IllegalStateException("知らない命令: " + head);
            }
        }
    }

    private void bind(GpuPass on) {
        GpuPipeline p = LentDevice.real((GpuPipeline) things[atThing++]);
        int records = next(), images = next(), at = next(), size = next();
        GpuBindings b = shape(records, images, size > 0);
        for (int i = 0; i < records; i++) b.records()[i] = buffer();
        for (int i = 0; i < images; i++) b.textures()[i] = texture();
        if (size > 0) b.uniforms().limit(at + size).position(at);
        on.bind(p, b);
    }

    private GpuBindings shape(int records, int images, boolean uniforms) {
        for (GpuBindings b : shapes) {
            if (b.records().length == records && b.textures().length == images && b.uniforms() != null == uniforms) {
                if (uniforms) b.uniforms().clear();
                return b;
            }
        }
        GpuBindings made = new GpuBindings(new GpuBuffer[records], new GpuTexture[images],
                uniforms ? constants.duplicate().order(ByteOrder.nativeOrder()).clear() : null);
        shapes = Arrays.copyOf(shapes, shapes.length + 1);
        shapes[shapes.length - 1] = made;
        return made;
    }

    /**
     * 流し切れなかった: 失敗した命令より後は捨て、「閉じる」だけを番へ渡す（使う範囲は包んだ物へ写しておく）。流し切っていれば何も残っていない。
     */
    private void closeRest() {
        for (int w = endWord, t = endThing; w < nWords; ) {
            int head = words[w++];
            if ((head & 0xFF) == CLOSE) device.surface.release((Runnable) things[t]);
            if ((head & 0xFF) == USE && ((LentDevice.Texture) things[t]).real != null) ((LentDevice.Texture) things[t]).real.use(words[w], words[w + 1]);
            w += head >>> 8 & 0xFFF;
            t += head >>> 20;
        }
    }

    private void clear() {
        Arrays.fill(things, 0, nThings, null);
        for (GpuBindings b : shapes) {
            Arrays.fill(b.records(), null);
            Arrays.fill(b.textures(), null);
        }
        nWords = nThings = atWord = atThing = endWord = endThing = 0;
        images.clear();
        constants.clear();
        pixels.clear();
    }

    /** 溜めている命令と画素の置き場のバイト（試験）。 */
    long heldBytes() { return 4L * words.length + 8L * things.length + constants.capacity() + pixels.held(); }
}
