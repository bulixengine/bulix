package io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking;

import io.github.bulixengine.test_support.page_samples.RealDocumentScript;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l4_paint.scene_traversal.LayerContext;
import io.github.bulixengine.core.l4_paint.scene_traversal.Painter;
import io.github.bulixengine.core.l4_paint.scene_traversal.SceneWalker;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.test_support.SceneWalkAccess;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.scene_traversal.SceneWalker.Group;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.PlacedLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.PropertyTrees;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.SceneWalkAccess;
import io.github.bulixengine.test_support.page_samples.RealDocumentScript;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/**
 * 部分の描き直しの範囲（BX-194。計画書 §3.4「BX-189A の設計」）の確かめ: {@link SceneDamage} がシーンの違いとスクロール量から、
 * {@link SceneWalker} が補間・外の事情で変わる項目から求めた範囲が、<b>前後のフレームを全面で描いた画素の違いを全て覆う</b>こと
 * （表示項目の列も旧経路も見ない、外から見た正しさ）と、小さな変化で範囲が小さいこと。
 */
class SceneDamageTest {

    /** 何もしない描画側（走査器に範囲を足させるだけ）。 */
    private static final Painter NOOP = new Painter() {
        @Override public void syncLayers(List<Group> want, io.github.bulixengine.core.l4_paint.scene_traversal.LayerContext at) { }
        @Override public void drawItem(io.github.bulixengine.core.l4_paint.paint_item.PaintItem el, LayerContext.Item item, float flat) { }
    };

    /** 前のフレームの画素と、今のフレームの画素・範囲を比べ、範囲の外で変わった画素の数を返す（{@code where} に最初の数個）。 */
    static int uncovered(int[] before, int[] after, int w, int h, SceneDamage.Rects damage, StringBuilder where) {
        if (damage.full()) return 0;
        int miss = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                if (before[i] != after[i] && !damage.covers(x + 0.5f, y + 0.5f)) {
                    if (miss++ < 6 && where != null) where.append(" (").append(x).append(',').append(y).append(')');
                }
            }
        }
        return miss;
    }

    /** 範囲が覆う面積の割合（矩形の和の外接ではなく、画素で数える）。 */
    static double coverage(SceneDamage.Rects damage, int w, int h) {
        if (damage.full()) return 1.0;
        int hit = 0;
        for (int y = 0; y < h; y += 2) for (int x = 0; x < w; x += 2) if (damage.covers(x + 0.5f, y + 0.5f)) hit++;
        return hit / (double) ((w + 1) / 2 * ((h + 1) / 2));
    }

    // ---- 実文書の全フレーム ----

    @TestFactory
    Stream<DynamicTest> damageCoversEveryChangedPixelOfTheRealDocuments() {
        return RealDocumentScript.DOCS.stream().map(doc -> DynamicTest.dynamicTest(doc, () -> coversRealDocument(doc)));
    }

    private static void coversRealDocument(String doc) throws Exception {
        int w = RealDocumentScript.W, h = RealDocumentScript.H;
        try (Timed backend = new Timed(w, h)) {
            SceneDamage damage = new SceneDamage();
            SceneWalker walker = new SceneWalker();
            int[][] prev = {null};
            int[] frames = {0}, partial = {0};
            double[] area = {0};
            StringBuilder report = new StringBuilder();
            java.util.Map<String, Integer> reasons = new java.util.TreeMap<>();
            RealDocumentScript.scriptWithView(doc, backend, false, true, (v, f) -> {
                SceneDamage.Rects r = SceneWalkAccess.damage(v, damage, walker, backend.now, NOOP);
                int[] px = f.pixels();
                if (prev[0] != null) {
                    StringBuilder where = new StringBuilder();
                    int miss = uncovered(prev[0], px, w, h, r, where);
                    if (miss > 0) report.append("\n  ").append(f.name()).append(": 範囲の外で ").append(miss).append(" 画素が変わった").append(where);
                    frames[0]++;
                    if (r.full()) reasons.merge(r.fullReason(), 1, Integer::sum);
                    if (!r.full()) {
                        partial[0]++;
                        area[0] += coverage(r, w, h);
                    }
                }
                prev[0] = px;
            });
            System.out.printf("[scene-damage] %s frames=%d partial=%d meanArea=%.3f full=%s%n", doc, frames[0], partial[0],
                    partial[0] > 0 ? area[0] / partial[0] : 1.0, reasons);
            if (!report.isEmpty()) fail(doc + ":" + report);
            assertTrue(frames[0] >= 8, doc + ": 比べたフレームが少ない（" + frames[0] + "）");
        }
    }

    /** CPU で全面を描き、描いた時刻を覚える描画器（手順の時刻を走査器の補間に渡す）。 */
    private static final class Timed implements RenderBackend {
        final SoftwareRenderBackend real;
        double now;

        // 走査器の範囲を、層を保たずに描いた画素で確かめる（層の出入りで段へ移る項目の丸めの差は、描画器が全面で描き直す。RetainedLayersTest）
        Timed(int w, int h) { real = new SoftwareRenderBackend(w, h).partialRepaint(false).retainLayers(false); }

        // 毎回全面で描く（時刻だけを覚える）
        @Override public void render(io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.PreparedFrame frame) {
            io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame f = frame.frame();
            real.render(f);
            now = f.nowMs();
        }
        @Override public Pixmap pixmap() { return real.pixmap(); }
        @Override public float devicePixelRatio() { return 1f; }
        @Override public void close() { real.close(); }
    }

    // ---- 小さな文書 ----

    /** {@code html} を描き、{@code change} の後をもう 1 度描いて、変わった画素が範囲に入ることと範囲の割合を返す。 */
    private static double check(String html, Consumer<StandaloneHost> change) {
        return check(html, change, new SceneDamage());
    }

    private static double check(String html, Consumer<StandaloneHost> change, SceneDamage damage) {
        return check(html, null, change, damage);
    }

    /** {@code prepare}（null 可）の後のフレームを前のフレームにして、{@code change} の後と比べる。 */
    private static double check(String html, Consumer<StandaloneHost> prepare, Consumer<StandaloneHost> change,
                                SceneDamage damage) {
        int w = 400, h = 300;
        try (SoftwareRenderBackend backend = new SoftwareRenderBackend(w, h);
             StandaloneHost v = new StandaloneHost(html, w, h, FontResolver.FALLBACK)) {
            SceneWalker walker = new SceneWalker();
            v.frame(1000L, backend, true);
            assertTrue(SceneWalkAccess.damage(v, damage, walker, 1000L, NOOP).full(), "初回は全面");
            if (prepare != null) {
                prepare.accept(v);
                for (long t = 3000L; t <= 4000L; t += 500L) { // スクロールが止まるまで描く（前のフレームにする）
                    v.frame(t, backend, true);
                    SceneWalkAccess.damage(v, damage, walker, t, NOOP);
                }
            }
            int[] before = backend.pixmap().pixels().clone();
            change.accept(v);
            v.frame(5000L, backend, true);
            SceneDamage.Rects r = SceneWalkAccess.damage(v, damage, walker, 5000L, NOOP);
            int[] after = backend.pixmap().pixels();
            StringBuilder where = new StringBuilder();
            int miss = uncovered(before, after, w, h, r, where);
            assertEquals(0, miss, "範囲の外で画素が変わった:" + where);
            boolean changed = false;
            for (int i = 0; i < before.length && !changed; i++) changed = before[i] != after[i];
            assertTrue(changed, "前提: 絵が変わった");
            return coverage(r, w, h);
        }
    }

    private static final String LIST = "<style>body{margin:0;font:14px sans-serif}.r{height:24px;margin:2px;background:#ddd}</style>"
            + "<div id=l><div class=r id=a>A</div><div class=r id=b>B</div><div class=r id=c>C</div><div class=r id=d>D</div>"
            + "<div class=r id=e>E</div><div class=r id=f>F</div></div><p id=t>tail text</p>";

    @Test
    void colourChangeOfOneRowDamagesOnlyThatRow() {
        double area = check(LIST, v -> v.root().getElementById("c").setAttribute("style", "background:#c33"));
        assertTrue(area < 0.15, "1 行の色の変化で範囲が広い: " + area);
    }

    /**
     * BX-202: 長いリストの 1 行の変化は、前と同じ位置の同じチャンク（{@code SceneEmitter} が使い回した 32 子単位）へ下りずに飛ばし、
     * 変わった行のチャンクだけを対にする。範囲は変わった画素を覆う（飛ばしたチャンクに変化が無いことは画素で確かめる）。
     */
    @Test
    void unchangedChunksOfALongListAreSkippedWithoutVisitingTheirRows() {
        StringBuilder html = new StringBuilder("<style>body{margin:0;font:10px sans-serif}.r{height:3px;margin:0;background:#ddd}</style><div id=l>");
        for (int i = 0; i < 320; i++) html.append("<div class=r id=r").append(i).append("></div>");
        html.append("</div>");
        SceneDamage damage = new SceneDamage();
        double area = check(html.toString(), v -> v.root().getElementById("r40").setAttribute("style", "background:#c33"), damage);
        assertTrue(area < 0.05, "1 行の色の変化で範囲が広い: " + area);
        assertTrue(damage.skippedChunks() >= 8, "変わらないチャンクを飛ばしていない: " + damage.skippedChunks());
        assertTrue(damage.visitedPairs() < 80, "変わらない行まで対にしてたどった: " + damage.visitedPairs());
    }

    /** 前の行が消えてチャンクの位置がずれたら、同じチャンクでも飛ばさない（後ろの行が上へ動いた範囲を覆う）。 */
    @Test
    void shiftedChunksAreNotSkipped() {
        StringBuilder html = new StringBuilder("<style>body{margin:0;font:10px sans-serif}.r{height:3px;margin:0}</style><div id=l>");
        for (int i = 0; i < 200; i++) html.append("<div class=r id=r").append(i).append(" style='background:#").append(i % 2 == 0 ? "c33" : "33c").append("'></div>");
        html.append("</div>");
        check(html.toString(), v -> v.root().getElementById("r3").remove());
    }

    /**
     * 先頭に行を足すと、後ろのチャンクは同じ実体（{@code ==}）のまま下へずれて使い回される（{@code SceneEmitter} はチャンクの位置だけを
     * 変える）。位置の変わったチャンクは飛ばさない（飛ばすと、下へずれた行の跡が描き直されない）。
     */
    @Test
    void chunksMovedByAnInsertedRowAreNotSkipped() {
        StringBuilder html = new StringBuilder("<style>body{margin:0;font:10px sans-serif}.r{height:3px;margin:0}</style><div id=l>");
        for (int i = 0; i < 200; i++) html.append("<div class=r id=r").append(i).append(" style='background:#").append(i % 2 == 0 ? "c33" : "33c").append("'></div>");
        html.append("</div>");
        check(html.toString(), v -> {
            var row = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("div");
            row.setAttribute("class", "r");
            row.setAttribute("style", "background:#3c3;height:5px");
            v.root().getElementById("l").insertBefore(row, v.root().getElementById("r0"));
        });
    }

    @Test
    void removedRowDamagesTheRowsThatMovedUp() {
        double area = check(LIST, v -> v.root().getElementById("b").remove());
        assertTrue(area < 0.8, "範囲が広い: " + area);
    }

    /** 消えた箱の跡（後ろの箱が動かないので、動いた箱の範囲には入らない）。 */
    @Test
    void removedAbsoluteBoxIsCovered() {
        String html = "<style>body{margin:0}</style><div style='height:200px;background:#eee'></div>"
                + "<div id=p style='position:absolute;left:150px;top:120px;width:60px;height:50px;background:#c33'></div>";
        double area = check(html, v -> v.root().getElementById("p").remove());
        assertTrue(area < 0.2, "範囲が広い: " + area);
    }

    /** 行の高さより大きい文字（字形が項目の箱の外へはみ出す）を変えても覆う（文字の大きさの余白）。 */
    @Test
    void textOverflowingItsLineIsCovered() {
        String html = "<style>body{margin:0}</style><p id=t style='margin:80px 40px;font-size:40px;line-height:4px'>Big Wg</p>";
        check(html, v -> v.root().getElementById("t").setTextContent("Jog Qy"));
    }

    @Test
    void textChangeIsCovered() {
        check(LIST, v -> v.root().getElementById("t").setTextContent("a much longer tail text than before"));
    }

    @Test
    void removedOffsetShadowIsCovered() {
        String html = "<style>body{margin:0}</style><div id=s style='margin:40px;width:60px;height:40px;background:#33c;"
                + "box-shadow:30px 25px 6px #000'></div><div style='height:20px;background:#eee'></div>";
        double area = check(html, v -> v.root().getElementById("s").setAttribute("style", "margin:40px;width:60px;height:40px;background:#33c"));
        assertTrue(area < 0.3, "範囲が広い: " + area);
    }

    @Test
    void overlappingSiblingsSwappingPaintOrderAreCovered() {
        String html = "<style>body{margin:0}.p{position:absolute;width:80px;height:80px}</style>"
                + "<div id=x class=p style='left:20px;top:20px;background:#c33'></div>"
                + "<div id=y class=p style='left:60px;top:60px;background:#3c3'></div>";
        check(html, v -> {
            var x = v.root().getElementById("x");
            var parent = x.getParentNode();
            parent.removeChild(x);
            parent.appendChild(x);
        });
    }

    @Test
    void rotatedBoxChangeIsCovered() {
        String html = "<style>body{margin:0}</style><div id=r style='margin:60px;width:120px;height:20px;background:#c33;"
                + "transform:rotate(30deg)'></div>";
        check(html, v -> v.root().getElementById("r").setAttribute("style",
                "margin:60px;width:120px;height:20px;background:#3c3;transform:rotate(60deg)"));
    }

    @Test
    void scrollOfAnInnerContainerDamagesOnlyTheContainer() {
        StringBuilder html = new StringBuilder("<style>body{margin:0}.r{height:30px}</style><div id=head style='height:40px;background:#ccc'></div>"
                + "<div id=s style='overflow:auto;width:200px;height:120px'>");
        for (int i = 0; i < 12; i++) html.append("<div class=r style='background:#").append(i % 2 == 0 ? "c33" : "33c").append("'>").append(i).append("</div>");
        html.append("</div><div style='height:60px;background:#9c9'></div>");
        double area = check(html.toString(), v -> {
            v.mouseMove(50, 90);
            v.scroll(0, -2);
        });
        assertTrue(area < 0.3, "内側のスクロールで範囲が広い: " + area);
    }

    /**
     * BX-208: スクロールバーを持つコンテナの中身が見える範囲の外で伸びると、変わるのはつまみ（大きさと位置）だけなので、描き直す範囲は
     * 溝の帯に絞る（以前はスクロールできる範囲の違いで枠ごと〔コンテナの部分木〕を描き直した）。変わった画素は範囲に入る。
     */
    @Test
    void contentGrowingBelowTheFoldDamagesOnlyTheScrollbarTrack() {
        StringBuilder html = new StringBuilder("<style>body{margin:0}.r{height:30px}</style>"
                + "<div id=s style='overflow:auto;width:300px;height:240px'>");
        for (int i = 0; i < 12; i++) html.append("<div class=r style='background:#").append(i % 2 == 0 ? "c33" : "33c").append("'>").append(i).append("</div>");
        html.append("</div>");
        SceneDamage damage = new SceneDamage();
        double area = check(html.toString(), v -> {
            for (int i = 0; i < 8; i++) {
                var row = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("div");
                row.setAttribute("class", "r");
                row.setAttribute("style", "background:#3c3");
                v.root().getElementById("s").appendChild(row);
            }
        }, damage);
        assertTrue(area < 0.05, "見えない所で中身が伸びただけで範囲が広い（溝の帯に絞れていない）: " + area);
    }

    /**
     * 長い一覧の見えない所の 1 行の増減は、つまみの長さも位置も変えないので、描き直す画素が無い（BX-355。以前は溝の帯を毎回描き直した）。スクロールした
     * 位置・短い一覧ではつまみが動くので、変わった画素を範囲に入れる（縦横どちらの溝も）。
     */
    @Test
    void aRowBelowTheFoldRepaintsTheTrackOnlyWhenTheThumbMoves() {
        int w = 400, h = 300, still = 0, moved = 0;
        for (int rows : new int[]{8, 9, 30, 400}) for (float scroll : new float[]{0f, 37f, 1000f, 1e6f}) for (boolean row : new boolean[]{false, true}) {
            StringBuilder html = new StringBuilder("<style>body{margin:0} #s{overflow:auto;width:300px;height:240px} .r{" + (row ? "width:40px;height:20px;flex:none" : "height:30px")
                    + ";background:#c33}</style><div id=s" + (row ? " style='display:flex'" : "") + ">");
            for (int i = 0; i < rows; i++) html.append("<div class=r></div>");
            try (SoftwareRenderBackend backend = new SoftwareRenderBackend(w, h); StandaloneHost v = new StandaloneHost(html + "</div>", w, h, FontResolver.FALLBACK)) {
                SceneWalker walker = new SceneWalker();
                SceneDamage damage = new SceneDamage();
                var s = v.root().getElementById("s");
                v.frame(1000L, backend, true);
                v.ui().scrollState().setScroll(s, row ? scroll : 0f, row ? 0f : scroll);
                for (long t = 3000L; t <= 4000L; t += 500L) {
                    v.frame(t, backend, true);
                    SceneWalkAccess.damage(v, damage, walker, t, NOOP);
                }
                int[] before = backend.pixmap().pixels().clone();
                var add = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("div");
                add.setAttribute("class", "r");
                s.appendChild(add);
                v.frame(5000L, backend, true);
                SceneDamage.Rects r = SceneWalkAccess.damage(v, damage, walker, 5000L, NOOP);
                int[] after = backend.pixmap().pixels();
                StringBuilder where = new StringBuilder();
                assertEquals(0, uncovered(before, after, w, h, r, where), rows + " 行・スクロール " + scroll + "・横 " + row + ": 範囲の外で画素が変わった" + where);
                if (rows == 400 && scroll == 0f) {
                    assertTrue(r.isEmpty(), "つまみが動かないのに範囲がある: " + coverage(r, w, h));
                    still++;
                } else if (!java.util.Arrays.equals(before, after)) moved++;
            }
        }
        assertEquals(2, still);
        assertTrue(moved > 8, "前提: つまみの動く場面がある: " + moved);
    }

    /** 両方向を切るコンテナの中の 64 行（30px ずつ。32 行ずつのチャンク）。{@code inner} は行の親の箱の属性（null なら行はコンテナの子）。 */
    private static String clippedRows(String outer, String inner) {
        StringBuilder html = new StringBuilder("<style>body{margin:0}.r{height:30px}</style><div id=s style='width:300px;height:200px;" + outer + "'>"
                + (inner != null ? "<div id=in style='" + inner + "'>" : ""));
        for (int i = 0; i < 64; i++) html.append("<div class=r id=r").append(i).append(" style='background:#").append(i % 2 == 0 ? "c33" : "33c").append("'></div>");
        return html.append(inner != null ? "</div></div>" : "</div>").toString();
    }

    /**
     * BX-208: 窓の外のチャンクを対にしないとき、窓は変形の下へ渡さない（変形した箱の子は、組む座標で窓の外でも変形で窓の中に塗る）。
     * 2 つ目のチャンクの行を上へずらして見せ、その行の色を変えると、変わった画素は範囲に入る。
     */
    @Test
    void rowsMovedIntoTheWindowByATransformAreStillCovered() {
        check(clippedRows("overflow:hidden", "transform:translateY(-1000px)"),
                v -> v.root().getElementById("r35").setAttribute("style", "background:#3c3"));
    }

    /** 窓とチャンクは同じ座標で比べる: スクロールした中身のチャンクの位置はスクロール量を引く（引かないと見えている行の変化を落とす）。 */
    @Test
    void rowsOfAScrolledContainerAreComparedAtTheirScrolledPosition() {
        double area = check(clippedRows("overflow:auto", null),
                v -> v.ui().scrollState().setScroll(v.root().getElementById("s"), 0f, 1150f), // 2 つ目のチャンクの行が見える
                v -> v.root().getElementById("r40").setAttribute("style", "background:#3c3"), new SceneDamage());
        assertTrue(area < 0.2, "見えている 1 行の色の変化で範囲が広い: " + area);
    }

    // ---- BX-322 ⑥: シーンの違いの比べ漏れ ----

    /**
     * キャンバスの背景が {@code currentcolor}: 根の要素の {@code color}（継承の塗りの群）だけを変えると、キャンバスへ塗る色が変わる。以前は背景の
     * 群（{@code visual}）の参照だけを比べ、範囲に入れなかった（BX-322 ⑥）。
     */
    @Test
    void canvasCurrentColorFollowsTheRootColor() {
        check("<html id=h style='background:currentcolor;color:#c33'><body style='margin:0'><p style='color:#000'>text</p></body></html>",
                v -> v.root().getElementById("h").setAttribute("style", "background:currentcolor;color:#36c"));
    }

    /**
     * モーダルの {@code dialog} の {@code ::backdrop} だけが変わる（祖先の class。本体のスタイルは同じ）: ビューポートを覆う背景の絵が変わる。
     * 以前は本体のスタイルの参照だけを比べて範囲に入れず、差分で描いた絵が古い背景のまま残った（BX-322 ⑥）。同じ描画器の前後の比較では漏れた変化が
     * 見えないので、新しい描画器で一から描いた絵と比べる。
     */
    @Test
    void backdropPseudoChangeWithoutDialogChangeIsRepainted() {
        String html = "<style>body{margin:0;background:#fff}dialog{width:80px;height:40px;border:0;padding:0;background:#fff}"
                + "dialog::backdrop{background:rgba(255,0,0,.3)}body.dark dialog::backdrop{background:rgba(0,0,255,.6)}</style>"
                + "<p>under the backdrop</p><dialog id=d>hi</dialog>";
        try (SoftwareRenderBackend partial = new SoftwareRenderBackend(400, 300);
             StandaloneHost v = new StandaloneHost(html, 400, 300, FontResolver.FALLBACK)) {
            ((io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement) v.root().getElementById("d")).showModal();
            v.frame(1000L, partial, true);
            int before = partial.pixmap().pixels()[5 * 400 + 5];
            v.root().querySelector("body").setAttribute("class", "dark");
            v.frame(2000L, partial, true);
            try (SoftwareRenderBackend fresh = new SoftwareRenderBackend(400, 300)) {
                fresh.render(fresh.prepare(v.committedFrame()));
                int want = fresh.pixmap().pixels()[5 * 400 + 5];
                assertNotEquals(before, want, "前提: ::backdrop の色が変わった");
                assertArrayEquals(fresh.pixmap().pixels(), partial.pixmap().pixels(), "差分で描いた絵が古い ::backdrop のまま");
            }
        }
    }

    /**
     * 両方向を切る箱の {@code border-radius} だけが変わる（箱は自分を描かない）: 子を切る角の形が変わる。範囲は箱の枠を覆う（自分を描かない箱は
     * 枠を足す）。
     */
    @Test
    void roundedOverflowClipChangeIsCovered() {
        String html = "<style>body{margin:0}</style><div id=c style='overflow:hidden;width:120px;height:120px;margin:20px'>"
                + "<div style='height:120px;background:#c33'></div></div>";
        check(html, v -> v.root().getElementById("c").setAttribute("style", "overflow:hidden;width:120px;height:120px;margin:20px;border-radius:40px"));
    }

    /**
     * 写し方の比較（{@link LayerFrames#sameFrame}）は、両方向を切る箱の角丸の違いを違いとみなす（子を切る形。BX-322 ⑥）。以前は大きさ・枠・余白
     * だけを比べ、角丸の違いは箱が自分を描く命令の範囲に偶然入るのに頼った。
     */
    @Test
    void sameFrameSeesTheRadiusOfAClippingBox() {
        SceneLayer a = layerOf("border-radius:0"), b = layerOf("border-radius:40px"), c = layerOf("border-radius:0");
        PropertyTrees props = PropertyTrees.of(null, 400, 300);
        assertFalse(LayerFrames.sameFrame(PlacedLayer.root(a, props), PlacedLayer.root(b, props)), "角丸の違う切る箱を同じ写し方とみなした");
        assertTrue(LayerFrames.sameFrame(PlacedLayer.root(a, props), PlacedLayer.root(c, props)), "同じ角丸の切る箱を違う写し方とみなした");
    }

    /** {@code overflow: hidden} の箱 {@code #c}（追加のスタイル {@code extra}）の層。 */
    private static SceneLayer layerOf(String extra) {
        var doc = DocumentLoader.parseDocument("<style>body{margin:0}</style><div id=c style='overflow:hidden;width:120px;height:120px;" + extra
                + "'><div style='height:120px;background:#c33'></div></div>", "", 400, 300);
        var ist = doc.root instanceof io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument hd
                && hd.interactionState() instanceof io.github.bulixengine.core.l2_document.dom.InteractionState st ? st
                : new io.github.bulixengine.core.l2_document.dom.InteractionState();
        DisplayScene scene = FrameRender.document(doc, 400, 300, java.util.Map.of(), new io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState(),
                FontResolver.FALLBACK, ist).scene();
        return scene.layerByNodeId(doc.root.getElementById("c").nodeId());
    }
}
