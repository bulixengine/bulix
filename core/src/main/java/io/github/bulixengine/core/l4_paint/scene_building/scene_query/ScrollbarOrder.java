package io.github.bulixengine.core.l4_paint.scene_building.scene_query;

import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChildren;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChunk;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.StackingKind;

/**
 * 重ねの文脈のスクロールコンテナのスクロールバーを描く位置（BX-313D。描画と当たり判定が同じ値を読む）: 含む子孫の後、包含ブロックが外にある流れの外の子
 * （位置の基準を持つ。BX-313C）の前（Chrome と同じく、逃げる子はスクロールバーの上。BX-313C ②）。逃げる子が無ければ全ての子の後。
 *
 * <p>描く順に最初の逃げる子 {@link #firstEscaper} を返し、描画はその子の直前にスクロールバーを描き、当たり判定は逆順にその子を調べた直後に調べる。
 * 順は描画の段の順（負の z-index の段・z-index の無い位置指定の段の直下の子・正の z-index の段。z の段は {@link SceneLayer#compareStackOrder} の
 * 安定な並べ替え）。{@code content-visibility: auto} の層は中を探さない（描画と当たり判定で見えるかが位置に依り、必ずたどられる子だけを位置にする）。
 * 費用はチャンクの段の印で位置指定を含まないチャンクを飛ばすので、チャンクの数と位置指定の子の数に比例する。</p>
 */
public final class ScrollbarOrder {
    private ScrollbarOrder() { }

    /** 層 {@code s} のスクロールバーより上に描く最初の子（無ければ null: スクロールバーは全ての子の後）。 */
    public static SceneLayer firstEscaper(SceneLayer s) {
        if (!s.wantsScrollbars() || !s.passesOof() || s.stackingKind() != StackingKind.STACKING) return null;
        SceneLayer e = firstZ(s, SceneLayer.LAYER_NEG);
        if (e != null) return e;
        SceneChildren sc = s.children;
        for (int k = 0; k < sc.chunks.length; k++) {
            SceneChunk c = sc.chunks[k];
            if ((c.propagatedLayers & SceneLayer.LAYER_POS0) == 0) continue;
            for (SceneLayer child : c.layers) {
                if ((child.propagatedLayers() & SceneLayer.LAYER_POS0) != 0 && escapes(child)) return child;
            }
        }
        return firstZ(s, SceneLayer.LAYER_POSZ);
    }

    /** 包含ブロックが外にある流れの外の子か（位置の基準を持つ層。{@code AnchorScroll#basePlacer}）。 */
    private static boolean escapes(SceneLayer c) {
        return c.follow() != null && c.follow().basePlacer() != null && !c.displayNone() && !c.contentVisibilityAuto();
    }

    /** {@code s} の z の段 {@code mask} の項目のうち、並べた順で最初の逃げる子。 */
    private static SceneLayer firstZ(SceneLayer s, int mask) {
        SceneLayer[] best = new SceneLayer[1];
        collectZ(s, mask, best);
        return best[0];
    }

    private static void collectZ(SceneLayer container, int mask, SceneLayer[] best) {
        SceneChildren sc = container.children;
        for (int k = 0; k < sc.chunks.length; k++) {
            SceneChunk chunk = sc.chunks[k];
            if ((chunk.propagatedLayers & mask) == 0) continue;
            for (SceneLayer child : chunk.layers) {
                if ((child.propagatedLayers() & mask) == 0 || child.displayNone() || child.contentVisibilityAuto()) continue;
                if (child.stackingKind() == StackingKind.STACKING) {
                    boolean matches = !child.isTopLayer() && (mask == SceneLayer.LAYER_NEG ? child.zIndex() < 0 : child.zIndex() > 0);
                    if (matches && escapes(child) && (best[0] == null || SceneLayer.compareStackOrder(child, best[0]) < 0)) best[0] = child;
                } else {
                    collectZ(child, mask, best); // 値の部品（入力欄）の中に流れの外の子は無い
                }
            }
        }
    }
}
