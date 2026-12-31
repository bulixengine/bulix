package io.github.bulixengine.core.l1_base.text.font.font_file.font_tables;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.Deflater;

/**
 * 試験の中で組み立てる最小の書体（OS の書体に頼らない。CI の Linux にも同じ書体がある）。値は仕様どおりに手で並べるので、
 * 読み手の誤りを読み手の外から見つけられる。
 */
public final class TestFonts {

    private TestFonts() {}

    /** 大きな端の順のバイト列を書く。 */
    public static final class Buf {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();

        public Buf u8(int v) {
            out.write(v & 0xFF);
            return this;
        }

        public Buf u16(int v) {
            return u8(v >> 8).u8(v);
        }

        public Buf u32(long v) {
            return u16((int) (v >> 16)).u16((int) v);
        }

        public Buf f2dot14(double v) {
            return u16((int) Math.round(v * 16384));
        }

        public Buf fixed(double v) {
            return u32(Math.round(v * 65536));
        }

        public Buf tag(String t) {
            return bytes(t.getBytes(StandardCharsets.ISO_8859_1));
        }

        public Buf bytes(byte[] b) {
            out.writeBytes(b);
            return this;
        }

        public Buf pad4() {
            while (out.size() % 4 != 0) out.write(0);
            return this;
        }

        public int size() {
            return out.size();
        }

        public byte[] get() {
            return out.toByteArray();
        }
    }

    // ---------- 書体の入れ物 ----------

    /** 表の集まりから 1 面の sfnt を作る（{@code version} は 0x00010000 か 'OTTO'）。 */
    public static byte[] sfnt(int version, Map<String, byte[]> tables) {
        return collection(version, List.of(tables), false);
    }

    /** 面を並べた TTC（{@code ttcf}）。表は面ごとに別に置く。 */
    public static byte[] ttc(int version, List<Map<String, byte[]>> faces) {
        return collection(version, faces, true);
    }

    private static byte[] collection(int version, List<Map<String, byte[]>> faces, boolean ttc) {
        int headerSize = ttc ? 12 + 4 * faces.size() : 0;
        int dirTotal = 0;
        for (Map<String, byte[]> f : faces) dirTotal += 12 + 16 * f.size();
        int dataAt = headerSize + dirTotal;
        Buf head = new Buf();
        Buf dirs = new Buf();
        Buf data = new Buf();
        if (ttc) {
            head.tag("ttcf").u32(0x00010000L).u32(faces.size());
            int at = headerSize;
            for (Map<String, byte[]> f : faces) {
                head.u32(at);
                at += 12 + 16 * f.size();
            }
        }
        for (Map<String, byte[]> f : faces) {
            Map<String, byte[]> sorted = new TreeMap<>(f);
            int n = sorted.size();
            int pow = Integer.highestOneBit(Math.max(1, n));
            dirs.u32(version & 0xFFFFFFFFL).u16(n).u16(pow * 16).u16(Integer.numberOfTrailingZeros(pow)).u16(n * 16 - pow * 16);
            for (Map.Entry<String, byte[]> e : sorted.entrySet()) {
                dirs.tag(e.getKey()).u32(0).u32(dataAt + data.size()).u32(e.getValue().length);
                data.bytes(e.getValue()).pad4();
            }
        }
        return new Buf().bytes(head.get()).bytes(dirs.get()).bytes(data.get()).get();
    }

    /** sfnt を WOFF（版 1。表を zlib で縮める）に包む。 */
    public static byte[] woff(byte[] sfnt) {
        FontData d = FontData.wrap(sfnt);
        int n = d.u16(4);
        List<byte[]> comp = new ArrayList<>();
        List<int[]> recs = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            int r = 12 + i * 16;
            int tag = d.u32(r), off = d.u32(r + 8), len = d.u32(r + 12);
            byte[] orig = d.copy(off, len);
            Deflater def = new Deflater();
            def.setInput(orig);
            def.finish();
            byte[] buf = new byte[len + 64];
            int cl = def.deflate(buf);
            def.end();
            byte[] stored = cl < len ? java.util.Arrays.copyOf(buf, cl) : orig;
            comp.add(stored);
            recs.add(new int[]{tag, stored.length, len});
        }
        int at = 44 + 20 * n;
        Buf dir = new Buf(), body = new Buf();
        for (int i = 0; i < n; i++) {
            dir.u32(recs.get(i)[0] & 0xFFFFFFFFL).u32(at + body.size()).u32(recs.get(i)[1]).u32(recs.get(i)[2]).u32(0);
            body.bytes(comp.get(i)).pad4();
        }
        int total = at + body.size();
        Buf h = new Buf().tag("wOFF").u32(d.u32(0) & 0xFFFFFFFFL).u32(total).u16(n).u16(0).u32(sfnt.length)
                .u16(1).u16(0).u32(0).u32(0).u32(0).u32(0).u32(0);
        return h.bytes(dir.get()).bytes(body.get()).get();
    }

    // ---------- 表 ----------

    public static byte[] head(int upem, int indexToLocFormat, int macStyle) {
        return new Buf().u32(0x00010000).u32(0x00010000).u32(0).u32(0x5F0F3CF5L).u16(0).u16(upem)
                .u32(0).u32(0).u32(0).u32(0) // created・modified
                .u16(0).u16(0).u16(0).u16(0) // xMin・yMin・xMax・yMax
                .u16(macStyle).u16(8).u16(2).u16(indexToLocFormat).u16(0).get();
    }

    public static byte[] hhea(int ascender, int descender, int lineGap, int numberOfHMetrics) {
        Buf b = new Buf().u32(0x00010000).u16(ascender).u16(descender).u16(lineGap);
        for (int i = 0; i < 11; i++) b.u16(0); // advanceWidthMax〜reserved
        return b.u16(0).u16(numberOfHMetrics).get();
    }

    public static byte[] maxp(int numGlyphs) {
        return new Buf().u32(0x00005000).u16(numGlyphs).get();
    }

    /** 字形ごとの {@code {送り幅, 左の余白}}。 */
    public static byte[] hmtx(int[]... advanceLsb) {
        Buf b = new Buf();
        for (int[] m : advanceLsb) b.u16(m[0]).u16(m[1]);
        return b.get();
    }

    /** OS/2 の版 4（96 バイト）。 */
    public static byte[] os2(int weight, int fsSelection, int typoAsc, int typoDesc, int typoGap, int winAsc, int winDesc,
                             int xHeight, int capHeight, int strikeSize, int strikePos) {
        Buf b = new Buf().u16(4).u16(500).u16(weight).u16(5).u16(0);
        for (int i = 0; i < 8; i++) b.u16(0); // 上付き・下付き
        b.u16(strikeSize).u16(strikePos).u16(0);
        for (int i = 0; i < 10; i++) b.u8(0); // panose
        b.u32(0).u32(0).u32(0).u32(0).tag("TEST").u16(fsSelection).u16(0x20).u16(0xFFFF);
        b.u16(typoAsc).u16(typoDesc).u16(typoGap).u16(winAsc).u16(winDesc).u32(0).u32(0);
        return b.u16(xHeight).u16(capHeight).u16(0).u16(0x20).u16(0).get();
    }

    public static byte[] post(int underlinePosition, int underlineThickness) {
        return new Buf().u32(0x00030000).u32(0).u16(underlinePosition).u16(underlineThickness)
                .u32(0).u32(0).u32(0).u32(0).u32(0).get();
    }

    /** 名前の表（Windows・英語・UTF-16）。{@code idAndText} は {@code [id, 文字列, id, 文字列, ...]}。 */
    public static byte[] name(Object... idAndText) {
        int n = idAndText.length / 2;
        Buf recs = new Buf(), str = new Buf();
        for (int i = 0; i < n; i++) {
            byte[] s = ((String) idAndText[i * 2 + 1]).getBytes(StandardCharsets.UTF_16BE);
            recs.u16(3).u16(1).u16(0x409).u16((Integer) idAndText[i * 2]).u16(s.length).u16(str.size());
            str.bytes(s);
        }
        return new Buf().u16(0).u16(n).u16(6 + 12 * n).bytes(recs.get()).bytes(str.get()).get();
    }

    /** cmap の部分表の形式 4（文字 → 字形の組。連続しなくてよい: 1 文字 1 区間で並べる）。 */
    public static byte[] cmap4(int[][] cpGid) {
        int segs = cpGid.length + 1;
        Buf ends = new Buf(), starts = new Buf(), deltas = new Buf(), ranges = new Buf();
        for (int[] m : cpGid) {
            ends.u16(m[0]);
            starts.u16(m[0]);
            deltas.u16((m[1] - m[0]) & 0xFFFF);
            ranges.u16(0);
        }
        ends.u16(0xFFFF);
        starts.u16(0xFFFF);
        deltas.u16(1);
        ranges.u16(0);
        int pow = Integer.highestOneBit(segs);
        Buf body = new Buf().u16(segs * 2).u16(pow * 2).u16(Integer.numberOfTrailingZeros(pow)).u16(segs * 2 - pow * 2)
                .bytes(ends.get()).u16(0).bytes(starts.get()).bytes(deltas.get()).bytes(ranges.get());
        return new Buf().u16(4).u16(6 + body.size()).u16(0).bytes(body.get()).get();
    }

    /** cmap の部分表の形式 12（文字の連続の組 {@code {first, last, firstGid}}）。 */
    public static byte[] cmap12(int[][] groups) {
        Buf b = new Buf().u16(12).u16(0).u32(16 + 12L * groups.length).u32(0).u32(groups.length);
        for (int[] g : groups) b.u32(g[0]).u32(g[1]).u32(g[2]);
        return b.get();
    }

    /** cmap の表。{@code subtables} は {@code [platformId, encodingId, byte[] 部分表, ...]}。 */
    public static byte[] cmap(Object... subtables) {
        int n = subtables.length / 3;
        Buf dir = new Buf().u16(0).u16(n), body = new Buf();
        int at = 4 + 8 * n;
        for (int i = 0; i < n; i++) {
            dir.u16((Integer) subtables[i * 3]).u16((Integer) subtables[i * 3 + 1]).u32(at + body.size());
            body.bytes((byte[]) subtables[i * 3 + 2]);
        }
        return dir.bytes(body.get()).get();
    }

    /** 単純な字形。{@code contours} は輪郭ごとの点 {@code {x, y, onCurve(1/0)}}。{@code overlap} は OVERLAP_SIMPLE。 */
    public static byte[] simpleGlyph(boolean overlap, int[][]... contours) {
        int xMin = Integer.MAX_VALUE, yMin = Integer.MAX_VALUE, xMax = Integer.MIN_VALUE, yMax = Integer.MIN_VALUE;
        List<int[]> pts = new ArrayList<>();
        Buf ends = new Buf();
        for (int[][] c : contours) {
            for (int[] p : c) {
                pts.add(p);
                xMin = Math.min(xMin, p[0]);
                yMin = Math.min(yMin, p[1]);
                xMax = Math.max(xMax, p[0]);
                yMax = Math.max(yMax, p[1]);
            }
            ends.u16(pts.size() - 1);
        }
        Buf b = new Buf().u16(contours.length).u16(xMin).u16(yMin).u16(xMax).u16(yMax).bytes(ends.get()).u16(0);
        for (int i = 0; i < pts.size(); i++) b.u8((pts.get(i)[2] != 0 ? 1 : 0) | (i == 0 && overlap ? 0x40 : 0));
        int prev = 0;
        for (int[] p : pts) {
            b.u16(p[0] - prev);
            prev = p[0];
        }
        prev = 0;
        for (int[] p : pts) {
            b.u16(p[1] - prev);
            prev = p[1];
        }
        return b.pad4().get();
    }

    /** 合成字形の部品 1 つ（{@code ARG_1_AND_2_ARE_WORDS | ARGS_ARE_XY_VALUES} と、拡縮があれば WE_HAVE_A_SCALE）。 */
    public record Component(int glyph, int dx, int dy, double scale, boolean useMyMetrics) {}

    public static byte[] compositeGlyph(Component... parts) {
        Buf b = new Buf().u16(-1).u16(0).u16(0).u16(0).u16(0);
        for (int i = 0; i < parts.length; i++) {
            Component c = parts[i];
            int flags = 0x0001 | 0x0002;
            if (c.scale() != 1) flags |= 0x0008;
            if (i + 1 < parts.length) flags |= 0x0020;
            if (c.useMyMetrics()) flags |= 0x0200;
            b.u16(flags).u16(c.glyph()).u16(c.dx()).u16(c.dy());
            if (c.scale() != 1) b.f2dot14(c.scale());
        }
        return b.pad4().get();
    }

    /** {@code glyf} と長い {@code loca}（{@code [glyf, loca]}）。空の字形は長さ 0。 */
    public static byte[][] glyfLoca(byte[]... glyphs) {
        Buf glyf = new Buf(), loca = new Buf();
        for (byte[] g : glyphs) {
            loca.u32(glyf.size());
            glyf.bytes(g);
        }
        loca.u32(glyf.size());
        return new byte[][]{glyf.get(), loca.get()};
    }

    // ---------- 組み上がった書体 ----------

    /** 字形 1 の四角（100..600 × 0..700）。 */
    public static final int[][] SQUARE = {{100, 0, 1}, {100, 700, 1}, {600, 700, 1}, {600, 0, 1}};

    /**
     * 基本の TrueType の表: 字形 0 は空・1 は四角（'A'）・2 は 2 次の曲線の山（'B'・U+1F600）・3 は合成（'C'。四角を半分にして
     * (50, 10) へ）。単位は 1000。
     */
    public static Map<String, byte[]> trueTypeTables() {
        Map<String, byte[]> t = new LinkedHashMap<>();
        t.put("head", head(1000, 1, 0));
        t.put("hhea", hhea(800, -200, 90, 4));
        t.put("maxp", maxp(4));
        t.put("hmtx", hmtx(new int[]{500, 0}, new int[]{700, 100}, new int[]{650, 50}, new int[]{900, 100}));
        t.put("OS/2", os2(400, 0x40, 750, -250, 0, 900, 300, 500, 700, 50, 260));
        t.put("post", post(-100, 50));
        t.put("name", name(1, "Test Sans", 2, "Regular"));
        t.put("cmap", cmap(3, 1, cmap4(new int[][]{{'A', 1}, {'B', 2}, {'C', 3}}),
                3, 10, cmap12(new int[][]{{'A', 'C', 1}, {0x1F600, 0x1F600, 2}})));
        byte[][] gl = glyfLoca(new byte[0],
                simpleGlyph(false, SQUARE),
                simpleGlyph(false, new int[][]{{50, 0, 1}, {300, 600, 0}, {550, 0, 1}}),
                compositeGlyph(new Component(1, 50, 10, 0.5, false)));
        t.put("glyf", gl[0]);
        t.put("loca", gl[1]);
        return t;
    }

    public static byte[] trueType() {
        return sfnt(0x00010000, trueTypeTables());
    }

    /**
     * 可変の TrueType: 軸 wght（100〜400〜900）と名前付きインスタンス 700。{@code gvar} は字形 1 に 2 組:
     * ① 全点 x+10・送りの右の幻の点 +20（wght の頂 1.0） ② 点 0 だけ y+50（明示した点の番号。残りは IUP で同じだけ動く）。
     * {@code avar} を足すと 0.6 → 0.84 に写る（0.5 → 0.8 の区分線形）。
     */
    public static byte[] variable(boolean withAvar) {
        Map<String, byte[]> t = trueTypeTables();
        t.put("name", name(1, "Test Var", 2, "Regular", 258, "Bold"));
        Buf fvar = new Buf().u16(1).u16(0).u16(16).u16(2).u16(1).u16(20).u16(1).u16(8);
        fvar.tag("wght").fixed(100).fixed(400).fixed(900).u16(0).u16(257);
        fvar.u16(258).u16(0).fixed(700);
        t.put("fvar", fvar.get());
        // 字形 1 の変化量（点 4 つ + 幻の点 4 つ = 8）
        Buf tuple1 = new Buf().u8(0x07).u8(10).u8(10).u8(10).u8(10).u8(0).u8(20).u8(0).u8(0) // x
                .u8(0x87); // y: 0 が 8 つ
        Buf tuple2 = new Buf().u8(1).u8(0x00).u8(0) // 点の番号: 1 つ（点 0）
                .u8(0x80) // x: 0 が 1 つ
                .u8(0x00).u8(50); // y: 50
        Buf headers = new Buf().u16(tuple1.size()).u16(0x8000).f2dot14(1.0)
                .u16(tuple2.size()).u16(0x8000 | 0x2000).f2dot14(1.0);
        Buf glyph1 = new Buf().u16(2).u16(4 + headers.size()).bytes(headers.get()).bytes(tuple1.get()).bytes(tuple2.get()).pad4();
        int glyphCount = 4;
        int dataAt = 20 + 4 * (glyphCount + 1);
        Buf gvar = new Buf().u16(1).u16(0).u16(1).u16(0).u32(dataAt).u16(glyphCount).u16(1).u32(dataAt);
        gvar.u32(0).u32(0).u32(glyph1.size()).u32(glyph1.size()).u32(glyph1.size());
        gvar.bytes(glyph1.get());
        t.put("gvar", gvar.get());
        if (withAvar) {
            Buf avar = new Buf().u16(1).u16(0).u16(0).u16(1).u16(4)
                    .f2dot14(-1).f2dot14(-1).f2dot14(0).f2dot14(0).f2dot14(0.5).f2dot14(0.8).f2dot14(1).f2dot14(1);
            t.put("avar", avar.get());
        }
        return sfnt(0x00010000, t);
    }

    /** COLR 版 0 と CPAL: 字形 3 を字形 1（色 0: 赤）と字形 2（色 1: 半透明の青）の層で描く。 */
    public static byte[] colorV0() {
        Map<String, byte[]> t = trueTypeTables();
        t.put("COLR", new Buf().u16(0).u16(1).u32(14).u32(20).u16(2)
                .u16(3).u16(0).u16(2) // 基の字形 3: 層 0 から 2 つ
                .u16(1).u16(0).u16(2).u16(1).get());
        t.put("CPAL", new Buf().u16(0).u16(2).u16(1).u16(2).u32(14).u16(0)
                .u8(0x00).u8(0x00).u8(0xFF).u8(0xFF) // BGRA: 赤
                .u8(0xFF).u8(0x00).u8(0x00).u8(0x80).get()); // 半透明の青
        return sfnt(0x00010000, t);
    }

    // ---------- CFF ----------

    /** 字形の命令の数（-107〜107 は 1 バイト。ほかは 28 と 16 ビット）。 */
    static Buf num(Buf b, int v) {
        if (v >= -107 && v <= 107) return b.u8(v + 139);
        return b.u8(28).u16(v);
    }

    /**
     * CFF の書体（'OTTO'）。字形 1 は四角 100..300（移動・線・大域の下請け・局所の下請け）、字形 2 は 3 次の曲線の山
     * （0,0 → 50,100 / 150,100 → 200,0）。単位は 1000。
     */
    public static byte[] cff() {
        Buf gsubr = new Buf();
        num(num(gsubr, 0), 200).u8(5).u8(11); // 0 200 rlineto return
        Buf lsubr = new Buf();
        num(num(lsubr, -200), 0).u8(5).u8(11); // -200 0 rlineto return
        Buf g0 = new Buf().u8(14);
        Buf g1 = new Buf();
        num(num(g1, 100), 100).u8(21); // rmoveto
        num(num(g1, 200), 0).u8(5); // rlineto
        num(g1, -107).u8(29); // callgsubr 0
        num(g1, -107).u8(10); // callsubr 0
        g1.u8(14);
        Buf g2 = new Buf();
        num(num(g2, 0), 0).u8(21);
        num(num(num(num(num(num(g2, 50), 100), 100), 0), 50), -100).u8(8); // rrcurveto
        g2.u8(14);
        byte[] charStrings = index(g0.get(), g1.get(), g2.get());
        byte[] gsubrs = index(gsubr.get());
        byte[] lsubrs = index(lsubr.get());
        byte[] names = index("Test".getBytes(StandardCharsets.US_ASCII));
        byte[] strings = index();
        // 上の DICT は位置を 5 バイトの整数で書くので、長さが位置によらない
        int topLen = 5 + 1 + 5 + 5 + 1;
        int topIndexLen = 2 + 1 + 2 + topLen;
        int csAt = 4 + names.length + topIndexLen + strings.length + gsubrs.length;
        Buf priv = new Buf().u8(29).u32(6).u8(19); // Subrs は私の DICT の始まりから 6
        int privAt = csAt + charStrings.length;
        Buf top = new Buf().u8(29).u32(csAt).u8(17).u8(29).u32(priv.size()).u8(29).u32(privAt).u8(18);
        Buf cff = new Buf().u8(1).u8(0).u8(4).u8(1).bytes(names).bytes(index(top.get())).bytes(strings).bytes(gsubrs)
                .bytes(charStrings).bytes(priv.get()).bytes(lsubrs);
        Map<String, byte[]> t = new LinkedHashMap<>();
        t.put("CFF ", cff.get());
        t.put("head", head(1000, 0, 0));
        t.put("hhea", hhea(800, -200, 0, 3));
        t.put("maxp", maxp(3));
        t.put("hmtx", hmtx(new int[]{500, 0}, new int[]{400, 100}, new int[]{250, 0}));
        t.put("OS/2", os2(400, 0x40, 800, -200, 0, 800, 200, 500, 700, 50, 260));
        t.put("post", post(-100, 50));
        t.put("name", name(1, "Test CFF", 2, "Regular"));
        t.put("cmap", cmap(3, 1, cmap4(new int[][]{{'A', 1}, {'B', 2}})));
        return sfnt(0x4F54544F, t);
    }

    /** CFF の INDEX（位置の大きさ 1）。 */
    static byte[] index(byte[]... items) {
        Buf b = new Buf().u16(items.length);
        if (items.length == 0) return b.get();
        b.u8(1);
        int off = 1;
        b.u8(off);
        for (byte[] it : items) {
            off += it.length;
            b.u8(off);
        }
        for (byte[] it : items) b.bytes(it);
        return b.get();
    }
}
