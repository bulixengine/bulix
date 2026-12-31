package io.github.bulixengine.core.l1_base.text.font.font_file.font_tables;

/**
 * 面の基本の計量（{@code head}・{@code hhea}・{@code maxp}・{@code OS/2}・{@code post}）。値は設計単位。
 * 可変書体のインスタンスは {@code MVAR} の変化量を足した値（FreeType と同じ欄に足す）。
 */
public final class FaceMetrics {

    public final int unitsPerEm;
    public final int indexToLocFormat;
    public final int macStyle;
    public final int numGlyphs;
    public final int hheaAscender, hheaDescender, hheaLineGap;
    public final int numberOfHMetrics;
    /** {@code OS/2} があるか。無ければ下の {@code OS/2} の欄は 0。 */
    public final boolean hasOs2;
    public final int os2Version, weightClass, widthClass, fsSelection;
    public final int typoAscender, typoDescender, typoLineGap, winAscent, winDescent, xHeight, capHeight;
    public final int strikeoutSize, strikeoutPosition;
    public final int underlinePosition, underlineThickness;

    private FaceMetrics(SfntFace face, float[] coords) {
        FontData head = face.table("head");
        unitsPerEm = head != null && head.length() >= 54 ? head.u16(18) : 0;
        indexToLocFormat = head != null && head.length() >= 54 ? head.s16(50) : 0;
        macStyle = head != null && head.length() >= 54 ? head.u16(44) : 0;
        FontData maxp = face.table("maxp");
        numGlyphs = maxp != null && maxp.length() >= 6 ? maxp.u16(4) : 0;
        FontData hhea = face.table("hhea");
        boolean hh = hhea != null && hhea.length() >= 36;
        hheaAscender = hh ? hhea.s16(4) : 0;
        hheaDescender = hh ? hhea.s16(6) : 0;
        hheaLineGap = hh ? hhea.s16(8) : 0;
        numberOfHMetrics = hh ? hhea.u16(34) : 0;
        FontData os2 = face.table("OS/2");
        hasOs2 = os2 != null && os2.length() >= 78;
        boolean var = coords != null;
        if (hasOs2) {
            os2Version = os2.u16(0);
            weightClass = os2.u16(4);
            widthClass = os2.u16(6);
            fsSelection = os2.u16(62);
            typoAscender = os2.s16(68) + mvar(face, coords, var, "hasc");
            typoDescender = os2.s16(70) + mvar(face, coords, var, "hdsc");
            typoLineGap = os2.s16(72) + mvar(face, coords, var, "hlgp");
            winAscent = os2.u16(74) + mvar(face, coords, var, "hcla");
            winDescent = os2.u16(76) + mvar(face, coords, var, "hcld");
            xHeight = (os2Version >= 2 && os2.length() >= 90 ? os2.s16(86) : 0) + (os2Version >= 2 ? mvar(face, coords, var, "xhgt") : 0);
            capHeight = (os2Version >= 2 && os2.length() >= 90 ? os2.s16(88) : 0) + (os2Version >= 2 ? mvar(face, coords, var, "cpht") : 0);
            strikeoutSize = os2.s16(26) + mvar(face, coords, var, "strs");
            strikeoutPosition = os2.s16(28) + mvar(face, coords, var, "stro");
        } else {
            os2Version = weightClass = widthClass = fsSelection = 0;
            typoAscender = typoDescender = typoLineGap = winAscent = winDescent = xHeight = capHeight = 0;
            strikeoutSize = strikeoutPosition = 0;
        }
        FontData post = face.table("post");
        boolean ps = post != null && post.length() >= 12;
        underlinePosition = (ps ? post.s16(8) : 0) + (ps ? mvar(face, coords, var, "undo") : 0);
        underlineThickness = (ps ? post.s16(10) : 0) + (ps ? mvar(face, coords, var, "unds") : 0);
    }

    private static int mvar(SfntFace face, float[] coords, boolean var, String tag) {
        return var ? Math.round(FontVariations.metricDelta(face, coords, FontData.tag(tag))) : 0;
    }

    /** {@code coords} は可変書体のインスタンスの正規化座標（可変でなければ null）。 */
    public static FaceMetrics read(SfntFace face, float[] coords) {
        return new FaceMetrics(face, coords);
    }

    /** {@code OS/2} の {@code fsSelection} の USE_TYPO_METRICS（ビット 7）。 */
    public boolean useTypoMetrics() {
        return hasOs2 && (fsSelection & (1 << 7)) != 0;
    }

    /** 斜体か（{@code OS/2} の ITALIC・OBLIQUE。{@code OS/2} の無い古い書体は {@code head.macStyle} のビット 1）。 */
    public boolean italic() {
        return hasOs2 ? (fsSelection & (1 | 1 << 9)) != 0 : (macStyle & 2) != 0;
    }
}
