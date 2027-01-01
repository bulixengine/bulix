package io.github.bulixengine.whole_page.incremental_vs_full;

import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;

import io.github.bulixengine.test_support.ResizeSettle;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 差分テストの共通部品: 文書に乱数で DOM の書き換え・マウスの移動・リサイズ・時間の経過を 1 手ずつ与え、毎手の表示リストの署名を返す。
 * 設定（フラグ）だけを変えて同じ手順を 2 回走らせ、署名の列が同じになることを確かめるのに使う。
 */
public final class MutationScenario {
    /** 手順を回すビューの高さ（CSS px。文書が窓に収まる高さ）。リサイズの手は幅だけを変える（{@link #SIZES}）。 */
    public static final int VIEW_H = 4000;
    private static final int[][] SIZES = {{320, VIEW_H}, {260, VIEW_H}, {400, VIEW_H}};

    /** 直近の手順の 1 手ごとの説明（失敗の再現・調査用）。 */
    public static final List<String> LOG = new ArrayList<>();

    private MutationScenario() {}

    /** 直近の 1 手の説明（まだ無ければ空）。 */
    public static String lastLog() {
        return LOG.isEmpty() ? "" : LOG.get(LOG.size() - 1);
    }

    public static String sig(TestItem i) {
        return i.id() + "|" + i.baseId() + "|" + i.type() + "|" + i.x() + "," + i.y() + "," + i.width() + "," + i.height()
                + "|" + i.text() + "|" + i.color() + "|" + i.bgColor() + "|" + i.radius() + "|" + i.opacity()
                + "|" + i.translateX() + "," + i.translateY() + "," + i.scaleX() + "," + i.scaleY() + "," + i.rotate()
                + "|" + i.transitionDuration() + "|" + i.content() + "|" + (i.animDef() == null ? "" : i.animDef().frames().size())
                + (Boolean.getBoolean("matrix.sigclip") ? "|clip=" + (i.hasMeta() ? i.clipRect() : null) : "");
    }

    public static void elements(HtmlNode node, List<HtmlElement> out) {
        for (HtmlNode c : node.children()) {
            if (c instanceof HtmlElement e && !e.tag.startsWith("#")) {
                out.add(e);
                elements(e, out);
            }
        }
    }

    /** {@code seed} の手順を {@code steps} 手進め、毎手の表示リストの署名を返す。 */
    public static List<List<String>> run(String html, String[] classes, String[] styles, long seed, int steps) {
        return run(html, classes, styles, seed, steps, true);
    }

    /** 描画先に何もしないもの（表示リストを作る経路だけを走らせたい重いページ用。ソフトウェア描画は blur などで遅い）。 */
    public static final class NoDraw implements io.github.bulixengine.core.l4_paint.RenderBackend {
        private final SoftwareRenderBackend tiny = new SoftwareRenderBackend(1, 1, 1f);

        @Override public void render(io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.PreparedFrame frame) {
            // 補間は論理の側の表が進める（BX-282）ので、描かない描画先は何もしない
        }
        @Override public io.github.bulixengine.core.l1_base.raster.Pixmap pixmap() { return tiny.pixmap(); }
        @Override public float devicePixelRatio() { return 1f; }
        @Override public void close() { tiny.close(); }
    }

    /** 直近の手順の 1 手ごとの画素の写し（{@code draw = true} のときだけ。ソフトウェア描画の近道の検査用）。 */
    public static final List<Integer> PIXELS = new ArrayList<>();

    /** 調査用（{@code -Dmatrix.keeppixels=true}）: 1 手ごとの画素そのもの。 */
    public static final List<int[]> PIXEL_DATA = new ArrayList<>();

    /** 調査用: 毎手のあと、手の番号と面を受け取る（ある手で全面の再レイアウトを強いて、増分の結果と比べるなど）。 */
    public static java.util.function.BiConsumer<Integer, StandaloneHost> STEP_HOOK;

    public static List<List<String>> run(String html, String[] classes, String[] styles, long seed, int steps, boolean draw) {
        return run(html, classes, styles, seed, steps, draw, false);
    }

    /** {@code scroll = true} は、ホイールの手（スクロールする箱の上へ移して回す）を混ぜる。false のときの乱数の列は従来と同じ。 */
    public static List<List<String>> run(String html, String[] classes, String[] styles, long seed, int steps, boolean draw, boolean scroll) {
        return run(html, classes, styles, seed, steps, draw, scroll, false);
    }

    /** {@code fullEachFrame = true} は、毎手のフレームの前に前回の木と記憶を捨てて全体を作り直す（増分と比べる参照）。 */
    public static List<List<String>> run(String html, String[] classes, String[] styles, long seed, int steps, boolean draw, boolean scroll,
                                  boolean fullEachFrame) {
        return run(html, classes, styles, seed, steps, draw, scroll, fullEachFrame, true);
    }

    /** {@code partialRepaint = false} は、描画器が毎フレーム全面で描く（差分描画の画素と比べる基準）。 */
    public static List<List<String>> run(String html, String[] classes, String[] styles, long seed, int steps, boolean draw, boolean scroll,
                                  boolean fullEachFrame, boolean partialRepaint) {
        Random rnd = new Random(seed);
        LOG.clear();
        PIXELS.clear();
        PIXEL_DATA.clear();
        // 時間で動く文書（transition・animation）とホイールの手（スクロール量）は、履歴の無い新しい面と比べられない（FrameOracle の「使える場面」）ので、オラクルから外す
        final boolean ORACLE = Boolean.getBoolean("verify.oracle") && !scroll && !html.contains("transition") && !html.contains("animation");
        // ビューは文書より高く開く: ビューポートもスクロールの箱で窓の外のチャンクを組まない（BX-356）。窓は使い回した層の組んだ範囲を
        // 履歴に依って残す（画素は同じ）ので、項目を最初から作った面と比べる手順は窓の中に文書が収まる高さで回す
        StandaloneHost view = new StandaloneHost(html, 320, VIEW_H, FontResolver.FALLBACK);
        ResizeSettle.freezeClock(view); // 止めた時計: リサイズの間引きは起きず、手順は実時間に依らず決定的（BX-150 ①）
        try (io.github.bulixengine.core.l4_paint.RenderBackend backend = draw ? new SoftwareRenderBackend(400, 300, 1f).partialRepaint(partialRepaint) : new NoDraw()) {
            List<List<String>> out = new ArrayList<>();
            long now = 1000;
            view.frame(now, backend, true);
            for (int step = 0; step < steps; step++) {
                List<HtmlElement> els = new ArrayList<>();
                elements(view.root(), els);
                HtmlElement target = els.get(rnd.nextInt(els.size()));
                switch (rnd.nextInt(scroll ? 11 : 9)) {
                    case 0, 1 -> { String v = classes[rnd.nextInt(classes.length)]; LOG.add("class #" + target.getId() + " = '" + v + "'"); target.setAttribute("class", v); }
                    case 2 -> { String v = styles[rnd.nextInt(styles.length)]; LOG.add("style #" + target.getId() + " = '" + v + "'"); target.setAttribute("style", v); }
                    case 3 -> {
                        if (target.children().size() <= 1) {
                            String v = "t" + rnd.nextInt(100) + (rnd.nextBoolean() ? " long text for wrapping" : "");
                            LOG.add("text #" + target.getId() + " = '" + v + "'");
                            target.setTextContent(v);
                        }
                    }
                    case 4 -> {
                        HtmlElement add = (HtmlElement) ((HtmlDocument) view.root().nodeDocument()).createElement(rnd.nextBoolean() ? "div" : "span");
                        add.setAttribute("id", "z" + step); // DOM API で作った要素は id を持たないので、明示する（showcase と同じ）
                        add.setAttribute("class", classes[rnd.nextInt(classes.length)]);
                        add.setTextContent("n" + step);
                        LOG.add("append <" + add.tag + " class='" + add.getAttribute("class") + "'> to #" + target.getId());
                        target.appendChild(add);
                    }
                    case 5 -> {
                        if (!target.children().isEmpty() && !"d".equals(target.getId())) {
                            HtmlNode gone = target.children().get(rnd.nextInt(target.children().size()));
                            LOG.add("remove " + gone.tag + "#" + gone.getId() + " from #" + target.getId());
                            target.removeChild(gone);
                        }
                    }
                    case 6 -> {
                        int mx = rnd.nextInt(420) - 10, my = rnd.nextInt(320) - 10;
                        LOG.add("mouse " + mx + "," + my);
                        view.mouseMove(mx, my);
                    }
                    case 7 -> {
                        int[] size = SIZES[rnd.nextInt(SIZES.length)];
                        LOG.add("resize " + size[0] + "x" + size[1]);
                        view.resize(size[0], size[1]);
                    }
                    case 9, 10 -> {
                        int notch = rnd.nextInt(7) - 3;
                        LOG.add("wheel " + notch);
                        view.mouseMove(40 + rnd.nextInt(200), 40 + rnd.nextInt(160));
                        view.scroll(0, notch);
                    }
                    default -> LOG.add("(time only)"); // 時間だけ進める
                }
                now += 30 + rnd.nextInt(400);
                if (fullEachFrame) view.ui().markInvalidation(io.github.bulixengine.core.l5_host.live_view.InvalidationLevel.RELAYOUT);
                view.frame(now, backend, true);
                List<String> sigs = new ArrayList<>();
                java.util.Set<String> ids = new java.util.HashSet<>();
                for (TestItem it : TestItems.of(view.ui())) {
                    assertTrue(ids.add(it.id()), "seed " + seed + " step " + step + ": 項目の id が重複: " + it.id());
                    sigs.add(sig(it));
                }
                out.add(sigs);
                if (STEP_HOOK != null) STEP_HOOK.accept(step, view);
                if (ORACLE) {
                    // BX-150 ③: -Dverify.oracle=true なら、毎手、最初から作った独立の面と箱の木を比べる（無効化の漏れも見つかる）
                    FrameOracle.Difference d = FrameOracle.firstDifference(view);
                    assertTrue(d == null, "seed " + seed + " step " + step + " (" + lastLog() + "): フレームのオラクル: " + d);
                }
                if (draw) {
                    PIXELS.add(java.util.Arrays.hashCode(backend.pixmap().pixels()));
                    if (Boolean.getBoolean("matrix.keeppixels")) PIXEL_DATA.add(backend.pixmap().pixels().clone());
                }
            }
            return out;
        } finally {
            view.close();
        }
    }
}
