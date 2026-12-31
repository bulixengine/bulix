package io.github.bulixengine.core.l4_paint.scene_building.display_scene;

import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.CollapsedBorders;
import org.jetbrains.annotations.Nullable;

/**
 * スクロールバー 1 本の溝とつまみの位置（層の左上を {@code (x, y)} に置いた座標）。描く側（{@code WalkSupport#scrollbarOps}）・描き直す範囲
 * （{@code SceneDamage}）・当たり判定（{@code SceneHitTest}）が、同じ式の値を読む（BX-355。以前は 3 か所に式があった）。
 *
 * @param thumb     つまみの始めの端（溝の長い方の軸の座標）
 * @param size      つまみの長さ
 * @param perScroll スクロール 1px あたりのつまみの移動量
 */
public record ScrollBar(float x, float y, float w, float h, float thumb, float size, float perScroll) {
    /** 太さ（CSS px）。 */
    public static final int BAR = 4;

    /** 層 {@code l} の縦のスクロールバー（縦にスクロールする範囲が無いか、利用者が縦にスクロールできなければ null）。{@code scroll} は今のスクロール量。 */
    public static @Nullable ScrollBar vertical(SceneLayer l, float x, float y, float scroll) {
        if (!scrollsY(l)) return null;
        float at = y + l.bT() + 2, length = lengthY(l);
        float size = size(length, l.h, l.scrollHeight()), max = Math.max(1f, l.scrollHeight() - l.h);
        return new ScrollBar(besideX(l, x), at, BAR, length, thumb(at, length, size, scroll, max), size, (length - size) / max);
    }

    /** {@link #vertical} の横（下の辺に沿う）。 */
    public static @Nullable ScrollBar horizontal(SceneLayer l, float x, float y, float scroll) {
        if (!scrollsX(l)) return null;
        float at = x + l.bL() + 2, length = lengthX(l);
        float size = size(length, l.w, l.scrollWidth()), max = Math.max(1f, l.scrollWidth() - l.w);
        return new ScrollBar(at, belowY(l, y), length, BAR, thumb(at, length, size, scroll, max), size, (length - size) / max);
    }

    /** 層 {@code l} の溝の矩形を {@code out} へ渡す（つまみは溝の中を動く。スクロールのたびに呼ぶので、物を作らない）。 */
    public static void tracks(SceneLayer l, float x, float y, CollapsedBorders.RectVisitor out) {
        if (scrollsY(l)) out.rect(besideX(l, x), y + l.bT() + 2, besideX(l, x) + BAR, y + l.bT() + 2 + lengthY(l));
        if (scrollsX(l)) out.rect(x + l.bL() + 2, belowY(l, y), x + l.bL() + 2 + lengthX(l), belowY(l, y) + BAR);
    }

    /** {@code px} が縦のスクロールバーの幅の中か（ポインタが動くたびに呼ぶので、形を作る前に見る）。 */
    public static boolean acrossVertical(SceneLayer l, float x, double px) {
        return scrollsY(l) && px >= besideX(l, x) && px <= besideX(l, x) + BAR;
    }

    /** {@link #acrossVertical} の横。 */
    public static boolean acrossHorizontal(SceneLayer l, float y, double py) {
        return scrollsX(l) && py >= belowY(l, y) && py <= belowY(l, y) + BAR;
    }

    private static boolean scrollsY(SceneLayer l) { return l.userScrollsY() && l.scrollHeight() > l.h + 2 && l.h > 12; }

    private static boolean scrollsX(SceneLayer l) { return l.userScrollsX() && l.scrollWidth() > l.w + 2 && l.w > 12; }

    private static float besideX(SceneLayer l, float x) { return x + l.w - l.bR() - BAR - 2; }

    private static float belowY(SceneLayer l, float y) { return y + l.h - l.bB() - BAR - 2; }

    private static float lengthY(SceneLayer l) { return l.h - l.bT() - l.bB() - 4; }

    private static float lengthX(SceneLayer l) { return l.w - l.bL() - l.bR() - 4; }

    private static float size(float length, float port, float content) {
        return Math.round(Math.max(12, length * (port / content)));
    }

    private static float thumb(float at, float length, float size, float scroll, float max) {
        return at + (length - size) * Math.clamp(scroll / max, 0f, 1f);
    }

    /**
     * スクロール量が {@code scroll} のまま {@code a} から {@code b} へ替わっても、同じ画素を描くか（どちらも null 可）。初めの位置では、スクロールできる範囲が
     * 変わっても、つまみの長さが同じなら動かない。
     */
    public static boolean sameLook(@Nullable ScrollBar a, @Nullable ScrollBar b, float scroll) {
        if (a == null || b == null) return a == b;
        return a.x == b.x && a.y == b.y && a.w == b.w && a.h == b.h && a.thumb == b.thumb && a.size == b.size && (scroll == 0f || a.perScroll == b.perScroll);
    }
}
