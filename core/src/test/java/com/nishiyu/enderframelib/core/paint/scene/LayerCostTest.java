package com.nishiyu.enderframelib.core.paint.scene;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nishiyu.enderframelib.common.StandaloneHost;
import com.nishiyu.enderframelib.core.css.ImageLayers;
import com.nishiyu.enderframelib.core.kernel.Clock;
import com.nishiyu.enderframelib.core.paint.software.SoftwareRenderBackend;
import com.nishiyu.enderframelib.core.text.model.FontResolver;
import org.junit.jupiter.api.Test;

/**
 * 費用で決める層の昇格（M3g-5 ④。計画書 §1.20 決定 CN）と、ぼかした層を縮めて持つ比（③）: 保たずに描く費用（部分木を描く費用＋動いて描き直す
 * 範囲〈タイルの境界まで広がる〉の下をページの止まった中身の密度で描き直す費用）が、保って重ねる費用の 2 倍を越える層だけを保つ。何も無い面を
 * 動く大きな単色の板（描き直すより双一次で重ねる方が高い）は保たず、重いぼかし・勾配と影の層と、中身の詰まったページの上を動く板は保つ。
 * 決め方はシーンの値だけで決まる。
 */
class LayerCostTest {
    private static final int W = 600, H = 400;

    private static final String MOVERS = "<style>body{margin:0}@keyframes spin{to{transform:rotate(360deg)}}"
            + "@keyframes slide{to{transform:translateX(40px)}}"
            + ".m{position:absolute;width:20px;height:20px;animation:spin 2s linear infinite}</style>"
            + "<div id=panel style='position:absolute;left:10px;top:10px;width:300px;height:200px;background:#36c;animation:slide 2s linear infinite'></div>"
            + "<div id=blob class=m style='left:200px;top:100px;width:240px;height:240px;border-radius:50%;"
            + "background:radial-gradient(circle,#f39,#39f);filter:blur(30px)'></div>"
            + "<div id=card class=m style='left:60px;top:200px;width:120px;height:80px;background:conic-gradient(#f00,#0f0,#00f,#f00);"
            + "box-shadow:0 4px 10px rgba(0,0,0,.5)'></div>";

    /** 中身の詰まったページ（模様の勾配のカードを敷き詰める）の上を、同じ大きな単色の板が動く。 */
    private static String dense() {
        StringBuilder sb = new StringBuilder("<style>body{margin:0}@keyframes slide{to{transform:translateX(40px)}}"
                + "#panel{position:absolute;left:10px;top:10px;width:300px;height:200px;background:#36c;animation:slide 2s linear infinite}"
                + ".k{display:inline-block;width:90px;height:60px;margin:4px;border-radius:12px;"
                + "background:conic-gradient(#f39,#ff3,#3f9,#39f,#f39);box-shadow:0 4px 12px rgba(0,0,0,.4)}</style>");
        for (int i = 0; i < 40; i++) sb.append("<div class=k></div>");
        return sb.append("<div id=panel></div>").toString();
    }

    @Test
    void onlyLayersWorthMoreThanTwiceTheirCompositeArePromoted() {
        Built b = build(MOVERS);
        Layerization all = b.layers();
        assertEquals(3, all.size(), "動く 3 つの箱は全部が層の候補");
        Layerization kept = all.promoted();
        assertTrue(has(kept, "blob") && has(kept, "card"), "重いぼかしと勾配と影の層は保つ: " + estimates(all));
        assertFalse(has(kept, "panel"), "何も無い面を動く大きな単色の板は保たない: " + estimates(all));
        java.util.Set<SceneLayer> moving = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (int i = 0; i < all.size(); i++) moving.add(all.layer(i));
        float under = LayerCost.density(new LayerCost.Meter(), b.scene(), moving);
        assertEquals(LayerCost.SOLID, under, "動く層を除けば何も無い面");
        for (int i = 0; i < all.size(); i++) {
            SceneLayer l = all.layer(i);
            boolean worth = LayerCost.raster(new LayerCost.Meter(), l, 1f, under) > LayerCost.PROMOTE * LayerCost.composite(l, 1f);
            assertEquals(worth, all.worth(i), "決定 CN の式のとおり: " + l.node.getAttribute("id"));
        }
        // 保つ層だけの層割りは、その中で全部が値打ちを持ち、同じ実体を返す（決め直さない）
        assertSame(kept, kept.promoted());
        assertSame(kept.promoted(), kept.first(kept.size()).promoted());
    }

    @Test
    void moversOverADensePageArePromotedBecauseTheyRedrawWhatIsUnder() {
        Built b = build(dense());
        Layerization d = b.layers();
        java.util.Set<SceneLayer> moving = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (int i = 0; i < d.size(); i++) moving.add(d.layer(i));
        float full = LayerCost.density(new LayerCost.Meter(), b.scene(), moving);
        assertTrue(full > 2f * LayerCost.SOLID, "詰まったページの止まった中身の密度が単色の塗りより高い: " + full);
        assertTrue(has(d.promoted(), "panel"), "詰まったページの上を動く板は保つ（下を毎フレーム描き直させない）");
    }

    @Test
    void theDecisionDependsOnlyOnTheScene() {
        Layerization a = layers(MOVERS).promoted(), b = layers(MOVERS).promoted();
        assertEquals(a.size(), b.size());
        for (int i = 0; i < a.size(); i++) assertEquals(a.layer(i).node.getAttribute("id"), b.layer(i).node.getAttribute("id"));
        assertEquals(LayerCost.SOLID, LayerCost.background(null, 0xFF000000));
        assertEquals(0f, LayerCost.background(ImageLayers.parse("none"), 0));
        assertEquals(LayerCost.LINEAR + LayerCost.CONIC, LayerCost.background(ImageLayers.parse("linear-gradient(red,blue), conic-gradient(red,blue)"), 0xFF000000));
    }

    /** ぼかした層を縮めて持つ比: σ（倍率を掛けた後）が 12 以上なら、縮めた後の σ が 6 を下回らない最大の 2 の冪（8 まで）。 */
    @Test
    void blurredLayersAreHeldAtAReducedResolution() {
        String html = "<style>body{margin:0}@keyframes spin{to{transform:rotate(360deg)}}.m{position:absolute;width:80px;height:80px;"
                + "background:#36c;animation:spin 2s linear infinite}</style>"
                + "<div id=b8 class=m style='filter:blur(8px)'></div><div id=b12 class=m style='filter:blur(12px)'></div>"
                + "<div id=b30 class=m style='filter:blur(30px)'></div><div id=b48 class=m style='filter:blur(48px)'></div>"
                + "<div id=b200 class=m style='filter:blur(200px)'></div><div id=edge class=m style='filter:blur(40px) contrast(3)'></div>"
                + "<div id=none class=m></div>";
        Layerization l = layers(html);
        assertEquals(1, divisor(l, "b8", 1));
        assertEquals(2, divisor(l, "b8", 2), "倍率 2 では σ = 16");
        assertEquals(2, divisor(l, "b12", 1));
        assertEquals(4, divisor(l, "b30", 1));
        assertEquals(8, divisor(l, "b48", 1));
        assertEquals(8, divisor(l, "b200", 1), "8 まで");
        assertEquals(1, divisor(l, "edge", 1), "ぼかしの後に縁を立てる層は縮めない");
        assertEquals(1, divisor(l, "none", 1));
    }

    /** 層ごとの見積もり（落ちたときの説明）。 */
    private static String estimates(Layerization l) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < l.size(); i++) {
            SceneLayer x = l.layer(i);
            sb.append(x.node.getAttribute("id")).append(" raster=").append(LayerCost.raster(new LayerCost.Meter(), x, 1f, LayerCost.SOLID))
                    .append(" composite=").append(LayerCost.composite(x, 1f)).append("; ");
        }
        return sb.toString();
    }

    private static int divisor(Layerization l, String id, double k) {
        for (int i = 0; i < l.size(); i++) if (id.equals(l.layer(i).node.getAttribute("id"))) return Layerization.blurDivisor(l.layer(i), k);
        throw new AssertionError("層が無い: " + id);
    }

    private static boolean has(Layerization l, String id) {
        for (int i = 0; i < l.size(); i++) if (id.equals(l.layer(i).node.getAttribute("id"))) return true;
        return false;
    }

    private static Layerization layers(String html) {
        return build(html).layers();
    }

    private record Built(Layerization layers, DisplayScene scene) {}

    private static Built build(String html) {
        try (StandaloneHost v = host(html)) {
            return new Built(v.ui().propertyTrees().transform.layers(), v.ui().scene());
        }
    }


    private static StandaloneHost host(String html) {
        StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
        Clock.Manual clock = new Clock.Manual(1_000_000_000L);
        v.clock(clock);
        clock.advanceMillis(16);
        v.frame(1016, new SoftwareRenderBackend(W, H), true);
        return v;
    }
}
