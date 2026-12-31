package io.github.bulixengine.core.l4_paint.scene_building.display_scene;

import io.github.bulixengine.core.l2_document.css.computed_style.StyleFacts;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.TransformList;
import io.github.bulixengine.core.l2_document.css.computed_style.VisualStyle;
import io.github.bulixengine.core.l2_document.css.computed_style.WritingModes;
import io.github.bulixengine.core.l2_document.css.keyword_types.Position;
import io.github.bulixengine.core.l3_layout.scroll_and_viewport.ScrollPositions;

import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChildren;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChunk;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.SceneWindow;
import java.util.function.Consumer;

/**
 * シーンをスクロールの窓と先読みの帯だけ組む規則（BX-271。計画書 §1.12 決定 BI・§3.5a の候補 ⑧）。
 *
 * <p>縦に切るスクロールコンテナ（横書き）は、自分のスクロール量で見える範囲に帯 {@link #band} を上下へ足した窓を決め、窓を子へ
 * 位置の分だけずらして渡す。一様なブロックの流れ（{@code ChunkedFlow#isKeyed}）のチャンクのうち、断片の縦の範囲が窓と
 * 交わらないものは組まない（{@link SceneChunk#isUnbuilt}）。子を描くときに動かす層（変形・補間・sticky・固定・パンとズーム・縦書きの
 * 包み箱）の下へは窓を渡さない（全部組む）。窓の外のチャンクのうち、流れの直接の子が sticky・{@code <legend>} か、部分木に補間の
 * 宣言があるものは組む（{@code SceneNodes#buildsOffWindow}）。帯を超えて窓へ入る塗り（大きな変形の子孫・流れの外の子孫の大きなずれ）は、帯に入るまで描かない。</p>
 *
 * <p>窓は鍵の外の照合ではなく層の入力の一部: 組んでいないチャンクを下に持つ層は、親から受けた窓が組んだときと同じときだけ使い回し、
 * スクロールで窓のどれかが帯の半分より動いたフレーム（{@link #stale}）は、組んでいないチャンクを下に持つ層を使い回さずに組み直す
 * （チャンクは {@code FlowChunk ==} の鍵で使い回すので、組むのは新しく窓に入ったチャンクだけ）。</p>
 */
public final class SceneWindows {
    /** 先読みの帯の最小（CSS px）。帯はスクロールポートの高さとこれの大きいほう（BX-271 の実測で決めた）。 */
    static final float MIN_BAND = 400f;

    private SceneWindows() { }

    /** スクロールポートの高さ {@code portH} の窓の先読みの帯（見える範囲の上下へ足す）。 */
    public static float band(float portH) {
        return Math.max(MIN_BAND, portH);
    }

    /** 自分のスクロール量で子の窓を決める層か（縦に切るスクロールコンテナで、横書き）。 */
    public static boolean scrolls(Style st, BoxNode b) {
        return st.facts.scrollContainer && st.box.overflowY != null && st.box.overflowY.scrolls()
                && (st.inherited.writingMode == null || WritingModes.flowOf(st.inherited.writingMode) == WritingModes.HORIZONTAL);
    }

    /** 子を描くときに動かす層か（変形・補間・sticky・固定）。子へ窓を渡さない。 */
    public static boolean movesChildren(Style st) {
        VisualStyle v = st.visual;
        if (!TransformList.isNone(v.translate) || !TransformList.isNone(v.rotate) || !TransformList.isNone(v.scale)
                || !TransformList.isNone(v.transform)) return true;
        if (StyleFacts.declaresMotion(v)) return true;
        Position p = st.box.position;
        return p == Position.STICKY || p == Position.FIXED;
    }

    /** 縦の範囲 {@code [top, bottom]} が窓 {@code [wTop, wBot]} と交わるか。 */
    public static boolean intersects(float top, float bottom, float wTop, float wBot) {
        return bottom >= wTop && top <= wBot;
    }

    /** 窓が無限か（窓なし）。 */
    public static boolean unbounded(float wTop, float wBot) {
        return wTop == Float.NEGATIVE_INFINITY && wBot == Float.POSITIVE_INFINITY;
    }

    /**
     * 前回の層 {@code old}（鍵は当たった）を、親から受けた窓 {@code [wTop, wBot]} のこのフレームで使い回せるか。組んでいないチャンクを下に
     * 持たない層は窓に依らない。持つ層は、組み直すフレーム（{@code refresh}）でなく、窓を自分で決めたか受けた窓が同じなら使い回す。
     */
    public static boolean reusable(SceneLayer old, float wTop, float wBot, boolean refresh) {
        SceneChildren c = old.children;
        if (!c.unbuiltBelow) return true;
        if (refresh) return false;
        SceneWindow w = c.window;
        return w == null || w.own || (Float.compare(w.top, wTop) == 0 && Float.compare(w.bottom, wBot) == 0);
    }

    /**
     * シーン {@code scene} の、自分のスクロール量で窓を決めた層のどれかで、今のスクロール量 {@code scroll} の見える範囲が窓の端から帯の半分の
     * 内へ入ったか（そちらにまだ組んでいないチャンクがある側だけ）。たどるのは組んでいないチャンクを下に持つ層だけ。
     */
    public static boolean stale(DisplayScene scene, ScrollPositions scroll) {
        return scene != null && stale(scene.root, scroll);
    }

    private static boolean stale(SceneLayer l, ScrollPositions scroll) {
        SceneChildren sc = l.children;
        if (!sc.unbuiltBelow) return false;
        SceneWindow w = sc.window;
        if (w != null && w.scroller && l.node() != null) {
            float portH = Math.max(0f, l.h - l.bT() - l.bB()), half = band(portH) / 2f;
            float top = l.bT() + scroll.getScrollY(l.node()), bottom = top + portH;
            if (w.top > l.bT() && top < w.top + half) return true;
            if (w.bottom < l.scrollHeight() && bottom > w.bottom - half) return true;
        }
        for (SceneChunk c : sc.chunks) {
            if (!c.unbuiltBelow || c.isUnbuilt()) continue;
            for (SceneLayer k : c.layers) {
                if (stale(k, scroll)) return true;
            }
        }
        return false;
    }

    /** 自分のスクロール量で窓を決めた層 {@code l} の、見える範囲が組んだ範囲に収まる縦の量の下限（上に組んでいないチャンクが無ければ下限は無い）。 */
    public static float builtFrom(SceneLayer l) {
        SceneWindow w = l.children.window;
        return w == null || !w.scroller || w.top <= l.bT() ? Float.NEGATIVE_INFINITY : w.top - l.bT();
    }

    /** {@link #builtFrom} の上限（下に組んでいないチャンクが無ければ上限は無い）。 */
    public static float builtTo(SceneLayer l) {
        SceneWindow w = l.children.window;
        return w == null || !w.scroller || w.bottom >= l.scrollHeight() ? Float.POSITIVE_INFINITY : w.bottom - (l.h - l.bB());
    }

    /** 層 {@code root} の下の組んでいないチャンクを全部 {@code v} へ渡す（組んだ層だけをたどる。全部を読む読み手が窓の外を足すため）。 */
    public static void forEachUnbuilt(SceneLayer root, Consumer<SceneChunk> v) {
        if (!root.children.unbuiltBelow) return;
        for (SceneChunk c : root.children.chunks) {
            if (!c.unbuiltBelow) continue;
            if (c.isUnbuilt()) {
                v.accept(c);
                continue;
            }
            for (SceneLayer k : c.layers) forEachUnbuilt(k, v);
        }
    }

    /** シーンに組んでいないチャンクがあるか。 */
    public static boolean hasUnbuilt(DisplayScene scene) {
        return scene != null && scene.root.children.unbuiltBelow;
    }
}
