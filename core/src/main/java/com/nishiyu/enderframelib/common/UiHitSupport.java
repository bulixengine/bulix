package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.dom.InteractionState;
import com.nishiyu.enderframelib.core.dom.node.HtmlDocument;
import com.nishiyu.enderframelib.core.paint.AlphaMask;
import com.nishiyu.enderframelib.core.paint.AlphaMaskProvider;
import com.nishiyu.enderframelib.core.paint.AnimatedValues;
import com.nishiyu.enderframelib.core.paint.AnimationStates;
import com.nishiyu.enderframelib.core.paint.CssAnimator;
import com.nishiyu.enderframelib.core.paint.model.PaintOffsets;
import com.nishiyu.enderframelib.core.paint.scene.PropertyTrees;
import com.nishiyu.enderframelib.core.paint.scene.SceneHitTest;
import com.nishiyu.enderframelib.core.paint.scene.SceneLayer;
import com.nishiyu.enderframelib.core.paint.scene.Transform2D;
import com.nishiyu.enderframelib.core.paint.scene.TransformTree;

import java.util.Arrays;
import java.util.function.Predicate;

/**
 * {@link EngineView} の当たり判定用コンテキスト生成・姿勢上書き解決の補助（M3b-3）。
 * 毎スクロール時のラムダ・{@link SceneHitTest.Context} の再確保を避けるため不変要素をキャッシュする。
 */
final class UiHitSupport {
    /** ビューの補間の状態（変形中の要素の逆変換・動いている節。M4-2a）。 */
    private final AnimationStates animations;
    private final InteractionState interactionState;
    private final PaintOffsets userPaintOffsets;
    private final TransformTree.Moving moving = this::resolveTransform;

    /**
     * 動いている層の今の姿勢（補間の途中・利用者の平行移動）。ビューのフレームの木（{@link EngineView#propertyTrees}）の変形の木の値で、
     * 当たり判定と CSSOM の境界の矩形（{@link BoxLayoutQuery}）は木の 1 つの口（{@link TransformTree#local}）からこれを読む（M3d-4）。
     */
    TransformTree.Moving movingPoses() {
        return moving;
    }
    private final Predicate<SceneLayer> inertAccept;

    private AlphaMaskProvider lastProvider;
    private SceneHitTest.AlphaHitTest cachedAlpha;
    private PropertyTrees lastDyn;
    private boolean lastHasInert;
    private boolean lastAllowCull;
    private int[] lastMoving;
    private static final int[] NO_NODES = new int[0];
    private SceneHitTest.Context cachedCtx;

    UiHitSupport(AnimationStates animations, InteractionState interactionState, PaintOffsets userPaintOffsets) {
        this.animations = animations;
        this.interactionState = interactionState;
        this.userPaintOffsets = userPaintOffsets;
        this.inertAccept = layer -> layer.node == null || !interactionState.isInert(layer.node);
    }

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
        boolean hasOverride = !allowCull || !animations.isEmpty();
        // いま補間が動いている節（M3b-4.26。この節から根まではカリングで飛ばさない。補間の宣言だけでは外さない）
        int[] moving = hasOverride ? animations.liveNodes(interactionState.animationTimeMs()) : NO_NODES;
        if (cachedCtx != null && lastDyn == dyn && lastHasInert == hasInert
                && lastAllowCull == allowCull && Arrays.equals(lastMoving, moving)) {
            return cachedCtx;
        }
        lastDyn = dyn;
        lastHasInert = hasInert;
        lastAllowCull = allowCull;
        lastMoving = moving;
        cachedCtx = SceneHitTest.Context.of(dyn, cachedAlpha, hasInert ? inertAccept : null, allowCull, moving);
        return cachedCtx;
    }

    private boolean resolveTransform(SceneLayer layer, float[] out6) {
        if (animations.isEmpty() && userPaintOffsets.isEmpty()) return false; // 動いている層が無いフレーム（静的な変形だけ）
        String key = layer.node != null ? layer.node.key() : null;
        if (key == null || key.isEmpty()) return false;
        CssAnimator.AnimState st = animations.peek(layer.node.paintHandle(), key); // 節の錨の状態（節ごとの表。M3b-4b-2）
        float udx = userPaintOffsets.dx(key);
        float udy = userPaintOffsets.dy(key);
        if (st == null && udx == 0f && udy == 0f) return false;
        if (st != null) {
            synchronized (st) {
                AnimatedValues av = st.getInterpolatedValues(interactionState.animationTimeMs());
                out6[0] = av.tx() + udx; out6[1] = av.ty() + udy;
                out6[2] = av.sx(); out6[3] = av.sy();
                out6[4] = av.rot(); out6[5] = av.skew();
            }
            return true;
        }
        Transform2D tr = layer.transform;
        out6[0] = (tr != null ? tr.tx() : 0f) + udx;
        out6[1] = (tr != null ? tr.ty() : 0f) + udy;
        out6[2] = tr != null ? tr.sx() : 1f;
        out6[3] = tr != null ? tr.sy() : 1f;
        out6[4] = tr != null ? tr.rotate() : 0f;
        out6[5] = tr != null ? tr.skew() : 0f;
        return true;
    }
}
