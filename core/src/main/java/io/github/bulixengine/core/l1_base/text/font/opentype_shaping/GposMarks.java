package io.github.bulixengine.core.l1_base.text.font.opentype_shaping;

import java.nio.ByteBuffer;

import static io.github.bulixengine.core.l1_base.text.font.opentype_shaping.OtLayout.coverage;
import static io.github.bulixengine.core.l1_base.text.font.opentype_shaping.OtLayout.s16;
import static io.github.bulixengine.core.l1_base.text.font.opentype_shaping.OtLayout.u16;

/**
 * GPOS のマークの付け方（型 4 基の字へ・型 5 合字へ・型 6 マークへ。拡張の型 9 も解く。BX-308 ③）: マークの錨を前の基の字・合字の部品・
 * マークの錨に重ねる横と縦のずれ（設計単位）を求める。送り幅の詰め（{@code kern}）は {@link KerningTable} が受け持つ。
 */
public final class GposMarks {
    private final OtLayout l;
    private final ByteBuffer t;

    public GposMarks(OtLayout layout) {
        this.l = layout;
        this.t = layout.t;
    }

    /**
     * lookup {@code lookups} を順に掛け、マークのずれを {@code dx}・{@code dy}（設計単位）に書く。{@code adv} は各字の送り幅（設計単位。
     * マークは 0）で、字の位置はその累計。
     */
    public void apply(GlyphRun b, int[] adv, int[] dx, int[] dy, int[] lookups, KerningTable variations) {
        int[] pen = new int[b.length];
        for (int i = 1; i < b.length; i++) pen[i] = pen[i - 1] + adv[i - 1];
        for (int li : lookups) {
            try {
                int type = l.lookupType(li);
                int flag = l.lookupFlag(li), filter = l.markFilteringSet(li);
                for (int i = 0; i < b.length; i++) {
                    if (!l.canMatch(li, b.glyphs[i]) || l.skips(b.glyphs[i], flag, filter)) continue; // 要約に無い字は付けない
                    for (int k = 0; k < l.subtableCount(li); k++) {
                        int st = l.subtable(li, k), ty = type;
                        if (type == 9) {
                            ty = u16(t, st + 2);
                            st += t.getInt(st + 4);
                        }
                        if ((ty == 4 || ty == 5 || ty == 6) && attach(ty, st, b, i, pen, dx, dy, variations)) break;
                    }
                }
            } catch (RuntimeException e) {
                // 壊れた lookup は飛ばす
            }
        }
    }

    private boolean attach(int type, int st, GlyphRun b, int i, int[] pen, int[] dx, int[] dy, KerningTable v) {
        if (u16(t, st) != 1) return false;
        int mi = coverage(t, st + u16(t, st + 2), b.glyphs[i]);
        if (mi < 0) return false;
        int classes = u16(t, st + 6);
        int markArray = st + u16(t, st + 8);
        if (mi >= u16(t, markArray)) return false;
        int markClass = u16(t, markArray + 2 + 4 * mi);
        int markAnchor = markArray + u16(t, markArray + 4 + 4 * mi);
        if (markClass >= classes) return false;
        // 付ける先: 基の字と合字はマークを飛ばした前の字、マークへはすぐ前のマーク
        int j = i - 1;
        if (type != 6) {
            while (j >= 0 && isMark(b.glyphs[j])) j--;
        } else if (j >= 0 && !isMark(b.glyphs[j])) {
            return false;
        }
        if (j < 0) return false;
        int bi = coverage(t, st + u16(t, st + 4), b.glyphs[j]);
        if (bi < 0) return false;
        int baseArray = st + u16(t, st + 10);
        if (bi >= u16(t, baseArray)) return false;
        int anchorOff;
        if (type == 5) {
            int attach = baseArray + u16(t, baseArray + 2 + 2 * bi);
            int comps = u16(t, attach);
            if (comps == 0) return false;
            int c = b.component[i] > 0 ? Math.min(b.component[i], comps) - 1 : comps - 1;
            anchorOff = u16(t, attach + 2 + 2 * (c * classes + markClass));
            if (anchorOff == 0) return false;
            anchorOff += attach;
        } else {
            int off = u16(t, baseArray + 2 + 2 * (bi * classes + markClass));
            if (off == 0) return false;
            anchorOff = baseArray + off;
        }
        dx[i] = (pen[j] + dx[j] + anchor(anchorOff, false, v)) - (pen[i] + anchor(markAnchor, false, v));
        dy[i] = dy[j] + anchor(anchorOff, true, v) - anchor(markAnchor, true, v);
        return true;
    }

    /** 錨の座標（設計単位）。可変フォントの形式 3 の錨は今の座標の変化量を足す。 */
    private int anchor(int a, boolean y, KerningTable variations) {
        int v = s16(t, a + (y ? 4 : 2));
        return variations == null ? v : v + variations.anchorDelta(t, a, y);
    }

    private boolean isMark(int g) {
        return l.gdef != null && l.gdef.isMark(g);
    }
}
