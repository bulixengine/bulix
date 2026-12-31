package io.github.bulixengine.demo.showcase;

import io.github.bulixengine.web.MouseEvent;
import io.github.bulixengine.web.DOMRect;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.IntersectionObserver;
import io.github.bulixengine.core.l5_host.live_view.loop_and_timers.UiTimers;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static io.github.bulixengine.demo.Dom.all;
import static io.github.bulixengine.ui.UI.className;
import static io.github.bulixengine.ui.UI.div;
import static io.github.bulixengine.ui.UI.fragment;
import static io.github.bulixengine.ui.UI.render;

/**
 * Showcase の 1 000 個の升（50 × 20 の要素）: なぞると光の跡が残り、クリックで升が生まれて波紋が広がり、ライフゲームが世代を進める。
 * ポインタは升ごとに聞かず、盤の {@code mousemove} 1 つから升を割り出す。ライフゲームは盤が画面に見える間だけ進み
 * （{@link IntersectionObserver}）、世代ごとに状態の変わった升だけクラスを付け替える。
 */
final class ShowcasePixels {
    static final int COLS = 50, ROWS = 20;
    /** 升の大きさと隙間の和（CSS の .px の 19 px と #grid の gap の 2 px）。 */
    private static final int PITCH = 21;
    private static final long LIFE_MS = 120, RING_MS = 38;

    private final Document doc;
    private final UiTimers timers;
    private final ShowcaseLog log;
    private final Random rnd;
    private final Element grid;
    private final List<Element> cells;
    private boolean[] alive = new boolean[COLS * ROWS];
    private int generation, lastHot = -1, lifeTimer = -1;
    /** 利用者が止めていないか（止めていなければ、盤が見える間は進む）。 */
    private boolean wanted = true;
    private boolean visible;

    private ShowcasePixels(Document doc, UiTimers timers, ShowcaseLog log, Random rnd) {
        this.doc = doc;
        this.timers = timers;
        this.log = log;
        this.rnd = rnd;
        this.grid = doc.getElementById("grid");
        render(fragment(java.util.stream.IntStream.range(0, COLS * ROWS).mapToObj(i -> div(className("px"))).toList()), grid);
        this.cells = all(grid, ".px");
    }

    static void wire(Document doc, UiTimers timers, ShowcaseLog log, Random rnd) {
        new ShowcasePixels(doc, timers, log, rnd).wire();
    }

    private void wire() {
        grid.addEventListener("mousemove", e -> {
            if (e instanceof MouseEvent m) paint(cellAt(m.getClientX(), m.getClientY()));
        });
        grid.addEventListener("click", e -> {
            if (!(e instanceof MouseEvent m)) return;
            int i = cellAt(m.getClientX(), m.getClientY());
            if (i < 0) return;
            set(i, !alive[i]);
            ripple(i);
            counts();
        });
        doc.getElementById("lifeToggle").addEventListener("click", e -> {
            wanted = !wanted;
            log.add("life", wanted ? "running" : "paused");
            schedule();
        });
        doc.getElementById("lifeStep").addEventListener("click", e -> step());
        doc.getElementById("lifeRandom").addEventListener("click", e -> randomize());
        doc.getElementById("lifeGlider").addEventListener("click", e -> gliders());
        doc.getElementById("lifeClear").addEventListener("click", e -> {
            for (int i = 0; i < alive.length; i++) set(i, false);
            generation = 0;
            counts();
        });
        doc.getDefaultView().newIntersectionObserver((entries, observer) -> {
            for (var en : entries) visible = en.isIntersecting();
            schedule();
        }).observe(grid);
        randomize();
    }

    /** 進むべきなら世代のタイマーを回し、そうでなければ止める。 */
    private void schedule() {
        boolean run = wanted && visible;
        if (run && lifeTimer < 0) lifeTimer = timers.setInterval(this::step, LIFE_MS);
        if (!run && lifeTimer >= 0) {
            timers.clearInterval(lifeTimer);
            lifeTimer = -1;
        }
        Element toggle = doc.getElementById("lifeToggle");
        toggle.setTextContent(wanted ? "❚❚ Pause" : "▶ Life");
        toggle.getClassList().toggle("on", wanted);
    }

    /** ライフゲームを 1 世代進め（端はつながる）、変わった升だけ付け替える。 */
    private void step() {
        boolean[] next = new boolean[alive.length];
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                int n = 0;
                for (int dr = -1; dr <= 1; dr++) {
                    for (int dc = -1; dc <= 1; dc++) {
                        if ((dr != 0 || dc != 0) && alive[((r + dr + ROWS) % ROWS) * COLS + (c + dc + COLS) % COLS]) n++;
                    }
                }
                int i = r * COLS + c;
                next[i] = n == 3 || (n == 2 && alive[i]);
            }
        }
        for (int i = 0; i < next.length; i++) {
            if (next[i] != alive[i]) cells.get(i).getClassList().toggle("alive", next[i]);
        }
        alive = next;
        generation++;
        counts();
    }

    private void randomize() {
        for (int i = 0; i < alive.length; i++) set(i, rnd.nextInt(100) < 26);
        generation = 0;
        counts();
    }

    /** 盤を空けて、グライダーを 6 つ置く。 */
    private void gliders() {
        for (int i = 0; i < alive.length; i++) set(i, false);
        int[][] glider = {{0, 1}, {1, 2}, {2, 0}, {2, 1}, {2, 2}};
        for (int g = 0; g < 6; g++) {
            int r0 = 2 + (g % 2) * 9, c0 = 3 + g * 8;
            for (int[] p : glider) set((r0 + p[0]) * COLS + c0 + p[1], true);
        }
        generation = 0;
        counts();
        log.add("life", "6 gliders launched");
    }

    private void set(int i, boolean on) {
        if (alive[i] == on) return;
        alive[i] = on;
        cells.get(i).getClassList().toggle("alive", on);
    }

    private void counts() {
        int n = 0;
        for (boolean a : alive) if (a) n++;
        doc.getElementById("gen").setTextContent(String.valueOf(generation));
        doc.getElementById("alive").setTextContent(String.valueOf(n));
    }

    /** ポインタの下の升を光らせ、すぐ外して CSS の transition で消えていく跡にする。 */
    private void paint(int i) {
        if (i < 0 || i == lastHot) return;
        lastHot = i;
        Element cell = cells.get(i);
        cell.getClassList().add("hot");
        timers.setTimeout(() -> cell.getClassList().remove("hot"), 70);
    }

    /** 升 {@code center} から、距離の環ごとに少しずつ遅らせて光らせる。 */
    private void ripple(int center) {
        int cr = center / COLS, cc = center % COLS;
        List<List<Element>> rings = new ArrayList<>();
        for (int i = 0; i < cells.size(); i++) {
            int d = (int) Math.round(Math.hypot(i / COLS - cr, i % COLS - cc));
            while (rings.size() <= d) rings.add(new ArrayList<>());
            rings.get(d).add(cells.get(i));
        }
        for (int d = 0; d < rings.size(); d++) {
            List<Element> ring = rings.get(d);
            timers.setTimeout(() -> ring.forEach(c -> c.getClassList().add("ring")), d * RING_MS);
            timers.setTimeout(() -> ring.forEach(c -> c.getClassList().remove("ring")), d * RING_MS + 160);
        }
        log.add("ripple", "from cell " + cc + "," + cr);
    }

    /** ビューポートの座標の下の升の番号（盤の外は -1）。 */
    private int cellAt(double x, double y) {
        DOMRect r = grid.getBoundingClientRect();
        int c = (int) Math.floor((x - r.getLeft()) / PITCH), row = (int) Math.floor((y - r.getTop()) / PITCH);
        return c < 0 || c >= COLS || row < 0 || row >= ROWS ? -1 : row * COLS + c;
    }
}
