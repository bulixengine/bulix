package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.dom.InteractionState;
import com.nishiyu.enderframelib.core.dom.node.HtmlDocument;
import com.nishiyu.enderframelib.core.paint.AlphaMask;
import com.nishiyu.enderframelib.core.paint.AlphaMaskProvider;
import com.nishiyu.enderframelib.core.paint.scene.PropertyTrees;
import com.nishiyu.enderframelib.core.paint.scene.SceneHitTest;
import com.nishiyu.enderframelib.core.paint.scene.SceneLayer;

import java.util.function.Predicate;

/**
 * {@link EngineView} の当たり判定の文脈を作る補助（M3b-3）。文脈は作業用の値の予備を持つので、同じフレームの間の問い（ホイールの受け手・
 * スクロールする箱・ホバー）で使い回す: 鍵はフレームの property tree の実体（{@code ==}。シーンの根・スクロール量・利用者の平行移動〔カリングの
 * 有無〕・動いている値のどれかが変われば別の実体）と、問いのたびに読む inert の有無の 2 つだけ（計画書 §2.3 の 1 層メモ）。画像の透過の判定は
 * ホストが画像の読み方を差し込んだときに作り、そのとき記憶を捨てる（M3f-6 で、前に作った文脈を読み方・フレームの木・inert・カリングの 4 欄と
 * 後から照らす形を改めた。計画書 §1.16 の外れ 6）。論理の側の部品。
 */
final class UiHitSupport {
    private final InteractionState interactionState;
    private final Predicate<SceneLayer> inertAccept;
    private SceneHitTest.AlphaHitTest alphaHit;
    /** 記憶の鍵（フレームの property tree と inert の有無）と、その文脈。 */
    private PropertyTrees keyTrees;
    private boolean keyInert;
    private SceneHitTest.Context context;

    UiHitSupport(InteractionState interactionState) {
        this.interactionState = interactionState;
        this.inertAccept = layer -> layer.element() == null || !interactionState.isInert(layer.element()); // 生成した箱は持ち主の要素で見る
    }

    /** 画像の透過ヒットテスト（{@code <img data-hit-alpha>}）が不透明度を引く先を差し込む（null で外す）。 */
    void alphaMasks(AlphaMaskProvider provider) {
        alphaHit = provider == null ? null
                : (layer, src, threshold, lx, ly, bw, bh, fit, objPos, fontPx) -> {
                    AlphaMask.Source s = provider.maskFor(src, Math.round(bw), Math.round(bh), threshold);
                    return s == null || s.mask().hitsRect(lx, ly, bw, bh, s.cssW(), s.cssH(), fit, objPos, fontPx);
                };
        context = null;
    }

    /** 記憶を捨てる（文書を閉じたとき。前のシーンを持ち続けない）。 */
    void forget() {
        keyTrees = null;
        context = null;
    }

    /**
     * フレームの木 {@code dyn} の当たり判定の文脈。動いている層の今の姿勢は変形の木（{@link PropertyTrees#transform}。M3d-5）から、曲線を
     * 持つ節から根まで（カリングで飛ばさない層の列）は変形の木の不変の値から読む（M3d-7）。{@code allowCull} は利用者の平行移動が無いとき
     * （平行移動は {@code dyn} の変形の木に入っているので、鍵には足さない）。
     */
    SceneHitTest.Context context(PropertyTrees dyn, boolean allowCull, Document document) {
        boolean hasInert = interactionState.hasActiveModal()
                || (document != null && document.root instanceof HtmlDocument doc && doc.hasInertAttributes());
        SceneHitTest.Context c = context;
        if (c != null && keyTrees == dyn && keyInert == hasInert) return c;
        keyTrees = dyn;
        keyInert = hasInert;
        return context = SceneHitTest.Context.of(dyn, alphaHit, hasInert ? inertAccept : null, allowCull);
    }
}
