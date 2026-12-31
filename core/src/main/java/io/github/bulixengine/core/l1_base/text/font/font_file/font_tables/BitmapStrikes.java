package io.github.bulixengine.core.l1_base.text.font.font_file.font_tables;

/**
 * カラーのビットマップの字形: {@code CBLC}/{@code CBDT}（画像の形式 17・18・19 の PNG）と {@code sbix}（{@code png }）。
 * 大きさの違う絵（ストライク）を並べて持ち、字形ごとに PNG のバイト列と位置を返す（復号は使う側）。
 */
public final class BitmapStrikes {

    static final int PNG = FontData.tag("png ");
    static final int DUPE = FontData.tag("dupe");

    /** 1 つのストライク。{@code ppem} は em の画素数、{@code ascender}・{@code descender} は画素（CBLC だけ。sbix は 0）。 */
    public record Strike(int ppem, int ascender, int descender) {}

    /** 1 字の絵。{@code left}・{@code top} は原点から左端・上端の画素（上が正）、{@code advance} は画素（無ければ 0）。 */
    public record Image(byte[] png, int left, int top, int advance) {}

    private final FontData cblc, cbdt, sbix;
    private final Strike[] strikes;
    private final int numGlyphs;
    private final int unitsPerEm;
    private final HorizontalMetrics hmtx;

    private BitmapStrikes(FontData cblc, FontData cbdt, FontData sbix, Strike[] strikes, int numGlyphs, int upem, HorizontalMetrics hmtx) {
        this.cblc = cblc;
        this.cbdt = cbdt;
        this.sbix = sbix;
        this.strikes = strikes;
        this.numGlyphs = numGlyphs;
        this.unitsPerEm = upem;
        this.hmtx = hmtx;
    }

    /** カラーのビットマップがあれば読む（CBLC/CBDT を先に）。無ければ null。 */
    public static BitmapStrikes read(SfntFace face, int numGlyphs, int unitsPerEm, HorizontalMetrics hmtx) {
        try {
            FontData cblc = face.table("CBLC"), cbdt = face.table("CBDT");
            if (cblc != null && cbdt != null) {
                int n = Math.min(cblc.u32(4), 256);
                Strike[] s = new Strike[n];
                for (int i = 0; i < n; i++) {
                    int at = 8 + i * 48;
                    s[i] = new Strike(cblc.u8(at + 45), cblc.s8(at + 16), cblc.s8(at + 17));
                }
                if (n > 0) return new BitmapStrikes(cblc, cbdt, null, s, numGlyphs, unitsPerEm, hmtx);
            }
            FontData sbix = face.table("sbix");
            if (sbix != null) {
                int n = Math.min(sbix.u32(4), 256);
                Strike[] s = new Strike[n];
                for (int i = 0; i < n; i++) s[i] = new Strike(sbix.u16(sbix.u32(8 + i * 4)), 0, 0);
                if (n > 0) return new BitmapStrikes(null, null, sbix, s, numGlyphs, unitsPerEm, hmtx);
            }
        } catch (MalformedFontException e) {
            return null;
        }
        return null;
    }

    public int count() {
        return strikes.length;
    }

    public Strike strike(int i) {
        return strikes[i];
    }

    /** ストライク {@code i} の字形 {@code gid} の絵。無ければ null。 */
    public Image image(int i, int gid) {
        try {
            return sbix != null ? sbixImage(i, gid, 0) : cbdtImage(i, gid);
        } catch (MalformedFontException e) {
            return null;
        }
    }

    private Image sbixImage(int i, int gid, int depth) {
        if (gid < 0 || gid >= numGlyphs || depth > 2) return null;
        int strikeAt = sbix.u32(8 + i * 4);
        int ppem = sbix.u16(strikeAt);
        int start = sbix.u32(strikeAt + 4 + gid * 4), end = sbix.u32(strikeAt + 8 + gid * 4);
        if (end - start < 8) return null;
        int at = strikeAt + start;
        int ox = sbix.s16(at), oy = sbix.s16(at + 2);
        int type = sbix.tagAt(at + 4);
        if (type == DUPE) return sbixImage(i, sbix.u16(at + 8), depth + 1);
        if (type != PNG) return null;
        byte[] png = sbix.copy(at + 8, end - start - 8);
        int height = pngHeight(png);
        int advance = unitsPerEm > 0 ? Math.round(hmtx.advance(gid) * ppem / (float) unitsPerEm) : 0;
        return new Image(png, ox, oy + height, advance);
    }

    private Image cbdtImage(int i, int gid) {
        int size = 8 + i * 48;
        int arrayAt = cblc.u32(size);
        int subtables = Math.min(cblc.u32(size + 8), 4096);
        for (int k = 0; k < subtables; k++) {
            int rec = arrayAt + k * 8;
            int first = cblc.u16(rec), last = cblc.u16(rec + 2);
            if (gid < first || gid > last) continue;
            int sub = arrayAt + cblc.u32(rec + 4);
            int indexFormat = cblc.u16(sub), imageFormat = cblc.u16(sub + 2);
            int imageData = cblc.u32(sub + 4);
            int off, len;
            int[] big = null;
            switch (indexFormat) {
                case 1 -> {
                    off = cblc.u32(sub + 8 + (gid - first) * 4);
                    len = cblc.u32(sub + 12 + (gid - first) * 4) - off;
                }
                case 2 -> {
                    len = cblc.u32(sub + 8);
                    off = (gid - first) * len;
                    big = bigMetrics(cblc, sub + 12);
                }
                case 3 -> {
                    off = cblc.u16(sub + 8 + (gid - first) * 2);
                    len = cblc.u16(sub + 10 + (gid - first) * 2) - off;
                }
                case 4 -> {
                    int n = cblc.u32(sub + 8);
                    off = -1;
                    len = 0;
                    for (int j = 0; j < n && j < 65536; j++) {
                        int pair = sub + 12 + j * 4;
                        if (cblc.u16(pair) == gid) {
                            off = cblc.u16(pair + 2);
                            len = cblc.u16(pair + 6) - off;
                            break;
                        }
                    }
                    if (off < 0) return null;
                }
                case 5 -> {
                    len = cblc.u32(sub + 8);
                    big = bigMetrics(cblc, sub + 12);
                    int n = cblc.u32(sub + 20);
                    off = -1;
                    for (int j = 0; j < n && j < 65536; j++) {
                        if (cblc.u16(sub + 24 + j * 2) == gid) {
                            off = j * len;
                            break;
                        }
                    }
                    if (off < 0) return null;
                }
                default -> {
                    return null;
                }
            }
            if (len <= 0) return null;
            int at = imageData + off;
            switch (imageFormat) {
                case 17 -> { // 小さな計量 + PNG
                    int bx = cbdt.s8(at + 2), by = cbdt.s8(at + 3), adv = cbdt.u8(at + 4);
                    int n = cbdt.u32(at + 5);
                    return new Image(cbdt.copy(at + 9, n), bx, by, adv);
                }
                case 18 -> { // 大きな計量 + PNG
                    int[] m = bigMetrics(cbdt, at);
                    int n = cbdt.u32(at + 8);
                    return new Image(cbdt.copy(at + 12, n), m[0], m[1], m[2]);
                }
                case 19 -> { // 計量は索引の表 + PNG
                    if (big == null) return null;
                    int n = cbdt.u32(at);
                    return new Image(cbdt.copy(at + 4, n), big[0], big[1], big[2]);
                }
                default -> {
                    return null;
                }
            }
        }
        return null;
    }

    /** BigGlyphMetrics の {@code [horiBearingX, horiBearingY, horiAdvance]}。 */
    private static int[] bigMetrics(FontData d, int at) {
        return new int[]{d.s8(at + 2), d.s8(at + 3), d.u8(at + 4)};
    }

    /** PNG の IHDR の高さ（読めなければ 0）。 */
    static int pngHeight(byte[] png) {
        if (png.length < 24) return 0;
        return ((png[20] & 0xFF) << 24) | ((png[21] & 0xFF) << 16) | ((png[22] & 0xFF) << 8) | (png[23] & 0xFF);
    }
}
