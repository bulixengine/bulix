package io.github.bulixengine.spi.gpu;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.shader_sources.ShaderPrograms;
import io.github.bulixengine.spi.gpu.description.BlendOp;
import io.github.bulixengine.spi.gpu.description.BufferDesc;
import io.github.bulixengine.spi.gpu.description.BufferUsage;
import io.github.bulixengine.spi.gpu.description.CompareOp;
import io.github.bulixengine.spi.gpu.description.CullMode;
import io.github.bulixengine.spi.gpu.description.FilterMode;
import io.github.bulixengine.spi.gpu.description.LoadOp;
import io.github.bulixengine.spi.gpu.description.PipelineDesc;
import io.github.bulixengine.spi.gpu.description.ShaderProgram;
import io.github.bulixengine.spi.gpu.description.TextureDesc;
import io.github.bulixengine.spi.gpu.description.TextureFormat;
import io.github.bulixengine.spi.gpu.description.VertexAttr;
import io.github.bulixengine.spi.gpu.description.VertexFormat;
import io.github.bulixengine.spi.gpu.description.VertexLayout;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.jupiter.api.Test;

/**
 * {@link GpuDevice} が満たすべき振る舞い（BX-092）。{@link RecordingGpuDevice}（GL 不要）と GL 実装の両方へ同じ検査を通す。
 * 座標は左上原点・画素は RGBA8 の事前乗算。
 */
public abstract class GpuDeviceContract {
    /** 検査する実装を作る（使えなければ assumption で中断）。 */
    protected abstract GpuDevice open();

    /** {@code d} と物を分け合えるもう 1 つの装置（試験が {@code d} より先に閉じる）。 */
    protected abstract GpuDevice peer(GpuDevice d);

    /** 図形の命令で画素が変わる装置か（記録だけの装置は偽）。 */
    protected boolean draws() { return true; }

    protected void closeDevice(GpuDevice d) {
        d.close();
    }

    /** {@code w × h} の、1 画素ごとに違う RGBA の並び。 */
    private static ByteBuffer pattern(int w, int h, int seed) {
        ByteBuffer b = ByteBuffer.allocateDirect(w * h * 4);
        for (int i = 0; i < w * h; i++) b.putInt(((i * 5 + seed) & 0xFF) << 24 | ((i * 3) & 0xFF) << 16 | (seed & 0xFF) << 8 | 0xFF);
        return b.flip();
    }

    private static void assertPattern(GpuDevice d, GpuTexture t, int seed, String what) {
        byte[] want = new byte[t.width() * t.height() * 4];
        pattern(t.width(), t.height(), seed).get(want);
        assertArrayEquals(want, readAll(d, t, new int[]{0, 0, t.width(), t.height()}), what);
    }

    /** {@code p}（{@code tex} のシェーダー）で {@code src} を新しい描画先へ描き、模様 {@code seed} が出ることを確かめる。 */
    private void assertDraws(GpuDevice d, GpuPipeline p, GpuTexture src, int seed, String what) {
        int w = src.width(), h = src.height();
        GpuTexture to = d.createTexture(TextureDesc.rgba8(w, h, true));
        GpuFrame f = d.beginFrame();
        GpuPass pass = f.beginPass(to, LoadOp.CLEAR, 0, null);
        ByteBuffer u = ByteBuffer.allocateDirect(p.desc().shader().uniformBytes()).order(ByteOrder.nativeOrder());
        u.putFloat(0).putFloat(0).putFloat(w).putFloat(h).putFloat(w).putFloat(h).putFloat(1f).flip();
        pass.bind(p, new GpuBindings(new GpuBuffer[0], new GpuTexture[]{src}, u));
        pass.drawInstanced(4, 1, 0);
        pass.end();
        f.end();
        if (draws()) assertPattern(d, to, seed, what);
        to.close();
    }

    /** 描く命令は、それぞれの定数を読む（BX-405B）: 1 フレームの命令が多くても、GPU が読み終える前に次のフレームが書いても、混ざらない。 */
    @Test
    void everyDrawReadsItsOwnConstants() {
        GpuDevice d = open();
        try {
            assertEveryDrawReadsItsOwnConstants(d);
        } finally {
            closeDevice(d);
        }
    }

    /** 1 画素ずつ、不透明度だけが違う命令で埋める。6 フレームを続けて送り、最後にまとめて読む。 */
    protected final void assertEveryDrawReadsItsOwnConstants(GpuDevice d) {
        int w = 40, h = 20;
        GpuTexture white = d.createTexture(TextureDesc.rgba8(w, h, true));
        clear(d, white, 0xFFFFFFFF, null);
        GpuPipeline p = d.createPipeline(new PipelineDesc(ShaderPrograms.TEX, BlendOp.NONE));
        ByteBuffer u = ByteBuffer.allocateDirect(ShaderPrograms.TEX.uniformBytes()).order(ByteOrder.nativeOrder());
        GpuBindings all = new GpuBindings(new GpuBuffer[0], new GpuTexture[]{white}, u);
        GpuTexture[] to = new GpuTexture[6];
        for (int k = 0; k < to.length; k++) {
            to[k] = d.createTexture(TextureDesc.rgba8(w, h, true));
            GpuFrame f = d.beginFrame();
            GpuPass pass = f.beginPass(to[k], LoadOp.CLEAR, 0, null);
            for (int i = 0; i < w * h; i++) {
                int x = i % w, y = i / w;
                u.putFloat(0, x).putFloat(4, y).putFloat(8, x + 1).putFloat(12, y + 1).putFloat(16, w).putFloat(20, h).putFloat(24, level(i, k) / 255f);
                pass.bind(p, all);
                pass.drawInstanced(4, 1, 0);
            }
            pass.end();
            f.end();
        }
        for (int k = 0; draws() && k < to.length; k++) {
            byte[] out = readAll(d, to[k], new int[]{0, 0, w, h});
            for (int i = 0; i < w * h; i++) assertEquals(level(i, k) * 0x01010101, px(out, w, i % w, i / w), k + " 枚目の " + i + " 番目の命令");
        }
    }

    private static int level(int draw, int frame) { return (draw * 7 + frame * 31) & 0xFF; }

    /** 描く口（BX-403）: シェーダーの組み立てを同じ組の別の装置と分け合え、重ね方は違ってよく、作った側が閉じても残る。 */
    @Test
    void aPipelineSharesItsShaderWithAnotherDeviceOfTheGroupAndOutlivesItsMaker() {
        GpuDevice d = open();
        try {
            GpuDevice other = peer(d);
            try {
                PipelineDesc over = new PipelineDesc(ShaderPrograms.TEX, BlendOp.PREMULTIPLIED), copy = new PipelineDesc(ShaderPrograms.TEX, BlendOp.NONE);
                GpuFrame f = d.beginFrame();
                GpuTexture here = d.createImage(TextureDesc.rgba8(13, 7, false), pattern(13, 7, 40));
                f.end();
                f = other.beginFrame();
                GpuTexture there = other.createImage(TextureDesc.rgba8(13, 7, false), pattern(13, 7, 90));
                f.end();
                GpuPipeline first = d.createPipeline(over);
                f = d.beginFrame(); // 分け合うのは、作った側のフレームの間でもよい
                GpuPipeline shared = other.sharePipeline(copy, first);
                f.end();
                assertEquals(copy, shared.desc());
                assertDraws(other, shared, there, 90, "作った側が 1 度も描いていないうちに描ける");
                assertDraws(d, first, here, 40, "作った側");
                GpuPipeline same = other.sharePipeline(over, shared); // 同じ装置の中でも
                assertDraws(other, same, there, 90, "同じ装置の別の重ね方");
                first.close();
                for (int i = 0; i < 5; i++) d.beginFrame().end(); // 作った側の後始末が全て済む
                shared.close();
                assertDraws(other, same, there, 90, "作った側が閉じても残る");
                GpuPipeline back = d.sharePipeline(copy, same);
                same.close();
                for (int i = 0; i < 5; i++) other.beginFrame().end();
                assertDraws(d, back, here, 40, "分け合った物からも分け合える");
                assertThrows(IllegalArgumentException.class, () -> d.sharePipeline(new PipelineDesc(ShaderPrograms.FX, BlendOp.NONE), back), "シェーダーが違う");
                back.close();
                here.close();
                there.close();
            } finally {
                other.close();
            }
        } finally {
            closeDevice(d);
        }
    }

    /** 画像（BX-396）: 作ったフレームの間から読め、同じ組の別の装置で分け合え、作った側が閉じても残る。 */
    @Test
    void anImageIsSharedWithAnotherDeviceOfTheGroupAndOutlivesItsMaker() {
        GpuDevice d = open();
        try {
            GpuDevice other = peer(d);
            try {
                assertEquals(d.shareGroup(), other.shareGroup());
                GpuFrame f = d.beginFrame();
                GpuTexture first = d.createImage(TextureDesc.rgba8Linear(13, 7, false), pattern(13, 7, 40));
                GpuTexture second = d.createImage(TextureDesc.rgba8Linear(13, 7, false), pattern(13, 7, 90)); // 1 フレームに何枚でも
                ByteBuffer now = ByteBuffer.allocateDirect(13 * 7 * 4);
                f.readback(first, new int[]{0, 0, 13, 7}, now);
                GpuFrame g = other.beginFrame(); // 作った側のフレームがまだ開いている間に、分け合って読む
                GpuTexture shared = other.shareTexture(first);
                assertEquals(13, shared.width());
                assertEquals(7, shared.height());
                g.end();
                assertPattern(other, shared, 40, "作った側の提出を待たずに読める");
                f.end();
                assertPattern(d, second, 90, "2 枚目");
                first.close();
                second.close();
                for (int i = 0; i < 5; i++) d.beginFrame().end(); // 作った側の後始末が全て済む
                assertPattern(other, shared, 40, "作った側が閉じても残る");
                f = d.beginFrame();
                GpuTexture back = d.shareTexture(shared);
                f.end();
                shared.close();
                for (int i = 0; i < 5; i++) other.beginFrame().end();
                assertPattern(d, back, 40, "分け合った物からも分け合える");
                back.close();
                for (int i = 0; i < 5; i++) d.beginFrame().end();
            } finally {
                other.close();
            }
        } finally {
            closeDevice(d);
        }
    }

    @Test
    void anImageIsNeverWrittenAgain() {
        GpuDevice d = open();
        try {
            GpuTexture src = d.createTexture(TextureDesc.rgba8Linear(4, 4, true));
            clear(d, src, 0xFF112233, null);
            GpuFrame f = d.beginFrame();
            GpuTexture image = d.createImage(TextureDesc.rgba8Linear(4, 4, false), pattern(4, 4, 7));
            assertThrows(RuntimeException.class, () -> f.upload(image, 0, 0, 4, 4, pattern(4, 4, 8)));
            assertThrows(RuntimeException.class, () -> f.copy(src, image, new int[]{0, 0, 4, 4}));
            assertThrows(IllegalArgumentException.class, () -> d.createImage(TextureDesc.rgba8Linear(4, 4, true), pattern(4, 4, 1)), "描画先");
            assertThrows(IllegalArgumentException.class, () -> d.createImage(TextureDesc.rgba8Linear(4, 4, false), pattern(3, 4, 1)), "足りない画素");
            GpuTexture plain = d.createTexture(TextureDesc.rgba8Linear(4, 4, false));
            assertThrows(RuntimeException.class, () -> d.shareTexture(plain), "画像でも描画先でもない");
            f.end();
            assertPattern(d, image, 7, "中身は変わらない");
            image.close();
        } finally {
            closeDevice(d);
        }
    }

    /**
     * 描画先（BX-403。作業用の層）: 命令が 1 本の列に並ぶ装置どうしで、1 つの中身を交互に描いて読む。使う範囲は物ごとで、最後の 1 つを閉じるまで残る。
     */
    @Test
    void aTargetIsSharedWithAnotherDeviceOfTheGroupAndOutlivesItsMaker() {
        GpuDevice d = open();
        try {
            GpuDevice other = peer(d);
            try {
                int[] all = {0, 0, 16, 16};
                GpuTexture mine = d.createTexture(TextureDesc.rgba8Linear(16, 16, true));
                GpuTexture theirs = other.shareTexture(mine); // まだ 1 度も描いていないうちに
                assertEquals(16, theirs.width());
                assertEquals(TextureFormat.RGBA8, theirs.format());
                clear(d, mine, 0xFF112233, null);
                assertEquals(0x112233FF, px(readAll(other, theirs, all), 16, 5, 9), "作った側が描いたもの");
                clear(other, theirs, 0xFF445566, null);
                assertEquals(0x445566FF, px(readAll(d, mine, all), 16, 5, 9), "分け合った側が描いたもの");
                theirs.use(8, 4);
                assertEquals(16, mine.usedWidth(), "使う範囲は物ごと");
                clear(other, theirs, 0xFF778899, null);
                byte[] now = readAll(d, mine, all);
                int small = 0;
                for (int i = 0; i < 256; i++) if (px(now, 16, i & 15, i >> 4) == 0x778899FF) small++;
                assertEquals(32, small, "使う範囲だけを描いた");
                mine.close();
                for (int i = 0; i < 5; i++) d.beginFrame().end(); // 作った側の後始末が全て済む
                theirs.use(16, 16);
                clear(other, theirs, 0xFF010203, null);
                GpuTexture back = d.shareTexture(theirs);
                theirs.close();
                for (int i = 0; i < 5; i++) other.beginFrame().end();
                assertEquals(0x010203FF, px(readAll(d, back, all), 16, 15, 15), "作った側が閉じても残り、分け合った物からも分け合える");
                clear(d, back, 0xFF0A0B0C, null);
                assertEquals(0x0A0B0CFF, px(readAll(d, back, all), 16, 0, 0), "描き続けられる");
                back.close();
                GpuTexture deep = d.createTexture(new TextureDesc(16, 16, TextureFormat.DEPTH24, true, 1));
                assertThrows(RuntimeException.class, () -> other.shareTexture(deep), "色の描画先だけ");
                deep.close();
            } finally {
                other.close();
            }
        } finally {
            closeDevice(d);
        }
    }

    protected static byte[] readAll(GpuDevice d, GpuTexture t, int[] region) {
        GpuFrame f = d.beginFrame();
        ByteBuffer out = ByteBuffer.allocateDirect(region[2] * region[3] * t.format().bytesPerPixel);
        f.readback(t, region, out);
        f.end();
        byte[] b = new byte[out.position()];
        out.flip();
        out.get(b);
        return b;
    }

    protected static int px(byte[] rgba, int w, int x, int y) {
        int o = (y * w + x) * 4;
        return ((rgba[o] & 0xFF) << 24) | ((rgba[o + 1] & 0xFF) << 16) | ((rgba[o + 2] & 0xFF) << 8) | (rgba[o + 3] & 0xFF);
    }

    protected static void clear(GpuDevice d, GpuTexture t, int argb, int[] scissor) {
        GpuFrame f = d.beginFrame();
        f.beginPass(t, LoadOp.CLEAR, argb, scissor).end();
        f.end();
    }

    /**
     * 大きさが揃っていない（64 の倍数でない）バッファも、{@link GpuBuffer#map()} は求めた大きさの全体を書ける（BX-259 ⑤: FFM 版の Vulkan の
     * 写しを {@code alignedSlice} で揃えたとき末尾まで切り詰められ、頂点バッファが足りなくなった）。
     */
    @Test
    void buffersOfAnySizeMapTheirWholeSize() {
        GpuDevice d = open();
        try {
            for (BufferUsage usage : BufferUsage.values()) {
                for (long size : new long[]{1, 4, 63, 65, 100, 27_792}) {
                    GpuBuffer b = d.createBuffer(new BufferDesc(size, usage));
                    try {
                        ByteBuffer m = b.map();
                        assertEquals(size, b.size(), usage + " " + size);
                        assertTrue(m.capacity() >= size, usage + " " + size + " の写しが " + m.capacity() + " バイトしかない");
                        m.put((int) size - 1, (byte) 7); // 最後のバイトまで書ける
                        b.markDirty(0, size);
                    } finally {
                        b.close();
                    }
                }
            }
        } finally {
            closeDevice(d);
        }
    }

    /** 呼び手のメモリを渡したバッファは、それをそのまま {@link GpuBuffer#map()} にする（大きさの違うもの・ヒープのものは断る）。 */
    @Test
    void aBufferCanUseTheCallersMemory() {
        GpuDevice d = open();
        try {
            for (BufferUsage usage : new BufferUsage[]{BufferUsage.VERTEX, BufferUsage.INDEX, BufferUsage.RECORD}) {
                ByteBuffer mine = ByteBuffer.allocateDirect(4096).order(java.nio.ByteOrder.nativeOrder());
                GpuBuffer b = d.createBuffer(new BufferDesc(4096, usage), mine);
                assertSame(mine, b.map(), usage + " の写しを別に持たない");
                b.markDirty(64, 128);
                b.close();
            }
            BufferDesc desc = new BufferDesc(4096, BufferUsage.VERTEX);
            assertThrows(IllegalArgumentException.class, () -> d.createBuffer(desc, ByteBuffer.allocateDirect(4095).order(java.nio.ByteOrder.nativeOrder())));
            assertThrows(IllegalArgumentException.class, () -> d.createBuffer(desc, ByteBuffer.allocate(4096).order(java.nio.ByteOrder.nativeOrder())));
        } finally {
            closeDevice(d);
        }
    }

    /** 閉じた資源は装置も手放す（閉じるたびに作り直す使い手で、呼び手のメモリや画像の入れ物が装置の一覧に溜まらない）。 */
    @Test
    void closedResourcesAreForgottenByTheDevice() throws InterruptedException {
        GpuDevice d = open();
        try {
            java.util.List<java.lang.ref.WeakReference<Object>> gone = closedResources(d);
            GpuTexture other = d.createTexture(TextureDesc.rgba8(8, 6, true));
            for (int i = 0; i <= d.framesInFlight() + 1; i++) clear(d, other, 0, null); // GPU が使い終わる
            for (int i = 0; i < 50 && gone.stream().anyMatch(r -> r.get() != null); i++) {
                System.gc();
                Thread.sleep(5);
            }
            for (var r : gone) assertNull(r.get(), "閉じた後も装置が持つ");
        } finally {
            closeDevice(d);
        }
    }

    private static java.util.List<java.lang.ref.WeakReference<Object>> closedResources(GpuDevice d) {
        ByteBuffer mine = ByteBuffer.allocateDirect(4096).order(java.nio.ByteOrder.nativeOrder());
        GpuBuffer b = d.createBuffer(new BufferDesc(4096, BufferUsage.VERTEX), mine);
        GpuTexture t = d.createTexture(TextureDesc.rgba8(8, 6, true));
        clear(d, t, 0, null);
        b.close();
        t.close();
        return java.util.List.of(new java.lang.ref.WeakReference<>(mine), new java.lang.ref.WeakReference<>(t));
    }

    @Test
    void clearFillsTheWholeTarget() {
        GpuDevice d = open();
        try {
            GpuTexture t = d.createTexture(TextureDesc.rgba8(8, 6, true));
            clear(d, t, 0xFF336699, null);
            byte[] all = readAll(d, t, new int[]{0, 0, 8, 6});
            for (int y = 0; y < 6; y++) for (int x = 0; x < 8; x++) assertEquals(0x336699FF, px(all, 8, x, y), x + "," + y);
        } finally {
            closeDevice(d);
        }
    }

    @Test
    void scissoredClearTouchesOnlyTheRegionWithATopLeftOrigin() {
        GpuDevice d = open();
        try {
            GpuTexture t = d.createTexture(TextureDesc.rgba8(8, 6, true));
            clear(d, t, 0x00000000, null);
            clear(d, t, 0xFFFF0000, new int[]{2, 1, 3, 2}); // x 2..4, y 1..2（上から数える）
            byte[] all = readAll(d, t, new int[]{0, 0, 8, 6});
            for (int y = 0; y < 6; y++) {
                for (int x = 0; x < 8; x++) {
                    boolean inside = x >= 2 && x < 5 && y >= 1 && y < 3;
                    assertEquals(inside ? 0xFF0000FF : 0x00000000, px(all, 8, x, y), x + "," + y);
                }
            }
        } finally {
            closeDevice(d);
        }
    }

    /** BX-276: 鋏は互いに重ならない矩形の列で、消すパスは矩形ごとに消し、矩形の間（と外）は残す。 */
    @Test
    void multiRectScissoredClearTouchesOnlyTheRects() {
        GpuDevice d = open();
        try {
            GpuTexture t = d.createTexture(TextureDesc.rgba8(8, 6, true));
            clear(d, t, 0x00000000, null);
            clear(d, t, 0xFF0000FF, new int[]{0, 0, 2, 2, 5, 3, 3, 2, 3, 0, 1, 1}); // 左上 2×2・右下 3×2・(3,0) の 1 画素
            byte[] all = readAll(d, t, new int[]{0, 0, 8, 6});
            for (int y = 0; y < 6; y++) {
                for (int x = 0; x < 8; x++) {
                    boolean inside = (x < 2 && y < 2) || (x >= 5 && y >= 3 && y < 5) || (x == 3 && y == 0);
                    assertEquals(inside ? 0x0000FFFF : 0x00000000, px(all, 8, x, y), x + "," + y);
                }
            }
        } finally {
            closeDevice(d);
        }
    }

    /** BX-276: 重なる矩形・長さが 4 の倍数でない鋏・上限を超える数の矩形・描画先の外の矩形は断る（重なると描く命令を 2 度重ねる）。 */
    @Test
    void overlappingOrMalformedScissorRectsAreRejected() {
        GpuDevice d = open();
        try {
            GpuTexture t = d.createTexture(TextureDesc.rgba8(8, 6, true));
            int[][] bad = {
                    {0, 0, 4, 4, 3, 3, 2, 2},
                    {0, 0, 4},
                    {},
                    {0, 0, 9, 1},
                    new int[4 * (GpuFrame.MAX_SCISSOR_RECTS + 1)],
            };
            for (int[] sc : bad) {
                GpuFrame f = d.beginFrame();
                try {
                    assertThrows(IllegalArgumentException.class, () -> f.beginPass(t, LoadOp.CLEAR, 0, sc), java.util.Arrays.toString(sc));
                } finally {
                    f.end();
                }
            }
        } finally {
            closeDevice(d);
        }
    }

    @Test
    void loadKeepsThePreviousContents() {
        GpuDevice d = open();
        try {
            GpuTexture t = d.createTexture(TextureDesc.rgba8(4, 4, true));
            clear(d, t, 0xFF00FF00, null);
            GpuFrame f = d.beginFrame();
            f.beginPass(t, LoadOp.LOAD, 0xFFFF0000, null).end();
            f.end();
            assertEquals(0x00FF00FF, px(readAll(d, t, new int[]{0, 0, 4, 4}), 4, 3, 3));
        } finally {
            closeDevice(d);
        }
    }

    @Test
    void uploadThenReadbackRoundTripsWithTheFirstRowOnTop() {
        GpuDevice d = open();
        try {
            GpuTexture t = d.createTexture(TextureDesc.rgba8(8, 6, true));
            clear(d, t, 0x00000000, null);
            ByteBuffer src = ByteBuffer.allocateDirect(4 * 3 * 4);
            for (int y = 0; y < 3; y++) for (int x = 0; x < 4; x++) src.put((byte) (x * 10 + 1)).put((byte) (y * 10 + 2)).put((byte) 7).put((byte) 255);
            src.flip();
            GpuFrame f = d.beginFrame();
            f.upload(t, 2, 1, 4, 3, src);
            f.end();
            byte[] all = readAll(d, t, new int[]{0, 0, 8, 6});
            for (int y = 0; y < 3; y++) {
                for (int x = 0; x < 4; x++) {
                    assertEquals(((x * 10 + 1) << 24) | ((y * 10 + 2) << 16) | (7 << 8) | 255, px(all, 8, 2 + x, 1 + y), x + "," + y);
                }
            }
            assertEquals(0, px(all, 8, 1, 1), "外側は触らない");
            assertEquals(0, px(all, 8, 2, 0));
            assertEquals(0, px(all, 8, 2, 4));
        } finally {
            closeDevice(d);
        }
    }

    @Test
    void copyMovesARegionToTheSamePosition() {
        GpuDevice d = open();
        try {
            GpuTexture a = d.createTexture(TextureDesc.rgba8(8, 6, true));
            GpuTexture b = d.createTexture(TextureDesc.rgba8(8, 6, true));
            clear(d, a, 0xFF000000, null);
            clear(d, a, 0xFF0000FF, new int[]{1, 4, 3, 2}); // 下寄りの青
            clear(d, b, 0x00000000, null);
            GpuFrame f = d.beginFrame();
            f.copy(a, b, new int[]{0, 3, 8, 3}); // 下半分
            f.end();
            byte[] all = readAll(d, b, new int[]{0, 0, 8, 6});
            assertEquals(0, px(all, 8, 1, 2), "領域の外はそのまま");
            assertEquals(0x000000FF, px(all, 8, 0, 3), "黒（コピーされた）");
            assertEquals(0x0000FFFF, px(all, 8, 1, 4), "青の位置が上下反転していない");
            assertEquals(0x0000FFFF, px(all, 8, 3, 5));
            assertEquals(0x000000FF, px(all, 8, 4, 4));
        } finally {
            closeDevice(d);
        }
    }

    /**
     * BX-313H: 使う範囲（{@link GpuTexture#use}）を物理寸法より小さくしたテクスチャは、消す・鋏・上げる・写す・読み戻すの全てで、その大きさの
     * テクスチャとして左上原点で働く（物理寸法の違う 2 枚の間の写しも同じ位置）。範囲の外の領域・鋏は断る。
     */
    @Test
    void aUsedRangeBehavesLikeATextureOfThatSize() {
        GpuDevice d = open();
        try {
            GpuTexture a = d.createTexture(TextureDesc.rgba8(16, 12, true));
            GpuTexture b = d.createTexture(TextureDesc.rgba8(24, 9, true));
            a.use(8, 6);
            b.use(8, 6);
            assertEquals(16, a.width(), "物理寸法は変わらない");
            assertEquals(8, a.usedWidth());
            assertEquals(6, b.usedHeight());
            clear(d, a, 0xFF000000, null);
            clear(d, a, 0xFF0000FF, new int[]{1, 4, 3, 2}); // 下寄りの青（上から数える）
            ByteBuffer src = ByteBuffer.allocateDirect(4 * 2 * 4);
            for (int i = 0; i < 4; i++) src.put((byte) (40 + i)).put((byte) 0).put((byte) 0).put((byte) 255);
            src.flip();
            GpuFrame f = d.beginFrame();
            f.upload(a, 6, 0, 2, 2, src); // 右上の 2×2
            f.end();
            byte[] all = readAll(d, a, new int[]{0, 0, 8, 6});
            assertEquals(0x000000FF, px(all, 8, 0, 0), "消す範囲は使う範囲の全部");
            assertEquals(0x0000FFFF, px(all, 8, 1, 4), "鋏は使う範囲の左上原点");
            assertEquals(0x0000FFFF, px(all, 8, 3, 5));
            assertEquals(0x000000FF, px(all, 8, 1, 3));
            assertEquals((40 << 24) | 255, px(all, 8, 6, 0), "上げた先頭の行は上");
            assertEquals((43 << 24) | 255, px(all, 8, 7, 1));
            clear(d, b, 0x00000000, null);
            f = d.beginFrame();
            f.copy(a, b, new int[]{0, 3, 8, 3}); // 下半分を物理寸法の違う層へ
            f.end();
            byte[] copied = readAll(d, b, new int[]{0, 0, 8, 6});
            assertEquals(0, px(copied, 8, 1, 2), "領域の外はそのまま");
            assertEquals(0x0000FFFF, px(copied, 8, 1, 4), "写しは同じ位置（物理寸法が違っても）");
            assertEquals(0x000000FF, px(copied, 8, 4, 4));
            GpuFrame g = d.beginFrame();
            try {
                assertThrows(IllegalArgumentException.class, () -> g.readback(a, new int[]{0, 0, 9, 6}, ByteBuffer.allocateDirect(9 * 6 * 4)),
                        "使う範囲の外の領域");
                assertThrows(IllegalArgumentException.class, () -> g.beginPass(a, LoadOp.CLEAR, 0, new int[]{0, 0, 8, 7}), "使う範囲の外の鋏");
            } finally {
                g.end();
            }
            assertThrows(IllegalArgumentException.class, () -> a.use(17, 6), "物理寸法を超える範囲");
            assertThrows(IllegalArgumentException.class, () -> a.use(0, 6));
            a.use(16, 12); // 全部へ戻せる
            clear(d, a, 0xFF00FF00, null);
            byte[] whole = readAll(d, a, new int[]{0, 0, 16, 12});
            assertEquals(0x00FF00FF, px(whole, 16, 15, 11), "全部を使えば全部を消す");
            a.close();
            b.close();
        } finally {
            closeDevice(d);
        }
    }

    @Test
    void singleChannelTexturesRoundTrip() {
        GpuDevice d = open();
        try {
            GpuTexture t = d.createTexture(new TextureDesc(4, 2, TextureFormat.R8, true, 1));
            ByteBuffer src = ByteBuffer.allocateDirect(8);
            for (int i = 0; i < 8; i++) src.put((byte) (i * 30));
            src.flip();
            GpuFrame f = d.beginFrame();
            f.upload(t, 0, 0, 4, 2, src);
            ByteBuffer out = ByteBuffer.allocateDirect(8);
            f.readback(t, new int[]{0, 0, 4, 2}, out);
            f.end();
            for (int i = 0; i < 8; i++) assertEquals(i * 30, out.get(i) & 0xFF, "i=" + i);
        } finally {
            closeDevice(d);
        }
    }

    /** 命令を積む途中で失敗した持ち主のために、パスを閉じずに終えてもフレームは終わり（投げて知らせる）、続きのフレームは前に描いた画素を読める。 */
    @Test
    void aFrameEndsEvenWithAnOpenPass() {
        GpuDevice d = open();
        try {
            GpuTexture t = d.createTexture(TextureDesc.rgba8(2, 2, true));
            GpuFrame f = d.beginFrame();
            GpuPass p = f.beginPass(t, LoadOp.CLEAR, 0xFF336699, null);
            assertThrows(IllegalStateException.class, f::end, "閉じていないパスを知らせる");
            assertThrows(IllegalStateException.class, f::end, "もう終えた");
            assertThrows(IllegalStateException.class, () -> p.drawInstanced(4, 1, 0), "フレームと一緒に終えたパス");
            byte[] px = readAll(d, t, new int[]{0, 0, 2, 2});
            assertEquals(0x33, px[0] & 0xFF);
            assertEquals(0xFF, px[3] & 0xFF);
            t.close();
        } finally {
            closeDevice(d);
        }
    }

    @Test
    void framesAndPassesCannotOverlap() {
        GpuDevice d = open();
        try {
            GpuTexture t = d.createTexture(TextureDesc.rgba8(4, 4, true));
            GpuFrame f = d.beginFrame();
            assertThrows(IllegalStateException.class, d::beginFrame, "フレームは 1 つずつ");
            GpuPass p = f.beginPass(t, LoadOp.CLEAR, 0, null);
            assertThrows(IllegalStateException.class, () -> f.upload(t, 0, 0, 1, 1, ByteBuffer.allocateDirect(4)), "パスの途中で別の命令は入れられない");
            p.end();
            f.end();
            assertThrows(IllegalStateException.class, () -> f.beginPass(t, LoadOp.LOAD, 0, null), "提出後は使えない");
            d.beginFrame().end(); // 次のフレームは開ける
        } finally {
            closeDevice(d);
        }
    }

    @Test
    void regionsOutsideTheTextureAreRejected() {
        GpuDevice d = open();
        try {
            GpuTexture t = d.createTexture(TextureDesc.rgba8(4, 4, true));
            GpuFrame f = d.beginFrame();
            assertThrows(IllegalArgumentException.class, () -> f.readback(t, new int[]{2, 2, 4, 4}, ByteBuffer.allocateDirect(64)));
            assertThrows(IllegalArgumentException.class, () -> f.upload(t, 0, 0, 4, 4, ByteBuffer.allocateDirect(8)), "画素が足りない");
            f.end();
        } finally {
            closeDevice(d);
        }
    }

    /**
     * BX-357 B5: 内容の読み書きは RGBA8・R8 の単一サンプルだけ、写しの元は RGBA16F（Bloom の HDR）も通す。領域は使う範囲で確かめる。GL・Vulkan・
     * 記録の実装が {@link GpuTexture} の共通の検査（{@code checkContent}・{@code checkCopyable}・{@code checkRegion}）を通る。
     */
    @Test
    void contentAndCopyFormatsFollowTheSharedChecks() {
        GpuDevice d = open();
        try {
            GpuTexture a = d.createTexture(new TextureDesc(4, 4, TextureFormat.RGBA16F, true, 1));
            GpuTexture b = d.createTexture(new TextureDesc(4, 4, TextureFormat.RGBA16F, true, 1));
            GpuFrame f = d.beginFrame();
            int bytes = 4 * 4 * TextureFormat.RGBA16F.bytesPerPixel;
            assertThrows(UnsupportedOperationException.class, () -> f.readback(a, new int[]{0, 0, 4, 4}, ByteBuffer.allocateDirect(bytes)), "HDR は読めない");
            assertThrows(UnsupportedOperationException.class, () -> f.upload(a, 0, 0, 4, 4, ByteBuffer.allocateDirect(bytes)), "HDR は書けない");
            assertDoesNotThrow(() -> f.copy(a, b, new int[]{0, 0, 4, 4}), "HDR も写せる");
            assertThrows(IllegalArgumentException.class, () -> f.copy(a, b, new int[]{1, 1, 4, 4}), "写す領域も範囲で確かめる");
            f.end();
            if (d.caps().msaa() && d.caps().maxSamples() >= 4) {
                GpuTexture ms = d.createTexture(new TextureDesc(4, 4, TextureFormat.RGBA8, true, 4));
                GpuFrame g = d.beginFrame();
                assertThrows(UnsupportedOperationException.class, () -> g.readback(ms, new int[]{0, 0, 4, 4}, ByteBuffer.allocateDirect(64)),
                        "複数サンプルは読めない（解決してから読む）");
                g.end();
            }
        } finally {
            closeDevice(d);
        }
    }

    @Test
    void externalTexturesKeepTheirNativeHandle() {
        GpuDevice d = open();
        try {
            GpuTexture own = d.createTexture(TextureDesc.rgba8(4, 4, true));
            long h = d.nativeHandle(own);
            GpuTexture wrapped = d.wrapExternal(h, 4, 4);
            assertEquals(h, d.nativeHandle(wrapped));
            assertEquals(4, wrapped.width());
            wrapped.close(); // ホストのテクスチャは消さない
            clear(d, own, 0xFF102030, null);
            assertEquals(0x102030FF, px(readAll(d, own, new int[]{0, 0, 1, 1}), 1, 0, 0), "元のテクスチャはまだ使える");
        } finally {
            closeDevice(d);
        }
    }

    @Test
    void capsDescribeTheDevice() {
        GpuDevice d = open();
        try {
            assertTrue(d.caps().maxTextureSize() >= 1024);
            assertThrows(IllegalArgumentException.class, () -> d.createTexture(TextureDesc.rgba8(d.caps().maxTextureSize() + 1, 1, false)));
        } finally {
            closeDevice(d);
        }
    }

    /** 縮小した段（BX-213M）: 段ごとに自分の大きさの範囲を受け、元の大きさの段は変わらない。描いた色は {@code SceneMaterialCheck}。 */
    @Test
    void smallerLevelsAreWrittenSeparately() {
        GpuDevice d = open();
        try {
            GpuTexture t = d.createTexture(new TextureDesc(13, 6, TextureFormat.RGBA8, false, 1, FilterMode.LINEAR, 4));
            assertEquals(4, t.mipLevels());
            assertEquals(1, d.createTexture(TextureDesc.rgba8(4, 4, false)).mipLevels());
            GpuFrame f = d.beginFrame();
            f.upload(t, 0, 0, 13, 6, pattern(13, 6, 3));
            f.upload(t, 1, 0, 0, 6, 3, pattern(6, 3, 100));
            f.upload(t, 1, 5, 2, 1, 1, pattern(1, 1, 90));
            f.upload(t, 2, 0, 0, 3, 1, pattern(3, 1, 110));
            f.upload(t, 3, 0, 0, 1, 1, pattern(1, 1, 120));
            assertThrows(IllegalArgumentException.class, () -> f.upload(t, 4, 0, 0, 1, 1, pattern(1, 1, 1)), "無い段");
            assertThrows(IllegalArgumentException.class, () -> f.upload(t, -1, 0, 0, 1, 1, pattern(1, 1, 1)), "無い段");
            assertThrows(IllegalArgumentException.class, () -> f.upload(t, 1, 0, 0, 7, 3, pattern(7, 3, 1)), "段の外");
            f.end();
            assertPattern(d, t, 3, "元の大きさの段");
            assertThrows(IllegalArgumentException.class, () -> new TextureDesc(13, 6, TextureFormat.RGBA8, false, 1, FilterMode.LINEAR, 5), "1 × 1 より先の段");
            assertThrows(RuntimeException.class, () -> d.createImage(new TextureDesc(4, 4, TextureFormat.RGBA8, false, 1, FilterMode.LINEAR, 2), pattern(4, 4, 1)),
                    "分け合う画像は 1 段だけ");
        } finally {
            closeDevice(d);
        }
    }

    /** 頂点の色は、成分の形（浮動小数点・1 バイト・2 バイト）によらず、同じ値として読まれる（BX-405E）。 */
    @Test
    void everyVertexFormatIsReadAsTheSameValues() {
        GpuDevice d = open();
        try {
            ShaderProgram shader = ShaderPrograms.byId("scene3d_plain"); // 頂点の色をそのまま描く
            GpuTexture to = d.createTexture(TextureDesc.rgba8(4, 4, true)), depth = d.createTexture(new TextureDesc(4, 4, TextureFormat.DEPTH24, true, 1, FilterMode.NEAREST));
            GpuTexture white = d.createTexture(TextureDesc.rgba8(1, 1, false));
            GpuBuffer one = d.createBuffer(new BufferDesc(128, BufferUsage.RECORD)), ib = d.createBuffer(new BufferDesc(24, BufferUsage.INDEX));
            ByteBuffer row = one.map().duplicate().order(ByteOrder.nativeOrder()), order = ib.map().duplicate().order(ByteOrder.nativeOrder());
            for (int i = 0; i < 4; i++) row.putFloat(i * 20, 1f);
            row.putInt(112, -1); // 基本色は白
            for (int k : new int[] {0, 1, 2, 1, 3, 2}) order.putInt(k);
            one.markDirty(0, 128);
            ib.markDirty(0, 24);
            ByteBuffer u = ByteBuffer.allocateDirect(shader.uniformBytes()).order(ByteOrder.nativeOrder());
            for (int i = 0; i < 4; i++) u.putFloat(i * 20, 1f);
            u.putInt(shader.std140Offsets()[4], 1); // uDisplay: 色を表示の値のまま計算する
            for (VertexFormat format : VertexFormat.values()) {
                VertexLayout layout = new VertexLayout(20 + 4 * format.bytesPerComponent, new VertexAttr(0, "aPos", 3, 0), new VertexAttr(2, "aUv", 2, 12), new VertexAttr(3, "aColor", 4, 20, format));
                GpuPipeline p = d.createPipeline(new PipelineDesc(shader, BlendOp.NONE, CompareOp.LESS, true, true, CullMode.NONE, layout));
                GpuBuffer vb = d.createBuffer(new BufferDesc(4 * layout.strideBytes(), BufferUsage.VERTEX));
                ByteBuffer v = vb.map().duplicate().order(ByteOrder.nativeOrder());
                for (int k = 0; k < 4; k++) {
                    v.putFloat(k % 2 == 0 ? -1 : 1).putFloat(k < 2 ? -1 : 1).putFloat(0).putFloat(0).putFloat(0);
                    for (int value : new int[] {51, 102, 204, 255}) {
                        switch (format) {
                            case FLOAT32 -> v.putFloat(value / 255f);
                            case UNORM8 -> v.put((byte) value);
                            case UNORM16 -> v.putShort((short) (value * 257));
                        }
                    }
                }
                vb.markDirty(0, 4 * layout.strideBytes());
                GpuFrame f = d.beginFrame();
                GpuPass pass = f.beginPass(to, depth, LoadOp.CLEAR, 0, 1f, null);
                pass.bind(p, new GpuBindings(new GpuBuffer[] {one, one}, new GpuTexture[] {white}, u));
                pass.bindMesh(vb, ib);
                pass.drawIndexedInstanced(6, 0L, 1, 0, 0);
                pass.end();
                f.end();
                ByteBuffer want = ByteBuffer.allocate(64);
                while (want.hasRemaining()) want.putInt(0x3366CCFF);
                if (draws()) assertArrayEquals(want.array(), readAll(d, to, new int[] {0, 0, 4, 4}), format.name());
                p.close();
                vb.close();
            }
            for (GpuBuffer b : new GpuBuffer[] {one, ib}) b.close();
            for (GpuTexture t : new GpuTexture[] {to, depth, white}) t.close();
        } finally {
            closeDevice(d);
        }
    }

    @Test
    void pipelinesWithoutAShaderAreRejected() {
        GpuDevice d = open();
        try {
            assertThrows(IllegalArgumentException.class, () -> d.createPipeline(new PipelineDesc(null, BlendOp.PREMULTIPLIED)));
        } finally {
            closeDevice(d);
        }
    }

    @Test
    void bindingNeedsTheDeclaredUniformsAndTextures() {
        GpuDevice d = open();
        try {
            GpuTexture t = d.createTexture(TextureDesc.rgba8(4, 4, true));
            GpuPipeline p = d.createPipeline(new PipelineDesc(io.github.bulixengine.core.l1_base.primitives.gpu_buffers.shader_sources.ShaderPrograms.byId("tex"), BlendOp.PREMULTIPLIED));
            GpuFrame f = d.beginFrame();
            GpuPass pass = f.beginPass(t, LoadOp.LOAD, 0, null);
            assertThrows(IllegalArgumentException.class, () -> pass.bind(p, new GpuBindings(new GpuBuffer[0], new GpuTexture[]{t}, ByteBuffer.allocateDirect(8))), "定数が足りない");
            assertThrows(IllegalArgumentException.class, () -> pass.bind(p, new GpuBindings(new GpuBuffer[0], new GpuTexture[0], ByteBuffer.allocateDirect(32))), "テクスチャが足りない");
            assertThrows(IllegalStateException.class, () -> pass.drawInstanced(4, 1, 0), "結ぶ前は描けない");
            pass.end();
            f.end();
        } finally {
            closeDevice(d);
        }
    }
}
