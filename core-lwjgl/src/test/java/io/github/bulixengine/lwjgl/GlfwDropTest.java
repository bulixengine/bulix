package io.github.bulixengine.lwjgl;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.platform.window.DragData;
import io.github.bulixengine.platform.window.DropEffect;
import io.github.bulixengine.platform.window.WindowEvents;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * GLFW のドロップ通知から {@code enter → over → drop / leave} を合成する試験（BX-361G）。
 */
class GlfwDropTest {

    @Test
    void synthesizesEnterOverDropWhenAccepted(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("note.txt");
        byte[] content = "glfw drop".getBytes(StandardCharsets.UTF_8);
        Files.write(file, content);

        List<String> log = new ArrayList<>();
        AtomicReference<byte[]> bytes = new AtomicReference<>();
        WindowEvents events = new WindowEvents() {
            @Override public DropEffect dragEnter(double x, double y, int mods, DragData data) {
                log.add("enter:" + x + "," + y + ":" + data.files().get(0).name());
                return DropEffect.COPY;
            }
            @Override public DropEffect dragOver(double x, double y, int mods, DragData data) {
                log.add("over:" + x + "," + y);
                return DropEffect.COPY;
            }
            @Override public void dragLeave() { log.add("leave"); }
            @Override public DropEffect dragDrop(double x, double y, int mods, DragData data) {
                log.add("drop:" + data.files().get(0).mimeType());
                bytes.set(read(data.files().get(0)));
                return DropEffect.COPY;
            }
        };

        assertEquals(DropEffect.COPY, GlfwWindow.dispatchDropPaths(events, 12.5, 34.5, List.of(file)));
        assertEquals(List.of("enter:12.5,34.5:note.txt", "over:12.5,34.5", "drop:text/plain"), log);
        assertArrayEquals(content, bytes.get());
    }

    @Test
    void synthesizesLeaveWhenOverReturnsNone(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("skip.bin");
        Files.write(file, new byte[] {9});

        List<String> log = new ArrayList<>();
        WindowEvents events = new WindowEvents() {
            @Override public DropEffect dragEnter(double x, double y, int mods, DragData data) {
                log.add("enter");
                return DropEffect.NONE;
            }
            @Override public DropEffect dragOver(double x, double y, int mods, DragData data) {
                log.add("over");
                return DropEffect.NONE;
            }
            @Override public void dragLeave() { log.add("leave"); }
            @Override public DropEffect dragDrop(double x, double y, int mods, DragData data) {
                log.add("drop");
                return DropEffect.COPY;
            }
        };

        assertEquals(DropEffect.NONE, GlfwWindow.dispatchDropPaths(events, 5, 6, List.of(file)));
        assertEquals(List.of("enter", "over", "leave"), log);
    }

    private static byte[] read(io.github.bulixengine.platform.window.DragFile file) {
        try {
            return file.readBytes();
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
