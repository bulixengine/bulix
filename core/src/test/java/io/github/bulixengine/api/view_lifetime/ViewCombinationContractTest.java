package io.github.bulixengine.api.view_lifetime;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.ViewLifecycleListener;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.frame.ElementHandle;
import io.github.bulixengine.spi.element.ElementBehavior;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * 公開の契約の組み合わせ（計画書 §2.5 の BX-374 の F）: 削除・戻し・別のビューへの移動・読み込み直し・大きさの変更・受け手の失敗・終了を
 * 決めた乱数の順で混ぜ、どの順でも守る約束を確かめる。公開 API だけで書く。
 *
 * <ul>
 *   <li>振る舞いは要素の居る所にちょうど 1 つ付く（接続と切断が交互で、閉じたら全て切れている）。</li>
 *   <li>ハンドルは、その文書に居る要素だけに戻る。</li>
 *   <li>画面は、今の DOM から新しく作ったビューと画素まで同じ。</li>
 *   <li>閉じた後は何も届かず、{@code onClose} は 1 度だけ動く。</li>
 * </ul>
 */
@Timeout(120)
class ViewCombinationContractTest {

    private static final String PAGE = "<style>body{margin:0}.r{display:flex;flex-wrap:wrap}.r div{width:20px;height:20px}</style><div id=r class=r></div>";
    private static final String[] COLORS = {"red", "green", "blue", "orange", "purple"};

    /** 1 つのビューと、そこへ届いた知らせ。 */
    private static final class Side {
        final String name;
        final View view;
        final AtomicInteger released = new AtomicInteger();
        final AtomicInteger late = new AtomicInteger();
        volatile boolean closeReturned;
        double now;

        Side(String name, boolean worker, Map<Integer, List<String>> log) {
            this.name = name;
            var b = BulixEngine.html(PAGE).size(100, 60).systemFonts(false).clearColor(0xFFFFFFFF).manualTime().onError(e -> { })
                    .extension(ctx -> {
                        ctx.onClose(released::incrementAndGet);
                        ctx.behaviors().register("data-n", e -> {
                            int n = Integer.parseInt(e.getAttribute("data-n"));
                            return new ElementBehavior() {
                                @Override public void connected() { note(log, n, "+"); }
                                @Override public void disconnected() { note(log, n, "-"); }
                            };
                        });
                    }).lifecycleListener(new ViewLifecycleListener() {
                        @Override public void onFrame(double nowMs, boolean drew) {
                            if (closeReturned) late.incrementAndGet();
                        }

                        @Override public void onResized(int width, int height) {
                            if (closeReturned) late.incrementAndGet();
                        }
                    });
            if (worker) b.workerThread();
            view = b.build();
        }

        private void note(Map<Integer, List<String>> log, int n, String what) {
            synchronized (log) {
                log.computeIfAbsent(n, k -> new ArrayList<>()).add(name + what);
            }
        }

        Element root() {
            return view.window().getDocument().getElementById("r");
        }

        /** 今の文書に居るか（論理の側で見る）。 */
        boolean has(Element e) {
            boolean[] here = new boolean[1];
            view.post(w -> here[0] = w.getDocument().contains(e)).join();
            return here[0];
        }

        void frame() {
            view.frame(now += 16, true);
        }

        /** 今の DOM から新しく作ったビューと同じ画素か。 */
        void checkPixels(int[] size, String at) {
            String[] html = new String[1];
            view.post(w -> html[0] = w.getDocument().getDocumentElement().getOuterHTML()).join();
            for (int i = 0; i < 20 && (i < 2 || view.untilNextFrameMs() == 0); i++) { // 論理の側が処理し終え、待つものが無くなるまで
                frame();
                view.post(w -> { }).join();
            }
            frame();
            try (View fresh = BulixEngine.html(html[0]).size(size[0], size[1]).systemFonts(false).clearColor(0xFFFFFFFF).manualTime().build()) {
                fresh.frame(0, true);
                assertArrayEquals(fresh.pixels(), view.pixels(), name + " の画面 " + at);
            }
        }
    }

    @Test
    void anyOrderKeepsTheContracts() {
        for (int seed = 1; seed <= 12; seed++) run(seed);
    }

    private static void run(int seed) {
        Random rnd = new Random(seed);
        Map<Integer, List<String>> log = new HashMap<>();
        List<Element> pool = new ArrayList<>();
        boolean worker = seed % 2 == 0;
        Side[] sides = {new Side("A", false, log), new Side("B", worker, log)};
        int[][] sizes = {{100, 60}, {100, 60}};
        try {
            for (int step = 0; step < 60; step++) {
                int i = rnd.nextInt(2), action = rnd.nextInt(8);
                Side s = sides[i];
                Element e = pool.isEmpty() ? null : pool.get(rnd.nextInt(pool.size()));
                String at = "seed " + seed + " step " + step + " action " + action;
                switch (action) {
                    case 0, 1 -> {
                        int n = pool.size();
                        Element[] made = new Element[1];
                        s.view.post(w -> {
                            Document d = w.getDocument();
                            made[0] = d.createElement("div");
                            made[0].setAttribute("data-n", Integer.toString(n));
                            made[0].setAttribute("style", "background:" + COLORS[n % COLORS.length]);
                            d.getElementById("r").appendChild(made[0]);
                        }).join();
                        pool.add(made[0]);
                    }
                    case 2 -> { // 居るビューの側で外す
                        if (e != null) owner(sides, e).view.post(w -> e.remove()).join();
                    }
                    case 3 -> { // 別のビュー（か同じビュー）へ外さずに移す・外した要素を戻す
                        if (e != null && worker) leave(sides, e, s);
                        if (e != null) s.view.post(w -> s.root().insertBefore(e, s.root().getFirstChild())).join();
                    }
                    case 4 -> { // 仕事の途中で投げても、そこまでの変更だけが残る
                        if (e != null && worker) leave(sides, e, s);
                        assertTrue(s.view.post(w -> {
                            if (e != null) s.root().appendChild(e);
                            throw new IllegalStateException("boom");
                        }).handle((v, error) -> error != null).join(), at);
                    }
                    case 5 -> {
                        if (rnd.nextInt(3) == 0) s.view.load(PAGE);
                    }
                    case 6 -> {
                        sizes[i] = new int[] {60 + rnd.nextInt(5) * 20, 40 + rnd.nextInt(3) * 20};
                        s.view.resize(sizes[i][0], sizes[i][1]);
                    }
                    default -> s.frame();
                }
                if (step % 6 == 5) {
                    for (int k = 0; k < 2; k++) sides[k].checkPixels(sizes[k], at);
                    checkOwners(sides, pool, log, at);
                }
            }
        } finally {
            for (Side s : sides) {
                s.view.close();
                s.closeReturned = true;
                s.view.close();
            }
        }
        for (Side s : sides) {
            assertTrue(s.view.post(w -> { }).isCompletedExceptionally(), "閉じた後の仕事は失敗で終わる");
            assertFalse(s.view.frame(1e6, true));
            assertEquals(1, s.released.get(), s.name + " の onClose");
            assertEquals(0, s.late.get(), s.name + " へ閉じた後の知らせ");
        }
        log.forEach((n, events) -> {
            alternates(n, events);
            assertTrue(events.get(events.size() - 1).endsWith("-"), n + " は閉じたら切れている: " + events);
        });
    }

    /**
     * 要素 {@code e} を {@code to} へ入れる前に、居る別のビューの側で外して済むのを待つ（{@code ElementBehavior} の説明にある、ワーカー方式の
     * ビューの間の移し方）。外さずに移すと、元のビューのワーカーが同時に動いていて、移した先の接続の知らせが元の切断の知らせを追い越しうる。
     */
    private static void leave(Side[] sides, Element e, Side to) {
        Side from = owner(sides, e);
        if (from != to) from.view.post(w -> e.remove()).join();
    }

    /** 要素の居るビュー（居なければ最初のビュー）。 */
    private static Side owner(Side[] sides, Element e) {
        return sides[1].has(e) ? sides[1] : sides[0];
    }

    /** 接続と切断が交互で、切断は同じビューのもの。 */
    private static void alternates(int n, List<String> events) {
        for (int i = 0; i < events.size(); i++) {
            assertEquals(i % 2 == 0 ? "+" : "-", events.get(i).substring(1), n + ": " + events);
            if (i % 2 == 1) assertEquals(events.get(i - 1).charAt(0), events.get(i).charAt(0), n + ": " + events);
        }
    }

    private static void checkOwners(Side[] sides, List<Element> pool, Map<Integer, List<String>> log, String at) {
        for (Side s : sides) s.view.post(w -> { }).join(); // 移した先から元のビューへ頼んだ切断を済ませる
        for (int n = 0; n < pool.size(); n++) {
            Element e = pool.get(n);
            String home = "-";
            for (Side s : sides) {
                boolean here = s.has(e);
                if (here) home = s.name + "+";
                s.view.post(w -> {
                    if (here) {
                        ElementHandle h = s.view.elements().handle(e);
                        assertEquals(e, s.view.elements().resolve(h).orElseThrow(), at);
                    }
                }).join();
            }
            List<String> events;
            synchronized (log) {
                events = new ArrayList<>(log.getOrDefault(n, List.of("?-")));
            }
            alternates(n, events);
            String last = events.get(events.size() - 1);
            assertEquals(home, home.equals("-") ? last.substring(1) : last, n + " の持ち主 " + at + ": " + events);
        }
    }
}
