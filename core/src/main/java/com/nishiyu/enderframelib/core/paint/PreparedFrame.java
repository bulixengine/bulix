package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.paint.model.HostContent;

import java.util.List;

/**
 * 描く前に準備したフレーム（M3b-4c-2a。{@link RenderBackend#prepare} が返し、{@link RenderBackend#render(PreparedFrame)} が受け取る）。
 * 前に描いたフレームから描き直す範囲と、描き直しが要るかを持つ。描き直しが要らなければ描かずに前の画素を使ってよい（前の画素を持ち続ける描画先）。
 * 表示項目の列は持たない（M3b-4.24b。走査器が描くときにシーンをたどる）。ホストが描く中身（{@link #hostContents}）だけを準備で集める。
 *
 * <p>描画器は最後に準備した値だけを信じる: 別の描画器の値・前に準備した値・2 度目の {@code render} は全面を描く（比べる相手は準備で 1 度だけ進める）。</p>
 */
public final class PreparedFrame {
    private final RenderFrame frame;
    private final List<HostContent> hostContents;
    private final SceneDamage.Rects damage;
    private final boolean repaint;
    private final PreparedFrame inner;

    /**
     * @param frame        準備したフレーム
     * @param hostContents ホストが描く中身（null なら中の準備 {@code inner} のもの、それも無ければ空）
     * @param damage       描き直す範囲（null なら全面）
     * @param repaint      描き直しが要るか
     * @param inner        描画器が中で使う別の描画器の準備（GPU の描画器が CPU の描画器に描かせるとき。無ければ null）
     */
    public PreparedFrame(RenderFrame frame, List<HostContent> hostContents, SceneDamage.Rects damage, boolean repaint, PreparedFrame inner) {
        this.frame = frame;
        this.hostContents = hostContents != null ? hostContents : inner != null ? inner.hostContents : List.of();
        this.damage = damage;
        this.repaint = repaint;
        this.inner = inner;
    }

    /** 範囲を求めない描画器の準備（いつも全面を描く）。 */
    public static PreparedFrame full(RenderFrame frame) {
        return new PreparedFrame(frame, null, null, true, null);
    }

    public RenderFrame frame() {
        return frame;
    }

    /**
     * ホストが描く中身（{@code HostTextures#wants}。重ね描きの分を含み、描かない節の分を除く。M3b-4c-2b-3b-2b-2）。ホストは表示項目を読まず、
     * これだけを見て描く前に用意する。
     */
    public List<HostContent> hostContents() {
        return hostContents;
    }

    /** 描き直しが要るか（偽なら前に描いた画素がこのフレームの絵）。 */
    public boolean needsRepaint() {
        return repaint;
    }

    /** 描き直す範囲（null なら全面）。 */
    public SceneDamage.Rects damage() {
        return damage;
    }

    /** 中で使う別の描画器の準備（無ければ null）。 */
    public PreparedFrame inner() {
        return inner;
    }
}
