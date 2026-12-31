package io.github.bulixengine.wpt;

import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.TestBoxes;
import io.github.bulixengine.core.l2_document.box_tree.box_types.ViewImages;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHit;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHitTest;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.font.WebFonts;

import java.io.FileOutputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.CRC32;

/**
 * WPT の頁を 1 枚ずつ描き、{@code 頁 \t 画素 \t 配置 \t 当たり判定} の要約を 1 行ずつ書く。{@code WptPageDiff} が版ごとにコンパイルして呼ぶ
 * （単独では使わない）。引数: WPT の木、頁の一覧、出力。出力があれば続きから書く。
 *
 * <p>エンジンの内部と試験の部品を直に呼ぶので、版によってはコンパイルできない。前の版の木に同じファイルがあれば、前の版の側はそれを使う。
 * 出力の形（4 列）を変えるときは、前の版の出力と比べられなくなる。</p>
 */
public final class PageDump {
    private static final int W = 800, H = 600;
    /** 1 頁がこれより長く掛かれば HANG と書いて終わる（呼び手が続きから始め直す）。 */
    private static final long LIMIT_NANOS = 25_000_000_000L;
    static final int HUNG = 3;

    private static volatile String current;
    private static volatile long started;

    public static void main(String[] args) throws Exception {
        List<String> pages = Files.readAllLines(Path.of(args[1]));
        Path out = Path.of(args[2]);
        int done = Files.exists(out) ? Files.readAllLines(out).size() : 0;
        PrintStream w = new PrintStream(new FileOutputStream(out.toFile(), true), true, StandardCharsets.UTF_8);
        System.setOut(new PrintStream(OutputStream.nullOutputStream()));
        System.setErr(new PrintStream(OutputStream.nullOutputStream()));
        watch(w);
        WptTierRun.Resources res = new WptTierRun.Resources(Path.of(args[0]));
        for (int i = done; i < pages.size(); i++) {
            String page = pages.get(i), line;
            started = System.nanoTime();
            current = page;
            try {
                line = page + "\t" + dump(res, page);
            } catch (Throwable t) {
                line = page + "\tERR " + t.getClass().getSimpleName() + "\t-\t-";
            }
            current = null;
            w.println(line);
        }
        w.close();
        Runtime.getRuntime().halt(0);
    }

    private static void watch(PrintStream w) {
        Thread t = new Thread(() -> {
            while (true) {
                try {
                    Thread.sleep(500);
                } catch (InterruptedException e) {
                    return;
                }
                String page = current;
                if (page != null && System.nanoTime() - started > LIMIT_NANOS) {
                    w.println(page + "\tHANG\t-\t-");
                    Runtime.getRuntime().halt(HUNG);
                }
            }
        });
        t.setDaemon(true);
        t.start();
    }

    private static String dump(WptTierRun.Resources res, String rel) throws Exception {
        WebFonts.shared().clear();
        var doc = DocumentLoader.parseDocument(WptTreeDocument.load(res.root, rel), "", W, H);
        InteractionState state = new InteractionState();
        if (doc.root instanceof HtmlDocument hd) hd.setInteractionState(state);
        var images = res.images;
        SoftwareRenderBackend backend = new SoftwareRenderBackend(W, H, 1f).fonts(res.fonts).clearColor(0xFFFFFFFF);
        backend.images(images);
        FrameRender.Frame frame = FrameRender.document(doc, W, H, Map.of(), new ScrollState(), res.fonts, state,
                ViewImages.of(images::intrinsicSize, images::svg, src -> {
                    var img = images.load(src, 0, 0);
                    return img == null ? null : img.pixmap();
                }), true);
        backend.render(frame.renderFrameAt(0));
        return pixels(backend.pixmap()) + "\t" + boxes(frame) + "\t" + hits(frame);
    }

    private static String pixels(Pixmap p) {
        CRC32 c = new CRC32();
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                int v = p.get(x, y);
                c.update(v);
                c.update(v >>> 8);
                c.update(v >>> 16);
                c.update(v >>> 24);
            }
        }
        return Long.toHexString(c.getValue());
    }

    private static String boxes(FrameRender.Frame frame) {
        StringBuilder sb = new StringBuilder();
        TestBoxes.Box root = TestBoxes.root(frame);
        if (root != null) box(root, sb);
        return crc(sb);
    }

    private static void box(TestBoxes.Box b, StringBuilder sb) {
        sb.append(b.key).append(' ').append(b.x()).append(' ').append(b.y()).append(' ').append(b.w()).append(' ').append(b.h())
                .append(' ').append(b.bT()).append(',').append(b.bR()).append(',').append(b.bB()).append(',').append(b.bL())
                .append(' ').append(b.pT()).append(',').append(b.pR()).append(',').append(b.pB()).append(',').append(b.pL())
                .append(' ').append(b.scrollWidth()).append(' ').append(b.scrollHeight()).append(' ').append(b.displayNone()).append('\n');
        for (TestBoxes.Box k : b.paintChildren()) box(k, sb);
    }

    /** 格子の点ごとに、当たった要素と、その中の位置。 */
    private static String hits(FrameRender.Frame frame) {
        StringBuilder sb = new StringBuilder();
        if (frame.scene() != null) {
            var ctx = SceneHitTest.Context.of(frame.properties());
            for (int y = 7; y < H; y += 23) {
                for (int x = 5; x < W; x += 29) {
                    SceneHit hit = SceneHitTest.hitTest(frame.scene(), ctx, x, y);
                    if (hit == null) sb.append('-');
                    else sb.append(hit.baseId()).append('@').append(Math.round(hit.localX() * 16)).append(',')
                            .append(Math.round(hit.localY() * 16)).append(hit.isScrollbar() ? "s" : "");
                    sb.append(SceneHitTest.isPointerOverUi(frame.scene(), ctx, x, y) ? "o " : " ");
                }
            }
        }
        return crc(sb);
    }

    private static String crc(StringBuilder sb) {
        CRC32 c = new CRC32();
        c.update(sb.toString().getBytes(StandardCharsets.UTF_8));
        return Long.toHexString(c.getValue());
    }
}
