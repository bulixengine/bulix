package io.github.bulixengine.core.l5_host.native_window;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.test_support.FakeWindowSystem;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.test_support.FakeWindowSystem;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.platform.window.DragData;
import io.github.bulixengine.platform.window.DragFile;
import io.github.bulixengine.platform.window.DropEffect;
import io.github.bulixengine.platform.window.KeyCodes;
import io.github.bulixengine.platform.window.WindowSpec;
import io.github.bulixengine.web.DataTransfer;
import io.github.bulixengine.web.DataTransferItem;
import io.github.bulixengine.web.DragEvent;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * {@link FakeWindowSystem} を通じた OS とビューの両方向のドラッグ＆ドロップ試験（BX-361G）。
 */
class WindowDragAndDropTest {
    private static final String PAGE = "<html><body style='margin:0;font:14px sans-serif'>"
            + "<div id='src' draggable='true' style='position:absolute;left:10px;top:10px;width:80px;height:40px;background:#36c'>src</div>"
            + "<div id='dst' style='position:absolute;left:120px;top:10px;width:100px;height:50px;background:#ddd'>dst</div>"
            + "<div id='deny' style='position:absolute;left:240px;top:10px;width:80px;height:50px;background:#fcc'>deny</div>"
            + "<input id='inp' type='text' style='position:absolute;left:10px;top:80px;width:180px;height:24px'>"
            + "</body></html>";

    private WindowApp openApp(Clock.Manual clock, FakeWindowSystem sys) {
        return new WindowApp(sys, clock);
    }

    @Test
    void externalFileEnterOverLeaveNeverReadsContentsAndEmitsNoDragStartDragOrEnd() {
        Clock.Manual clock = new Clock.Manual();
        FakeWindowSystem sys = new FakeWindowSystem(clock);
        try (WindowApp app = openApp(clock, sys)) {
            WindowedView win = app.open(WindowSpec.of("dnd", 360, 160).visible(false),
                    new StandaloneHost(PAGE, 360, 160), null);
            app.step();
            FakeWindowSystem.FakeWindow fw = sys.opened.get(0);
            StandaloneHost host = win.view();

            AtomicInteger fileReads = new AtomicInteger();
            AtomicInteger textReads = new AtomicInteger();
            List<String> log = new ArrayList<>();
            Element dst = host.document().getElementById("dst");
            for (String t : List.of("dragstart", "drag", "dragenter", "dragover", "dragleave", "drop", "dragend")) {
                dst.addEventListener(t, e -> {
                    DragEvent de = (DragEvent) e;
                    DataTransfer dt = de.getDataTransfer();
                    log.add(t + ":files=" + dt.getFiles().getLength() + ":types=" + String.join(",", dt.getTypes()));
                    if ("dragenter".equals(t) || "dragover".equals(t)) {
                        assertEquals("", dt.getData("text/plain"));
                        assertEquals(0, dt.getFiles().getLength(), "保護段階では files は空");
                        DataTransferItem fileItem = null;
                        for (DataTransferItem it : dt.getItems()) {
                            if ("file".equals(it.getKind())) fileItem = it;
                        }
                        assertNotNull(fileItem);
                        assertEquals("image/png", fileItem.getType(), "保護段階でも MIME 型は見える");
                        assertNull(fileItem.getAsFile(), "保護段階では getAsFile() は null");
                        dt.setDropEffect("copy");
                        e.preventDefault();
                    }
                });
            }

            DragData data = DragData.builder()
                    .allowedEffects(EnumSet.of(DropEffect.COPY, DropEffect.MOVE))
                    .lazyString("text/plain", () -> { textReads.incrementAndGet(); return "secret"; })
                    .file(DragFile.of("pic.png", () -> {
                        fileReads.incrementAndGet();
                        return new java.io.ByteArrayInputStream(new byte[] {1, 2, 3, 4});
                    }).mimeType("image/png").modifiedMillis(555L))
                    .build();

            assertEquals(DropEffect.COPY, fw.osDragEnter(150, 30, 0, data));
            assertEquals(DropEffect.COPY, fw.osDragOver(160, 30, 0, data));
            fw.osDragLeave();
            sys.pollEvents();
            app.step();

            assertEquals(0, fileReads.get(), "enter/over/leave ではファイル中身を読まない");
            assertEquals(0, textReads.get(), "enter/over/leave では文字列実体を読まない");
            assertEquals(List.of(
                    "dragenter:files=0:types=text/plain,Files",
                    "dragover:files=0:types=text/plain,Files",
                    "dragleave:files=0:types=text/plain,Files"), log);
        }
    }

    @Test
    void externalFileTextAndUriDropReadsContentsOnlyOnDropAndHonorsRejectedTarget() {
        Clock.Manual clock = new Clock.Manual();
        FakeWindowSystem sys = new FakeWindowSystem(clock);
        try (WindowApp app = openApp(clock, sys)) {
            WindowedView win = app.open(WindowSpec.of("dnd", 360, 160).visible(false),
                    new StandaloneHost(PAGE, 360, 160), null);
            app.step();
            FakeWindowSystem.FakeWindow fw = sys.opened.get(0);
            StandaloneHost host = win.view();

            AtomicInteger fileReads = new AtomicInteger();
            AtomicReference<String> droppedText = new AtomicReference<>();
            AtomicReference<String> droppedUri = new AtomicReference<>();
            AtomicReference<String> droppedFileName = new AtomicReference<>();
            AtomicReference<String> droppedFileMime = new AtomicReference<>();
            AtomicReference<byte[]> droppedFileBytes = new AtomicReference<>();
            AtomicInteger endCount = new AtomicInteger();

            Element dst = host.document().getElementById("dst");
            dst.addEventListener("dragover", e -> {
                ((DragEvent) e).getDataTransfer().setDropEffect("copy");
                e.preventDefault();
            });
            dst.addEventListener("drop", e -> {
                DataTransfer dt = ((DragEvent) e).getDataTransfer();
                droppedText.set(dt.getData("text/plain"));
                droppedUri.set(dt.getData("text/uri-list"));
                assertEquals(1, dt.getFiles().getLength());
                File f = dt.getFiles().item(0);
                droppedFileName.set(f.getName());
                droppedFileMime.set(f.getType());
                droppedFileBytes.set(f.bytes().toCompletableFuture().join());
                e.preventDefault();
            });
            dst.addEventListener("dragend", e -> endCount.incrementAndGet());

            byte[] payload = "hello os".getBytes(StandardCharsets.UTF_8);
            DragData data = DragData.builder()
                    .allowedEffects(EnumSet.of(DropEffect.COPY, DropEffect.MOVE))
                    .lazyString("text/plain", () -> "dropped text")
                    .lazyString("text/uri-list", () -> "https://example.test/doc")
                    .file(DragFile.of("hello.txt", () -> {
                        fileReads.incrementAndGet();
                        return new java.io.ByteArrayInputStream(payload);
                    }).mimeType("text/plain").modifiedMillis(1000L))
                    .build();

            // 受けない要素の上では NONE
            assertEquals(DropEffect.NONE, fw.osDragEnter(260, 30, 0, data));
            assertEquals(DropEffect.NONE, fw.osDragOver(260, 30, 0, data));
            assertEquals(DropEffect.NONE, fw.osDragDrop(260, 30, 0, data));
            assertEquals(0, fileReads.get(), "拒否時は中身を読まない");

            // 受ける要素の上で drop したときだけ中身を読む
            assertEquals(DropEffect.NONE, fw.osDragEnter(150, 30, KeyCodes.MOD_CONTROL, data));
            assertEquals(DropEffect.COPY, fw.osDragOver(155, 30, KeyCodes.MOD_CONTROL, data));
            assertEquals(0, fileReads.get(), "drop 前は未読");
            assertEquals(DropEffect.COPY, fw.osDragDrop(155, 30, KeyCodes.MOD_CONTROL, data));
            assertEquals(1, fileReads.get(), "drop で 1 回だけ読む");
            assertEquals("dropped text", droppedText.get());
            assertEquals("https://example.test/doc", droppedUri.get());
            assertEquals("hello.txt", droppedFileName.get());
            assertEquals("text/plain", droppedFileMime.get());
            assertArrayEquals(payload, droppedFileBytes.get());
            assertEquals(0, endCount.get(), "外部ドラッグには dragend が来ない");
        }
    }

    @Test
    void externalPlainTextDropsIntoEditableInput() {
        Clock.Manual clock = new Clock.Manual();
        FakeWindowSystem sys = new FakeWindowSystem(clock);
        try (WindowApp app = openApp(clock, sys)) {
            WindowedView win = app.open(WindowSpec.of("dnd", 360, 160).visible(false),
                    new StandaloneHost(PAGE, 360, 160), null);
            app.step();
            FakeWindowSystem.FakeWindow fw = sys.opened.get(0);
            DragData text = DragData.ofText("pasted");
            assertEquals(DropEffect.COPY, fw.osDragEnter(40, 90, 0, text));
            assertEquals(DropEffect.COPY, fw.osDragOver(40, 90, 0, text));
            assertEquals(DropEffect.COPY, fw.osDragDrop(40, 90, 0, text));
            assertEquals("pasted", win.view().root().getNodeById("inp").getAttribute("value"));
        }
    }

    @Test
    void draggingOutOfWindowStartsOsDragAndDeliversOutcomeToDragEnd() {
        for (DropEffect outcome : List.of(DropEffect.COPY, DropEffect.MOVE, DropEffect.NONE)) {
            Clock.Manual clock = new Clock.Manual();
            FakeWindowSystem sys = new FakeWindowSystem(clock);
            try (WindowApp app = openApp(clock, sys)) {
                WindowedView win = app.open(WindowSpec.of("dnd", 360, 160).visible(false),
                        new StandaloneHost(PAGE, 360, 160), null);
                app.step();
                FakeWindowSystem.FakeWindow fw = sys.opened.get(0);
                StandaloneHost host = win.view();
                AtomicReference<String> endEffect = new AtomicReference<>();
                Element src = host.document().getElementById("src");
                src.addEventListener("dragstart", e -> {
                    DataTransfer dt = ((DragEvent) e).getDataTransfer();
                    dt.setEffectAllowed("copyMove");
                    dt.setData("text/plain", "outgoing");
                    dt.setData("text/uri-list", "https://example.test/out");
                });
                src.addEventListener("dragend", e -> endEffect.set(((DragEvent) e).getDataTransfer().getDropEffect()));

                fw.move(30, 25);
                fw.button(0, true);
                fw.move(50, 25);
                fw.move(-10, 25); // 窓の外へ出る
                sys.pollEvents();
                app.step();

                assertEquals(1, fw.startDragCount(), "OS ドラッグが始まる");
                assertNotNull(fw.startedDrag());
                assertEquals("outgoing", fw.startedDrag().readString("text/plain"));
                assertEquals("https://example.test/out", fw.startedDrag().readString("text/uri-list"));

                fw.finishOsDrag(outcome);
                sys.pollEvents();
                assertEquals(outcome.domName(), endEffect.get());
                assertTrue(host.router().drag().snapshot().active() == false);
            }
        }
    }

    @Test
    void windowWithoutOutgoingDragSupportKeepsInternalDragAndSelfDropPreservesDragEnd() {
        Clock.Manual clock = new Clock.Manual();
        FakeWindowSystem sys = new FakeWindowSystem(clock);
        try (WindowApp app = openApp(clock, sys)) {
            WindowedView win = app.open(WindowSpec.of("dnd", 360, 160).visible(false),
                    new StandaloneHost(PAGE, 360, 160), null);
            app.step();
            FakeWindowSystem.FakeWindow fw = sys.opened.get(0);
            fw.supportOutgoingDrag(false);
            StandaloneHost host = win.view();
            host.document().getElementById("src").addEventListener("dragstart",
                    e -> ((DragEvent) e).getDataTransfer().setData("text/plain", "stay"));
            fw.move(30, 25);
            fw.button(0, true);
            fw.move(50, 25);
            fw.move(-5, 25);
            sys.pollEvents();
            assertEquals(0, fw.startDragCount());
            assertTrue(host.router().drag().snapshot().active(), "外へのドラッグ非対応ならビュー内ドラッグを保つ");
        }

        // 自己ドロップ: OS ドラッグ開始後に同じ窓へ再入して drop → dragend が届く
        Clock.Manual clock2 = new Clock.Manual();
        FakeWindowSystem sys2 = new FakeWindowSystem(clock2);
        try (WindowApp app = openApp(clock2, sys2)) {
            WindowedView win = app.open(WindowSpec.of("dnd", 360, 160).visible(false),
                    new StandaloneHost(PAGE, 360, 160), null);
            app.step();
            FakeWindowSystem.FakeWindow fw = sys2.opened.get(0);
            StandaloneHost host = win.view();
            AtomicReference<String> dropped = new AtomicReference<>();
            AtomicReference<String> endEffect = new AtomicReference<>();
            Element src = host.document().getElementById("src");
            Element dst = host.document().getElementById("dst");
            src.addEventListener("dragstart", e -> {
                DataTransfer dt = ((DragEvent) e).getDataTransfer();
                dt.setEffectAllowed("copyMove");
                dt.setData("text/plain", "self");
            });
            src.addEventListener("dragend", e -> endEffect.set(((DragEvent) e).getDataTransfer().getDropEffect()));
            dst.addEventListener("dragover", e -> { ((DragEvent) e).getDataTransfer().setDropEffect("move"); e.preventDefault(); });
            dst.addEventListener("drop", e -> {
                dropped.set(((DragEvent) e).getDataTransfer().getData("text/plain"));
                e.preventDefault();
            });

            fw.move(30, 25);
            fw.button(0, true);
            fw.move(50, 25);
            fw.leave();
            sys2.pollEvents();
            assertEquals(1, fw.startDragCount());

            assertEquals(DropEffect.NONE, fw.osDragEnter(150, 30, 0, fw.startedDrag()));
            assertEquals(DropEffect.MOVE, fw.osDragOver(150, 30, 0, fw.startedDrag()));
            DropEffect res = fw.osDragDrop(150, 30, 0, fw.startedDrag());
            assertEquals(DropEffect.MOVE, res);
            fw.finishOsDrag(res);
            sys2.pollEvents();

            assertEquals("self", dropped.get());
            assertEquals("move", endEffect.get());
            assertFalse(host.router().drag().snapshot().active());
        }
    }
}
