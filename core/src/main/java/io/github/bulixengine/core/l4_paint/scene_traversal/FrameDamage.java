package io.github.bulixengine.core.l4_paint.scene_traversal;

import io.github.bulixengine.core.l4_paint.paint_item.PaintOffsets;
import io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.PreparedFrame;
import io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.SceneDamage;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.ExcludedNodes;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.SceneSource;


/**
 * 1 つの描画先で、前に描いたフレームから描き直す範囲のうちシーンから決まる分（BX-210）。シーンの違い（{@link SceneDamage}）に、
 * 塗りの色・利用者の平行移動（{@link RenderFrame#offsets} の不変の表の実体）・描かない節（{@link RenderFrame#exclude}）の変化と、描画器が差分描画を
 * 切ったこと（{@link #partialRepaint}）を全面として足す。
 * 補間・外の事情で変わる項目と重ね描きの分は走査器が足す（{@link SceneWalker}）。
 *
 * <p>描画器の準備（{@code RenderBackend#prepare}）が 1 フレームに 1 度だけ {@link #next} で比べる相手を進め、範囲を準備した値
 * （{@link PreparedFrame}）に持たせる（BX-205 で plan → take を削除）。描画器が 1 つ持つ。スレッドセーフではない。</p>
 */
public final class FrameDamage {
    private final SceneDamage scene = new SceneDamage();
    private int prevClear;
    /** 前のフレームの利用者の平行移動の表（不変の値。実体が違えば全面。BX-273 で版の数を比べる形から改めた）。 */
    private PaintOffsets prevUserOffsets;
    /** 前のフレームの描かない節（{@link RenderFrame#exclude}。違えば全面）。 */
    private ExcludedNodes prevExclude;
    private boolean partial = true;
    /** 最後に準備したフレーム（{@link #take} がこれでなければ全面。1 度使ったら捨てる）。 */
    private PreparedFrame last;

    /** 差分描画を切り替える（描画器ごと。切ると毎フレーム全面。比較の基準・切り分け用。絵は同じでなければならない）。 */
    public void partialRepaint(boolean on) { partial = on; }

    public boolean partialRepaint() { return partial; }

    /**
     * フレーム {@code frame} の描き直す範囲を求め、比べる相手をこのフレームへ進める。シーンが無ければ null（全面）で、比べる相手を捨てる。
     */
    public SceneDamage.Rects next(RenderFrame frame, int clearColor) {
        SceneSource source = frame.scene();
        if (source == null) {
            reset();
            return null;
        }
        SceneDamage.Rects rects = scene.next(source.scene(), source.properties());
        if (clearColor != prevClear) rects.setFull("clear-color");
        if (!partial) rects.setEverything("partial-off");
        if (frame.offsets() != prevUserOffsets) rects.setEverything("user-offsets");
        if (!java.util.Objects.equals(frame.exclude(), prevExclude)) rects.setEverything("exclude");
        prevClear = clearColor;
        prevUserOffsets = frame.offsets();
        prevExclude = frame.exclude();
        return rects;
    }

    /**
     * 描画器の準備（{@code RenderBackend#prepare}）: シーンの違いの範囲を求め、描き直しが要るかを
     * その範囲と {@code outside}（走査器のシーンの外の変化。{@link SceneWalker#changesOutsideScene}）で答える。シーンが無ければ全面。
     */
    public PreparedFrame prepare(RenderFrame f, int clearColor, java.util.function.Predicate<PreparedFrame> outside) {
        SceneDamage.Rects rects = f.isEmpty() ? null : next(f, clearColor);
        PreparedFrame p = new PreparedFrame(f, rects, true, null);
        return last = rects == null || !rects.isEmpty() || outside.test(p) ? p : new PreparedFrame(f, rects, false, null);
    }

    /**
     * 描く準備した値: 最後に準備した値ならそのまま、そうでなければ比べる相手を今のフレームへ進めて全面にした値（1 度使ったら捨てる）。
     */
    public PreparedFrame take(PreparedFrame p, int clearColor) {
        boolean mine = p == last;
        last = null;
        if (mine) return p;
        RenderFrame f = p.frame();
        SceneDamage.Rects r = f.isEmpty() ? null : next(f, clearColor);
        if (r != null) r.setEverything("not-prepared");
        return new PreparedFrame(f, r, true, null);
    }

    /** 比べる相手を捨てる（次は全面）。描画先が不定になったとき（例外・別の描画先・シーンの無いフレーム）。 */
    public void reset() {
        scene.reset();
        prevUserOffsets = null;
    }
}
