package io.github.bulixengine.web.clipboard_and_drag;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.DragState;
import io.github.bulixengine.host.HostInput;
import io.github.bulixengine.host.KeyMods;
import io.github.bulixengine.host.MouseButton;
import io.github.bulixengine.host.View;
import io.github.bulixengine.platform.window.CursorShape;
import io.github.bulixengine.web.Blob;
import io.github.bulixengine.web.BlobPropertyBag;
import io.github.bulixengine.web.DOMException;
import io.github.bulixengine.web.DataTransfer;
import io.github.bulixengine.web.DataTransferItem;
import io.github.bulixengine.web.DataTransferItemList;
import io.github.bulixengine.web.DragEvent;
import io.github.bulixengine.web.DragEventInit;
import io.github.bulixengine.web.Event;
import io.github.bulixengine.web.File;
import io.github.bulixengine.web.FilePropertyBag;
import io.github.bulixengine.web.FunctionStringCallback;
import io.github.bulixengine.web.HTMLElement;
import io.github.bulixengine.web.HTMLInputElement;
import io.github.bulixengine.web.InputEvent;
import io.github.bulixengine.web.Window;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * ビュー内ドラッグ＆ドロップ（HTML §6.11）・{@link DataTransfer}・{@link DragEvent}・{@link Blob}・{@link File} の
 * 公開 API 契約の試験（BX-361F）。公開 API のみを使う。
 */
class DragAndDropContractTest {

    private static final int W = 400;
    private static final int H = 260;

    private static View open(String body) {
        View v = BulixEngine.html("<html><body style='margin:0;font:16px sans-serif;background:#fff'>" + body + "</body></html>")
                .size(W, H).clearColor(0xFFFFFFFF).manualTime().build();
        v.frame(0, true);
        return v;
    }

    private static HTMLElement el(View v, String id) {
        return (HTMLElement) v.window().getDocument().getElementById(id);
    }

    private static void dragBegin(View v, double x0, double y0, double x1, double y1) {
        v.input().dispatch(HostInput.pointerMove(x0, y0));
        v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
        v.input().dispatch(HostInput.pointerMove(x1, y1));
    }

    @Test
    void draggableAttributeDefaultsCaseInsensitivityAndSetter() {
        try (View v = open(
                "<img id='imgDefault' width='20' height='20'>"
                        + "<img id='imgFalse' width='20' height='20' draggable='FaLsE'>"
                        + "<img id='imgNonAscii' width='20' height='20' draggable='fal\u017fe'>"
                        + "<a id='linkHref' href='https://example.test'>go</a>"
                        + "<a id='linkNoHref'>plain</a>"
                        + "<div id='box'>box</div>"
                        + "<div id='dragDiv' draggable='TRUE'>drag</div>")) {
            assertTrue(el(v, "imgDefault").isDraggable());
            assertFalse(el(v, "imgFalse").isDraggable());
            assertTrue(el(v, "imgNonAscii").isDraggable(), "ASCII 大小のみ無視し、非 ASCII は auto(=img は true)");
            assertTrue(el(v, "linkHref").isDraggable());
            assertFalse(el(v, "linkNoHref").isDraggable());
            assertFalse(el(v, "box").isDraggable());
            assertTrue(el(v, "dragDiv").isDraggable());

            el(v, "box").setDraggable(true);
            assertEquals("true", el(v, "box").getAttribute("draggable"));
            assertTrue(el(v, "box").isDraggable());
            el(v, "box").setDraggable(false);
            assertEquals("false", el(v, "box").getAttribute("draggable"));
            assertFalse(el(v, "box").isDraggable());
        }
    }

    @Test
    void thresholdGuardsStartAndSuccessfulDragCancelsPointerAndSuppressesMouseEvents() {
        try (View v = open(
                "<div id='src' draggable='true' style='position:absolute;left:10px;top:10px;width:80px;height:40px;background:#36c'></div>"
                        + "<div id='dst' style='position:absolute;left:150px;top:10px;width:80px;height:40px;background:#ccc'></div>")) {
            List<String> log = new ArrayList<>();
            HTMLElement src = el(v, "src");
            HTMLElement dst = el(v, "dst");
            for (String t : List.of("pointercancel", "pointermove", "mousemove", "mouseup", "click",
                    "dragstart", "drag", "dragend")) {
                src.addEventListener(t, e -> log.add("src:" + e.getType()));
            }
            for (String t : List.of("pointerup", "mouseup", "click", "dragenter", "dragover", "dragleave", "drop")) {
                dst.addEventListener(t, e -> {
                    log.add("dst:" + e.getType());
                    if (e.getType().equals("dragover")) e.preventDefault();
                });
            }

            // 閾値未満の移動（2px）はクリックのまま
            v.input().dispatch(HostInput.pointerMove(30, 30));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
            v.input().dispatch(HostInput.pointerMove(32, 30));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
            assertTrue(log.contains("src:click"));
            assertFalse(log.contains("src:dragstart"));
            assertFalse(log.contains("src:pointercancel"));

            log.clear();
            // 閾値以上の移動で DnD 開始、マウス/クリックは抑止される
            dragBegin(v, 30, 30, 170, 30);
            assertTrue(log.contains("src:dragstart"));
            assertTrue(log.contains("src:pointercancel"));
            assertTrue(log.indexOf("src:dragstart") < log.indexOf("src:pointercancel"));
            assertFalse(log.contains("src:mousemove"));
            assertFalse(log.contains("src:pointermove"));

            // 静止 350ms で drag タイマーが発火（注入した時計で進める）
            long beforeDragCount = log.stream().filter("src:drag"::equals).count();
            v.frame(349, false);
            assertEquals(beforeDragCount, log.stream().filter("src:drag"::equals).count());
            v.frame(350, false);
            assertEquals(beforeDragCount + 1, log.stream().filter("src:drag"::equals).count());

            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
            assertTrue(log.contains("dst:dragenter"));
            assertTrue(log.contains("dst:dragover"));
            assertTrue(log.contains("dst:drop"));
            assertTrue(log.contains("src:dragend"));
            assertFalse(log.contains("dst:mouseup"));
            assertFalse(log.contains("dst:pointerup"));
            assertFalse(log.contains("dst:click"));
            assertTrue(v.input().drag().isEmpty(), "終了後は drag() が空");
            v.frame(360, false);
            assertEquals(Double.POSITIVE_INFINITY, v.untilNextFrameMs(), "終了後に 350ms タイマーが残らない");
        }
    }

    @Test
    void dragstartPreventDefaultCancelsOperationCleanly() {
        try (View v = open(
                "<div id='src' draggable='true' style='position:absolute;left:10px;top:10px;width:80px;height:40px;background:#36c'></div>"
                        + "<div id='dst' style='position:absolute;left:150px;top:10px;width:80px;height:40px;background:#ccc'></div>")) {
            List<String> log = new ArrayList<>();
            el(v, "src").addEventListener("dragstart", e -> { log.add("dragstart"); e.preventDefault(); });
            el(v, "src").addEventListener("pointercancel", e -> log.add("pointercancel"));
            el(v, "src").addEventListener("drag", e -> log.add("drag"));
            el(v, "src").addEventListener("dragend", e -> log.add("dragend"));
            el(v, "dst").addEventListener("dragenter", e -> log.add("dragenter"));
            el(v, "dst").addEventListener("drop", e -> log.add("drop"));

            dragBegin(v, 30, 30, 170, 30);
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
            assertEquals(List.of("dragstart"), log);
            assertTrue(v.input().drag().isEmpty());
        }
    }

    @Test
    void dragEnterLeaveRelatedTargetAndEscapeCancellation() {
        try (View v = open(
                "<div id='src' draggable='true' style='position:absolute;left:10px;top:10px;width:60px;height:40px;background:#36c'></div>"
                        + "<div id='a' style='position:absolute;left:100px;top:10px;width:60px;height:40px;background:#ddd'></div>"
                        + "<div id='b' style='position:absolute;left:200px;top:10px;width:60px;height:40px;background:#eee'></div>")) {
            List<String> log = new ArrayList<>();
            AtomicReference<String> endEffect = new AtomicReference<>();
            HTMLElement a = el(v, "a");
            HTMLElement b = el(v, "b");
            a.addEventListener("dragenter", e -> { log.add("a:enter"); e.preventDefault(); });
            a.addEventListener("dragover", e -> e.preventDefault());
            a.addEventListener("dragleave", e -> {
                DragEvent de = (DragEvent) e;
                assertSame(b, de.getRelatedTarget());
                log.add("a:leave");
            });
            b.addEventListener("dragenter", e -> { log.add("b:enter"); e.preventDefault(); });
            b.addEventListener("dragover", e -> e.preventDefault());
            b.addEventListener("dragleave", e -> log.add("b:leave"));
            b.addEventListener("drop", e -> log.add("b:drop"));
            el(v, "src").addEventListener("dragend", e -> {
                DragEvent de = (DragEvent) e;
                assertFalse(de.isCancelable());
                endEffect.set(de.getDataTransfer().getDropEffect());
                log.add("src:end");
            });

            dragBegin(v, 30, 30, 120, 30);
            v.input().dispatch(HostInput.pointerMove(220, 30));
            assertEquals(List.of("a:enter", "b:enter", "a:leave"), log);

            v.input().dispatch(HostInput.keyDown("Escape", "Escape", 0));
            assertEquals(List.of("a:enter", "b:enter", "a:leave", "b:leave", "src:end"), log);
            assertEquals("none", endEffect.get());
            assertTrue(v.input().drag().isEmpty());
        }
    }

    @Test
    void dataStoreModesTransitionBetweenReadWriteProtectedAndReadOnly() {
        try (View v = open(
                "<div id='src' draggable='true' style='position:absolute;left:10px;top:10px;width:80px;height:40px;background:#36c'></div>"
                        + "<div id='dst' style='position:absolute;left:150px;top:10px;width:80px;height:40px;background:#ccc'></div>")) {
            AtomicReference<DataTransfer> savedStartDt = new AtomicReference<>();
            AtomicReference<String> asyncText = new AtomicReference<>("NOT_CALLED");
            AtomicReference<String> overData = new AtomicReference<>();
            AtomicReference<Integer> overFiles = new AtomicReference<>(-1);
            AtomicReference<String> dropData = new AtomicReference<>();
            AtomicReference<String> dropUrl = new AtomicReference<>();
            AtomicReference<String> dropFileName = new AtomicReference<>();
            AtomicReference<String> endEffect = new AtomicReference<>();
            List<String> dropTypes = new ArrayList<>();

            Window w = v.window();
            File sample = w.newFile(List.of("hello file"), "note.txt", new FilePropertyBag().setType("text/plain").setLastModified(1234L));
            el(v, "src").addEventListener("dragstart", e -> {
                DataTransfer dt = ((DragEvent) e).getDataTransfer();
                savedStartDt.set(dt);
                dt.setEffectAllowed("copyMove");
                dt.setData("text", "plain payload");
                dt.setData("text/uri-list", "# comment\nhttps://example.test/page\n");
                assertEquals("plain payload", dt.getData("text/plain"));
                assertEquals("https://example.test/page", dt.getData("url"));

                DataTransferItemList items = dt.getItems();
                assertSame(items, dt.getItems(), "[SameObject]");
                assertSame(dt.getFiles(), dt.getFiles(), "[SameObject]");
                assertEquals(2, items.getLength());
                assertThrows(DOMException.class, () -> items.add("dup", "text/plain"), "重複型は NotSupportedError");
                DataTransferItem customItem = items.add("<b>x</b>", "text/html");
                assertNotNull(customItem);
                assertEquals("string", customItem.getKind());
                assertEquals("text/html", customItem.getType());
                DataTransferItem fileItem = items.add(sample);
                assertNotNull(fileItem);
                assertEquals("file", fileItem.getKind());
                assertSame(sample, fileItem.getAsFile());
                assertEquals(1, dt.getFiles().getLength());

                // clearData() は文字列項目だけを削除し、ファイル項目は残す
                dt.clearData("text/html");
                assertEquals("", customItem.getKind(), "削除後の DataTransferItem は無効化");
                assertEquals(1, dt.getFiles().getLength());
                dt.setData("text/plain", "kept");
                dt.setData("text/uri-list", "# c\nhttps://bulix.example/a");
                dt.setDragImage(el(v, "dst"), 4, 5);
            });

            el(v, "dst").addEventListener("dragover", e -> {
                DataTransfer dt = ((DragEvent) e).getDataTransfer();
                overData.set(dt.getData("text/plain"));
                overFiles.set(dt.getFiles().getLength());
                assertNull(dt.getItems().item(0).getAsFile());
                dt.setData("text/plain", "mutated");
                dt.clearData();
                assertNull(dt.getItems().add("nope", "text/x-bad"));
                DOMException ex = assertThrows(DOMException.class, () -> dt.getItems().remove(0));
                assertEquals("InvalidStateError", ex.getName());
                dt.getItems().item(0).getAsString(s -> asyncText.set("WRONG"));
                assertTrue(dt.getTypes().contains("text/plain"));
                assertTrue(dt.getTypes().contains("Files"));
                dt.setDropEffect("copy");
                e.preventDefault();
            });

            el(v, "dst").addEventListener("drop", e -> {
                DataTransfer dt = ((DragEvent) e).getDataTransfer();
                dropTypes.addAll(dt.getTypes());
                dropData.set(dt.getData("text/plain"));
                dropUrl.set(dt.getData("URL"));
                assertEquals(1, dt.getFiles().getLength());
                dropFileName.set(dt.getFiles().item(0).getName());
                dt.setData("text/plain", "blocked");
                assertEquals("kept", dt.getData("text/plain"), "読み取り専用では setData 無効");
                assertThrows(DOMException.class, () -> dt.getItems().remove(0));
                for (DataTransferItem it : dt.getItems()) {
                    if ("text/plain".equals(it.getType())) {
                        FunctionStringCallback cb = asyncText::set;
                        cb.call("direct");
                        it.getAsString(cb);
                    }
                }
                e.preventDefault();
            });

            el(v, "src").addEventListener("dragend", e -> endEffect.set(((DragEvent) e).getDataTransfer().getDropEffect()));

            dragBegin(v, 30, 30, 170, 30);
            assertEquals("", overData.get(), "保護段階では getData は空");
            assertEquals(0, overFiles.get(), "保護段階では files は空");
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
            v.frame(32, false);

            assertEquals(List.of("text/plain", "text/uri-list", "Files"), dropTypes);
            assertEquals("kept", dropData.get());
            assertEquals("https://bulix.example/a", dropUrl.get());
            assertEquals("note.txt", dropFileName.get());
            assertEquals("kept", asyncText.get(), "drop の getAsString がマイクロタスクで呼ばれる");
            assertEquals("copy", endEffect.get());

            // イベント終了後に保持した DataTransfer は切断されている
            assertEquals(List.of(), savedStartDt.get().getTypes());
            assertEquals("", savedStartDt.get().getData("text/plain"));
            assertEquals(0, savedStartDt.get().getItems().getLength());
            assertEquals(0, savedStartDt.get().getFiles().getLength());
        }
    }

    @Test
    void dropEffectEffectAllowedCursorAndHostDragState() {
        try (View v = open(
                "<div id='src' draggable='true' style='position:absolute;left:10px;top:10px;width:80px;height:40px;background:#36c'></div>"
                        + "<div id='copy' style='position:absolute;left:110px;top:10px;width:60px;height:40px;background:#dfd'></div>"
                        + "<div id='move' style='position:absolute;left:180px;top:10px;width:60px;height:40px;background:#ddf'></div>"
                        + "<div id='bad' style='position:absolute;left:250px;top:10px;width:60px;height:40px;background:#fdd'></div>"
                        + "<div id='unhandled' style='position:absolute;left:320px;top:10px;width:60px;height:40px;background:#eee'></div>")) {
            el(v, "src").addEventListener("dragstart", e -> {
                DataTransfer dt = ((DragEvent) e).getDataTransfer();
                dt.setEffectAllowed("copyMove");
                dt.setData("text/plain", "item");
            });
            el(v, "copy").addEventListener("dragover", e -> { ((DragEvent) e).getDataTransfer().setDropEffect("copy"); e.preventDefault(); });
            el(v, "move").addEventListener("dragover", e -> { ((DragEvent) e).getDataTransfer().setDropEffect("move"); e.preventDefault(); });
            el(v, "bad").addEventListener("dragover", e -> { ((DragEvent) e).getDataTransfer().setDropEffect("link"); e.preventDefault(); });

            dragBegin(v, 30, 30, 130, 30);
            DragState sCopy = v.input().drag().orElseThrow();
            assertNotNull(sCopy.source());
            assertEquals(List.of("text/plain"), sCopy.types());
            assertEquals("copy", sCopy.dropEffect());
            assertEquals("copyMove", sCopy.effectAllowed());
            assertEquals(CursorShape.COPY, sCopy.cursor());

            v.input().dispatch(HostInput.pointerMove(200, 30));
            assertEquals("move", v.input().drag().orElseThrow().dropEffect());
            assertEquals(CursorShape.MOVE, v.input().drag().orElseThrow().cursor());

            v.input().dispatch(HostInput.pointerMove(270, 30));
            assertEquals("none", v.input().drag().orElseThrow().dropEffect(), "不許可の link は none に落とす");
            assertEquals(CursorShape.NO_DROP, v.input().drag().orElseThrow().cursor());

            v.input().dispatch(HostInput.pointerMove(340, 30));
            assertEquals("none", v.input().drag().orElseThrow().dropEffect(), "dragover 未取消は none");
            assertEquals(CursorShape.NO_DROP, v.input().drag().orElseThrow().cursor());

            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
            assertTrue(v.input().drag().isEmpty());
        }
    }

    @Test
    void blobFileAndSyntheticDragEventConstructors() {
        try (View v = open("<div id='t'></div>")) {
            Window w = v.window();
            Blob empty = w.newBlob();
            assertEquals(0, empty.getSize());
            assertEquals("", empty.getType());

            BlobPropertyBag bag = new BlobPropertyBag().setType("TEXT/PLAIN").setEndings("transparent");
            assertEquals("TEXT/PLAIN", bag.getType());
            assertEquals("transparent", bag.getEndings());
            Blob b = w.newBlob(List.of("hello ", "world"), bag);
            assertEquals(11, b.getSize());
            assertEquals("text/plain", b.getType());
            assertEquals("hello world", b.text().toCompletableFuture().join());
            assertArrayEquals("hello world".getBytes(StandardCharsets.UTF_8), b.bytes().toCompletableFuture().join());
            assertEquals("hello world", b.slice().text().toCompletableFuture().join());
            assertEquals("world", b.slice(6).text().toCompletableFuture().join());
            assertEquals("lo ", b.slice(3, 6).text().toCompletableFuture().join());
            assertEquals("wor", b.slice(-5, -2, "TEXT/X-SLICE").text().toCompletableFuture().join());
            assertEquals("text/x-slice", b.slice(-5, -2, "TEXT/X-SLICE").getType());
            assertEquals(5, w.newBlob(List.of("12345")).getSize());

            File f1 = w.newFile(List.of("abc"), "a.txt");
            assertEquals("a.txt", f1.getName());
            assertEquals(3, f1.getSize());
            FilePropertyBag fbag = new FilePropertyBag().setType("application/octet-stream").setEndings("transparent").setLastModified(4242L);
            assertEquals(4242L, fbag.getLastModified());
            File f2 = w.newFile(List.of(new byte[]{1, 2, 3, 4}), "b.bin", fbag);
            assertEquals("b.bin", f2.getName());
            assertEquals(4242L, f2.getLastModified());
            assertEquals("application/octet-stream", f2.getType());

            DataTransfer dt = w.newDataTransfer();
            assertEquals("none", dt.getDropEffect());
            assertEquals("none", dt.getEffectAllowed());
            dt.setEffectAllowed("all");
            assertEquals("all", dt.getEffectAllowed());
            dt.getItems().add(f1);
            dt.getItems().add(f2);
            dt.getItems().remove(0);
            assertEquals(1, dt.getFiles().getLength());
            assertSame(f2, dt.getFiles().item(0));
            for (File listed : dt.getFiles()) assertSame(f2, listed);
            dt.getItems().clear();
            assertEquals(0, dt.getItems().getLength());

            DragEvent plain = w.newDragEvent("dragover");
            assertEquals("dragover", plain.getType());
            assertNull(plain.getDataTransfer());

            DragEventInit init = new DragEventInit()
                    .setBubbles(true).setCancelable(true).setComposed(true)
                    .setDataTransfer(dt).setScreenX(10).setScreenY(20).setClientX(30).setClientY(40)
                    .setCtrlKey(true).setShiftKey(false).setAltKey(true).setMetaKey(false)
                    .setButton((short) 0).setButtons((short) 1).setRelatedTarget(el(v, "t"));
            assertSame(dt, init.getDataTransfer());
            assertEquals(10, init.getScreenX());
            assertEquals(20, init.getScreenY());
            assertEquals(30, init.getClientX());
            assertEquals(40, init.getClientY());
            assertTrue(init.isCtrlKey());
            assertFalse(init.isShiftKey());
            assertTrue(init.isAltKey());
            assertFalse(init.isMetaKey());
            assertEquals(0, init.getButton());
            assertEquals(1, init.getButtons());
            assertSame(el(v, "t"), init.getRelatedTarget());

            DragEvent custom = w.newDragEvent("drop", init);
            assertSame(dt, custom.getDataTransfer());
            assertEquals(30, custom.getClientX());
            assertEquals(40, custom.getClientY());
        }
    }

    @Test
    void editIntegrationMovesTextBetweenInputAndContentEditableWithInputEvents() {
        try (View v = open(
                "<input id='inp' type='text' value='hello' style='position:absolute;left:10px;top:10px;width:160px;height:28px'>"
                        + "<div id='ce' contenteditable='true' style='position:absolute;left:10px;top:80px;width:200px;height:40px;border:1px solid #999'>abc</div>")) {
            List<String> log = new ArrayList<>();
            HTMLInputElement inp = (HTMLInputElement) el(v, "inp");
            HTMLElement ce = el(v, "ce");
            inp.addEventListener("beforeinput", e -> log.add("inp:before:" + ((InputEvent) e).getInputType()));
            inp.addEventListener("input", e -> log.add("inp:after:" + ((InputEvent) e).getInputType()));
            ce.addEventListener("beforeinput", e -> log.add("ce:before:" + ((InputEvent) e).getInputType()));
            ce.addEventListener("input", e -> log.add("ce:after:" + ((InputEvent) e).getInputType()));

            // input の全文字を選択してドラッグし、contenteditable へドロップ（move）
            v.input().dispatch(HostInput.pointerMove(30, 24));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
            v.input().dispatch(HostInput.keyDown("a", "KeyA", KeyMods.CONTROL));
            v.input().dispatch(HostInput.keyUp("a", "KeyA", KeyMods.CONTROL));

            dragBegin(v, 25, 24, 60, 96);
            assertEquals("move", v.input().drag().orElseThrow().dropEffect());
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));

            assertEquals("", inp.getValue(), "move 後は入力欄から消える");
            assertTrue(ce.getTextContent().contains("hello"), "contenteditable へ挿入される: " + ce.getTextContent());
            assertTrue(log.indexOf("ce:before:insertFromDrop") >= 0);
            assertTrue(log.indexOf("ce:before:insertFromDrop") < log.indexOf("ce:after:insertFromDrop"));
            assertTrue(log.indexOf("inp:before:deleteByDrag") >= 0);
            assertTrue(log.indexOf("inp:before:deleteByDrag") < log.indexOf("inp:after:deleteByDrag"));
        }
    }

    @Test
    void dragImageChangesPixelsWhileDraggingAndClearsAfterDrop() {
        try (View v = open(
                "<div id='src' draggable='true' style='position:absolute;left:10px;top:10px;width:60px;height:40px;background:#e04040'></div>"
                        + "<div id='dst' style='position:absolute;left:180px;top:120px;width:80px;height:60px;background:#eee'></div>")) {
            el(v, "src").addEventListener("dragstart", e -> ((DragEvent) e).getDataTransfer().setData("text/plain", "r"));
            el(v, "dst").addEventListener("dragover", Event::preventDefault);

            v.frame(0, true);
            int[] before = v.pixels().clone();

            dragBegin(v, 40, 30, 220, 150);
            v.frame(16, true);
            int[] during = v.pixels().clone();
            assertNotEquals(java.util.Arrays.hashCode(before), java.util.Arrays.hashCode(during), "ドラッグ中は像が描画される");

            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
            v.frame(32, true);
            int[] after = v.pixels().clone();
            assertArrayEquals(before, after, "終了後は像が消えて元に戻る");
        }
    }

    @Test
    void editIntegrationCoversContentEditableAndCancellationAndSameFieldMove() {
        // 1. contenteditable -> input (move)
        try (View v = open(
                "<div id='ce' contenteditable='true' style='position:absolute;left:10px;top:10px;width:200px;height:36px;border:1px solid #999'>hello</div>"
                        + "<input id='inp' type='text' value='X' style='position:absolute;left:10px;top:70px;width:180px;height:28px'>")) {
            List<String> log = new ArrayList<>();
            HTMLElement ce = el(v, "ce");
            HTMLInputElement inp = (HTMLInputElement) el(v, "inp");
            ce.addEventListener("beforeinput", e -> log.add("ce:before:" + ((InputEvent) e).getInputType()));
            ce.addEventListener("input", e -> log.add("ce:after:" + ((InputEvent) e).getInputType()));
            inp.addEventListener("beforeinput", e -> log.add("inp:before:" + ((InputEvent) e).getInputType()));
            inp.addEventListener("input", e -> log.add("inp:after:" + ((InputEvent) e).getInputType()));

            v.input().dispatch(HostInput.pointerMove(25, 24));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
            v.input().dispatch(HostInput.keyDown("a", "KeyA", KeyMods.CONTROL));
            v.input().dispatch(HostInput.keyUp("a", "KeyA", KeyMods.CONTROL));
            dragBegin(v, 25, 24, 150, 84);
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));

            assertEquals("", ce.getTextContent());
            assertTrue(inp.getValue().contains("hello"), inp.getValue());
            assertTrue(log.contains("inp:before:insertFromDrop"));
            assertTrue(log.contains("inp:after:insertFromDrop"));
            assertTrue(log.contains("ce:before:deleteByDrag"));
            assertTrue(log.contains("ce:after:deleteByDrag"));
        }

        // 2. contenteditable -> contenteditable (move) と beforeinput 取消
        try (View v = open(
                "<div id='ce1' contenteditable='true' style='position:absolute;left:10px;top:10px;width:200px;height:36px;border:1px solid #999'>alpha</div>"
                        + "<div id='ce2' contenteditable='true' style='position:absolute;left:10px;top:70px;width:200px;height:36px;border:1px solid #999'>beta</div>")) {
            HTMLElement ce1 = el(v, "ce1");
            HTMLElement ce2 = el(v, "ce2");
            ce2.addEventListener("beforeinput", e -> {
                if ("insertFromDrop".equals(((InputEvent) e).getInputType())) e.preventDefault();
            });
            v.input().dispatch(HostInput.pointerMove(25, 24));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
            v.input().dispatch(HostInput.keyDown("a", "KeyA", KeyMods.CONTROL));
            v.input().dispatch(HostInput.keyUp("a", "KeyA", KeyMods.CONTROL));
            dragBegin(v, 25, 24, 60, 84);
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
            assertEquals("alpha", ce1.getTextContent(), "drop 取消時は元から消えない");
            assertEquals("beta", ce2.getTextContent(), "drop 取消時は先に挿入されない");
        }

        // 3. 同一 input 内の move と deleteByDrag の取消
        try (View v = open(
                "<input id='inp' type='text' value='abcdef' style='position:absolute;left:10px;top:10px;width:220px;height:28px'>")) {
            HTMLInputElement inp = (HTMLInputElement) el(v, "inp");
            v.input().dispatch(HostInput.pointerMove(25, 24));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
            v.input().dispatch(HostInput.keyDown("Home", "Home", 0));
            v.input().dispatch(HostInput.keyUp("Home", "Home", 0));
            v.input().dispatch(HostInput.keyDown("ArrowRight", "ArrowRight", KeyMods.SHIFT));
            v.input().dispatch(HostInput.keyDown("ArrowRight", "ArrowRight", KeyMods.SHIFT));
            // 右端へ移動（先頭 2 文字 "ab" を末尾へ）
            dragBegin(v, 18, 24, 210, 24);
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
            assertEquals("cdefab", inp.getValue());
        }
    }

    @Test
    void largeDocumentReturnsToIdleAfterDragEnds() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 200; i++) {
            sb.append("<div id='it").append(i).append("' draggable='true' style='height:12px;margin:1px;background:#eef'>item ")
                    .append(i).append("</div>");
        }
        try (View v = open(sb.toString())) {
            el(v, "it0").addEventListener("dragstart", e -> ((DragEvent) e).getDataTransfer().setData("text/plain", "it0"));
            el(v, "it1").addEventListener("dragover", Event::preventDefault);
            dragBegin(v, 20, 6, 20, 20);
            assertTrue(v.input().drag().isPresent());
            assertTrue(v.untilNextFrameMs() <= 350L, "ドラッグ中は 350ms タイマーが有効");
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
            v.frame(64, false);
            assertTrue(v.input().drag().isEmpty());
            assertEquals(Double.POSITIVE_INFINITY, v.untilNextFrameMs(), "終了後は静止できる");
        }
    }
}
