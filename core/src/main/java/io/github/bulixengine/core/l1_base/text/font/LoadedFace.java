package io.github.bulixengine.core.l1_base.text.font;

import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l1_base.raster.vector_path.Path2D;
import io.github.bulixengine.core.l1_base.text.font.color_glyphs.ColorBitmap;
import io.github.bulixengine.core.l1_base.text.font.color_glyphs.ColorLayers;
import io.github.bulixengine.core.l1_base.text.font.color_glyphs.ColrV1Renderer;
import io.github.bulixengine.core.l1_base.text.font.opentype_shaping.KerningTable;
import io.github.bulixengine.core.l1_base.text.font.opentype_shaping.OtLayout;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.BitmapStrikes;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.ColrPaint;
import io.github.bulixengine.core.l1_base.text.font.font_file.glyph_outline.CoverageRasterizer;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.FaceMetrics;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.FontData;
import io.github.bulixengine.core.l1_base.text.font.font_file.glyph_outline.GlyphOutline;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.MalformedFontException;
import io.github.bulixengine.core.l1_base.text.font.font_file.glyph_outline.OutlineEmbolden;
import io.github.bulixengine.core.l1_base.text.font.font_file.glyph_outline.SdfRasterizer;
import io.github.bulixengine.core.l1_base.text.font.font_file.SfntFont;
import io.github.bulixengine.core.l1_base.text.font.font_file.glyph_outline.VerticalHinter;
import io.github.bulixengine.core.l1_base.text.font.font_file.woff_decoding.Woff;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 開いた書体の 1 面。字形の有無・送り幅・縦の寸法とラスタライズを受け持つ（純 Java の sfnt の読み手 {@link SfntFont} の上）。
 *
 * 寸法は Chrome（Windows / DirectWrite）と同じ取り方をする:
 * ascent / descent は OS/2 の winAscent / winDescent（USE_TYPO_METRICS が立っていれば typo の値）、
 * 行間は GDI の外部行間（hhea の lineGap から win と hhea の差を引いたもの）。
 * どれもピクセルに直してから整数に丸める（Blink の SimpleFontData と同じ）。
 *
 * <p>書体のファイルは {@link FontData#map} で写して表を slice のまま読む（ヒープへ写さない）。読む操作は状態を持たないので、
 * 同じ面を複数のスレッドから同時に測り・描いてよい（面ごとのロックは開く・閉じるときだけ）。</p>
 */
public final class LoadedFace implements ColrV1Renderer.Face {

    /** 斜体を合成するときの傾き（tan）。DirectWrite の斜体シミュレーションに近い値。 */
    static final float SYNTHETIC_OBLIQUE_SKEW = 0.2f;

    /** 開いた面の登録表を守るロック。取る順は常に {@code LOCK} → 面の {@code lock}（逆は取らない）。 */
    public static final Object LOCK = new Object();

    private static final Map<SystemFonts.Face, LoadedFace> OPEN = new ConcurrentHashMap<>();

    private final SystemFonts.Face record;
    /** 開く・閉じるのロック。 */
    private final Object lock = new Object();
    /** 開いている書体。{@link #release()} で手放し、次に使うとき {@link #font()} が開き直す。 */
    private volatile SfntFont font;
    private volatile long lastUseNanos = Clock.SYSTEM.nanos();
    private final int unitsPerEm;
    private final boolean scalable;
    /**
     * カラー字形の表（{@code COLR}・{@code CPAL}）とカラーのビットマップ（{@code CBDT}・{@code sbix}）を持つか（開いたときの書体の値。書体の
     * ファイルは変わらない）。持たない面は字形ごとのカラーの問い（{@link #colorBitmap}・{@link #colorLayers}）を引かずに null を返す（BX-313K。
     * 以前は字形ごとに字形の番号・記憶の表・時刻を引いた）。
     */
    private final boolean hasColorTables, hasColorBitmaps;
    private final float ascentEm;
    private final float descentEm;
    private final float lineGapEm;
    private final float xHeightEm;
    private final float notdefAdvanceEm;
    private final float underlinePositionEm;
    private final float underlineThicknessEm;
    private final float strikeoutPositionEm;
    private final float strikeoutThicknessEm;
    /** 縦の合わせで揃える高さ（設計単位: x ハイト・キャップの高さ）。 */
    private final float[] blueHeights;

    /** 送り幅（em）の表。BMP は 256 字ずつのページ、それ以外は Map。NaN は未計算。 */
    private final float[][] advancePages = new float[256][];
    private final Map<Integer, Float> advanceOther = new ConcurrentHashMap<>();
    /** 字形番号の表（番号 + 1、0 は未確認）。BMP は 256 字ずつのページ。 */
    private final int[][] glyphPages = new int[256][];
    private final Map<Integer, Integer> glyphOther = new ConcurrentHashMap<>();
    private volatile KerningTable kerning;
    /** GSUB・GPOS の読み口（初めて成形するときに作る。BX-308 ③）。 */
    private volatile OtShaper.FaceLayout layout;
    private final ColorGlyphs colors = new ColorGlyphs();

    /** 字の原点の横の端数の段数（1/4 ピクセル）。 */
    public static final int SUBPIXEL_STEPS = 4;

    private LoadedFace(SystemFonts.Face record, SfntFont font) {
        this.record = record;
        this.font = font;
        FaceMetrics m = font.metrics;
        this.scalable = font.scalable();
        this.hasColorTables = font.color() != null;
        this.hasColorBitmaps = font.strikes() != null;
        this.unitsPerEm = Math.max(1, m.unitsPerEm);
        float upem = unitsPerEm;
        float asc, desc, gap;
        if (m.useTypoMetrics()) {
            asc = m.typoAscender;
            desc = -m.typoDescender;
            gap = m.typoLineGap;
        } else if (m.hasOs2 && (m.winAscent != 0 || m.winDescent != 0)) {
            asc = m.winAscent;
            desc = m.winDescent;
            gap = Math.max(0, m.hheaLineGap - ((asc + desc) - (m.hheaAscender - m.hheaDescender)));
        } else {
            asc = m.hheaAscender;
            desc = -m.hheaDescender;
            gap = m.hheaLineGap;
        }
        BitmapStrikes strikes = font.strikes();
        boolean bitmapOnly = strikes != null && strikes.count() > 0;
        if ((m.unitsPerEm == 0 || (asc == 0 && desc == 0)) && bitmapOnly) {
            float[] ad = strikeAscentDescent(font, strikes);
            this.ascentEm = ad[0];
            this.descentEm = ad[1];
            this.lineGapEm = 0f;
        } else {
            this.ascentEm = asc / upem;
            this.descentEm = desc / upem;
            this.lineGapEm = gap / upem;
        }
        float xh = m.os2Version >= 2 ? m.xHeight : 0;
        this.xHeightEm = xh > 0 ? xh / upem : ascentEm * 0.5f;
        float notdefRaw = m.unitsPerEm > 0 ? font.advance(0) : 0;
        this.notdefAdvanceEm = notdefRaw > 0 ? notdefRaw / upem : (bitmapOnly ? ColorGlyphs.strikeAdvanceEm(font, 0) : 0f);
        // 下線は post 表、打ち消し線は OS/2 表の位置と太さ（Chrome と同じ出所）。下線の位置は FreeType と同じく太さの半分だけ下げる
        int ulThick = m.underlineThickness;
        int ulPos = m.underlinePosition - (short) (ulThick / 2);
        this.underlinePositionEm = -ulPos / upem;
        this.underlineThicknessEm = (ulThick > 0 ? ulThick : upem / 14f) / upem;
        int soSize = m.strikeoutSize;
        int soPos = m.strikeoutPosition;
        this.strikeoutThicknessEm = (soSize > 0 ? soSize : ulThick > 0 ? ulThick : upem / 14f) / upem;
        this.strikeoutPositionEm = (soPos > 0 ? soPos : xHeightEm * upem / 2f) / upem;
        this.blueHeights = new float[]{m.os2Version >= 2 ? m.xHeight : 0, m.os2Version >= 2 ? m.capHeight : 0};
    }

    /** ビットマップだけの書体の ascent / descent（em）。CBLC は最初のストライクの行の計量、sbix は hhea。 */
    private static float[] strikeAscentDescent(SfntFont font, BitmapStrikes strikes) {
        BitmapStrikes.Strike s = strikes.strike(0);
        float em = s.ppem();
        float a = 0, d = 0;
        if (em > 0) {
            if (s.ascender() != 0 || s.descender() != 0) {
                a = s.ascender();
                d = Math.abs(s.descender());
                if (a + d == 0) d = em - a;
            } else if (font.metrics.unitsPerEm > 0) {
                a = font.metrics.hheaAscender * em / font.metrics.unitsPerEm;
                d = -font.metrics.hheaDescender * em / font.metrics.unitsPerEm;
            }
            a /= em;
            d /= em;
        }
        return a > 0 || d > 0 ? new float[]{a, d} : new float[]{0.8f, 0.2f};
    }

    /**
     * 面の書体を開く（ファイルは写し、{@code @font-face} の配列はそのまま包む。WOFF・WOFF2 は sfnt に戻す）。
     * 開けない・壊れた書体は null。
     */
    static SfntFont openFont(SystemFonts.Face record) {
        try {
            FontData data = record.data() != null ? FontData.wrap(record.data().bytes()) : FontData.map(record.path());
            data = Woff.toSfnt(data);
            SfntFont f = SfntFont.open(data, record.faceIndex());
            return f != null && f.usable() ? f : null;
        } catch (IOException | MalformedFontException e) {
            return null; // 開けない書体は無いものとして扱う
        }
    }

    /** 開いている書体（手放していれば開き直す）。開けなければ {@code IllegalStateException}。 */
    private SfntFont font() {
        lastUseNanos = Clock.SYSTEM.nanos();
        SfntFont f = font;
        if (f != null) return f;
        synchronized (lock) {
            if (font == null) {
                font = openFont(record);
                if (font == null) throw new IllegalStateException("Cannot reopen font " + record.displayName());
            }
            return font;
        }
    }

    /**
     * 書体の写しを手放す。測った寸法・送り幅・字形番号の表は残るので、次に使うまでは何も失わない
     * （使うと開き直す）。字形を描かない面が書体を持ち続けないようにするためのもの。
     */
    public void release() {
        synchronized (lock) {
            font = null;
        }
    }

    /** 書体を開いている面の数。 */
    public static int openHandleCount() {
        int n = 0;
        for (LoadedFace f : OPEN.values()) if (f.font != null) n++;
        return n;
    }

    /** {@code idleNanos} 以上使われていない面の書体を手放す。手放した数を返す。 */
    public static int releaseIdle(long idleNanos) {
        long now = Clock.SYSTEM.nanos();
        int closed = 0;
        for (LoadedFace f : OPEN.values()) {
            if (now - f.lastUseNanos >= idleNanos && f.font != null) {
                f.release();
                closed++;
            }
        }
        return closed;
    }

    /** 一覧から外した面（登録を消した {@code @font-face}）を手放して忘れる。 */
    static void forget(java.util.Collection<SystemFonts.Face> records) {
        synchronized (LOCK) {
            for (SystemFonts.Face r : records) {
                LoadedFace f = OPEN.remove(r);
                if (f != null) f.release();
            }
        }
    }

    /** すべての面を手放し、一覧からも外す（資源の再読み込みやクライアントの終了で呼ぶ）。 */
    public static void releaseAll() {
        synchronized (LOCK) {
            for (LoadedFace f : OPEN.values()) f.release();
            OPEN.clear();
        }
    }

    /** 面を開く（同じ面は 1 度だけ開いて共有する）。開けなければ null。 */
    public static LoadedFace open(SystemFonts.Face record) {
        LoadedFace cached = OPEN.get(record);
        if (cached != null) return cached;
        synchronized (LOCK) {
            cached = OPEN.get(record);
            if (cached != null) return cached;
            SfntFont f = openFont(record);
            if (f == null) return null;
            LoadedFace loaded = new LoadedFace(record, f);
            OPEN.put(record, loaded);
            return loaded;
        }
    }

    public SystemFonts.Face record() {
        return record;
    }

    /** ascent（px、丸め済み）。 */
    public float ascent(float fontSizePx) {
        return Math.round(ascentEm * fontSizePx);
    }

    /** descent（px、丸め済み）。 */
    public float descent(float fontSizePx) {
        return Math.round(descentEm * fontSizePx);
    }

    /** 行間（px、丸め済み）。 */
    public float lineGap(float fontSizePx) {
        return Math.round(lineGapEm * fontSizePx);
    }

    public float xHeight(float fontSizePx) {
        return xHeightEm * fontSizePx;
    }

    /** 下線の上端のベースラインからの距離（px、下が正）。 */
    public float underlineOffset(float fontSizePx) {
        return underlinePositionEm * fontSizePx;
    }

    /** 下線の太さ（px、1 以上）。 */
    public float underlineThickness(float fontSizePx) {
        return Math.max(1f, Math.round(underlineThicknessEm * fontSizePx));
    }

    /** 打ち消し線の中心のベースラインからの高さ（px、上が正）。 */
    public float strikeoutPosition(float fontSizePx) {
        return strikeoutPositionEm * fontSizePx;
    }

    public float strikeoutThickness(float fontSizePx) {
        return Math.max(1f, Math.round(strikeoutThicknessEm * fontSizePx));
    }

    /** この面に {@code codePoint} の字形があるか。 */
    public boolean hasGlyph(int codePoint) {
        return glyphId(codePoint) != 0;
    }

    /** {@code codePoint} の字形番号。無ければ 0（.notdef）。 */
    public int glyphId(int codePoint) {
        if (codePoint >= 0 && codePoint < 0x10000) {
            int[] page = glyphPages[codePoint >>> 8];
            if (page == null) {
                page = new int[256];
                glyphPages[codePoint >>> 8] = page;
            }
            int v = page[codePoint & 0xFF];
            if (v == 0) {
                v = font().glyph(codePoint) + 1;
                page[codePoint & 0xFF] = v;
            }
            return v - 1;
        }
        return glyphOther.computeIfAbsent(codePoint, cp -> font().glyph(cp));
    }

    /** GSUB・GPOS の読み口（どちらも無ければ {@link OtShaper.FaceLayout#NONE}）。 */
    public OtShaper.FaceLayout layout() {
        OtShaper.FaceLayout l = layout;
        if (l == null) {
            SfntFont f = font();
            OtLayout.Gdef gdef = OtLayout.Gdef.of(f.tableBuffer("GDEF"));
            OtLayout gsub = OtLayout.of(f.tableBuffer("GSUB"), gdef, true), gpos = OtLayout.of(f.tableBuffer("GPOS"), gdef, false);
            l = gsub == null && gpos == null ? OtShaper.FaceLayout.NONE : new OtShaper.FaceLayout(gsub, gpos);
            layout = l;
        }
        return l;
    }

    /** 字形 {@code gid} の送り幅（設計単位。.notdef と色の字形だけの書体も {@link #advanceEm} と同じ規則）。 */
    int glyphAdvanceUnits(int gid) {
        SfntFont f = font();
        if (gid == 0) return Math.round(notdefAdvanceEm * unitsPerEm);
        int raw = f.metrics.unitsPerEm > 0 ? f.advance(gid) : 0;
        if (raw <= 0 && !scalable && f.strikes() != null) return Math.round(ColorGlyphs.strikeAdvanceEm(f, gid) * unitsPerEm);
        return raw;
    }

    /** 字形の組の詰め（設計単位）。 */
    int kerningUnits(int firstGlyph, int secondGlyph) {
        return Math.round(kerningEm(firstGlyph, secondGlyph) * unitsPerEm);
    }

    /** 詰めの表（GPOS の kern・kern 表。可変フォントの変化量も解く）。 */
    KerningTable kerningTable() {
        KerningTable k = kerning;
        if (k == null) {
            SfntFont f = font();
            k = KerningTable.parse(f.tableBuffer("GPOS"), f.tableBuffer("kern"), f.tableBuffer("GDEF"), f.normalizedCoords());
            kerning = k;
        }
        return k;
    }

    /** 字形の組 {@code first} → {@code second} の詰め（em）。 */
    public float kerningEm(int firstGlyph, int secondGlyph) {
        KerningTable k = kerningTable();
        if (k.isEmpty()) return 0;
        return k.adjustment(firstGlyph, secondGlyph) / (float) unitsPerEm;
    }

    /** 送り幅（em）。字形が無ければ .notdef の送り幅。ヒンティングの無い設計上の値。 */
    public float advanceEm(int codePoint) {
        if (codePoint >= 0 && codePoint < 0x10000) {
            float[] page = advancePages[codePoint >>> 8];
            if (page == null) {
                page = new float[256];
                java.util.Arrays.fill(page, Float.NaN);
                advancePages[codePoint >>> 8] = page;
            }
            float v = page[codePoint & 0xFF];
            if (Float.isNaN(v)) {
                v = computeAdvanceEm(codePoint);
                page[codePoint & 0xFF] = v;
            }
            return v;
        }
        return advanceOther.computeIfAbsent(codePoint, this::computeAdvanceEm);
    }

    /**
     * 縦の送り幅（em。BX-307。縦書きで正立させる字）。{@code vmtx} があればその値、無ければ ascent + descent（Blink と同じ代わりの値。
     * 字形が無ければ .notdef の縦の送り幅）。
     */
    public float verticalAdvanceEm(int codePoint) {
        SfntFont f = font();
        if (f.metrics.unitsPerEm > 0 && f.hasVerticalMetrics()) {
            int v = f.verticalAdvance(glyphId(codePoint));
            if (v > 0) return v / (float) unitsPerEm;
        }
        return ascentEm + descentEm;
    }

    /**
     * 縦の原点（em。BX-307）: 正立させた字の縦の送りの上端からベースラインまで（{@code VORG}、無ければ {@code vmtx} の上の余白と字形の上端）。
     * どちらも無ければ NaN（呼ぶ側は字の箱を送りの中央に寄せる）。
     */
    public float verticalOriginEm(int codePoint) {
        SfntFont f = font();
        if (f.metrics.unitsPerEm <= 0) return Float.NaN;
        int o = f.verticalOriginY(glyphId(codePoint));
        return o == Integer.MIN_VALUE ? Float.NaN : o / (float) unitsPerEm;
    }

    private float computeAdvanceEm(int codePoint) {
        SfntFont f = font();
        int gi = glyphId(codePoint);
        if (gi == 0) return notdefAdvanceEm;
        float raw = f.metrics.unitsPerEm > 0 ? f.advance(gi) : 0;
        if (raw > 0) return raw / unitsPerEm;
        if (!scalable && f.strikes() != null) return ColorGlyphs.strikeAdvanceEm(f, gi);
        return raw / unitsPerEm;
    }

    /**
     * {@code pixelSize}（デバイスピクセルでの em の大きさ）で 1 字をラスタライズする。
     * ヒンティングは縦だけの軽い合わせ（{@link VerticalHinter}）、被覆率はグレースケール。
     */
    public GlyphBitmap rasterize(int codePoint, float pixelSize, boolean syntheticBold, boolean syntheticItalic) {
        return rasterize(codePoint, pixelSize, syntheticBold, syntheticItalic, 0);
    }

    /**
     * {@code subpixel}（0 から {@link #SUBPIXEL_STEPS} - 1）は原点の横の端数（1/{@value #SUBPIXEL_STEPS} ピクセル単位）。
     * 字の原点をピクセルに丸めず端数の位置で描くので、字間が不揃いにならない（Chrome のサブピクセル位置決めと同じ）。
     */
    public GlyphBitmap rasterize(int codePoint, float pixelSize, boolean syntheticBold, boolean syntheticItalic, int subpixel) {
        return render(glyphId(codePoint), pixelSize, syntheticBold, syntheticItalic, subpixel, false);
    }

    /**
     * 輪郭からの符号付き距離場（SDF）で 1 字を描く。{@link #rasterize} と同じ輪郭・位置（端数・擬似太字・擬似斜体）を使い、
     * 画素の値は「128 = 輪郭、内側ほど大きく外側ほど小さい」、1 画素の値は {@link #SDF_SPREAD} 画素の距離を 128 段階で表す。
     * 字の外側へ {@link #SDF_SPREAD} 画素ぶん広がるので、{@code left / top / width / height} は通常のものより大きい。
     * 縁取り（{@code -webkit-text-stroke}）や拡大縮小・回転に強い描画に使う。
     */
    public GlyphBitmap rasterizeSdf(int codePoint, float pixelSize, boolean syntheticBold, boolean syntheticItalic, int subpixel) {
        return render(glyphId(codePoint), pixelSize, syntheticBold, syntheticItalic, subpixel, true);
    }

    /** SDF の広がり（画素）。 */
    public static final int SDF_SPREAD = 8;

    /**
     * 字形番号で 1 字をラスタライズする（カラー字形のレイヤーなど、文字に結び付かない字形用）。
     * 擬似太字・擬似斜体は無し。
     */
    public GlyphBitmap rasterizeGlyphIndex(int glyphIndex, float pixelSize, int subpixel) {
        return render(glyphIndex, pixelSize, false, false, subpixel, false);
    }

    /** 成形した字形（字形の番号。擬似太字・擬似斜体も。BX-308 ③）。 */
    public GlyphBitmap rasterizeGlyph(int glyphIndex, float pixelSize, boolean syntheticBold, boolean syntheticItalic, int subpixel, boolean sdf) {
        return render(glyphIndex, pixelSize, syntheticBold, syntheticItalic, subpixel, sdf);
    }

    /**
     * 字形を描く大きさへ写して塗る。em の大きさは 1/64 画素に丸め（FreeType の文字の大きさと同じ）、縦の軽い合わせをしてから、擬似斜体は x を y の
     * {@link #SYNTHETIC_OBLIQUE_SKEW} 倍ずらし、端数の位置へ動かしてから、擬似太字は em の 1/24 だけ太らせる（Skia と同じ量。
     * 送り幅は変えない）。
     */
    private GlyphBitmap render(int gid, float pixelSize, boolean bold, boolean italic, int subpixel, boolean sdf) {
        if (!scalable || !(pixelSize > 0f)) return GlyphBitmap.EMPTY;
        try {
            GlyphOutline outline = font().outline(gid);
            if (outline.isEmpty()) return GlyphBitmap.EMPTY;
            double ppem = Math.max(64, Math.round(pixelSize * 64)) / 64.0;
            double k = ppem / unitsPerEm;
            double skew = italic ? SYNTHETIC_OBLIQUE_SKEW : 0;
            // SDF は大きさを変えて使うので、画素の格子に合わせない
            GlyphOutline scaled = sdf ? outline.transformed(k, 0, 0, k, 0, 0) : VerticalHinter.hint(outline, k, unitsPerEm, blueHeights);
            GlyphOutline px = scaled.transformed(1, 0, skew, 1, subpixel / (double) SUBPIXEL_STEPS, 0);
            if (bold) px = OutlineEmbolden.embolden(px, Math.max(1, Math.round(pixelSize * 64 / 24f)) / 64f);
            CoverageRasterizer.Coverage c = sdf ? SdfRasterizer.rasterize(px, SDF_SPREAD) : CoverageRasterizer.rasterize(px);
            if (c.width() <= 0 || c.height() <= 0) return GlyphBitmap.EMPTY;
            return new GlyphBitmap(c.width(), c.height(), c.left(), c.top(), c.coverage());
        } catch (MalformedFontException e) {
            return GlyphBitmap.EMPTY; // 壊れた字形は描かない
        }
    }

    // ==========================================
    // 字形の輪郭（Canvas の回転した文字・縁取り文字・COLR v1）
    // ==========================================

    private final Map<Integer, Path2D> outlineCache = new ConcurrentHashMap<>();

    /** 設計単位（1 em = {@link #unitsPerEm()}）。 */
    @Override
    public int unitsPerEm() {
        return unitsPerEm;
    }

    /**
     * 字形番号の輪郭。座標は設計単位で y が上向き（ヒンティング・拡縮の影響を受けない）。
     * 2 次（TrueType）・3 次（CFF）の曲線を保ち、無い字形・空白は空のパス。返したパスは読み取り専用として扱う。
     */
    @Override
    public Path2D glyphOutline(int glyphIndex) {
        Path2D cached = outlineCache.get(glyphIndex);
        if (cached != null) return cached;
        Path2D p = new Path2D();
        font().outline(glyphIndex).emit(new GlyphOutline.PathSink() {
            @Override public void moveTo(float x, float y) { p.moveTo(x, y); }
            @Override public void lineTo(float x, float y) { p.lineTo(x, y); }
            @Override public void quadTo(float cx, float cy, float x, float y) { p.quadTo(cx, cy, x, y); }
            @Override public void cubicTo(float c1x, float c1y, float c2x, float c2y, float x, float y) { p.cubicTo(c1x, c1y, c2x, c2y, x, y); }
            @Override public void close() { p.closePath(); }
        });
        if (outlineCache.size() > 8192) outlineCache.clear();
        outlineCache.put(glyphIndex, p);
        return p;
    }

    @Override
    public ColrPaint colrPaint(int glyphIndex) {
        SfntFont f = font();
        return f.color() == null ? null : f.color().paint(glyphIndex);
    }

    @Override
    public int paletteColor(int index) {
        SfntFont f = font();
        return f.color() == null ? 0xFF000000 : f.color().color(index);
    }

    // ==========================================
    // カラー字形（COLR v0 / v1・CPAL・CBDT・sbix）
    // ==========================================

    /** {@code colorBitmap(codePoint, pixelSize, 0xFF000000)} と同じ（前景色指定なし）。 */
    public ColorBitmap colorBitmap(int codePoint, float pixelSize) {
        return colorBitmap(codePoint, pixelSize, 0xFF000000);
    }

    /**
     * {@code codePoint} が COLR v1 のペイント、またはカラービットマップ（{@code CBDT}/{@code sbix}）を持つなら、
     * {@code pixelSize}（em の画素数）で描いたビットマップ。COLR v0 のレイヤーがあるときは v1 だけを返し、
     * 無ければビットマップストライクを試す（v0・単色より優先順: COLR v1 → COLR v0 → ビットマップ → 単色）。
     * {@code foregroundArgb}（非乗算 ARGB）は COLR v1 がパレット番号 {@code 0xFFFF} を参照したときに使う。
     */
    public ColorBitmap colorBitmap(int codePoint, float pixelSize, int foregroundArgb) {
        if (!hasColorTables && !hasColorBitmaps) return null;
        int gid = glyphId(codePoint);
        if (gid == 0) return null;
        return colors.colorBitmap(this, font(), gid, pixelSize, foregroundArgb);
    }

    /** {@code codePoint} がカラー字形（COLR v0 のレイヤーを持つ）ならそのレイヤー、そうでなければ null。 */
    public ColorLayers colorLayers(int codePoint) {
        if (!hasColorTables) return null;
        int gid = glyphId(codePoint);
        if (gid == 0) return null;
        return colors.layers(font(), gid);
    }

    @Override
    public String toString() {
        return "LoadedFace[" + record.displayName() + " w" + record.weight() + (record.italic() ? " italic" : "") + "]";
    }
}
