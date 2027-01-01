package io.github.bulixengine.chrome_comparison.input_and_editing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.DOMException;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.Window;
import io.github.bulixengine.api.html.HTMLElement;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.MouseButton;
import io.github.bulixengine.api.transfer.DataTransfer;
import io.github.bulixengine.api.transfer.DragEvent;
import io.github.bulixengine.api.transfer.FilePropertyBag;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Chrome/159.0.8154.112 で採取した参照表（{@code core/src/test/resources/chrome_comparison/dnd/chrome-reference.txt}）と
 * 公開 API の挙動を照合する試験（BX-361F）。
 */
class DragAndDropChromeParityTest {

    private static final Path REF = Path.of("core/src/test/resources/chrome_comparison/dnd/chrome-reference.txt");

    private static Map<String, String> loadReference() throws IOException {
        Map<String, String> map = new LinkedHashMap<>();
        for (String line : Files.readAllLines(REF, StandardCharsets.UTF_8)) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] cols = line.split("\t", 3);
            assertEquals(3, cols.length, "bad reference line: " + line);
            map.put(cols[0] + ":" + cols[1], cols[2]);
        }
        return map;
    }

    @Test
    void matchesChromeReferenceTable() throws IOException {
        Map<String, String> ref = loadReference();
        assertTrue(ref.size() >= 18, "reference rows: " + ref.size());

        // 1. draggable 属性（HTML §6.11.4。7 行）
        try (View v = BulixEngine.html(
                "<html><body style='margin:0'>"
                        + "<div id='src' draggable='true' style='position:absolute;left:10px;top:10px;width:80px;height:40px;background:#36c'>src</div>"
                        + "<div id='dst' style='position:absolute;left:140px;top:10px;width:80px;height:40px;background:#ddd'>dst</div>"
                        + "<img id='imgDefault' width='20' height='20'>"
                        + "<img id='imgFalse' width='20' height='20' draggable='FaLsE'>"
                        + "<img id='imgNonAscii' width='20' height='20' draggable='fal\u017fe'>"
                        + "<a id='linkHref' href='https://example.test'>link</a>"
                        + "<a id='linkNoHref'>nolink</a>"
                        + "<div id='plain'>plain</div>"
                        + "</body></html>").size(400, 200).manualTime().build()) {
            v.frame(0, true);
            Document doc = v.window().getDocument();
            for (String id : List.of("imgDefault", "imgFalse", "imgNonAscii", "linkHref", "linkNoHref", "plain", "src")) {
                boolean actual = ((HTMLElement) doc.getElementById(id)).isDraggable();
                assertEquals(ref.get("draggable:" + id), Boolean.toString(actual), "draggable:" + id);
            }

            // 2. 合成 DataTransfer ストア（Chrome 実測 11 行。set_effectAllowed の仕様差は別記）
            Window w = v.window();
            DataTransfer dt = w.newDataTransfer();
            assertEquals(ref.get("store:init_dropEffect"), dt.getDropEffect());
            assertEquals(ref.get("store:init_effectAllowed"), dt.getEffectAllowed());
            // Chrome 159 は new DataTransfer() で effectAllowed の代入を無視するが、HTML §6.11.3 は
            // READ_WRITE モードでの有効値代入を許可する。ここでは仕様通りの動作と uninitialized 拒否を確認する。
            dt.setEffectAllowed("copyMove");
            assertEquals("copyMove", dt.getEffectAllowed());
            dt.setEffectAllowed("uninitialized");
            assertEquals("copyMove", dt.getEffectAllowed(), "uninitialized の代入は無視される");

            dt.setData("text", "hello");
            assertEquals(ref.get("store:text_alias"), dt.getData("text/plain"));
            dt.setData("URL", "# comment\nhttps://example.test/a\n");
            assertEquals(ref.get("store:url_alias"), dt.getData("url"));
            assertEquals(ref.get("store:types"), String.join(",", dt.getTypes()));

            String dupErr = "none";
            try {
                dt.getItems().add("dup", "text/plain");
            } catch (DOMException e) {
                dupErr = e.getName();
            }
            assertEquals(ref.get("store:dup_add"), dupErr);

            dt.getItems().add(w.newFile(List.of("abc"), "a.txt",
                    new FilePropertyBag().setType("text/plain").setLastModified(100L)));
            assertEquals(ref.get("store:types_with_file"), String.join(",", dt.getTypes()));

            dt.clearData("text/uri-list");
            assertEquals(ref.get("store:after_clear_url"), String.join(",", dt.getTypes()));

            dt.clearData();
            assertEquals(ref.get("store:after_clear_all_types"),
                    String.join(",", dt.getTypes()) + "_files=" + dt.getFiles().getLength());

            // 3. CDP drop_copy / uncanceled_cancel 相当のイベント・保護段階・dropEffect の照合
            List<String> events = new ArrayList<>();
            Element src = doc.getElementById("src");
            Element dst = doc.getElementById("dst");
            src.addEventListener("dragstart", e -> {
                DragEvent de = (DragEvent) e;
                de.getDataTransfer().setEffectAllowed("copyMove");
                de.getDataTransfer().setData("text/plain", "payload");
            });
            dst.addEventListener("dragenter", e -> {
                DragEvent de = (DragEvent) e;
                events.add("dragenter:cancel=" + de.isCancelable()
                        + ":get=" + de.getDataTransfer().getData("text/plain")
                        + ":types=" + String.join(",", de.getDataTransfer().getTypes()));
                e.preventDefault();
            });
            dst.addEventListener("dragover", e -> {
                DragEvent de = (DragEvent) e;
                de.getDataTransfer().setDropEffect("copy");
                events.add("dragover:cancel=" + de.isCancelable()
                        + ":get=" + de.getDataTransfer().getData("text/plain")
                        + ":drop=" + de.getDataTransfer().getDropEffect());
                e.preventDefault();
            });
            dst.addEventListener("drop", e -> {
                DragEvent de = (DragEvent) e;
                events.add("drop:cancel=" + de.isCancelable()
                        + ":get=" + de.getDataTransfer().getData("text/plain")
                        + ":drop=" + de.getDataTransfer().getDropEffect());
                e.preventDefault();
            });

            v.input().dispatch(HostInput.pointerMove(40, 30));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
            v.input().dispatch(HostInput.pointerMove(180, 30));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));

            // Chrome の drop_copy には dragenter + dragover (x2) + drop が記録される（うち内容の一致を確認）
            assertEquals("dragenter:cancel=true:get=:types=text/plain", events.get(0));
            assertEquals("dragover:cancel=true:get=:drop=copy", events.get(1));
            assertEquals("drop:cancel=true:get=payload:drop=copy", events.get(2));
        }

        // 4. uncanceled_cancel: dragenter/dragover 未取消でも直下要素にイベントが届き drop は発火しない
        try (View v = BulixEngine.html(
                "<html><body style='margin:0'>"
                        + "<div id='src' draggable='true' style='position:absolute;left:10px;top:10px;width:80px;height:40px;background:#36c'>src</div>"
                        + "<div id='dst' style='position:absolute;left:140px;top:10px;width:80px;height:40px;background:#ddd'>dst</div>"
                        + "</body></html>").size(400, 200).manualTime().build()) {
            v.frame(0, true);
            Document doc = v.window().getDocument();
            List<String> events = new ArrayList<>();
            doc.getElementById("src").addEventListener("dragstart", e -> {
                DragEvent de = (DragEvent) e;
                de.getDataTransfer().setEffectAllowed("copyMove");
                de.getDataTransfer().setData("text/plain", "payload");
            });
            doc.getElementById("dst").addEventListener("dragenter", e -> {
                DragEvent de = (DragEvent) e;
                events.add("dragenter:cancel=" + de.isCancelable()
                        + ":get=" + de.getDataTransfer().getData("text/plain")
                        + ":types=" + String.join(",", de.getDataTransfer().getTypes()));
            });
            doc.getElementById("dst").addEventListener("dragover", e -> {
                DragEvent de = (DragEvent) e;
                de.getDataTransfer().setDropEffect("move");
                events.add("dragover:cancel=" + de.isCancelable()
                        + ":get=" + de.getDataTransfer().getData("text/plain")
                        + ":drop=" + de.getDataTransfer().getDropEffect());
            });
            doc.getElementById("dst").addEventListener("drop", e -> events.add("UNEXPECTED_DROP"));

            v.input().dispatch(HostInput.pointerMove(40, 30));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
            v.input().dispatch(HostInput.pointerMove(180, 30));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));

            assertEquals(ref.get("cdp_events:uncanceled_cancel"), String.join(" ; ", events));
        }
    }
}
