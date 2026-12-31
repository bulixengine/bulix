package io.github.bulixengine.core.l5_host.live_view.pointer_state;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.PropertyTrees;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHitTest;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;

import io.github.bulixengine.core.l1_base.scene3d.Scene3DSnapshots;
import java.util.function.Predicate;

/**
 * {@code EngineView} の当たり判定の文脈を作る補助（BX-197）。文脈は作業用の値の予備を持つので、同じフレームの間の問い（ホイールの受け手・
 * スクロールする箱・ホバー）で使い回す: 鍵はフレームの property tree の実体（{@code ==}。シーンの根・スクロール量・利用者の平行移動〔カリングの
 * 有無〕・動いている値のどれかが変われば別の実体）と、問いのたびに読む inert の有無の 2 つだけ（計画書 §2.3 の 1 層メモ）。論理の側の部品。
 */
public final class UiHitSupport {
    private final InteractionState interactionState;
    private final Predicate<SceneLayer> inertAccept;
    /** 記憶の鍵（フレームの property tree と inert の有無）と、その文脈。 */
    private PropertyTrees keyTrees;
    private boolean keyInert;
    /** 3D ワールドの写しの組（板の中を当てる。変わらなければ同じ実体）。 */
    private Scene3DSnapshots keyWorlds;
    private SceneHitTest.Context context;

    public UiHitSupport(InteractionState interactionState) {
        this.interactionState = interactionState;
        this.inertAccept = layer -> layer.source().element() == null || !interactionState.isInert(layer.source().element()); // 生成した箱は持ち主の要素で見る
    }

    /**
     * フレームの木 {@code dyn} の当たり判定の文脈。動いている層の今の姿勢は変形の木（{@link PropertyTrees#transform}。BX-281）から、曲線を
     * 持つ節から根まで（カリングで飛ばさない層の列）は変形の木の不変の値から読む（BX-283）。{@code allowCull} は利用者の平行移動が無いとき
     * （平行移動は {@code dyn} の変形の木に入っているので、鍵には足さない）。
     */
    public SceneHitTest.Context context(PropertyTrees dyn, boolean allowCull, Document document, Scene3DSnapshots worlds) {
        boolean hasInert = interactionState.hasActiveModal()
                || (document != null && document.root instanceof HtmlDocument doc && doc.hasInertAttributes());
        SceneHitTest.Context c = context;
        if (c != null && keyTrees == dyn && keyInert == hasInert && keyWorlds == worlds) return c;
        keyWorlds = worlds;
        keyTrees = dyn;
        keyInert = hasInert;
        return context = SceneHitTest.Context.of(dyn, hasInert ? inertAccept : null, allowCull, worlds, c);
    }
}
