package io.github.bulixengine.common.input;

import io.github.bulixengine.common.view.EngineView;
import io.github.bulixengine.core.dom.node.CoreBlob;
import io.github.bulixengine.core.dom.node.CoreDataTransfer;
import io.github.bulixengine.core.dom.node.CoreDragEvent;
import io.github.bulixengine.core.dom.node.DomWindow;
import io.github.bulixengine.core.dom.node.DragDataStore;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.platform.window.DragData;
import io.github.bulixengine.platform.window.DragFile;
import io.github.bulixengine.platform.window.DropEffect;
import io.github.bulixengine.platform.window.KeyCodes;
import io.github.bulixengine.web.File;
import io.github.bulixengine.web.FilePropertyBag;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * 窓の契約（{@link DragData}・{@link DragFile}）とコアの {@link DragDataStore} の変換・
 * OS との間の外部ドラッグ状態管理（M6f-3G）。
 *
 * <p>内部ドラッグ（{@link DragController}）とは状態を分離し、自己ドロップ時も元の {@code sourceNode} を保持する。
 * 保護段階（{@link #fromMetadata}）では文字列・ファイルの中身を絶対に読まず、形式名とファイルの MIME 型だけを登録する。
 * 受け入れられた {@code drop} の直前（{@link #materializeForDrop}）にだけ中身を読む。</p>
 */
final class ExternalDragBridge {
    private final EngineView view;
    private final TextEditController edit;
    private final InputFocus focus;
    private final Runnable redraw;
    private final BiFunction<Double, Double, HtmlNode> hitElement;
    private final Supplier<DomWindow> docWindow;

    // 進行中のドラッグ（OS・外部ホストから流入）
    private boolean external;
    private @Nullable DragDataStore externalStore;
    private @Nullable HtmlNode externalTarget;
    private double externalX, externalY;
    private String externalEffect = "none";
    private DropEffect dropOutcome = DropEffect.NONE;

    // OS への引き渡し（ビューごとの状態）
    private boolean windowAttached;
    private @Nullable Predicate<DragData> externalDragHandler;
    private final AtomicReference<DragData> pendingOutgoingDrag = new AtomicReference<>();

    ExternalDragBridge(EngineView view, TextEditController edit, InputFocus focus, Runnable redraw,
                       BiFunction<Double, Double, HtmlNode> hitElement, Supplier<DomWindow> docWindow) {
        this.view = view;
        this.edit = edit;
        this.focus = focus;
        this.redraw = redraw;
        this.hitElement = hitElement;
        this.docWindow = docWindow;
    }

    @Nullable
    DragSnapshot snapshotIfActive() {
        if (!external || externalStore == null) return null;
        return new DragSnapshot(true, null, externalStore.typesList(), externalEffect,
                externalStore.effectAllowed(), DragSnapshot.cursorFor(externalEffect));
    }

    DropEffect dropOutcome() { return dropOutcome; }
    void setWindowAttached(boolean attached) { this.windowAttached = attached; }
    void setExternalDragHandler(@Nullable Predicate<DragData> handler) { this.externalDragHandler = handler; }
    boolean canHandoffToOs() { return windowAttached || externalDragHandler != null; }
    @Nullable DragData takeOutgoingDrag() { return pendingOutgoingDrag.getAndSet(null); }
    void clearPendingOutgoing() { pendingOutgoingDrag.set(null); }

    boolean handoff(DragDataStore store) {
        DragData out = toDragData(store);
        if (externalDragHandler != null) return externalDragHandler.test(out);
        pendingOutgoingDrag.set(out);
        return true;
    }

    void clear() {
        clearExternal();
        pendingOutgoingDrag.set(null);
        dropOutcome = DropEffect.NONE;
    }

    DropEffect onEnter(double x, double y, int mods, DragData data) {
        boolean ctrl = (mods & KeyCodes.MOD_CONTROL) != 0;
        boolean shift = (mods & KeyCodes.MOD_SHIFT) != 0;
        boolean alt = (mods & KeyCodes.MOD_ALT) != 0;
        boolean meta = (mods & KeyCodes.MOD_SUPER) != 0;
        external = true;
        externalStore = fromMetadata(data);
        externalTarget = hitElement.apply(x, y);
        externalX = x;
        externalY = y;
        String init = DragDataStore.initialDropEffect(externalStore.effectAllowed(), ctrl, shift, alt);
        String edDef = DragSnapshot.editableDefaultFor(externalStore, false, ctrl);
        externalEffect = externalTarget != null
                ? evaluateTarget("dragenter", externalStore, docWindow.get(), externalTarget, null,
                        x, y, ctrl, shift, alt, meta, init, edDef)
                : "none";
        dropOutcome = DropEffect.fromDomName(externalEffect);
        redraw.run();
        return dropOutcome;
    }

    DropEffect onOver(double x, double y, int mods, DragData data) {
        if (!external || externalStore == null) {
            onEnter(x, y, mods, data);
        }
        boolean ctrl = (mods & KeyCodes.MOD_CONTROL) != 0;
        boolean shift = (mods & KeyCodes.MOD_SHIFT) != 0;
        boolean alt = (mods & KeyCodes.MOD_ALT) != 0;
        boolean meta = (mods & KeyCodes.MOD_SUPER) != 0;
        externalX = x;
        externalY = y;
        HtmlNode immediate = hitElement.apply(x, y);
        String init = DragDataStore.initialDropEffect(externalStore.effectAllowed(), ctrl, shift, alt);
        String edDef = DragSnapshot.editableDefaultFor(externalStore, false, ctrl);
        if (immediate != externalTarget) {
            if (immediate != null) {
                evaluateTarget("dragenter", externalStore, docWindow.get(), immediate, externalTarget,
                        x, y, ctrl, shift, alt, meta, init, edDef);
            }
            if (externalTarget != null) {
                dispatchLeave(externalStore, docWindow.get(), externalTarget, immediate,
                        x, y, ctrl, shift, alt, meta);
            }
            externalTarget = immediate;
        }
        externalEffect = externalTarget != null
                ? evaluateTarget("dragover", externalStore, docWindow.get(), externalTarget, null,
                        x, y, ctrl, shift, alt, meta, init, edDef)
                : "none";
        dropOutcome = DropEffect.fromDomName(externalEffect);
        redraw.run();
        return dropOutcome;
    }

    void onLeave(boolean ctrl, boolean shift, boolean alt, boolean meta) {
        if (external && externalStore != null && externalTarget != null) {
            dispatchLeave(externalStore, docWindow.get(), externalTarget, null,
                    externalX, externalY, ctrl, shift, alt, meta);
        }
        clearExternal();
        dropOutcome = DropEffect.NONE;
        redraw.run();
    }

    DropEffect onDrop(double x, double y, int mods, DragData data) {
        boolean ctrl = (mods & KeyCodes.MOD_CONTROL) != 0;
        boolean shift = (mods & KeyCodes.MOD_SHIFT) != 0;
        boolean alt = (mods & KeyCodes.MOD_ALT) != 0;
        boolean meta = (mods & KeyCodes.MOD_SUPER) != 0;
        if (!external || externalStore == null) {
            dropOutcome = DropEffect.NONE;
            return dropOutcome;
        }
        DropEffect result = DropEffect.NONE;
        if (externalTarget != null && !"none".equals(externalEffect)) {
            result = dispatchDrop(view, edit, focus, externalStore, docWindow.get(), externalTarget,
                    x, y, ctrl, shift, alt, meta, externalEffect, data);
        } else if (externalTarget != null) {
            dispatchLeave(externalStore, docWindow.get(), externalTarget, null,
                    x, y, ctrl, shift, alt, meta);
        }
        dropOutcome = result;
        clearExternal();
        redraw.run();
        return result;
    }

    private void clearExternal() {
        external = false;
        externalStore = null;
        externalTarget = null;
        externalEffect = "none";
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

    private static String evaluateTarget(String type, DragDataStore store, @Nullable DomWindow win, HtmlNode target,
                                         @Nullable HtmlNode related, double x, double y,
                                         boolean ctrl, boolean shift, boolean alt, boolean meta,
                                         String initEffect, String editableDefault) {
        store.setMode(DragDataStore.Mode.PROTECTED);
        CoreDataTransfer dt = new CoreDataTransfer(store, win, initEffect);
        CoreDragEvent ev = CoreDragEvent.trusted(type, x, y, 0, 1, ctrl, shift, alt, meta, related, dt);
        target.dispatchEvent(ev);
        String requested = dt.getDropEffect();
        dt.disassociate();
        if (ev.isDefaultPrevented()) {
            return DragDataStore.isEffectAllowed(store.effectAllowed(), requested) ? requested : "none";
        }
        if (DragTextEdit.editableDropTarget(target) != null && store.hasPlainText()) {
            return editableDefault;
        }
        return "none";
    }

    private static DropEffect dispatchDrop(EngineView view, TextEditController edit, InputFocus focus,
                                           DragDataStore store, @Nullable DomWindow win, HtmlNode target,
                                           double x, double y, boolean ctrl, boolean shift, boolean alt, boolean meta,
                                           String effect, DragData data) {
        materializeForDrop(store, data, view.clock().millis());
        store.setMode(DragDataStore.Mode.READ_ONLY);
        CoreDataTransfer dt = new CoreDataTransfer(store, win, effect);
        CoreDragEvent ev = CoreDragEvent.trusted("drop", x, y, 0, 0, ctrl, shift, alt, meta, null, dt);
        target.dispatchEvent(ev);
        String chosen = dt.getDropEffect();
        dt.disassociate();

        String finalEffect = "none";
        if (ev.isDefaultPrevented()) {
            finalEffect = DragDataStore.isValidDropEffect(chosen) ? chosen : effect;
        } else {
            HtmlNode editable = DragTextEdit.editableDropTarget(target);
            String plain = store.plainText();
            if (editable != null && plain != null && !plain.isEmpty()
                    && DragTextEdit.performDrop(view, edit, focus, editable, x, y, plain, effect, null)) {
                finalEffect = effect;
            }
        }
        return DropEffect.fromDomName(finalEffect);
    }

    private static void dispatchLeave(DragDataStore store, @Nullable DomWindow win, HtmlNode target,
                                      @Nullable HtmlNode related, double x, double y,
                                      boolean ctrl, boolean shift, boolean alt, boolean meta) {
        store.setMode(DragDataStore.Mode.PROTECTED);
        CoreDataTransfer dt = new CoreDataTransfer(store, win, "none");
        CoreDragEvent ev = CoreDragEvent.trusted("dragleave", x, y, 0, 1, ctrl, shift, alt, meta, related, dt);
        target.dispatchEvent(ev);
        dt.disassociate();
    }
}
