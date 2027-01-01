package io.github.bulixengine.core.l5_host.user_input.drag_and_drop;

import io.github.bulixengine.core.l5_host.user_input.text_editing.focus_and_clipboard.InputDevice;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l2_document.dom.dom_types.CoreBlob;
import io.github.bulixengine.core.l2_document.dom.event_objects.DragDataStore;
import io.github.bulixengine.api.input.DragData;
import io.github.bulixengine.api.input.DragFile;
import io.github.bulixengine.api.input.DropEffect;
import io.github.bulixengine.api.transfer.File;
import io.github.bulixengine.api.transfer.FilePropertyBag;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import org.jetbrains.annotations.Nullable;

/**
 * 窓の契約（{@link DragData}・{@link DragFile}）とコアの {@link DragDataStore} の変換・
 * OS との間の外部ドラッグ状態管理（BX-361G）。
 *
 * <p>外から来たドラッグは、ビューの中で引き始めたもの（{@link DragController}）とは別の {@link DragOperation} にする（自分の窓へ戻って落としても、元の側は続いている）。
 * 保護段階（{@link #fromMetadata}）では文字列・ファイルの中身を絶対に読まず、形式名とファイルの MIME 型だけを登録する。
 * 受け入れられた {@code drop} の直前（{@link #materializeForDrop}）にだけ中身を読む。</p>
 */
final class ExternalDragBridge {
    private final EngineView view;
    private final DragTextEdit text;
    private final Runnable redraw;
    private final InputDevice device;

    /** 外から来て、進行中のドラッグ（無ければ null）。 */
    @Nullable
    private DragOperation drag;
    private DropEffect dropOutcome = DropEffect.NONE;
    /** OS へ渡す、まだ取りに来ていないドラッグ。 */
    private final AtomicReference<DragData> pendingOutgoingDrag = new AtomicReference<>();

    ExternalDragBridge(EngineView view, InputDevice device, DragTextEdit text, Runnable redraw) {
        this.view = view;
        this.device = device;
        this.text = text;
        this.redraw = redraw;
    }

    @Nullable
    DragSnapshot snapshotIfActive() {
        return drag == null ? null : drag.snapshot();
    }

    DropEffect dropOutcome() { return dropOutcome; }
    @Nullable DragData takeOutgoingDrag() { return pendingOutgoingDrag.getAndSet(null); }
    void clearPendingOutgoing() { pendingOutgoingDrag.set(null); }

    boolean handoff(DragDataStore store) {
        DragData out = toDragData(store);
        Predicate<DragData> handler = device.externalDrag();
        if (handler != null) return handler.test(out);
        pendingOutgoingDrag.set(out);
        return true;
    }

    DropEffect onEnter(double x, double y, DragData data) {
        enter(x, y, data);
        return dropOutcome;
    }

    private DragOperation enter(double x, double y, DragData data) {
        DragOperation op = drag = new DragOperation(view, text, fromMetadata(data), null, null);
        op.enter(x, y);
        answer(op.effect());
        return op;
    }

    DropEffect onOver(double x, double y, DragData data) {
        DragOperation op = drag != null ? drag : enter(x, y, data);
        op.over(x, y);
        return answer(op.effect());
    }

    void onLeave() {
        DragOperation op = drag;
        drag = null;
        if (op != null) op.leave();
        answer("none");
    }

    DropEffect onDrop(double x, double y, DragData data) {
        DragOperation op = drag;
        if (op == null) return dropOutcome = DropEffect.NONE;
        if (!op.effect().equals("none")) materializeForDrop(op.data(), data, view.clock().millis());
        String done = op.drop(x, y);
        drag = null;
        return answer(done);
    }

    private DropEffect answer(String effect) {
        redraw.run();
        return dropOutcome = DropEffect.fromDomName(effect);
    }

    /** 保護段階用のストアをメタデータだけで作る（{@code readString}・{@code readBytes} を呼ばない）。 */
    static DragDataStore fromMetadata(DragData data) {
        DragDataStore store = new DragDataStore(DragDataStore.Mode.PROTECTED);
        store.setEffectAllowedRaw(data.effectAllowedDomName());
        for (String format : data.formats()) {
            store.addPlaceholderString(format);
        }
        for (DragFile file : data.files()) {
            store.addPlaceholderFile(file.mimeType());
        }
        return store;
    }

    /** ドロップ直前に OS 側の遅延データを読んでストアへ実体化する。 */
    static void materializeForDrop(DragDataStore store, DragData data, long defaultNowMs) {
        store.clearAllEntries();
        for (String format : data.formats()) {
            String value = data.readString(format);
            store.putString(format, value != null ? value : "");
        }
        for (DragFile file : data.files()) {
            FilePropertyBag options = new FilePropertyBag()
                    .setType(file.mimeType())
                    .setLastModified(file.modifiedMillis());
            store.addFile(domFile(file, options, defaultNowMs));
        }
    }

    /** 中身を読んだ DOM の {@code File}（読めなければ、読むと {@code NotReadableError} で失敗する {@code File}。空のファイルにはしない）。 */
    private static File domFile(DragFile file, FilePropertyBag options, long defaultNowMs) {
        try {
            return CoreBlob.createFile(List.of(file.readBytes()), file.name(), options, defaultNowMs);
        } catch (java.io.IOException | RuntimeException e) {
            return CoreBlob.createUnreadableFile(file.name(), options, file.size().orElse(0), e);
        }
    }

    /** ビュー内の {@link DragDataStore} を OS 側へ渡す {@link DragData} に変換する。 */
    static DragData toDragData(DragDataStore store) {
        DragData.Builder builder = DragData.builder()
                .allowedEffects(DragData.parseEffectAllowed(store.effectAllowed()));
        for (DragDataStore.Entry entry : store.entries()) {
            if ("string".equals(entry.kind())) {
                String data = entry.stringData();
                builder.string(entry.type(), data != null ? data : "");
            } else if ("file".equals(entry.kind())) {
                File file = entry.fileData();
                if (file == null) continue;
                builder.file(DragFile.of(file.getName(), () -> new java.io.ByteArrayInputStream(bytesOf(file)))
                        .mimeType(file.getType()).modifiedMillis(file.getLastModified()).size(file.getSize()));
            }
        }
        return builder.build();
    }

    private static byte[] bytesOf(File file) throws java.io.IOException {
        try {
            return file.bytes().toCompletableFuture().join();
        } catch (java.util.concurrent.CompletionException e) {
            throw new java.io.IOException("読めない File: " + file.getName(), e.getCause());
        }
    }

}
