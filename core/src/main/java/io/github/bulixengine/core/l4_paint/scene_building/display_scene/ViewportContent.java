package io.github.bulixengine.core.l4_paint.scene_building.display_scene;

import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChildren;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChunk;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.OofBase;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.StackingKind;

/**
 * ビューポートの中身の層の判定（BX-356 ④。{@code ScrollLayering#eligible} の文書の根の箱の分）: 文書の根の箱の中身（ビューポートに留まる層を除く全部）を
 * 内側のスクロールの箱と同じ 1 層にできるか。値で決める（シーンだけを読む。走査器 {@code WalkSupport#mayScrollAsOneNode} と層割りと描き直す範囲が
 * 同じ値を使う）。
 *
 * <p><b>留まる層</b>（{@link #pinned}）: 包含ブロックがビューポートの {@code position: fixed} の層。根の子として置いた層と、深い位置に位置の基準
 * （{@link OofBase}。置いた主の箱が文書の根の箱）を付けて置いた層がある。走査器は留まる層を中身の節の外（根の段）に描くので、層にできるのは
 * 留まる層が全て根の重ねの文脈で中身の後に続けて描かれるとき: 留まる層の描く順の鍵（段・z-index・木の順。{@code SceneTraversal} の位置指定の段と
 * z-index の段の順）が、中身の位置指定の段のどの項目の鍵より後で、中身に後の段（重ねの文脈を作らないスクロールコンテナのスクロールバー）が無い。</p>
 *
 * <p><b>中身にできない子孫</b>: sticky・{@code content-visibility: auto}・アンカーに合わせて置いた箱（包含矩形が描く位置を表さない・中身と一緒に
 * 動かない）、重ねの文脈の中の留まる層（描く順が中の重ねの文脈にある）。位置の基準だけを持つ他の流れの外の層は、置いた主の箱が中身の中なので
 * 中身と一緒に動く。</p>
 *
 * <p><b>費用</b>: 根から、位置指定の段・後の段・包含矩形が描く位置を表さない印を持つ層への道だけを下りる（位置指定の箱と留まる層の数 × 深さ）。
 * 組んでいない窓の外のチャンクは描かれない（走査器も下りない）ので見ない。</p>
 */
public final class ViewportContent {
    private ViewportContent() {
    }

    /** 下りる道の印（位置指定の段・後の段。包含矩形が描く位置を表さない印は層の {@link SceneLayer#hasDynamicBounds} で見る）。 */
    private static final int PATH = SceneLayer.LAYER_NEG | SceneLayer.LAYER_POS0 | SceneLayer.LAYER_POSZ | SceneLayer.LAYER_AFTER;
    private static final int POS0 = 1, POSZ = 2;

    /** 根 {@code root}（{@code ScrollLayering#eligible} の共通の条件を満たす文書の根の箱）の中身を 1 層にできるか。 */
    public static boolean eligible(SceneLayer root) {
        SceneChildren k = root.children;
        if ((k.propagatedLayers & SceneLayer.LAYER_HOIST) != 0 || k.backdropBelow || k.propagatesBlend) return false;
        Order o = new Order();
        if (!o.walk(root, root, false)) return false;
        return o.pinned == 0 || (!o.after && (o.content == null || less(o.content, o.first)));
    }

    /**
     * 根 {@code root} の下の層 {@code l}（親 {@code parent}）が、ビューポートに留まる層か: 包含ブロックがビューポートの fixed の層で、根の子か、
     * 置いた主が文書の根の箱の位置の基準を持つ（{@code ScrollTree#place} が留める層と同じ）。
     */
    public static boolean pinned(SceneLayer root, SceneLayer parent, SceneLayer l) {
        if (!l.isFixed()) return false;
        if (parent == root) return root.stackingKind() == StackingKind.ROOT;
        OofBase b = l.follow() != null ? l.follow().base() : null;
        return b != null && b.placer().role == io.github.bulixengine.core.l2_document.box_tree.box_node.BoxRole.DOCUMENT;
    }

    /** 描く順の鍵 {段, z-index, 木の順} の比較（{@code a} が {@code b} より先に描かれるか）。 */
    private static boolean less(int[] a, int[] b) {
        for (int i = 0; i < 3; i++) if (a[i] != b[i]) return a[i] < b[i];
        return false;
    }

    /** 道を下りながら、中身の最後の項目と留まる層の最初の項目の鍵を覚える（1 回の判定の作業領域）。 */
    private static final class Order {
        int order, pinned;
        boolean after;
        int[] content, first;

        /** 層 {@code l} の子を見る（{@code stacked} なら根の重ねの文脈の中ではない: 中の位置指定の項目は根の段に出ない）。中身にできなければ偽。 */
        boolean walk(SceneLayer root, SceneLayer l, boolean stacked) {
            for (SceneChunk c : l.children.chunks) {
                if (c.isUnbuilt() || ((c.propagatedLayers & PATH) == 0 && !c.hasDynamicBounds)) continue;
                for (SceneLayer x : c.layers) {
                    if (x.displayNone() || ((x.propagatedLayers() & PATH) == 0 && !x.hasDynamicBounds())) continue;
                    if (x.sticky() != null || x.contentVisibilityAuto() || (x.follow() != null && x.follow().anchored())) return false;
                    if (pinned(root, l, x)) {
                        if (stacked || x.stackingKind() != StackingKind.STACKING || x.zIndex() < 0) return false;
                        int[] key = {x.zIndex() == 0 ? POS0 : POSZ, x.zIndex(), order++};
                        if (first == null || less(key, first)) first = key;
                        pinned++;
                        continue; // 部分木ごと中身の外
                    }
                    boolean stacking = x.stackingKind() == StackingKind.STACKING;
                    if (!stacked) {
                        if (stacking && x.zIndex() >= 0 && !x.isTopLayer()) last(x.zIndex() == 0 ? POS0 : POSZ, x.zIndex());
                        else if (x.stackingKind() == StackingKind.POSITIONED) last(POS0, 0);
                        if (!stacking && (x.propagatedLayers() & SceneLayer.LAYER_AFTER) != 0 && x.wantsScrollbars()) after = true;
                    }
                    if (!walk(root, x, stacked || stacking)) return false;
                }
            }
            return true;
        }

        /** 中身の位置指定の段の項目（段・z-index）を木の順で覚える。 */
        private void last(int phase, int z) {
            int[] key = {phase, z, order++};
            if (content == null || less(content, key)) content = key;
        }
    }
}
