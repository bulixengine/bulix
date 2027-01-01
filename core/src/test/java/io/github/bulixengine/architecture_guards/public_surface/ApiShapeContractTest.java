package io.github.bulixengine.architecture_guards.public_surface;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.ViewFont;
import io.github.bulixengine.api.event.Subscription;
import io.github.bulixengine.api.input.DragData;
import io.github.bulixengine.api.input.DragFile;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.testing.InputScript;
import io.github.bulixengine.api.testing.Sampling;
import io.github.bulixengine.api.testing.UiBaseline;
import io.github.bulixengine.api.testing.UiCase;
import io.github.bulixengine.api.testing.UiDiff;
import io.github.bulixengine.spi.window.WindowSpec;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** alpha の後に変えられない公開の形（BX-374 の D）。 */
class ApiShapeContractTest {

    /** 渡す側が作る値は、項目を足せるように record にしない（値としての比較は保つ）。 */
    @Test
    void valuesMadeByCallersAreNotRecords() {
        List<Class<?>> made = new ArrayList<>(List.of(HostInput.class.getPermittedSubclasses()));
        made.addAll(List.of(WindowSpec.class, ViewFont.class, DragFile.class));
        for (Class<?> c : made) assertFalse(c.isRecord(), c.getName());

        DragData data = DragData.builder().string("text/plain", "x").build();
        assertEquals(HostInput.text("a"), HostInput.text("a"));
        assertNotEquals(HostInput.text("a"), HostInput.text("b"));
        assertEquals(HostInput.compositionStart(), HostInput.compositionStart());
        assertEquals(HostInput.compositionUpdate("にほ", 1), HostInput.compositionUpdate("にほ", 1));
        assertNotEquals(HostInput.compositionUpdate("にほ", 1), HostInput.compositionUpdate("にほ", 2));
        assertEquals(HostInput.compositionEnd("日本").hashCode(), HostInput.compositionEnd("日本").hashCode());
        assertEquals(HostInput.dragEnter(1, 2, 0, data), HostInput.dragEnter(1, 2, 0, data));
        assertNotEquals(HostInput.dragOver(1, 2, 0, data), HostInput.dragOver(1, 3, 0, data));
        assertThrows(IllegalArgumentException.class, () -> HostInput.compositionUpdate("a", 2));
        assertThrows(IllegalArgumentException.class, () -> HostInput.dragOver(Double.NaN, 0, 0, data));

        WindowSpec w = WindowSpec.of("t", 10, 20);
        assertEquals(w, WindowSpec.of("t", 10, 20));
        assertNotEquals(w, w.visible(false));
        assertEquals(w, w.visible(false).visible(true));
        assertThrows(IllegalArgumentException.class, () -> WindowSpec.of("t", 0, 20));
    }

    /** 購読を閉じると外れ、引き元を閉じると最後の値が残る。 */
    @Test
    void stateSubscriptionsCanBeRemoved() {
        try (View v = BulixEngine.html("<p>x</p>").size(100, 40).manualTime().build()) {
            List<String> first = new ArrayList<>(), second = new ArrayList<>();
            Subscription a = v.state().watch("k", first::add);
            v.state().watch("k", second::add);
            v.state().set("k", "1");
            v.frame(16, false);
            a.close();
            a.close();
            v.state().set("k", "2");
            v.frame(32, false);
            assertEquals(List.of("1"), first);
            assertEquals(List.of("1", "2"), second);

            AtomicInteger n = new AtomicInteger(1);
            Subscription old = v.state().bind("n", n::get);
            Subscription now = v.state().bind("n", () -> n.get() * 10);
            old.close(); // 入れ替わった後の古い購読は今の引き元に触らない
            n.set(2);
            v.state().forceSync();
            v.frame(48, false);
            assertEquals("20", v.state().get("n"));
            now.close();
            n.set(3);
            v.state().forceSync();
            v.frame(64, false);
            assertEquals("20", v.state().get("n"));
        }
    }

    @Test
    void dragFilesReportSizeStreamAndFailure(@TempDir Path dir) throws IOException {
        Path path = Files.write(dir.resolve("a.bin"), new byte[] {1, 2, 3});
        DragFile file = DragFile.ofPath(path);
        assertEquals(OptionalLong.of(3), file.size());
        try (InputStream in = file.openStream()) {
            assertEquals(1, in.read());
        }
        assertArrayEquals(new byte[] {1, 2, 3}, file.readBytes());
        Files.delete(path);
        assertThrows(NoSuchFileException.class, file::readBytes);
        assertThrows(NoSuchFileException.class, file::openStream);

        AtomicInteger opened = new AtomicInteger();
        DragFile lazy = DragFile.of("b.txt", () -> {
            opened.incrementAndGet();
            throw new IOException("offline");
        }).mimeType("Text/Plain").modifiedMillis(7).size(9);
        assertEquals("b.txt text/plain 7 9", lazy.name() + " " + lazy.mimeType() + " " + lazy.modifiedMillis() + " " + lazy.size().getAsLong());
        assertEquals(0, opened.get(), "中身は要るまで開かない");
        assertEquals("offline", assertThrows(IOException.class, lazy::readBytes).getMessage());
        assertEquals(OptionalLong.empty(), DragFile.of("c", InputStream::nullInputStream).size());
    }

    /** 試験の道具の時刻は 1 ミリ秒より細かくてよく、基準のファイルを通しても同じ時刻になる。 */
    @Test
    void testingTimesMayBeFractional(@TempDir Path dir) throws IOException {
        Sampling fine = new Sampling(1000.0 / 240, 50, 1000.0 / 240);
        assertEquals(13, fine.count(), "0〜50 ms を 240 Hz で: 端の計算の誤差で 1 つ減らない");
        List<Double> times = new ArrayList<>();
        UiCase plain = UiCase.of("<body style='margin:0'><div id=a style='width:20px;height:20px;background:red'></div>").size(60, 40)
                .setup(v -> v.window().requestAnimationFrame(new io.github.bulixengine.api.dom.FrameRequestCallback() {
                    @Override public void call(double t) {
                        times.add(t);
                        v.window().requestAnimationFrame(this);
                    }
                }));
        InputScript script = InputScript.empty().move(4.5, 5, 5);
        UiBaseline base = UiBaseline.record(plain, script, fine);
        assertEquals(1000.0 / 240, times.get(1) - times.get(0), 1e-9);
        base.write(dir.resolve("b.txt"));
        UiDiff d = UiDiff.against(UiBaseline.read(dir.resolve("b.txt")), plain, script);
        d.assertNone();
    }
}
