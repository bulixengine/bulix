package io.github.bulixengine.core.l1_base.text.font.font_file.font_tables;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import io.github.bulixengine.core.l1_base.text.font.LoadedFace;
import io.github.bulixengine.core.l1_base.text.font.SystemFonts;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.ColorTables;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.FontData;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.MalformedFontException;
import io.github.bulixengine.core.l1_base.text.font.font_file.SfntFont;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.TestFonts;
import io.github.bulixengine.core.l1_base.text.font.font_file.woff_decoding.Woff;
import io.github.bulixengine.whole_page.text.BitmapEmojiTest;
import io.github.bulixengine.whole_page.text.ColrV1EmojiTest;
import io.github.bulixengine.whole_page.text.BitmapEmojiTest;
import io.github.bulixengine.whole_page.text.ColrV1EmojiTest;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * BX-215 の完了ゲート: 壊れた書体（正しい書体のバイトを決まった種で変異させたもの）を読み・塗っても、
 * 読み手の口からは {@link MalformedFontException} のほかの例外が漏れず、{@link LoadedFace} の口からは何も漏れず、
 * 1 つの書体で確保する量が上限に収まり、止まらない（時間の上限）。
 */
class MalformedFontFuzzTest {

    /**
     * 1 回の読み・塗りで確保してよい量。1 字の画素の上限（{@code CoverageRasterizer.MAX_SIZE} = 4096 角）の累積の列（float）と
     * 被覆率・SDF の出力が収まる大きさ。壊れた書体が上限を越えて確保させられないことを見る。
     */
    private static final long MAX_BYTES_PER_CALL = 128L << 20;
    /** 読み手の口で 1 つの書体を全部読むあいだの上限（塗らない。表の大きさに比例するだけ）。 */
    private static final long MAX_BYTES_PER_READ = 16L << 20;
    private static final int MUTANTS_PER_SEED = 300;
    private static final int[] CODE_POINTS = {'A', 'B', 'C', 0x1F600, 0x30};

    @AfterEach
    void cleanup() {
        LoadedFace.releaseAll();
    }

    private static List<byte[]> seeds() throws Exception {
        List<byte[]> s = new ArrayList<>();
        s.add(TestFonts.trueType());
        s.add(TestFonts.variable(true));
        s.add(TestFonts.cff());
        s.add(TestFonts.colorV0());
        s.add(TestFonts.woff(TestFonts.trueType()));
        s.add(TestFonts.ttc(0x00010000, List.of(TestFonts.trueTypeTables(), TestFonts.trueTypeTables())));
        s.add(ColrV1EmojiTest.buildColrV1ForegroundFont(0x1F600));
        byte[] png = BitmapEmojiTest.solidPng(8, 8, 0x20, 0xC0, 0x40, 0xFF);
        s.add(BitmapEmojiTest.buildCbdtFont(8, png));
        s.add(BitmapEmojiTest.buildSbixFont(8, png));
        return s;
    }

    /** 1 か所から数か所のバイトを変える・16 ビットの値を端の値にする・途中で切る・塊を写す。 */
    private static byte[] mutate(byte[] seed, Random r) {
        byte[] b = seed.clone();
        int kind = r.nextInt(5);
        switch (kind) {
            case 0 -> {
                int n = 1 + r.nextInt(8);
                for (int i = 0; i < n; i++) b[r.nextInt(b.length)] = (byte) r.nextInt(256);
            }
            case 1 -> {
                int at = r.nextInt(b.length - 1);
                int v = switch (r.nextInt(4)) {
                    case 0 -> 0xFFFF;
                    case 1 -> 0x8000;
                    case 2 -> 0x7FFF;
                    default -> 0;
                };
                b[at] = (byte) (v >> 8);
                b[at + 1] = (byte) v;
            }
            case 2 -> {
                return java.util.Arrays.copyOf(b, r.nextInt(b.length));
            }
            case 3 -> {
                int len = 1 + r.nextInt(Math.min(64, b.length));
                int from = r.nextInt(b.length - len + 1), to = r.nextInt(b.length - len + 1);
                System.arraycopy(seed, from, b, to, len);
            }
            default -> {
                int at = r.nextInt(b.length - 3);
                b[at] = (byte) 0x7F;
                b[at + 1] = (byte) 0xFF;
                b[at + 2] = (byte) 0xFF;
                b[at + 3] = (byte) 0xFF;
            }
        }
        return b;
    }

    private static long allocated() {
        return ((com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean()).getCurrentThreadAllocatedBytes();
    }

    /** 読み手の口: {@link MalformedFontException} のほかは漏れない。 */
    private static void readDirectly(byte[] bytes) {
        try {
            FontData d = FontData.wrap(bytes);
            if (Woff.isWoff(d)) d = FontData.wrap(Woff.decode(d));
            int faces = SfntFont.faceCount(d);
            for (long index : new long[]{0, 1, 1L << 16, 2L << 16}) {
                if ((index & 0xFFFF) >= Math.max(1, faces)) continue;
                SfntFont f;
                try {
                    f = SfntFont.open(d, index);
                } catch (MalformedFontException e) {
                    continue;
                }
                if (f == null) continue;
                f.familyName();
                f.styleName();
                f.names().familyNames("x");
                for (int cp : CODE_POINTS) f.glyph(cp);
                for (int gid = 0; gid < 6; gid++) {
                    f.advance(gid);
                    f.outline(gid);
                    ColorTables c = f.color();
                    if (c != null) {
                        c.layers(gid);
                        c.paint(gid);
                    }
                    if (f.strikes() != null) {
                        for (int s = 0; s < f.strikes().count(); s++) f.strikes().image(s, gid);
                    }
                }
            }
        } catch (MalformedFontException expected) {
            // 壊れた書体と分かった
        }
    }

    /** 本番の口: 開けない書体は null、開けた書体の測定・描画は何も投げない。 */
    private static void readThroughLoadedFace(byte[] bytes, String where) {
        for (long index : new long[]{0, 1L << 16}) {
            SystemFonts.Face record = new SystemFonts.Face(null, index, Set.of("fuzz"), "Fuzz", 400, false, 5,
                    new SystemFonts.MemoryFont(bytes));
            LoadedFace face = bounded(where + " open", () -> LoadedFace.open(record));
            if (face == null) continue;
            face.ascent(16f);
            face.descent(16f);
            face.xHeight(16f);
            face.underlineOffset(16f);
            for (int cp : CODE_POINTS) {
                face.hasGlyph(cp);
                face.advanceEm(cp);
                int gid = face.glyphId(cp);
                face.kerningEm(gid, 1);
                String at = where + " U+" + Integer.toHexString(cp);
                bounded(at + " rasterize", () -> face.rasterize(cp, 16f, false, false, 0));
                bounded(at + " rasterize bold italic", () -> face.rasterize(cp, 13f, true, true, 3));
                bounded(at + " sdf", () -> face.rasterizeSdf(cp, 24f, false, false, 0));
                bounded(at + " outline", () -> face.glyphOutline(gid));
                bounded(at + " layers", () -> face.colorLayers(cp));
                bounded(at + " color", () -> face.colorBitmap(cp, 32f));
                bounded(at + " color fg", () -> face.colorBitmap(cp, 32f, 0xFF336699));
            }
        }
    }

    private static <T> T bounded(String what, java.util.function.Supplier<T> call) {
        long before = allocated();
        T v = call.get();
        long used = allocated() - before;
        assertTrue(used < MAX_BYTES_PER_CALL, what + " で " + (used >> 20) + " MiB 確保した");
        return v;
    }

    @Test
    @Timeout(value = 300, unit = TimeUnit.SECONDS)
    void mutatedFontsNeitherThrowNorAllocateUnboundedly() throws Exception {
        Random r = new Random(0x6D6B6662L); // 決まった種（落ちたら同じ変異を再現できる）
        List<byte[]> seeds = seeds();
        int fed = 0;
        for (int s = 0; s < seeds.size(); s++) {
            byte[] seed = seeds.get(s);
            // 変異の前の書体は読めること（試験の書体の組み立ての誤りを先に見つける）
            assertTrue(SfntFont.faceCount(Woff.isWoff(FontData.wrap(seed)) ? FontData.wrap(Woff.decode(FontData.wrap(seed)))
                    : FontData.wrap(seed)) > 0, "種 " + s + " が書体として読めない");
            for (int i = 0; i < MUTANTS_PER_SEED; i++) {
                byte[] m = mutate(seed, r);
                String where = "種 " + s + " の変異 " + i;
                try {
                    long before = allocated();
                    readDirectly(m);
                    long used = allocated() - before;
                    assertTrue(used < MAX_BYTES_PER_READ, where + " の読み取りで " + (used >> 20) + " MiB 確保した");
                    readThroughLoadedFace(m, where);
                } catch (AssertionError e) {
                    throw e;
                } catch (Throwable t) {
                    fail(where + " で漏れた: " + t, t);
                }
                if (++fed % 100 == 0) LoadedFace.releaseAll();
            }
        }
    }

    @Test
    void emptyAndTinyInputsAreRejected() {
        for (byte[] b : new byte[][]{new byte[0], new byte[3], {0, 1, 0, 0}, "ttcf".getBytes(), "wOFF".getBytes(), "OTTO".getBytes()}) {
            readDirectly(b);
            readThroughLoadedFace(b, "短い入力");
        }
    }
}
