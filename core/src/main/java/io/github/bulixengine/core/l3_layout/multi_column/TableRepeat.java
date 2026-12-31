package io.github.bulixengine.core.l3_layout.multi_column;

import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.keyword_types.DisplayInside;
import io.github.bulixengine.core.l3_layout.layout_fragment.BreakRules;
import io.github.bulixengine.core.l3_layout.layout_fragment.ChunkedFlow;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.constraint_space.FormattingKind;
import io.github.bulixengine.core.l3_layout.constraint_space.Fragmentainer;

/**
 * 段組の列で分けた表の、断片ごとに繰り返す見出しと脚注の行のまとまり（BX-309 ⑨。CSS Tables 3 の {@code table-header-group}・
 * {@code table-footer-group} の繰り返し。Chrome の LayoutNG と同じ条件）: 表の最初の {@code thead} / {@code tfoot} が {@code break-inside: avoid}
 * で、高さが列（器）の高さの 1/4 以下なら繰り返す。見出しは前の列から続く断片の頭に置いて中身をその分だけ下げ、脚注は次の列へ続く断片の中身の
 * 後ろに置く（表の中の原子は脚注の分だけ上で区切る。{@link ColumnBreaker#cap}）。写しは全体の断片の行のまとまりをそのまま置く。
 *
 * @param head     見出しの行のまとまり（繰り返さなければ null）
 * @param headX    見出しの横の位置（表の内容ボックスの左から）
 * @param headSpan 断片の頭で見出しが使う高さ（見出しを断片の頭に置き、行の間の間隔をその下に取る）
 * @param foot     脚注の行のまとまり（繰り返さなければ null）
 * @param footX    脚注の横の位置
 * @param footGap  中身の後ろから脚注の上端までの間
 * @param footSpan 脚注が使う高さ（{@code footGap} を含む）
 * @param rowsEnd  行と行のまとまり（脚注を除く）の下端（表の内容ボックスの上端から）。続く断片に残りの行が無ければ繰り返さない
 */
record TableRepeat(LayoutFragment head, float headX, float headSpan, LayoutFragment foot, float footX, float footGap, float footSpan, float rowsEnd) {
    private static final float EPS = Fragmentainer.EPS;

    /** 表の断片 {@code f} の繰り返す行のまとまり（表でないか、繰り返すものが無ければ null）。{@code fresh} は列の高さ。 */
    static TableRepeat of(LayoutFragment f, float fresh, LayoutSession s) {
        // 表でない箱は種類だけで弾く（歩き手は箱ごとに問う）
        if (f.box == null || f.flow == null || !f.box.kind.tableContainer() || !Float.isFinite(fresh)) return null;
        if (FormattingKind.of(f.box, s.writingMode()) != FormattingKind.TABLE) return null;
        ChunkedFlow fl = f.flow;
        int hk = -1, hi = -1, fk = -1, fi = -1;
        for (int k = 0; k < fl.chunks.length; k++) {
            LayoutFragment[] fs = fl.chunks[k].frags;
            for (int i = 0; i < fs.length; i++) {
                DisplayInside d = group(fs[i]);
                if (d == DisplayInside.TABLE_HEADER_GROUP && hk < 0) {
                    hk = k;
                    hi = i;
                } else if (d == DisplayInside.TABLE_FOOTER_GROUP && fk < 0) {
                    fk = k;
                    fi = i;
                }
            }
        }
        LayoutFragment head = hk >= 0 && repeats(fl.chunks[hk].frags[hi], fresh) ? fl.chunks[hk].frags[hi] : null;
        LayoutFragment foot = fk >= 0 && repeats(fl.chunks[fk].frags[fi], fresh) ? fl.chunks[fk].frags[fi] : null;
        if (head == null && foot == null) return null;
        float hy = head == null ? 0 : fl.y(hk, hi), fy = foot == null ? 0 : fl.y(fk, fi);
        float hGap = head == null ? 0 : Math.max(0, hy - above(fl, hy, true));
        float fGap = foot == null ? 0 : Math.max(0, fy - above(fl, fy, false));
        float end = 0;
        for (int k = 0; k < fl.chunks.length; k++) {
            LayoutFragment[] fs = fl.chunks[k].frags;
            for (int i = 0; i < fs.length; i++) {
                if (fs[i] == foot || fs[i].box == null || fs[i].box.kind == BoxKind.TABLE_CAPTION) continue;
                end = Math.max(end, fl.y(k, i) + fs[i].height);
            }
        }
        return new TableRepeat(head, head == null ? 0 : fl.chunks[hk].x[hi], head == null ? 0 : hGap + head.height,
                foot, foot == null ? 0 : fl.chunks[fk].x[fi], fGap, foot == null ? 0 : fGap + foot.height, end);
    }

    /** 全体の断片の座標 {@code y}（border-box の上端から。内容ボックスの上端は {@code insetTop}）より下に行が残るか。 */
    boolean rowsBelow(float y, float insetTop) {
        return y < insetTop + rowsEnd - EPS;
    }

    /** 行のまとまりの表示の種類（行のまとまりでなければ null）。 */
    private static DisplayInside group(LayoutFragment f) {
        BoxNode b = f.box;
        if (b == null || b.kind != BoxKind.TABLE_ROW_GROUP || b.style.box.display == null) return null;
        return b.style.box.display.inner();
    }

    /** 断片ごとに繰り返すか: {@code break-inside: avoid} で、列の高さ {@code fresh} の 1/4 以下。 */
    private static boolean repeats(LayoutFragment g, float fresh) {
        return BreakRules.avoidsInside(g.box.style) && g.height > 0 && g.height <= fresh / 4 + EPS;
    }

    /** 位置 {@code y} より上で終わる中身の下端（見出しはキャプションだけ、脚注は行と行のまとまりも数える。無ければ 0）。 */
    private static float above(ChunkedFlow fl, float y, boolean captionsOnly) {
        float b = 0;
        for (int k = 0; k < fl.chunks.length; k++) {
            LayoutFragment[] fs = fl.chunks[k].frags;
            for (int i = 0; i < fs.length; i++) {
                float e = fl.y(k, i) + fs[i].height;
                if (e > y + EPS) continue;
                boolean caption = fs[i].box != null && fs[i].box.kind == BoxKind.TABLE_CAPTION;
                if (caption || !captionsOnly) b = Math.max(b, e);
            }
        }
        return b;
    }
}
