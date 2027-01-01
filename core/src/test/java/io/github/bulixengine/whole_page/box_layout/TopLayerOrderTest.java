package io.github.bulixengine.whole_page.box_layout;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.PropertyTrees;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHit;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHitTest;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * 計画書 §1.1 の Top Layer の 重さ「重大」の不具合（BX-313A・決定 DE）: Top Layer の所属と順序は対話状態（{@code showModal()}・{@code showPopover()} を呼んだ順）が
 * 決め、描画・当たり判定・不活性・フォーカスが同じ順を読む。以前は {@code ua.css} の {@code z-index: 2147483647} と {@code position: fixed} から
 * 描画が所属を推定し、DOM の順で重ねていた（後から開いた A が DOM の前にあると B の下に描かれ、中央は青なのに当たるのは A だった）。
 * 通常の要素に最大の z-index を書いても Top Layer に入らない（祖先の不透明度を受ける）。
 */
class TopLayerOrderTest {
    private static final int W = 200, H = 160, RED = 0xFFFF0000, BLUE = 0xFF0000FF, GREEN = 0xFF00FF00;
    private static final String CSS = "<style>html,body{margin:0}html{background:#fff}"
            + "dialog,[popover]{padding:0;border:0;width:80px;height:60px}dialog::backdrop{background:transparent}"
            + "#a{background:#f00}#b{background:#00f}#p{background:#0f0;width:40px;height:30px}</style>";
    /** DOM の順に赤い A、青い B（どちらも画面の中央に 80×60）、緑の popover P（中央に 40×30）。 */
    private static final String DIALOGS = CSS + "<button id=under style='width:200px;height:160px'>u</button>"
            + "<dialog id=a><button id=fa>a</button></dialog><dialog id=b><button id=fb>b</button></dialog><div id=p popover></div>";

    /** B → A の順に開くと、最後に開いた A が前面（色・当たり判定・操作可否が一致）。A → B なら B。 */
    @Test
    void theLastOpenedModalIsOnTopForPaintHitAndInertness() {
        for (String[] order : new String[][] {{"b", "a"}, {"a", "b"}}) {
            String top = order[1], under = order[0];
            try (Run r = new Run(DIALOGS)) {
                r.change(v -> {
                    el(v, order[0]).showModal();
                    el(v, order[1]).showModal();
                });
                String what = order[0] + " → " + order[1];
                assertEquals(colorOf(top), r.center(), what + ": 中央の色");
                assertEquals(top, r.hitId(W / 2.0, H / 2.0), what + ": 中央の当たり判定");
                assertFalse(r.el(top).isInertState(), what + ": 最前面は操作できる");
                assertTrue(r.el(under).isInertState(), what + ": 下のモーダルは不活性");
                assertTrue(r.el("under").isInertState(), what + ": 文書の内容は不活性");
                r.assertMatchesFresh(what);
            }
        }
    }

    /** 閉じて開き直すと最前面へ移る。同じフレームで閉じて開き直した（所属は同じで順だけが変わった）ときも差分の描画が全面の描画と一致する。 */
    @Test
    void reopeningMovesToTheTopAndTheDamageRepaintMatches() {
        try (Run r = new Run(DIALOGS)) {
            r.change(v -> {
                el(v, "a").showModal();
                el(v, "b").showModal();
            });
            assertEquals(BLUE, r.center());
            r.change(v -> {
                el(v, "a").close();
                el(v, "a").showModal();
            });
            assertEquals(RED, r.center(), "閉じて開き直した A が最前面");
            assertEquals("a", r.hitId(W / 2.0, H / 2.0));
            assertTrue(r.el("b").isInertState());
            r.assertMatchesFresh("A を開き直した後");
            r.change(v -> el(v, "a").close());
            assertEquals(BLUE, r.center(), "A を閉じると B");
            assertEquals("b", r.hitId(W / 2.0, H / 2.0));
            assertFalse(r.el("b").isInertState());
            r.assertMatchesFresh("A を閉じた後");
            r.change(v -> el(v, "b").close());
            assertTrue(r.center() != RED && r.center() != BLUE, "両方閉じると下の内容（全面のボタン）");
            assertEquals("under", r.hitId(W / 2.0, H / 2.0));
            r.assertMatchesFresh("両方閉じた後");
        }
    }

    /** モーダルより後に開いた popover はモーダルの上に描かれ、操作できる。popover の前に開いたモーダルは popover の上。 */
    @Test
    void aPopoverShownAfterTheModalIsAboveIt() {
        try (Run r = new Run(DIALOGS)) {
            r.change(v -> {
                el(v, "a").showModal();
                el(v, "p").showPopover();
            });
            assertEquals(GREEN, r.center(), "モーダルの後の popover");
            assertEquals("p", r.hitId(W / 2.0, H / 2.0));
            assertFalse(r.el("p").isInertState());
            assertEquals(RED, r.pixel(W / 2 - 30, H / 2), "popover の外はモーダル");
            r.assertMatchesFresh("A → P");
            r.change(v -> el(v, "b").showModal());
            assertEquals(BLUE, r.center(), "後から開いたモーダルは popover の上");
            assertTrue(r.el("p").isInertState(), "最前面のモーダルより下の popover は不活性");
            r.assertMatchesFresh("A → P → B");
        }
    }

    /** 作者が通常の要素に最大の z-index を書いても Top Layer に入らず、開いたモーダルの下に描かれる。 */
    @Test
    void theMaximumZIndexOnANormalElementStaysBelowTheTopLayer() {
        String html = DIALOGS + "<div id=z style='position:fixed;left:0;top:0;width:200px;height:160px;background:#0f0;z-index:2147483647'>"
                + "</div>";
        try (Run r = new Run(html)) {
            assertEquals(GREEN, r.center(), "開く前は z-index の箱");
            r.change(v -> el(v, "a").showModal());
            assertEquals(RED, r.center(), "Top Layer は全ての z-index の上");
            assertEquals("a", r.hitId(W / 2.0, H / 2.0));
            assertEquals(GREEN, r.pixel(5, 5), "モーダルの外は z-index の箱");
            r.assertMatchesFresh("z-index の箱とモーダル");
        }
    }

    /** ダイアログ自身に作者が書いた z-index は Top Layer の中の順に効かない（低い z-index の A を後に開けば A が前面）。 */
    @Test
    void anAuthorZIndexOnTheDialogDoesNotChangeTheTopLayerOrder() {
        String html = DIALOGS.replace("#a{background:#f00}", "#a{background:#f00;z-index:-5}")
                .replace("#b{background:#00f}", "#b{background:#00f;z-index:2147483647}");
        try (Run r = new Run(html)) {
            r.change(v -> {
                el(v, "b").showModal();
                el(v, "a").showModal();
            });
            assertEquals(RED, r.center(), "最後に開いた A");
            assertEquals("a", r.hitId(W / 2.0, H / 2.0));
            r.assertMatchesFresh("z-index を書いたダイアログ");
        }
    }

    /** {@code opacity: .5} の祖先の下の通常の青い {@code fixed} は、z-index がどの値でも祖先の不透明度を受ける（Top Layer に昇格しない）。 */
    @Test
    void aFixedBoxWithAHugeZIndexUnderATranslucentAncestorStaysTranslucent() {
        for (String z : new String[] {"1", "2147483000", "2147483646", "2147483647"}) {
            try (Run r = new Run(CSS + "<div style='opacity:.5'><div style='position:fixed;left:0;top:0;width:200px;height:160px;"
                    + "background:#00f;z-index:" + z + "'></div></div>")) {
                int c = r.center();
                assertEquals(0xFF, c >>> 24, z);
                assertTrue(Math.abs(((c >> 16) & 0xFF) - 0x80) <= 1 && Math.abs(((c >> 8) & 0xFF) - 0x80) <= 1 && (c & 0xFF) == 0xFF,
                        "z-index " + z + " でも半透明: " + Integer.toHexString(c));
            }
        }
    }

    /** 文書から外したモーダルは Top Layer から出て、戻しても古い順位で前面に出ない（開いた属性は残り、ふつうの開いたダイアログ）。 */
    @Test
    void detachingAModalLeavesTheTopLayer() {
        try (Run r = new Run(DIALOGS)) {
            r.change(v -> {
                el(v, "b").showModal();
                el(v, "a").showModal();
            });
            assertEquals(RED, r.center());
            HtmlElement a = r.el("a");
            r.change(v -> el(v, "a").parent().removeChild(el(v, "a")));
            assertFalse(a.isModalOpen(), "外したモーダルは :modal でない");
            assertEquals(BLUE, r.center(), "外すと B");
            assertFalse(r.el("b").isInertState(), "B が最前面のモーダル");
            r.change(v -> body(v).appendChild(detached(v, "a")));
            assertFalse(a.isModalOpen(), "戻しても :modal でない");
            assertEquals(BLUE, r.center(), "戻した A は Top Layer に入らない");
            assertEquals("b", r.hitId(W / 2.0, H / 2.0));
            assertTrue(a.isInertState(), "戻した A は B の外");
            r.assertMatchesFresh("A を外して戻した後");
        }
    }

    /** popover を文書から外すと閉じる（HTML §6.12 の removing steps）。 */
    @Test
    void detachingAPopoverHidesIt() {
        try (Run r = new Run(DIALOGS)) {
            r.change(v -> el(v, "p").showPopover());
            assertEquals(GREEN, r.center());
            HtmlElement p = r.el("p");
            r.change(v -> el(v, "p").parent().removeChild(el(v, "p")));
            assertFalse(p.isPopoverOpen());
            r.change(v -> body(v).appendChild(detached(v, "p")));
            assertFalse(p.isPopoverOpen());
            assertEquals("under", r.hitId(W / 2.0, H / 2.0));
            r.assertMatchesFresh("P を外して戻した後");
        }
    }

    private static int colorOf(String id) {
        return "a".equals(id) ? RED : BLUE;
    }

    private static HtmlElement el(StandaloneHost v, String id) {
        return (HtmlElement) ((HtmlDocument) v.root().nodeDocument()).getElementById(id);
    }

    private static HtmlNode body(StandaloneHost v) {
        return el(v, "under").parent();
    }

    /** 外した要素は id で引けないので、外すときに覚えた要素を返す（ビューごと）。 */
    private static HtmlElement detached(StandaloneHost v, String id) {
        return DETACHED.get(v).get(id);
    }

    private static final java.util.Map<StandaloneHost, java.util.Map<String, HtmlElement>> DETACHED = new java.util.concurrent.ConcurrentHashMap<>();

    /** 1 つのビューを差分の描画（変わった範囲だけを塗り直す）で描き続け、同じ手を新しいビューで行って全面に描いた画素と比べる。 */
    private static final class Run implements AutoCloseable {
        private final String html;
        private final StandaloneHost view;
        private final SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f).partialRepaint(true);
        private final java.util.List<Consumer<StandaloneHost>> replay = new java.util.ArrayList<>();
        private long now = 1000;

        Run(String html) {
            this.html = html;
            view = open(html);
            view.frame(now, cpu, true);
        }

        private static StandaloneHost open(String html) {
            StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
            java.util.Map<String, HtmlElement> kept = new java.util.HashMap<>();
            for (String id : new String[] {"a", "b", "p"}) if (TopLayerOrderTest.el(v, id) != null) kept.put(id, TopLayerOrderTest.el(v, id));
            DETACHED.put(v, kept);
            return v;
        }

        HtmlElement el(String id) {
            return TopLayerOrderTest.el(view, id);
        }

        /** {@code c} を行い、次のフレームを差分で描く。同じ手を {@link #assertMatchesFresh} の新しいビューでも繰り返す。 */
        void change(Consumer<StandaloneHost> c) {
            replay.add(c);
            c.accept(view);
            view.frame(now += 16, cpu, false);
        }

        int pixel(int x, int y) {
            return cpu.pixmap().pixels()[y * W + x];
        }

        int center() {
            return pixel(W / 2, H / 2);
        }

        String hitId(double x, double y) {
            var scene = view.ui().scene();
            var ctx = SceneHitTest.Context.of(PropertyTrees.of(null, W, H));
            SceneHit h = SceneHitTest.hitTest(scene, ctx, x, y);
            SceneHit linear = SceneHitTest.hitTestLinear(scene, ctx, x, y);
            assertEquals(linear == null ? null : linear.baseId(), h == null ? null : h.baseId(), "カリングした当たり判定と線形の走査が違う");
            return h == null ? null : h.baseId();
        }

        /** 同じ手を新しいビューで行い、最後に 1 回だけ全面で描いた画素がこのビューの差分の画素と同じこと。 */
        void assertMatchesFresh(String what) {
            int[] mine = java.util.Arrays.copyOf(cpu.pixmap().pixels(), W * H);
            StandaloneHost fresh = open(html);
            try (SoftwareRenderBackend full = new SoftwareRenderBackend(W, H, 1f)) {
                for (Consumer<StandaloneHost> step : replay) step.accept(fresh);
                fresh.frame(1000, full, true);
                assertArrayEquals(java.util.Arrays.copyOf(full.pixmap().pixels(), W * H), mine, what + ": 差分の描画と全面の描画");
            } finally {
                DETACHED.remove(fresh);
                fresh.close();
            }
        }

        @Override
        public void close() {
            DETACHED.remove(view);
            view.close();
            cpu.close();
        }
    }
}
