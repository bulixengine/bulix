package io.github.bulixengine.core.l5_host.user_input.text_editing.focus_and_clipboard;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.test_support.page_samples.TestItem;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.test_support.FontEnvironment;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.platform.window.KeyCodes;
import io.github.bulixengine.test_support.FontEnvironment;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.CRC32;
import org.junit.jupiter.api.Test;

/**
 * {@code contenteditable} のキャレット位置・点滅・選択・IME 未確定表示の画素ゴールデン（BX-361E）。
 *
 * <p>{@code GoldenFrameTest} と同じく、OS 非依存の項目要約ハッシュ（{@code golden/contenteditable-caret.txt}）と
 * OS ごとの画素ハッシュ（{@code golden/contenteditable-caret-pixels-<os>.txt}。{@link FontEnvironment} の指紋付き）を照合する。
 * 意図した変更のときだけ {@code -Dgolden.update=true} で更新する。</p>
 */
class ContentEditableCaretGoldenTest {
    private static final int W = 320, H = 120;
    private static final String ITEMS_RESOURCE = "/golden/contenteditable-caret.txt";

    private static long pixelsHash(int[] px) {
        CRC32 c = new CRC32();
        byte[] b = new byte[4];
        for (int p : px) {
            b[0] = (byte) p;
            b[1] = (byte) (p >> 8);
            b[2] = (byte) (p >> 16);
            b[3] = (byte) (p >> 24);
            c.update(b);
        }
        return c.getValue();
    }

    private static long itemsHash(List<TestItem> items) {
        CRC32 c = new CRC32();
        StringBuilder sb = new StringBuilder();
        for (TestItem it : items) {
            sb.setLength(0);
            sb.append(it.id()).append('|').append(it.type()).append('|')
                    .append(it.x()).append(',').append(it.y()).append(',').append(it.width()).append(',').append(it.height()).append('|')
                    .append(it.color()).append(',').append(it.bgColor()).append('|').append(it.text()).append('\n');
            c.update(sb.toString().getBytes(StandardCharsets.UTF_8));
        }
        return c.getValue();
    }

    private static String osKey() {
        String os = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
        return os.contains("win") ? "windows" : os.contains("mac") ? "mac" : "linux";
    }

    private static void record(Map<String, String> out, String name, StandaloneHost v, SoftwareRenderBackend sw, long now) {
        v.frame(now, sw, true);
        List<TestItem> items = TestItems.of(v.ui());
        out.put(name, Long.toHexString(pixelsHash(sw.pixmap().pixels())) + " "
                + Long.toHexString(itemsHash(items)) + " " + items.size());
    }

    static Map<String, String> run() {
        Map<String, String> out = new LinkedHashMap<>();

        // 1. 空の編集の根: 点灯と 530ms 後の消灯
        try (StandaloneHost v = new StandaloneHost(
                "<html><body style='margin:0;background:#fff'><div id='ed' contenteditable='true' "
                        + "style='margin:8px;padding:4px;font:16px sans-serif;border:1px solid #999;min-height:24px'></div></body></html>",
                W, H, FontResolver.FALLBACK);
             SoftwareRenderBackend sw = new SoftwareRenderBackend(W, H, 1f)) {
            Clock.Manual clock = new Clock.Manual();
            v.clock(clock);
            v.frame(0, sw, true);
            HtmlNode ed = v.root().getNodeById("ed");
            v.input().focus().focus(ed, false);
            record(out, "empty/blink_on", v, sw, 16);
            int[] onPx = sw.pixmap().pixels().clone();

            clock.advanceMillis(CaretBlink.PERIOD_MS);
            record(out, "empty/blink_off", v, sw, 16 + CaretBlink.PERIOD_MS);
            int[] offPx = sw.pixmap().pixels().clone();
            assertNotEquals(pixelsHash(onPx), pixelsHash(offPx), "530ms 後にキャレットが消灯して画素が変わる");
        }

        // 2. 文字の途中・改行後・複数ノード選択・IME 未確定
        try (StandaloneHost v = new StandaloneHost(
                "<html><body style='margin:0;background:#fff'><div id='ed' contenteditable='true' "
                        + "style='margin:8px;padding:4px;font:16px sans-serif;border:1px solid #999'>hello world</div></body></html>",
                W, H, FontResolver.FALLBACK);
             SoftwareRenderBackend sw = new SoftwareRenderBackend(W, H, 1f)) {
            Clock.Manual clock = new Clock.Manual();
            v.clock(clock);
            v.frame(0, sw, true);
            HtmlNode ed = v.root().getNodeById("ed");
            HtmlDocument doc = (HtmlDocument) v.document();
            v.input().focus().focus(ed, false);
            doc.getSelection().collapse(ed.getFirstChild(), 5);
            record(out, "text/caret_mid", v, sw, 16);

            v.keyDown(KeyCodes.ENTER, 0);
            v.keyUp(KeyCodes.ENTER, 0);
            record(out, "text/after_enter", v, sw, 32);

            v.compositionStart();
            v.compositionUpdate("日本", 2);
            record(out, "text/ime_preedit", v, sw, 48);
            v.compositionEnd("日本");
        }

        try (StandaloneHost v = new StandaloneHost(
                "<html><body style='margin:0;background:#fff'><div id='ed' contenteditable='true' "
                        + "style='margin:8px;padding:4px;font:16px sans-serif;border:1px solid #999'><b>foo</b><i>bar</i></div></body></html>",
                W, H, FontResolver.FALLBACK);
             SoftwareRenderBackend sw = new SoftwareRenderBackend(W, H, 1f)) {
            Clock.Manual clock = new Clock.Manual();
            v.clock(clock);
            v.frame(0, sw, true);
            HtmlNode ed = v.root().getNodeById("ed");
            HtmlDocument doc = (HtmlDocument) v.document();
            v.input().focus().focus(ed, false);
            doc.getSelection().setBaseAndExtent(
                    ed.children().get(0).children().get(0), 1,
                    ed.children().get(1).children().get(0), 2);
            record(out, "selection/across_nodes", v, sw, 16);
        }

        return out;
    }

    private static Map<String, String> read(String resource) throws IOException {
        Map<String, String> m = new LinkedHashMap<>();
        try (InputStream in = ContentEditableCaretGoldenTest.class.getResourceAsStream(resource)) {
            if (in == null) return null;
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
                if (line.isBlank() || line.startsWith("#")) continue;
                int sp = line.indexOf('\t');
                m.put(line.substring(0, sp), line.substring(sp + 1).trim());
            }
        }
        return m;
    }

    private static void write(Path file, Map<String, String> m, String header) throws IOException {
        List<String> lines = new ArrayList<>();
        if (header != null) lines.add(header);
        m.forEach((k, v) -> lines.add(k + "\t" + v));
        Files.createDirectories(file.getParent());
        Files.writeString(file, String.join("\n", lines) + "\n", StandardCharsets.UTF_8);
    }

    @Test
    void runIsDeterministic() {
        Map<String, String> a = run(), b = run();
        assertEquals(a, b, "同じ入力で 2 回描いて同じハッシュになる");
    }

    @Test
    void caretFramesMatchGolden() throws IOException {
        Map<String, String> now = run();
        Map<String, String> items = new LinkedHashMap<>(), pixels = new LinkedHashMap<>();
        for (var e : now.entrySet()) {
            String[] f = e.getValue().split(" ");
            pixels.put(e.getKey(), f[0]);
            items.put(e.getKey(), f[1] + " " + f[2]);
        }
        String pixelsResource = "/golden/contenteditable-caret-pixels-" + osKey() + ".txt";
        if (Boolean.getBoolean("golden.update")) {
            write(Path.of("core/src/test/resources/golden/contenteditable-caret.txt"), items, null);
            write(Path.of("core/src/test/resources/golden/contenteditable-caret-pixels-" + osKey() + ".txt"), pixels,
                    FontEnvironment.HEADER + FontEnvironment.fingerprint());
            return;
        }
        Map<String, String> goldenItems = read(ITEMS_RESOURCE);
        assertNotNull(goldenItems, "ゴールデンが無い。-Dgolden.update=true で記録する");
        List<String> bad = new ArrayList<>();
        for (var e : items.entrySet()) {
            if (!e.getValue().equals(goldenItems.get(e.getKey()))) {
                bad.add("items " + e.getKey() + " now=" + e.getValue() + " golden=" + goldenItems.get(e.getKey()));
            }
        }
        Map<String, String> goldenPixels = read(pixelsResource);
        String pixelsText;
        try (InputStream in = ContentEditableCaretGoldenTest.class.getResourceAsStream(pixelsResource)) {
            pixelsText = in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        if (goldenPixels != null && FontEnvironment.pixelsComparable(pixelsText, "ContentEditableCaretGoldenTest")) {
            for (var e : pixels.entrySet()) {
                if (!e.getValue().equals(goldenPixels.get(e.getKey()))) {
                    bad.add("pixels " + e.getKey() + " now=" + e.getValue() + " golden=" + goldenPixels.get(e.getKey()));
                }
            }
        }
        assertTrue(bad.isEmpty(), "ゴールデンと違う: " + bad);
    }
}
