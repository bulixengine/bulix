package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.dom.InteractionState;
import com.nishiyu.enderframelib.core.dom.node.HtmlDocument;
import com.nishiyu.enderframelib.core.paint.AlphaMask;
import com.nishiyu.enderframelib.core.paint.AlphaMaskProvider;
import com.nishiyu.enderframelib.core.paint.model.PaintOffsets;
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
        // 曲線を持つ錨の節から根まで（カリングで飛ばさない層の列）は、木の変形の木が持つ不変の値を当たり判定が読む（M3d-7）
        cachedCtx = SceneHitTest.Context.of(dyn, cachedAlpha, hasInert ? inertAccept : null, allowCull);
        return cachedCtx;
    }
}
