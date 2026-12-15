package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.kernel.Clock;
import com.nishiyu.enderframelib.core.paint.HostContentCollector;
import com.nishiyu.enderframelib.core.paint.RenderFrame;
import com.nishiyu.enderframelib.core.paint.model.ElementType;
import com.nishiyu.enderframelib.core.paint.model.HostContent;
import com.nishiyu.enderframelib.core.paint.model.TextureRef;
import com.nishiyu.enderframelib.core.paint.resource.HostTextures;
import com.nishiyu.enderframelib.core.paint.scene.SceneHit;
import com.nishiyu.enderframelib.core.paint.scene.SceneHitTest;
import com.nishiyu.enderframelib.core.paint.software.SoftwareRenderBackend;
import com.nishiyu.enderframelib.core.text.model.FontResolver;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M9-3D（決定 DN。計画書 §1.8 の P0 の 2 件）: 確定したフレームは生きた DOM を読まない。要素の番号と作者の {@code id} は箱を作るときに確定して
 * 箱とシーンへ写すので、フレームを確定した後に要素の {@code id} を変えても DOM から外しても、同じフレームの画素・当たり・ホストの中身は変わらない。
 * {@code id} だけの変更も箱の変化としてシーンとホストの中身まで届く。
 *
 * <p>以前は層の鍵（{@code SceneLayer#key}）・補間の鍵（{@code StackingMotion#keyOf} の {@code HtmlNode#paintHandle}）を描くたびに生きた節から読み、
 * フレームの後で節を外すと動いていたボタンが始めの位置に戻り、{@code id} を変えても箱が前と同じ実体のまま（{@code DomValues} は {@code id} を写さない）で、
 * 使い回したホストの中身の集め手が古い {@code id} を返した。</p>
 */
class FrameIdentityTest {
    private static final int W = 160, H = 60;
    /** 1000ms で 120px 動く箱（遷移は {@code .go} を付けた時刻に始まる）。 */
    private static final String MOTION = "<style>body{margin:0;background:#fff}"
            + "#box{position:absolute;left:0;top:10px;width:30px;height:30px;background:#f00;transition:transform 1000ms linear}"
            + "#box.go{transform:translateX(120px)}div:hover{opacity:1}</style><div id='box'></div>";

    private static int[] draw(RenderFrame frame) {
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f)) {
            cpu.render(cpu.prepare(frame));
            return cpu.pixmap().pixels().clone();
        }
    }

    private static boolean red(int[] px, int x, int y) {
        return (px[y * W + x] & 0xFFFFFF) == 0xFF0000;
    }

    /** 遷移を 1016ms に始め、250ms 進んだ時刻（x = 30〜60）のフレームを返す。 */
    private static RenderFrame movingFrame(StandaloneHost v) {
        v.clock(new Clock.Manual());
        try (SoftwareRenderBackend b = new SoftwareRenderBackend(W, H, 1f)) {
            v.frame(1000, b, true);
            v.root().getNodeById("box").setAttribute("class", "go");
            v.frame(1016, b, true);
        }
        return v.ui().renderFrame(null, null, 1266L);
    }

    /**
     * 確定したフレーム {@code f} の動的な値（property tree）で当てる。当たり判定はまだ遷移の変形を追わない（描いた時刻で当てるのは M9-4 の ⑥）ので、
     * 動く箱は静的な位置（x = 0〜30）で当てる。
     */
    private static SceneHit hit(RenderFrame f, double x, double y) {
        return SceneHitTest.hitTest(f.scene().scene(), SceneHitTest.Context.of(f.scene().properties()), x, y);
    }

    private static void checkFrameSurvives(String what, Consumer<HtmlNode> mutate, boolean runLogic) {
        try (StandaloneHost v = new StandaloneHost(MOTION, W, H, FontResolver.FALLBACK)) {
            RenderFrame frame = movingFrame(v);
            int[] expected = draw(frame);
            assertTrue(red(expected, 45, 25) && !red(expected, 10, 25), what + ": 前提: 箱は x=30〜60 へ動いた");
            SceneHit hitBefore = hit(frame, 10, 25);
            assertNotNull(hitBefore);
            String keyBefore = hitBefore.baseId();
            int numberBefore = hitBefore.nodeId();

            mutate.accept(v.root().getNodeById("box"));
            if (runLogic) {
                try (SoftwareRenderBackend b = new SoftwareRenderBackend(W, H, 1f)) {
                    v.frame(1300, b, true);
                }
            }
            assertArrayEquals(expected, draw(frame), what + ": 確定したフレームの画素は後の DOM の変更で変わらない");
            SceneHit hitAfter = hit(frame, 10, 25);
            assertNotNull(hitAfter, what);
            assertEquals(keyBefore, hitAfter.baseId(), what + ": 確定したフレームの層の鍵は変わらない");
            assertEquals(numberBefore, hitAfter.nodeId(), what + ": 確定したフレームの層の番号は変わらない");
        }
    }

    @Test
    void aCommittedFrameIsUnchangedWhenItsElementChangesId() {
        checkFrameSurvives("id の変更", n -> n.setAttribute("id", "moved"), false);
        checkFrameSurvives("id の変更と論理の 1 歩", n -> n.setAttribute("id", "moved"), true);
    }

    @Test
    void aCommittedFrameIsUnchangedWhenItsElementLeavesTheDocument() {
        checkFrameSurvives("切り離し", HtmlNode::remove, false);
        checkFrameSurvives("切り離しと論理の 1 歩", HtmlNode::remove, true);
    }

    /** {@code item:} の画像だけを自分で描くホスト。 */
    private static final HostTextures ITEMS = new HostTextures() {
        @Override public TextureRef texture(com.nishiyu.enderframelib.core.paint.model.PaintItem item, int deviceW, int deviceH) { return null; }
        @Override public boolean wants(ElementType type, String text, String fontFamily, com.nishiyu.enderframelib.core.paint.model.ItemContent content) {
            return type == ElementType.IMAGE && text != null && text.startsWith("item:");
        }
    };

    private static String onlyBaseId(HostContentCollector c, RenderFrame f) {
        List<HostContent> got = c.collect(f, ITEMS);
        assertEquals(1, got.size(), "ホストの中身は画像 1 つ: " + got);
        return got.getFirst().baseId();
    }

    /**
     * {@code id} だけの変更（スタイルも寸法も変わらない）も箱の変化としてシーンの根まで届き、当たり判定・使い回したホストの中身の集め手・新しく作った
     * 集め手が同じ新しい {@code id} を答える。
     */
    @Test
    void anIdOnlyChangeReachesTheSceneHitTestAndHostContents() {
        String html = "<html><body style='margin:0'><img id='first' src='item:minecraft:stone' style='width:16px;height:16px'></body></html>";
        try (StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            v.clock(new Clock.Manual());
            HostContentCollector reused = new HostContentCollector();
            try (SoftwareRenderBackend b = new SoftwareRenderBackend(W, H, 1f)) {
                v.frame(1000, b, true);
                RenderFrame before = v.ui().renderFrame(null, null, 1000L);
                assertEquals("first", onlyBaseId(reused, before));
                assertEquals("first", v.ui().hitTest(8, 8).baseId());

                v.root().getNodeById("first").setAttribute("id", "second");
                v.frame(1016, b, true);
                RenderFrame after = v.ui().renderFrame(null, null, 1016L);
                assertNotSame(before.scene().scene().root, after.scene().scene().root, "id だけの変更もシーンの根まで届く");
                assertEquals("second", v.ui().hitTest(8, 8).baseId(), "当たり判定は新しい id");
                assertEquals("second", onlyBaseId(reused, after), "使い回したホストの中身の集め手も新しい id");
                assertEquals("second", onlyBaseId(new HostContentCollector(), after), "新しく作った集め手と同じ");
                assertEquals("first", onlyBaseId(new HostContentCollector(), before), "前のフレームは前の id のまま");
            }
        }
    }

    /**
     * 番号の再利用: 外した要素の番号は後から足した要素が使いうる。前に確定したフレームの当たりは前の要素（の参照）を返し、新しい要素と取り違えない。
     */
    @Test
    void aReusedNumberDoesNotMakeAnOldFrameHitTheNewElement() {
        String html = "<html><head><style>div:hover{opacity:1}</style></head><body style='margin:0'><section id='host'></section></body></html>";
        try (StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            v.clock(new Clock.Manual());
            try (SoftwareRenderBackend b = new SoftwareRenderBackend(W, H, 1f)) {
                v.frame(1000, b, true);
                HtmlNode body = v.root().getNodeById("host");
                HtmlNode a = add(body, "#00f");
                a.setAttribute("id", "a");
                v.frame(1016, b, true);
                RenderFrame old = v.ui().renderFrame(null, null, 1016L);
                int number = a.nodeId();
                a.remove();
                HtmlNode c = add(body, "#0f0");
                v.frame(1032, b, true);
                assertEquals(number, c.nodeId(), "前提: 新しい要素が外した要素の番号を使う");

                SceneHit oldHit = hit(old, 10, 10);
                assertSame(a, oldHit.node(), "前のフレームの当たりは前の要素");
                assertEquals("a", oldHit.baseId());
                assertEquals(number, oldHit.nodeId());
                SceneHit newHit = v.ui().hitTest(10, 10);
                assertSame(c, newHit.node(), "今のフレームの当たりは新しい要素");
                assertEquals("~" + number, newHit.baseId(), "id の無い要素の鍵は写した番号から作る");
            }
        }
    }

    /** 動的に作った色 {@code color} の 40px 角の要素を {@code parent} の末尾に足す。 */
    private static HtmlNode add(HtmlNode parent, String color) {
        HtmlNode e = (HtmlNode) ((com.nishiyu.enderframelib.core.dom.node.HtmlDocument) parent.getOwnerDocument()).createElement("div");
        e.setAttribute("style", "width:40px;height:40px;background:" + color);
        parent.appendChild(e);
        return e;
    }

    private static void settle(StandaloneHost v) throws Exception {
        CompletableFuture<Void> done = new CompletableFuture<>();
        v.post(() -> done.complete(null));
        done.get(20, TimeUnit.SECONDS);
    }

    /**
     * 論理をワーカーで回し、描画のスレッドが確定したフレームを描いている間にワーカーが DOM を変え続けても（{@code id} の付け替え・切り離しと戻し）、
     * 同じ時刻の絵は変わらない（描画が DOM を読み書きしないので、ワーカーと競合しない）。
     */
    @Test
    void drawingACommittedFrameWhileTheWorkerMutatesTheDomKeepsItsPixels() throws Exception {
        StandaloneHost v = new StandaloneHost(MOTION, W, H, FontResolver.FALLBACK, LogicLoop.worker("frame-identity"));
        try (SoftwareRenderBackend b = new SoftwareRenderBackend(W, H, 1f)) {
            v.clock(new Clock.Manual());
            v.frame(1000, b, true);
            settle(v);
            v.post(() -> {
                v.root().getNodeById("box").setAttribute("class", "go");
                v.ui().requestRender();
            });
            v.requestFrame(1016, true);
            settle(v);
            RenderFrame committed = v.committedFrame();
            assertNotNull(committed);
            int[] expected = draw(committed);

            CountDownLatch stop = new CountDownLatch(1);
            CountDownLatch started = new CountDownLatch(1);
            v.post(() -> {
                HtmlNode box = v.root().getNodeById("box");
                HtmlNode body = box.parent();
                started.countDown();
                for (int i = 0; stop.getCount() > 0; i++) {
                    box.setAttribute("id", "box" + (i & 7));
                    box.remove();
                    body.appendChild(box);
                    box.setAttribute("id", "box");
                }
            });
            assertTrue(started.await(20, TimeUnit.SECONDS));
            try {
                for (int i = 0; i < 20; i++) {
                    assertSame(committed, v.committedFrame(), "ワーカーは塞がっていて次のフレームを確定していない");
                    assertArrayEquals(expected, draw(committed), "描いている間の DOM の変更で確定したフレームの絵が変わらない: " + i);
                }
            } finally {
                stop.countDown();
            }
            settle(v);
        } finally {
            v.close();
        }
    }
}
