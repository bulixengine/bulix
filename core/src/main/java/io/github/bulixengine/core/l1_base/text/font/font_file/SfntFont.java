package io.github.bulixengine.core.l1_base.text.font.font_file;

import io.github.bulixengine.core.l1_base.text.font.font_file.glyph_outline.CffFont;
import io.github.bulixengine.core.l1_base.text.font.font_file.glyph_outline.GlyfReader;
import io.github.bulixengine.core.l1_base.text.font.font_file.glyph_outline.GlyphOutline;
import io.github.bulixengine.core.l1_base.text.font.font_file.glyph_outline.GlyphVariations;
import io.github.bulixengine.core.l1_base.text.font.font_file.glyph_outline.Type2Charstring;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.BitmapStrikes;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.CharMap;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.ColorTables;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.FaceMetrics;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.FontData;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.FontVariations;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.HorizontalMetrics;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.MalformedFontException;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.NameTable;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.SfntFace;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.VerticalMetrics;
import java.nio.ByteBuffer;
import java.util.List;

/**
 * 開いた書体の 1 面（純 Java の sfnt の読み手の口）。文字 → 字形番号・送り幅・輪郭・計量・カラー字形・ビットマップの絵を、
 * 要るときに表から読む。表は {@link FontData} の slice のまま持ち、ヒープへ写さない。
 *
 * <p>面の番号は FreeType と同じ規約: {@code (名前付きインスタンスの番号 + 1) << 16 | 面の番号}（上位が 0 なら既定の形）。
 * 読む操作は状態を持たないので、同じ面を複数のスレッドから読んでよい。</p>
 */
public final class SfntFont {

    static final int MIN_UNITS_PER_EM = 16, MAX_UNITS_PER_EM = 16384;

    private final SfntFace face;
    public final FaceMetrics metrics;
    private final CharMap cmap;
    private final HorizontalMetrics hmtx;
    private final VerticalMetrics vmtx;
    private final GlyfReader glyf;
    private final CffFont cff;
    /** 可変書体のインスタンスの正規化座標。既定の形・可変でなければ null。 */
    private final float[] coords;
    private final FontVariations.AdvanceDeltas hvar;
    private final ColorTables color;
    private final BitmapStrikes strikes;

    private SfntFont(SfntFace face, float[] coords) {
        this.face = face;
        this.coords = coords;
        this.metrics = FaceMetrics.read(face, coords);
        // 単位は 16〜16384（OpenType の仕様・FreeType と同じ）。外れた書体は 1 字が巨大な画素になるので開かない
        if (metrics.unitsPerEm < MIN_UNITS_PER_EM || metrics.unitsPerEm > MAX_UNITS_PER_EM) {
            throw new MalformedFontException("unitsPerEm out of range");
        }
        this.cmap = CharMap.parse(face.table("cmap"));
        this.hmtx = new HorizontalMetrics(face.table("hmtx"), metrics.numberOfHMetrics);
        this.vmtx = VerticalMetrics.read(face);
        GlyphVariations gvar = null;
        if (coords != null && face.table("gvar") != null) {
            try {
                gvar = new GlyphVariations(face.table("gvar"), coords);
            } catch (MalformedFontException e) {
                gvar = null;
            }
        }
        FontData glyfTable = face.table("glyf"), loca = face.table("loca");
        this.glyf = glyfTable != null && loca != null ? new GlyfReader(glyfTable, loca, metrics.indexToLocFormat, metrics.numGlyphs, hmtx, gvar) : null;
        CffFont c = null;
        FontData cffTable = face.table("CFF ");
        if (glyf == null && cffTable != null) {
            try {
                c = new CffFont(cffTable, metrics.unitsPerEm);
            } catch (MalformedFontException e) {
                c = null;
            }
        }
        this.cff = c;
        this.hvar = coords != null ? FontVariations.advanceDeltas(face, coords) : null;
        this.color = ColorTables.read(face);
        this.strikes = BitmapStrikes.read(face, metrics.numGlyphs, metrics.unitsPerEm, hmtx);
    }

    /**
     * {@code data} の {@code faceIndex}（上の規約）の面を開く。WOFF は呼ぶ側が {@code Woff#decode} してから渡す。
     * sfnt でない・番号が無ければ null。表の目録が壊れていれば {@link MalformedFontException}。
     */
    public static SfntFont open(FontData data, long faceIndex) {
        SfntFace face = SfntFace.open(data, (int) (faceIndex & 0xFFFF));
        if (face == null) return null;
        int instance = (int) (faceIndex >>> 16);
        float[] coords = null;
        if (instance > 0) {
            List<FontVariations.Instance> instances = FontVariations.instances(face);
            if (instance > instances.size()) return null;
            coords = FontVariations.normalize(face, FontVariations.axes(face), instances.get(instance - 1).coords());
        }
        return new SfntFont(face, coords);
    }

    /** バイト列の中の面の数（WOFF は戻してから数える）。書体でなければ 0。 */
    public static int faceCount(FontData data) {
        return SfntFace.faceCount(data);
    }

    public SfntFace face() {
        return face;
    }

    /** 輪郭（{@code glyf} か CFF）を持つか。 */
    public boolean scalable() {
        return glyf != null || cff != null;
    }

    /** 拡大縮小できる書体か、カラーのビットマップ（{@code CBDT}・{@code sbix}）の書体か。 */
    public boolean usable() {
        return scalable() || (strikes != null && strikes.count() > 0);
    }

    public int unitsPerEm() {
        return metrics.unitsPerEm;
    }

    /** 文字の字形番号。無ければ 0。 */
    public int glyph(int codePoint) {
        return cmap.glyph(codePoint);
    }

    /** 送り幅（設計単位・整数）。可変書体は {@code HVAR} か輪郭の幻の点の変化量を足す。 */
    public int advance(int gid) {
        int base = hmtx.advance(gid);
        if (coords == null) return base;
        if (hvar != null) return base + Math.round(hvar.delta(gid));
        if (glyf != null) {
            try {
                return Math.round(glyf.load(gid).advance());
            } catch (MalformedFontException e) {
                return base;
            }
        }
        return base;
    }

    /** 縦の送り幅（設計単位・{@code vmtx}。BX-307）。表が無ければ -1（呼ぶ側は ascent + descent を使う）。 */
    public int verticalAdvance(int gid) {
        return vmtx.advance(gid);
    }

    /** 縦書きの計量の表（{@code vhea}・{@code vmtx}）を持つか。 */
    public boolean hasVerticalMetrics() {
        return vmtx.present();
    }

    /**
     * 字形の縦の原点の y（設計単位・ベースラインから上が正）。{@code VORG} があればその値、無ければ {@code vmtx} の上の余白と字形の箱の
     * 上端から（{@code yMax + topSideBearing}）、どちらも無ければ {@code Integer#MIN_VALUE}（呼ぶ側は ascent を使う）。
     */
    public int verticalOriginY(int gid) {
        int o = vmtx.originY(gid);
        if (o != Integer.MIN_VALUE) return o;
        if (!vmtx.present()) return Integer.MIN_VALUE;
        GlyphOutline g = outline(gid);
        if (g.isEmpty()) return Integer.MIN_VALUE;
        float top = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < g.points(); i++) top = Math.max(top, g.y(i));
        return Math.round(top) + vmtx.topSideBearing(gid);
    }

    /** 字形の輪郭（設計単位・y が上向き）。無い・空白・壊れた字形は空の輪郭。 */
    public GlyphOutline outline(int gid) {
        try {
            if (glyf != null) return glyf.load(gid).outline();
            if (cff != null && gid >= 0 && gid < cff.numGlyphs()) return Type2Charstring.outline(cff, gid);
        } catch (MalformedFontException e) {
            return new GlyphOutline();
        }
        return new GlyphOutline();
    }

    /** 可変書体のインスタンスの正規化座標（可変でない・既定の形なら null）。 */
    public float[] normalizedCoords() {
        return coords == null ? null : coords.clone();
    }

    /** 表の中身を読むだけの {@code ByteBuffer} で（{@code GPOS}・{@code kern}・{@code GDEF} を外の読み手へ）。無ければ null。 */
    public ByteBuffer tableBuffer(String tag) {
        FontData t = face.table(tag);
        return t == null ? null : t.buffer();
    }

    /** カラー字形の表（{@code COLR}・{@code CPAL}）。無ければ null。 */
    public ColorTables color() {
        return color;
    }

    /** カラーのビットマップ。無ければ null。 */
    public BitmapStrikes strikes() {
        return strikes;
    }

    /** 表示の名前（ファミリ）。組版上のファミリ（16）を先に。 */
    public String familyName() {
        return new NameTable(face.table("name")).preferred(NameTable.TYPOGRAPHIC_FAMILY, NameTable.FAMILY);
    }

    /** 表示の名前（スタイル）。 */
    public String styleName() {
        return new NameTable(face.table("name")).preferred(NameTable.TYPOGRAPHIC_SUBFAMILY, NameTable.SUBFAMILY);
    }

    public NameTable names() {
        return new NameTable(face.table("name"));
    }
}
