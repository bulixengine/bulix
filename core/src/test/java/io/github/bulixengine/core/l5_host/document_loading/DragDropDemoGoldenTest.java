package io.github.bulixengine.core.l5_host.document_loading;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.test_support.FontEnvironment;
import io.github.bulixengine.demo.dnd.DragDropApp;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.HostInput;
import io.github.bulixengine.host.MouseButton;
import io.github.bulixengine.host.View;
import io.github.bulixengine.test_support.FontEnvironment;
import io.github.bulixengine.testing.InputScript;
import io.github.bulixengine.web.DOMRect;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.Node;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.CRC32;
import org.junit.jupiter.api.Test;

/**
 * {@link DragDropApp}（並べ替えリスト＋ファイル置き場）を {@link InputScript} で操作した DOM と画素ゴールデン（BX-361F）。
 */
class DragDropDemoGoldenTest {
    private static final String ITEMS_RESOURCE = "/golden/dnd-demo.txt";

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

    private static String osKey() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        return os.contains("win") ? "windows" : os.contains("mac") ? "mac" : "linux";
    }

    private static double[] center(View v, String id) {
        Element e = v.window().getDocument().getElementById(id);
        DOMRect r = e.getBoundingClientRect();
        return new double[]{r.getX() + r.getWidth() / 2.0, r.getY() + r.getHeight() / 2.0};
    }

    private static List<String> order(Document doc) {
        List<String> out = new ArrayList<>();
        for (Node n : doc.getElementById("list").querySelectorAll(".item")) {
            out.add(((Element) n).getId());
        }
        return out;
    }

    private static void savePng(View v, String name) throws IOException {
        if (!Boolean.getBoolean("golden.update")) return;
        Path dir = Path.of("core/build/dnd-golden");
        Files.createDirectories(dir);
        v.writePng(dir.resolve(name + ".png"));
    }

    private static void step(InputScript script, View v) {
        for (InputScript.Step s : script.steps()) {
            s.action().accept(v);
        }
    }

    static Map<String, String> run() throws IOException {
        String html = Files.readString(Path.of(DragDropApp.PAGE), StandardCharsets.UTF_8);
        Map<String, String> out = new LinkedHashMap<>();

        try (View v = BulixEngine.html(html)
                .size(DragDropApp.WIDTH, DragDropApp.HEIGHT)
                .clearColor(0xFFFFFFFF)
                .manualTime()
                .build()) {
            v.frame(0, true);
            v.post(DragDropApp::wire).join();
            v.frame(16, true);

            assertEquals(List.of("item-a", "item-b", "item-c", "item-d"), order(v.window().getDocument()));
            out.put("01_initial", Long.toHexString(pixelsHash(v.pixels())));
            savePng(v, "01_initial");

            double[] cFrom = center(v, "item-c");
            double[] aTo = center(v, "item-a");
            double[] fFrom = center(v, "sample-file");
            double[] zTo = center(v, "drop-zone");

            // 1. 並べ替えリスト: item-c を item-a の上へドラッグ中（像＋.drag-over）
            InputScript reorderMove = InputScript.empty()
                    .then(32, "move-c", s -> s.input().dispatch(HostInput.pointerMove(cFrom[0], cFrom[1])))
                    .then(32, "press-c", s -> s.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true)))
                    .then(32, "drag-to-a", s -> s.input().dispatch(HostInput.pointerMove(aTo[0] + 18, aTo[1] + 6)));
            step(reorderMove, v);
            v.frame(32, true);
            out.put("02_reorder_dragging", Long.toHexString(pixelsHash(v.pixels())));
            savePng(v, "02_reorder_dragging");

            // ドロップして並べ替え完了
            InputScript reorderDrop = InputScript.empty()
                    .then(48, "drop-a", s -> s.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false)));
            step(reorderDrop, v);
            v.frame(48, true);
            assertEquals(List.of("item-c", "item-a", "item-b", "item-d"), order(v.window().getDocument()));
            out.put("03_reorder_done", Long.toHexString(pixelsHash(v.pixels())));
            savePng(v, "03_reorder_done");

            // 2. ファイル置き場: sample-file を drop-zone へドラッグ中
            InputScript fileMove = InputScript.empty()
                    .then(64, "move-file", s -> s.input().dispatch(HostInput.pointerMove(fFrom[0], fFrom[1])))
                    .then(64, "press-file", s -> s.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true)))
                    .then(64, "drag-to-zone", s -> s.input().dispatch(HostInput.pointerMove(zTo[0], zTo[1])));
            step(fileMove, v);
            v.frame(64, true);
            out.put("04_file_dragging", Long.toHexString(pixelsHash(v.pixels())));
            savePng(v, "04_file_dragging");

            // ドロップしてファイル一覧へ反映
            InputScript fileDrop = InputScript.empty()
                    .then(80, "drop-zone", s -> s.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false)));
            step(fileDrop, v);
            v.frame(80, true);
            String text = v.window().getDocument().getElementById("dropped-files").getTextContent();
            assertEquals("report.txt (12 B, text/plain)", text);
            out.put("05_file_dropped", Long.toHexString(pixelsHash(v.pixels())));
            savePng(v, "05_file_dropped");
        }
        return out;
    }

    private static Map<String, String> read(String resource) throws IOException {
        Map<String, String> m = new LinkedHashMap<>();
        try (InputStream in = DragDropDemoGoldenTest.class.getResourceAsStream(resource)) {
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
    void demoMatchesDomAndGolden() throws IOException {
        Map<String, String> now = run();
        String pixelsResource = "/golden/dnd-demo-pixels-" + osKey() + ".txt";
        if (Boolean.getBoolean("golden.update")) {
            write(Path.of("core/src/test/resources/golden/dnd-demo.txt"),
                    Map.of("reorder", "item-c,item-a,item-b,item-d", "dropped", "report.txt (12 B, text/plain)"), null);
            write(Path.of("core/src/test/resources/golden/dnd-demo-pixels-" + osKey() + ".txt"), now,
                    FontEnvironment.HEADER + FontEnvironment.fingerprint());
            return;
        }
        Map<String, String> goldenDom = read(ITEMS_RESOURCE);
        assertNotNull(goldenDom, "ゴールデンが無い。-Dgolden.update=true で記録する");
        assertEquals("item-c,item-a,item-b,item-d", goldenDom.get("reorder"));
        assertEquals("report.txt (12 B, text/plain)", goldenDom.get("dropped"));

        Map<String, String> goldenPixels = read(pixelsResource);
        String pixelsText;
        try (InputStream in = DragDropDemoGoldenTest.class.getResourceAsStream(pixelsResource)) {
            pixelsText = in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        List<String> bad = new ArrayList<>();
        if (goldenPixels != null && FontEnvironment.pixelsComparable(pixelsText, "DragDropDemoGoldenTest")) {
            for (var e : now.entrySet()) {
                if (!e.getValue().equals(goldenPixels.get(e.getKey()))) {
                    bad.add("pixels " + e.getKey() + " now=" + e.getValue() + " golden=" + goldenPixels.get(e.getKey()));
                }
            }
        }
        assertTrue(bad.isEmpty(), "ゴールデンと違う: " + bad);
    }
}
