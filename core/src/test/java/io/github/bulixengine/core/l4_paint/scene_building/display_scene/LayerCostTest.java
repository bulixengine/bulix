package io.github.bulixengine.core.l4_paint.scene_building.display_scene;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.Layerization;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

/**
 * 費用で決める層の昇格（BX-301 ④。計画書 §1.20 決定 CN）と、ぼかした層を縮めて持つ比（③）: 保たずに描く費用（部分木を描く費用＋動いて描き直す
 * 範囲〈タイルの境界まで広がる〉の下をページの止まった中身の密度で描き直す費用）が、保って重ねる費用の 2 倍を越える層だけを保つ。何も無い面を
 * 動く大きな単色の板（描き直すより双一次で重ねる方が高い）は保たず、重いぼかし・勾配と影の層と、中身の詰まったページの上を動く板は保つ。
 * 決め方はシーンの値と描画器の重み（BX-313G。CPU と GPU で別に測った {@link LayerCost.Weights}）だけで決まる。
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
        Layerization kept = all.promoted(CPU);
        assertTrue(has(kept, "blob") && has(kept, "card"), "重いぼかしと勾配と影の層は保つ: " + estimates(all));
        assertFalse(has(kept, "panel"), "何も無い面を動く大きな単色の板は保たない: " + estimates(all));
        float[] under = new float[LayerCost.INPUTS];
        float area = LayerCost.still(new LayerCost.Meter(), b.scene(), moving(all), under);
        assertEquals(CPU.of(LayerCost.SOLID), CPU.density(under, area), "動く層を除けば何も無い面");
        for (int i = 0; i < all.size(); i++) assertEquals(has(kept, all.layer(i).node().getAttribute("id")), all.worth(CPU, i), "値打ちのある層だけを残す");
        // 保つ層だけの層割りは、その中で全部が値打ちを持ち、同じ実体を返す（決め直さない）。同じ重みなら同じ実体
        assertSame(kept, kept.promoted(CPU));
        assertSame(kept, all.promoted(CPU));
        assertSame(kept.promoted(CPU), kept.first(kept.size()).promoted(CPU));
    }

    @Test
    void moversOverADensePageArePromotedBecauseTheyRedrawWhatIsUnder() {
        Built b = build(dense());
        Layerization d = b.layers();
        float[] under = new float[LayerCost.INPUTS];
        float area = LayerCost.still(new LayerCost.Meter(), b.scene(), moving(d), under);
        float full = CPU.density(under, area);
        assertTrue(full > 2f * CPU.of(LayerCost.SOLID), "詰まったページの止まった中身の密度が単色の塗りより高い: " + full);
        assertTrue(has(d.promoted(CPU), "panel"), "詰まったページの上を動く板は保つ（下を毎フレーム描き直させない）");
    }

    @Test
    void theDecisionDependsOnlyOnTheScene() {
        Layerization a = layers(MOVERS).promoted(CPU), b = layers(MOVERS).promoted(CPU);
        assertEquals(a.size(), b.size());
        for (int i = 0; i < a.size(); i++) assertEquals(a.layer(i).node().getAttribute("id"), b.layer(i).node().getAttribute("id"));
    }

    /**
     * 見積もりの入力は、層の描画命令から種類ごとに読む（BX-399C。以前は層の持つスタイルの宣言から読んだ）: 塗らない背景は数えず、重ねた背景は種類ごとに
     * 足し、影は外へぼかした分も数える。
     */
    @Test
    void theInputsComeFromTheDrawOps() {
        float area = 100f * 40f;
        assertEquals(area, input("background:#36c")[LayerCost.SOLID], 1f);
        assertEquals(0f, input("background:none")[LayerCost.SOLID], 1f, "何も塗らない箱");
        float[] mixed = input("background:LINEAR-GRADIENT(red,blue),repeating-radial-gradient(red,blue 5px),radial-gradient(red,blue),conic-gradient(red,blue) #000");
        assertEquals(area, mixed[LayerCost.LINEAR], 1f, "大文字の勾配も線形");
        assertEquals(2 * area, mixed[LayerCost.RADIAL], 1f, "複数の層は種類ごとに足す");
        assertEquals(area, mixed[LayerCost.CONIC], 1f);
        assertEquals(area, mixed[LayerCost.SOLID], 1f, "勾配の下の背景色");
        assertEquals(0f, mixed[LayerCost.SHADOW]);
        assertTrue(input("background:#36c;box-shadow:0 0 10px #000")[LayerCost.SHADOW] > area, "影はぼかしの余白も描く");
        assertEquals(2f * (100f + 40f) * 2f, input("border:2px solid #000;border-radius:6px;box-sizing:border-box")[LayerCost.SOLID], 1f, "枠は枠の領域だけ");
    }

    private static float[] input(String style) {
        try (StandaloneHost v = host("<style>body{margin:0}</style><div id=a style='width:100px;height:40px;" + style + "'></div>")) {
            float[] in = new float[LayerCost.INPUTS];
            SceneLayer a = v.ui().scene().nodeLayers().stream().filter(l -> "a".equals(l.source().authorId())).findFirst().orElseThrow();
            LayerCost.subtree(new LayerCost.Meter(), a, in, 0);
            return in;
        }
    }

    /**
     * 重みは描画器ごと（BX-313G）: CPU は画素ごとの塗りが重く、円錐の勾配の箱（測った時間は保つと 35%）と小さな項目の多い箱（74%）を保つ。GPU は
     * 画素ではほぼ差が付かず項目の数で決まり、項目の多い箱だけを保つ（70%。円錐の勾配の箱は保つと 1.5 倍）。単色の箱はどちらも保たない（保つ方が
     * 遅い）。
     * GPU は段を持たない置き場なので、下の描き直しを数えない層割り（{@link Layerization#pasted}）で決める。
     */
    @Test
    void theWeightsAreChosenPerBackend() {
        String html = "<style>body{margin:0}@keyframes slide{to{transform:translateX(20px)}}"
                + ".m{position:absolute;top:20px;width:200px;height:200px;animation:slide 2s linear infinite}"
                + ".m i{display:inline-block;width:12px;height:12px;margin:1px;background:#c63}</style>"
                + "<div id=solid class=m style='left:0;background:#36c'></div>"
                + "<div id=conic class=m style='left:210px;background:conic-gradient(#f00,#0f0,#00f,#f00)'></div>"
                + "<div id=items class=m style='left:420px'>" + "<i></i>".repeat(150) + "</div>";
        Layerization all = layers(html);
        assertEquals(3, all.size(), "動く 3 つの箱は全部が層の候補");
        Layerization cpu = all.promoted(CPU), gpu = all.pasted().promoted(LayerCost.Weights.GPU);
        assertTrue(has(cpu, "conic") && has(cpu, "items") && !has(cpu, "solid"), "CPU の重み: " + ids(cpu));
        assertTrue(has(gpu, "items") && !has(gpu, "conic") && !has(gpu, "solid"), "GPU の重み: " + ids(gpu));
        assertSame(gpu, all.pasted().promoted(LayerCost.Weights.GPU), "同じ重みなら同じ実体");
    }

    private static final LayerCost.Weights CPU = LayerCost.Weights.CPU;

    private static java.util.Set<SceneLayer> moving(Layerization l) {
        java.util.Set<SceneLayer> moving = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (int i = 0; i < l.size(); i++) moving.add(l.layer(i));
        return moving;
    }

    private static String ids(Layerization l) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < l.size(); i++) sb.append(l.layer(i).node().getAttribute("id")).append(' ');
        return sb.toString();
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
            float[] in = new float[LayerCost.INPUTS];
            LayerCost.subtree(new LayerCost.Meter(), x, in, 0);
            sb.append(x.node().getAttribute("id")).append(" raster=").append(CPU.cost(in, 0))
                    .append(" composite=").append(CPU.composite(LayerCost.compositeArea(x))).append("; ");
        }
        return sb.toString();
    }

    private static int divisor(Layerization l, String id, double k) {
        for (int i = 0; i < l.size(); i++) if (id.equals(l.layer(i).node().getAttribute("id"))) return Layerization.blurDivisor(l.layer(i), k);
        throw new AssertionError("層が無い: " + id);
    }

    private static boolean has(Layerization l, String id) {
        for (int i = 0; i < l.size(); i++) if (id.equals(l.layer(i).node().getAttribute("id"))) return true;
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
