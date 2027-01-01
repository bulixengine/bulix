package io.github.bulixengine.demo.blocks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.HostInput;
import io.github.bulixengine.host.MouseButton;
import io.github.bulixengine.host.View;
import io.github.bulixengine.platform.window.DragData;
import io.github.bulixengine.platform.window.DragFile;
import io.github.bulixengine.platform.window.DropEffect;
import io.github.bulixengine.web.DOMRect;
import io.github.bulixengine.web.Element;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * ブロックの見本（{@link BlocksApp}）のドラッグ＆ドロップを公開の口（{@code view.input().dispatch}）だけで動かす試験。
 * ビューの中（コピー・並べ替え・置き場へ戻して消す）、OS からの文字とファイル（中身は {@code drop} で初めて読む）、
 * OS への書き出し、組んだスクリプトの実行。
 */
class BlocksDemoTest {
    private long now;

    private View open(AtomicReference<BlocksApp> app) throws IOException {
        String html = Files.readString(Path.of(BlocksApp.PAGE), StandardCharsets.UTF_8);
        View v = BulixEngine.html(html).size(BlocksApp.WIDTH, BlocksApp.HEIGHT).manualTime().build();
        v.frame(now, true);
        v.post(w -> app.set(BlocksApp.wire(w))).join();
        tick(v);
        return v;
    }

    private void tick(View v) {
        now += 16;
        v.frame(now, true);
    }

    private static Element el(View v, String selector) {
        Element e = v.window().getDocument().querySelector(selector);
        assertNotNull(e, selector);
        return e;
    }

    private static double[] center(Element e) {
        DOMRect r = e.getBoundingClientRect();
        return new double[] {r.getX() + r.getWidth() / 2, r.getY() + r.getHeight() / 2};
    }

    /** {@code from} の中ほどを押し、{@code to} まで動かして離す。 */
    private void drag(View v, Element from, double[] to) {
        double[] a = center(from);
        v.input().dispatch(HostInput.pointerMove(a[0], a[1]));
        v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
        v.input().dispatch(HostInput.pointerMove(a[0] + 10, a[1] + 10));
        tick(v);
        v.input().dispatch(HostInput.pointerMove(to[0], to[1]));
        tick(v);
        v.input().dispatch(HostInput.pointerMove(to[0] + 1, to[1]));
        v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
        tick(v);
    }

    private static String palette(String op, int arg) {
        return "#palette .block[data-op='" + op + "'][data-arg='" + arg + "']";
    }

    /** スクリプトの欄の下の空いた所（最後へ足す）。 */
    private static double[] scriptEnd(View v) {
        DOMRect r = el(v, "#script").getBoundingClientRect();
        return new double[] {r.getX() + r.getWidth() / 2, r.getY() + r.getHeight() - 12};
    }

    private static String text(BlocksApp app) {
        return Program.format(app.editor().commands());
    }

    @Test
    void blocksAreCopiedReorderedAndDeletedByDragging() throws IOException {
        AtomicReference<BlocksApp> app = new AtomicReference<>();
        try (View v = open(app)) {
            drag(v, el(v, palette("move", 60)), scriptEnd(v));
            drag(v, el(v, palette("right", 90)), scriptEnd(v));
            assertEquals("move 60\nright 90\n", text(app.get()));

            drag(v, el(v, palette("repeat", 4)), center(el(v, "#s1"))); // 最初のブロックの上へ落とすとその前
            drag(v, el(v, palette("end", 0)), scriptEnd(v));
            assertEquals("repeat 4\nmove 60\nright 90\nend\n", text(app.get()));
            assertEquals(9, el(v, "#palette").querySelectorAll(".block").getLength(), "置き場のブロックはコピーなので減らない");
            assertEquals("20px", el(v, "#s1").getStyle().getPropertyValue("margin-left"), "くりかえしの中を字下げする");

            drag(v, el(v, "#s2"), center(el(v, "#s1"))); // 並べ替え（移動）
            assertEquals("repeat 4\nright 90\nmove 60\nend\n", text(app.get()));
            assertEquals("「右へ 90° まわる」を動かした", el(v, "#log").getTextContent());

            drag(v, el(v, "#s2"), center(el(v, "#palette"))); // 置き場へ戻すと消す
            assertEquals("repeat 4\nmove 60\nend\n", text(app.get()));
            assertEquals("「右へ 90° まわる」を消した", el(v, "#log").getTextContent());

            drag(v, el(v, palette("pen", 0)), scriptEnd(v)); // 消した後も置ける
            assertEquals("repeat 4\nmove 60\nend\npen\n", text(app.get()));
        }
    }

    @Test
    void textAndFilesFromOutsideAreReadOnlyOnDrop() throws IOException {
        AtomicReference<BlocksApp> app = new AtomicReference<>();
        try (View v = open(app)) {
            byte[] square = Files.readAllBytes(Path.of("core-demo/src/main/resources/blocks/square.txt"));
            AtomicInteger reads = new AtomicInteger();
            DragData file = DragData.builder()
                    .file(DragFile.of("square.txt", () -> {
                        reads.incrementAndGet();
                        return new java.io.ByteArrayInputStream(square);
                    }).mimeType("text/plain"))
                    .build();
            double[] at = center(el(v, "#script"));
            v.input().dispatch(HostInput.dragEnter(at[0], at[1], 0, file)).toCompletableFuture().join();
            v.input().dispatch(HostInput.dragOver(at[0], at[1] + 4, 0, file)).toCompletableFuture().join();
            assertEquals(DropEffect.COPY, v.input().dropOutcome(), "スクリプトの欄はファイルを受ける");
            assertEquals(0, reads.get(), "落とす前に中身を読まない");
            v.input().dispatch(HostInput.dragDrop(at[0], at[1] + 4, 0, file)).toCompletableFuture().join();
            tick(v);
            assertEquals(1, reads.get());
            assertEquals("repeat 4\nmove 60\nright 90\nend\n", text(app.get()));
            assertEquals("ファイル square.txt（" + square.length + " B） から 4 個のブロックを読み込んだ", el(v, "#log").getTextContent());

            DragData words = DragData.ofText("pen\nmove 30\nfly 9\n");
            double[] end = scriptEnd(v);
            v.input().dispatch(HostInput.dragEnter(end[0], end[1], 0, words)).toCompletableFuture().join();
            v.input().dispatch(HostInput.dragOver(end[0], end[1], 0, words)).toCompletableFuture().join();
            v.input().dispatch(HostInput.dragDrop(end[0], end[1], 0, words)).toCompletableFuture().join();
            tick(v);
            assertEquals("repeat 4\nmove 60\nright 90\nend\npen\nmove 30\n", text(app.get()));
            assertEquals("外から落とした文字 から 2 個のブロックを読み込んだ（読めない行 1）", el(v, "#log").getTextContent());
        }
    }

    @Test
    void theScriptGoesOutAsTextAndTheResultComesBack() throws IOException {
        AtomicReference<BlocksApp> app = new AtomicReference<>();
        try (View v = open(app)) {
            drag(v, el(v, palette("move", 30)), scriptEnd(v));
            drag(v, el(v, palette("left", 90)), scriptEnd(v));
            AtomicReference<DragData> out = new AtomicReference<>();
            v.input().setExternalDragHandler(d -> {
                out.set(d);
                return true;
            });
            double[] a = center(el(v, "#export"));
            v.input().dispatch(HostInput.pointerMove(a[0], a[1]));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
            v.input().dispatch(HostInput.pointerMove(a[0] + 20, a[1] - 20));
            v.input().dispatch(HostInput.pointerLeave()); // 窓の外へ
            assertNotNull(out.get(), "窓の外へ出たらホストへ渡す");
            assertEquals("move 30\nleft 90\n", out.get().readString("text/plain"));
            v.input().dispatch(HostInput.dragComplete(DropEffect.COPY)).toCompletableFuture().join();
            tick(v);
            assertEquals("2 個の命令を文字で外へ渡した（copy）", el(v, "#log").getTextContent());
        }
    }

    @Test
    void runningASquareDrawsFourLinesAndComesHome() throws IOException {
        AtomicReference<BlocksApp> app = new AtomicReference<>();
        try (View v = open(app)) {
            DragData square = DragData.ofText(Files.readString(Path.of("core-demo/src/main/resources/blocks/square.txt")));
            double[] at = center(el(v, "#script"));
            v.input().dispatch(HostInput.dragEnter(at[0], at[1], 0, square)).toCompletableFuture().join();
            v.input().dispatch(HostInput.dragOver(at[0], at[1], 0, square)).toCompletableFuture().join();
            v.input().dispatch(HostInput.dragDrop(at[0], at[1], 0, square)).toCompletableFuture().join();
            tick(v);

            double[] run = center(el(v, "#run"));
            v.input().dispatch(HostInput.pointerMove(run[0], run[1]));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
            tick(v);
            assertTrue(el(v, "#run").hasAttribute("disabled"), "動いている間は押せない");
            for (int i = 0; i < 80; i++) tick(v); // 8 手 × 120 ms と終わりの 1 手
            Turtle t = app.get().turtle();
            assertEquals(4, t.segments());
            assertEquals(Turtle.SIZE / 2.0, t.x(), 1e-6);
            assertEquals(Turtle.SIZE / 2.0, t.y(), 1e-6);
            assertEquals(0, t.heading(), 1e-6);
            assertEquals("8 手を動かした（線 4 本）", el(v, "#log").getTextContent());
            assertTrue(!el(v, "#run").hasAttribute("disabled"));

            drag(v, el(v, palette("pen", 0)), scriptEnd(v)); // 動かした後もブロックを置ける
            assertEquals("repeat 4\nmove 60\nright 90\nend\npen\n", text(app.get()));
        }
    }

    @Test
    void programTextRoundTripsAndNestedRepeatsExpand() {
        Program.Parsed p = Program.parse("# c\nrepeat 2\n  repeat 3\n  move 10\n  end\nright 90\nend\nbogus\nmove x\n");
        assertEquals(2, p.skipped());
        assertEquals("repeat 2\nrepeat 3\nmove 10\nend\nright 90\nend\n", Program.format(p.commands()));
        assertEquals(List.of(2, 2, 2, 4, 2, 2, 2, 4), Program.expand(p.commands()));
        assertEquals(Program.MAX_STEPS, Program.expand(Program.parse("repeat 99999\nmove 1\nend").commands()).size());
    }
}
