package io.github.bulixengine.host.engine_and_devices;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.extension.HostDrawing;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.HostInput;
import io.github.bulixengine.host.View;
import io.github.bulixengine.platform.gpu.GpuFrame;
import io.github.bulixengine.platform.media.NativeCall;
import io.github.bulixengine.platform.window.DragData;
import io.github.bulixengine.platform.window.DragFile;
import io.github.bulixengine.ui.css.Color;
import io.github.bulixengine.web.DOMException;
import io.github.bulixengine.web.DragEvent;
import io.github.bulixengine.web.File;
import io.github.bulixengine.web.MutationObserverInit;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 公開の値の型と装置の契約の端（BX-374）: 失敗を成功と区別する・渡した値が後から変わらない・端の値を正しく扱う。 */
class ValueEdgeContractTest {

    /** 読めなかったファイルのドロップは空のファイルにならず、読むと {@code NotReadableError} で失敗する。 */
    @Test
    void aDroppedFileThatCannotBeReadIsNotAnEmptyFile(@TempDir Path dir) throws Exception {
        Path path = Files.write(dir.resolve("a.txt"), new byte[] {1, 2, 3});
        try (View v = BulixEngine.html("<body style='margin:0'><div id=t style='width:100px;height:100px'></div>").size(100, 100).manualTime().build()) {
            AtomicReference<File> dropped = new AtomicReference<>();
            var target = v.window().getDocument().getElementById("t");
            target.addEventListener("dragenter", e -> e.preventDefault());
            target.addEventListener("dragover", e -> e.preventDefault());
            target.addEventListener("drop", e -> {
                e.preventDefault();
                dropped.set(((DragEvent) e).getDataTransfer().getFiles().item(0));
            });
            v.frame(0, true);
            DragData data = DragData.builder().file(DragFile.ofPath(path)).build();
            v.input().dispatch(HostInput.dragEnter(50, 50, 0, data)).toCompletableFuture().join();
            v.input().dispatch(HostInput.dragOver(50, 50, 0, data)).toCompletableFuture().join();
            Files.delete(path);
            v.input().dispatch(HostInput.dragDrop(50, 50, 0, data)).toCompletableFuture().join();

            assertEquals("a.txt", dropped.get().getName());
            CompletionException e = assertThrows(CompletionException.class, () -> dropped.get().bytes().toCompletableFuture().join());
            assertEquals("NotReadableError", assertInstanceOf(DOMException.class, e.getCause()).getName());
        }
    }

    /** 組み立てを続けても、もう渡した {@code MutationObserverInit} は変わらない。 */
    @Test
    void aBuiltMutationObserverInitDoesNotChange() {
        MutationObserverInit.Builder b = MutationObserverInit.builder().childList(true);
        MutationObserverInit first = b.build();
        MutationObserverInit second = b.subtree(true).build();
        assertFalse(first.isSubtree());
        assertTrue(second.isSubtree() && second.isChildList());
    }

    /** {@code getShort} の既定は 2 バイトだけを、この機械のバイト順で読む。 */
    @Test
    void theDefaultGetShortReadsTwoBytes() {
        ByteBuffer memory = ByteBuffer.allocate(4).order(ByteOrder.nativeOrder());
        memory.putShort(0, (short) 0x1234).putShort(2, (short) -2);
        NativeCall call = new NativeCall() {
            @Override public long open(String library) { return 0; }
            @Override public long find(long library, String name) { return 0; }
            @Override public long call(long address, String signature, long... args) { return 0; }
            @Override public long malloc(long bytes) { return 0; }
            @Override public void free(long address) {}
            @Override public int getInt(long address) { return memory.getInt((int) address); }
            @Override public long getLong(long address) { return memory.getLong((int) address); }
            @Override public void putInt(long address, int value) {}
            @Override public void putLong(long address, long value) {}
            @Override public void read(long address, byte[] dst, int offset, int length) { memory.get((int) address, dst, offset, length); }
            @Override public void write(long address, byte[] src, int offset, int length) {}
        };
        assertEquals(0x1234, call.getShort(0));
        assertEquals(-2, call.getShort(2), "領域の終わりの 2 バイトの先を読まない");
    }

    @Test
    void negativeBudgetsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> BulixEngine.builder().resourceBudget(-1, 0));
        try (BulixEngine e = BulixEngine.builder().build()) {
            assertThrows(IllegalArgumentException.class, () -> e.budget().limits(0, -1));
        }
    }

    /** Vulkan の持ち手は上の端のビットが立っていてもよい（断るのは 0 だけ）。 */
    @Test
    void aTextureHandleMayUseTheTopBit() {
        assertEquals(new HostDrawing.Texture(0x8000_0000_0000_0001L, 4, 4, 0, false), HostDrawing.texture(0x8000_0000_0000_0001L, 4, 4));
        assertThrows(IllegalArgumentException.class, () -> HostDrawing.texture(0, 4, 4));
    }

    /** 足すと桁があふれる鋏も、描画先の外として断る。 */
    @Test
    void aScissorThatOverflowsIsOutside() {
        assertThrows(IllegalArgumentException.class, () -> GpuFrame.scissorRects(new int[] {10, 0, Integer.MAX_VALUE, 5}, 100, 100));
        assertEquals(1, GpuFrame.scissorRects(new int[] {10, 0, 90, 100}, 100, 100));
    }

    @Test
    void equalColorsHaveEqualHashes() {
        Color a = Color.rgba(1, 2, 3, 0.0), b = Color.rgba(1, 2, 3, -0.0);
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertEquals(a.css(), b.css());
    }
}
