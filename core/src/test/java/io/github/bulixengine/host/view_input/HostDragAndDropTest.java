package io.github.bulixengine.host.view_input;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.HostInput;
import io.github.bulixengine.host.MouseButton;
import io.github.bulixengine.host.View;
import io.github.bulixengine.platform.window.DragData;
import io.github.bulixengine.platform.window.DragFile;
import io.github.bulixengine.platform.window.DropEffect;
import io.github.bulixengine.web.DataTransfer;
import io.github.bulixengine.web.DataTransferItem;
import io.github.bulixengine.web.DragEvent;
import io.github.bulixengine.web.Element;
import java.nio.charset.StandardCharsets;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * 窓を持たない埋め込みホストが {@link HostInput} と {@code ViewInput} だけで
 * 両方向のドラッグ＆ドロップを行う公開 API 契約の試験（BX-361G）。
 */
class HostDragAndDropTest {

    private static View open() {
        View v = BulixEngine.html("<html><body style='margin:0'>"
                        + "<div id='src' draggable='true' style='position:absolute;left:10px;top:10px;width:80px;height:40px;background:#36c'></div>"
                        + "<div id='dst' style='position:absolute;left:120px;top:10px;width:100px;height:50px;background:#ddd'></div>"
                        + "</body></html>")
                .size(300, 160).manualTime().build();
        v.frame(0, true);
        return v;
    }

    @Test
    void windowlessHostDispatchesExternalDragAndReadsFilesOnlyOnDrop() {
        try (View v = open()) {
            AtomicInteger reads = new AtomicInteger();
            AtomicReference<String> droppedName = new AtomicReference<>();
            AtomicReference<byte[]> droppedBytes = new AtomicReference<>();
            Element dst = v.window().getDocument().getElementById("dst");
            dst.addEventListener("dragover", e -> {
                DataTransfer dt = ((DragEvent) e).getDataTransfer();
                assertEquals(0, dt.getFiles().getLength());
                DataTransferItem item = dt.getItems().item(0);
                assertNotNull(item);
                assertEquals("file", item.getKind());
                assertEquals("application/json", item.getType());
                assertNull(item.getAsFile());
                dt.setDropEffect("copy");
                e.preventDefault();
            });
            dst.addEventListener("drop", e -> {
                DataTransfer dt = ((DragEvent) e).getDataTransfer();
                droppedName.set(dt.getFiles().item(0).getName());
                droppedBytes.set(dt.getFiles().item(0).bytes().toCompletableFuture().join());
                e.preventDefault();
            });

            byte[] json = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
            DragData data = DragData.builder()
                    .allowedEffects(EnumSet.of(DropEffect.COPY))
                    .file(DragFile.of("cfg.json", () -> {
                        reads.incrementAndGet();
                        return new java.io.ByteArrayInputStream(json);
                    }).mimeType("application/json").modifiedMillis(42L))
                    .build();

            v.input().dispatch(HostInput.dragEnter(150, 30, 0, data)).toCompletableFuture().join();
            assertEquals(DropEffect.NONE, v.input().dropOutcome());
            v.input().dispatch(HostInput.dragOver(155, 30, 0, data)).toCompletableFuture().join();
            assertEquals(DropEffect.COPY, v.input().dropOutcome());
            assertTrue(v.input().drag().isPresent());
            assertEquals(List.of("Files"), v.input().drag().orElseThrow().types());
            assertEquals(0, reads.get());

            v.input().dispatch(HostInput.dragDrop(155, 30, 0, data)).toCompletableFuture().join();
            assertEquals(DropEffect.COPY, v.input().dropOutcome());
            assertEquals(1, reads.get());
            assertEquals("cfg.json", droppedName.get());
            assertArrayEquals(json, droppedBytes.get());
            assertTrue(v.input().drag().isEmpty());

            v.input().dispatch(HostInput.dragLeave()).toCompletableFuture().join();
            assertEquals(DropEffect.NONE, v.input().dropOutcome());
        }
    }

    @Test
    void windowlessHostHandlesOutgoingDragAndCompletion() {
        try (View v = open()) {
            AtomicReference<DragData> handedOff = new AtomicReference<>();
            AtomicReference<String> endEffect = new AtomicReference<>();
            v.input().setExternalDragHandler(d -> {
                handedOff.set(d);
                return true;
            });
            Element src = v.window().getDocument().getElementById("src");
            src.addEventListener("dragstart", e -> {
                DataTransfer dt = ((DragEvent) e).getDataTransfer();
                dt.setEffectAllowed("copyMove");
                dt.setData("text/plain", "from-host");
            });
            src.addEventListener("dragend", e -> endEffect.set(((DragEvent) e).getDataTransfer().getDropEffect()));

            v.input().dispatch(HostInput.pointerMove(30, 25));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
            v.input().dispatch(HostInput.pointerMove(50, 25));
            v.input().dispatch(HostInput.pointerLeave());

            assertNotNull(handedOff.get());
            assertEquals("from-host", handedOff.get().readString("text/plain"));
            v.input().dispatch(HostInput.dragComplete(DropEffect.MOVE)).toCompletableFuture().join();
            assertEquals("move", endEffect.get());
            assertTrue(v.input().drag().isEmpty());
        }
    }
}
