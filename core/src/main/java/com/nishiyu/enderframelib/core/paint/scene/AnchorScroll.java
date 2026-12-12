package com.nishiyu.enderframelib.core.paint.scene;

import com.nishiyu.enderframelib.core.css.WritingModes;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.layout.fragment.AnchorScrollInput;
import com.nishiyu.enderframelib.core.layout.fragment.WritingModeConverter;

import java.util.Arrays;

/**
 * スクロールへの追従の物理の値（シーンの層 {@link SceneLayer#follow} が持つ。CSS Anchor Positioning 1 §3.3・§6.5。計画書 §3.2 の G8）。
 * レイアウトの論理の出力 {@link AnchorScrollInput} を描画の出口（{@link SceneEmitter}）が物理の枠へ写したもの（M8-8 ⑤）。描画の側が今のスクロール量
 * からこの箱をずらし（default scroll shift）、はみ出したらビューが覚えたスクロール量を取り直す（アンカーの再計算点）。
 *
 * <ul>
 *   <li>{@code x} / {@code y}: その物理の軸でずらすか。</li>
 *   <li>{@code marginBox} / {@code cb}: 選んだ候補の余白の箱と包含ブロック {左, 上, 右, 下}（包含ブロックの border-box 基準の物理の枠）。ずらした
 *       余白の箱が包含ブロックからはみ出せば、候補を選び直す（{@code retries} のときだけ。候補の判定と同じ規則）。</li>
 *   <li>{@code undone}: 包含ブロックとの間の重ねの文脈の層の子に置いた流れの外の箱が、スクロールを戻すコンテナ（M9-2 ①。{@link OofRoute#undo}）。
 *       箱は包含ブロックに従ってスクロールし、間のコンテナのスクロールでは動かない（アンカーの追従と同じ形で符号が逆）。アンカーの再計算点には
 *       しない（{@link #anchored} が偽の値はアンカーの分を持たない）。</li>
 * </ul>
 * 同じレイアウトの出力から写した値どうしは等しい（{@link #equals}。保持した層の照合が写し直しで外れない）。
 */
public final class AnchorScroll {
    private static final float OVERFLOW_EPS = 0.05f;
    private static final HtmlNode[] NO_NODES = new HtmlNode[0];

    private final AnchorScrollInput source;
    private final boolean x, y;
    private final float[] marginBox, cb;
    private final HtmlNode[] undone;

    private AnchorScroll(AnchorScrollInput source, boolean x, boolean y, float[] marginBox, float[] cb, HtmlNode[] undone) {
        this.source = source;
        this.x = x;
        this.y = y;
        this.marginBox = marginBox;
        this.cb = cb;
        this.undone = undone != null ? undone : NO_NODES;
    }

    /**
     * レイアウトの論理の出力 {@code f} を物理の枠へ写し、スクロールを戻すコンテナ {@code undone} を足す（どちらも無ければ null）。写しの枠の大きさは
     * 包含ブロックの論理の右下で、両方の矩形に共通。
     */
    static AnchorScroll of(AnchorScrollInput f, HtmlNode[] undone) {
        if (f == null) return undone == null ? null : new AnchorScroll(null, false, false, null, null, undone);
        int wm = f.writingMode();
        float[] m = f.marginBox(), c = f.cb();
        float frameIn = c[0] + c[2], frameBl = c[1] + c[3];
        float[] box = WritingModeConverter.rect(wm, m[0], m[1], m[2], m[3], frameIn, frameBl);
        float[] cbp = WritingModeConverter.rect(wm, c[0], c[1], c[2], c[3], frameIn, frameBl);
        boolean swap = WritingModes.isVertical(wm); // 縦書きの枠はインラインの軸が物理の縦
        return new AnchorScroll(f, swap ? f.block() : f.inline(), swap ? f.inline() : f.block(),
                new float[]{box[0], box[1], box[0] + box[2], box[1] + box[3]}, new float[]{cbp[0], cbp[1], cbp[0] + cbp[2], cbp[1] + cbp[3]},
                undone);
    }

    /** アンカーに合わせて置いた箱の値か（偽ならスクロールを戻すだけ）。 */
    public boolean anchored() { return source != null; }
    public HtmlNode[] scrollers() { return source != null ? source.scrollers() : NO_NODES; }
    public HtmlNode[] followed() { return source != null ? source.followed() : NO_NODES; }
    /** スクロールを戻すコンテナ（無ければ空）。 */
    public HtmlNode[] undone() { return undone; }
    public boolean x() { return x; }
    public boolean y() { return y; }
    public float usedX() { return source != null ? source.usedX() : 0f; }
    public float usedY() { return source != null ? source.usedY() : 0f; }
    public float[] marginBox() { return marginBox; }
    public float[] cb() { return cb; }
    public boolean retries() { return source != null && source.retries(); }

    /** ずらす量が {@code (dx, dy)} のとき、余白の箱が包含ブロックからはみ出すか。 */
    public boolean overflowsAfter(float dx, float dy) {
        return marginBox[0] + dx < cb[0] - OVERFLOW_EPS || marginBox[1] + dy < cb[1] - OVERFLOW_EPS
                || marginBox[2] + dx > cb[2] + OVERFLOW_EPS || marginBox[3] + dy > cb[3] + OVERFLOW_EPS;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof AnchorScroll a && a.source == source && Arrays.equals(a.undone, undone);
    }

    @Override
    public int hashCode() {
        return 31 * System.identityHashCode(source) + Arrays.hashCode(undone);
    }
}
