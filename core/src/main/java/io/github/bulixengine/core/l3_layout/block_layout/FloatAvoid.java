package io.github.bulixengine.core.l3_layout.block_layout;

import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxGeometry;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxSizing;
import io.github.bulixengine.core.l3_layout.constraint_space.ConstraintSpace;
import io.github.bulixengine.core.l3_layout.constraint_space.FloatSpace;
import io.github.bulixengine.core.l3_layout.constraint_space.FormattingKind;

/**
 * 同じ BFC の float と流れの箱（Engine v3 BX-181。旧 {@code FlowBuilder} の {@code floatSpace} の受け渡しと BFC の箱の回避の移植）。
 * 除外領域 {@link FloatSpace} は不変なので、子へは自分の上端基準へ動かした写しを {@link ConstraintSpace#exclusions} で渡し、
 * 子が置いた float は子の断片の {@link LayoutFragment#floatsOut} から受け取って足す（共有の可変の領域を持たない）。
 *
 * <ul>
 *   <li>独立した整形コンテキストを作らないブロック（{@link #intrude}）: 箱は float に重なって置かれ、中の行が float を避ける
 *       （CSS 2.2 §9.5）。子の上端は余白の相殺で決まるので、自分の上の余白で見積もって整形し、子孫の余白が抜けて上端が違えば
 *       正しい上端の座標で整形し直す（1 回。LayoutNG の BFC の位置が後で決まる場合と同じ）。</li>
 *   <li>独立した整形コンテキストの根・置換要素・flex・grid・表（{@link #place}）: border-box が float の margin-box と重ならない（余白は
 *       float に重なってよい）。幅が auto なら float の間の残り幅に縮み、残り幅に入らなければ次に float が終わる所まで下がる。</li>
 * </ul>
 */
final class FloatAvoid {
    private FloatAvoid() { }

    /** 外の float と重ならずに置く箱か（独立した整形コンテキストの根・置換要素・ブロック以外の表示型）。 */
    static boolean avoids(BoxNode child) {
        return child.replaced() != null || child.kind != BoxKind.BLOCK || BoxGeometry.establishesBfc(child.style);
    }

    /**
     * 独立した整形コンテキストを作らないブロックの子を、除外領域 {@code exc}（チャンク基準）を渡して整形し {@code b} に足す。
     * 子が置いた float を足した領域を返す。
     */
    static FloatSpace intrude(BoxNode child, ConstraintSpace sp, FloatSpace exc, ChunkBuilder b, LayoutFragment prev,
                                LayoutSession s) {
        float mT = BoxGeometry.marginTop(child.style, sp.availableWidth, s), y = b.edge(Math.max(0, mT), Math.min(0, mT));
        LayoutFragment f = s.cache().layout(child, sp.withExclusions(exc.at(0, -y)), prev, s);
        float actual = b.edge(f.topPos(), f.topNeg());
        if (actual != y) { // 子孫の余白が相殺で抜けて上端が見積もりと違った: 正しい上端の座標で整形し直す
            y = actual;
            f = s.cache().layout(child, sp.withExclusions(exc.at(0, -y)), f, s);
        }
        b.add(f, 0);
        return exc.then(f.floatsOut, f.marginLeft, y);
    }

    /** float と重ならない箱を、残り幅に縮めるか float の下へ下げて {@code b} に足す（位置と幅の規則は Chrome と同じ。BX-345 ⑱）。 */
    static void place(BoxNode child, ConstraintSpace sp, FloatSpace exc, ChunkBuilder b, LayoutFragment prev,
                      LayoutSession s) {
        float cw = sp.availableWidth;
        BoxGeometry g = new BoxGeometry(child.style, cw, s);
        float predicted = b.edge(Math.max(0, g.mT), Math.min(0, g.mT)), y = predicted;
        boolean fills = child.replaced() == null && Float.isNaN(BoxSizing.decidedWidth(child, sp, g, s)), rtl = sp.containerRtl();
        boolean shrinks = child.kind == BoxKind.TABLE || FormattingKind.adapts(child, sp.writingMode); // 残り幅に縮小して合わせる
        LayoutFragment f = s.cache().layout(child, sp, prev, s);
        float x = f.marginLeft, used = Float.NaN;
        for (int guard = 0; guard < 64; guard++) {
            float h = Math.max(f.height, 0.01f);
            if (!exc.intrudes(y, y + h)) {
                if (Float.isNaN(used)) {
                    x = f.marginLeft;
                    break;
                }
                used = Float.NaN; // 下げた・縮めた後で float に掛からなくなった: 元の幅で整形し直す
                f = s.cache().layout(child, sp, f, s);
                continue;
            }
            float[] av = exc.available(y, y + h, cw);
            float left = Math.max(av[0], g.mL), right = Math.min(av[1], cw - g.mR); // 余白は float の幅に重なる
            float band = Math.max(0, right - left);
            if (fills && !(Math.abs(band - used) <= 0.01f)) {
                used = band;
                f = s.cache().layout(child, shrinks ? sp.withAvailableWidth(band + g.mL + g.mR)
                        : sp.withFixedWidth(g.clampWidth(child.style, band, cw, s)), f, s);
                continue;
            }
            float room = right - left - f.width;
            x = g.autoML && g.autoMR ? left + Math.max(0, LayoutUnit.share(room, 2)) : g.autoML || rtl && !g.autoMR ? right - f.width : left;
            if (f.width <= (rtl ? right - av[0] : av[1] - left) + 0.01f) break; // 行の終わりの側の余白は、はみ出してよい
            float next = exc.nextBottom(y); // 入らない: 次に float が終わる所まで下げる
            if (next == Float.POSITIVE_INFINITY) break;
            y = next;
        }
        if (y != predicted) b.addAt(f, x - f.marginLeft, y);
        else b.add(f, x - f.marginLeft);
    }
}
