package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.dom.InteractionState;
import com.nishiyu.enderframelib.core.dom.node.HtmlDocument;
import com.nishiyu.enderframelib.core.paint.AlphaMask;
import com.nishiyu.enderframelib.core.paint.AlphaMaskProvider;
import com.nishiyu.enderframelib.core.paint.model.PaintOffsets;
import com.nishiyu.enderframelib.core.paint.scene.MotionFrame;
import com.nishiyu.enderframelib.core.paint.scene.PropertyTrees;
import com.nishiyu.enderframelib.core.paint.scene.SceneHitTest;
import com.nishiyu.enderframelib.core.paint.scene.SceneLayer;

import java.util.function.Predicate;

/**
 * {@link EngineView} の当たり判定の文脈を作る補助（M3b-3）。
 * 毎スクロール時のラムダ・{@link SceneHitTest.Context} の再確保を避けるため不変要素をキャッシュする。
 */
final class UiHitSupport {
    private final InteractionState interactionState;
    private final PaintOffsets userPaintOffsets;
    private final Predicate<SceneLayer> inertAccept;

    private AlphaMaskProvider lastProvider;
    private SceneHitTest.AlphaHitTest cachedAlpha;
    private PropertyTrees lastDyn;
    private boolean lastHasInert;
    private boolean lastAllowCull;
    /** 直近の文脈を作った動いている値（同じなら動く節の列と、そこから求めた層の記憶を引き継ぐ）。 */
    private MotionFrame lastMotion;
    private SceneHitTest.Context cachedCtx;

    UiHitSupport(InteractionState interactionState, PaintOffsets userPaintOffsets) {
        this.interactionState = interactionState;
        this.userPaintOffsets = userPaintOffsets;
        this.inertAccept = layer -> layer.node == null || !interactionState.isInert(layer.node);
    }

    /**
     * フレームの木 {@code dyn} の当たり判定の文脈。動いている層の今の姿勢は変形の木（{@link PropertyTrees#transform}。論理の側が目標を渡した
     * 不変の曲線を木の時刻で引く。M3d-5）から読み、補間の表は読まない。
     */
    SceneHitTest.Context context(PropertyTrees dyn, AlphaMaskProvider provider, Document document) {
        if (provider != lastProvider) {
            lastProvider = provider;
            cachedAlpha = provider == null ? null
                    : (layer, src, threshold, lx, ly, bw, bh, fit, objPos, fontPx) -> {
                        AlphaMask.Source s = provider.maskFor(src, Math.round(bw), Math.round(bh), threshold);
                        return s == null || s.mask().hitsRect(lx, ly, bw, bh, s.cssW(), s.cssH(), fit, objPos, fontPx);
                    };
            cachedCtx = null;
        }
        boolean hasInert = interactionState.hasActiveModal()
                || (document != null && document.root instanceof HtmlDocument doc && doc.hasInertAttributes());
        boolean allowCull = userPaintOffsets.isEmpty();
        if (cachedCtx != null && lastDyn == dyn && lastHasInert == hasInert && lastAllowCull == allowCull) return cachedCtx;
        lastDyn = dyn;
        lastHasInert = hasInert;
        lastAllowCull = allowCull;
        // 曲線を持つ錨の節（動いている・終わった後も最後のキーフレームに止まる。M3b-4.26・M3d-5）: この節から根まではカリングで飛ばさない
        // （今の姿勢が静的な包含矩形の外にありうる。以前は動いている節だけで、forwards で止まった箱は静的な位置の外で当たらなかった）
        // スクロールで木が替わっても、動いている値が同じなら層の記憶ごと引き継ぐ（当たり判定のたびに根までの道をたどらない）
        MotionFrame motion = dyn.transform.motion();
        Predicate<SceneLayer> accept = hasInert ? inertAccept : null;
        cachedCtx = cachedCtx != null && motion == lastMotion
                ? cachedCtx.with(dyn, cachedAlpha, accept, allowCull)
                : SceneHitTest.Context.of(dyn, cachedAlpha, accept, allowCull, motion.nodes());
        lastMotion = motion;
        return cachedCtx;
    }
}
