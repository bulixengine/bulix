package io.github.bulixengine.core.l2_document.dom.event_objects;

import io.github.bulixengine.api.dom.DOMException;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.transfer.DataTransfer;
import io.github.bulixengine.api.transfer.DataTransferItem;
import io.github.bulixengine.api.transfer.DataTransferItemList;
import io.github.bulixengine.api.transfer.File;
import io.github.bulixengine.api.transfer.FileList;
import io.github.bulixengine.api.transfer.FunctionStringCallback;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.function.Consumer;
import org.jetbrains.annotations.Nullable;

/**
 * {@link DataTransfer}・{@link DataTransferItemList}・{@link DataTransferItem}・{@link FileList} の実装（HTML §6.11.3。BX-361F）。
 */
public final class CoreDataTransfer implements DataTransfer {

    private @Nullable DragDataStore store;
    private final @Nullable Consumer<Runnable> microtasks;
    private String dropEffect;
    private String detachedEffectAllowed = "none";
    private final Map<DragDataStore.Entry, ItemView> itemViews = new IdentityHashMap<>();
    private final ItemListView items = new ItemListView();
    private final FileListView files = new FileListView();

    /** 既存のドラッグデータストアへ結び付けて作る（DnD イベント配送用）。 */
    public CoreDataTransfer(DragDataStore store, @Nullable Consumer<Runnable> microtasks, String initialDropEffect) {
        this.store = store;
        this.microtasks = microtasks;
        this.dropEffect = DragDataStore.isValidDropEffect(initialDropEffect) ? initialDropEffect : "none";
    }

    /** {@code new DataTransfer()} 用（新規読み書き可能ストア・{@code dropEffect="none"}・{@code effectAllowed="none"}）。 */
    public CoreDataTransfer(@Nullable Consumer<Runnable> microtasks) {
        this.store = new DragDataStore(DragDataStore.Mode.READ_WRITE);
        this.store.setEffectAllowedRaw("none");
        this.microtasks = microtasks;
        this.dropEffect = "none";
    }

    /** イベント配送終了後にストアとの結び付きを切る（HTML §6.11.5）。 */
    public void disassociate() {
        if (store != null) {
            detachedEffectAllowed = store.effectAllowed();
            store = null;
        }
    }

    @Override
    public String getDropEffect() {
        return dropEffect;
    }

    @Override
    public void setDropEffect(String value) {
        if (DragDataStore.isValidDropEffect(value)) {
            this.dropEffect = value;
        }
    }

    @Override
    public String getEffectAllowed() {
        return store != null ? store.effectAllowed() : detachedEffectAllowed;
    }

    @Override
    public void setEffectAllowed(String value) {
        if (store != null && store.mode() == DragDataStore.Mode.READ_WRITE
                && DragDataStore.isValidEffectAllowedForSet(value)) {
            store.setEffectAllowedRaw(value);
        }
    }

    @Override
    public DataTransferItemList getItems() {
        return items;
    }

    @Override
    public void setDragImage(Element image, int x, int y) {
        if (store != null && store.mode() == DragDataStore.Mode.READ_WRITE) {
            store.setDragImage(image, x, y);
        }
    }

    @Override
    public List<String> getTypes() {
        if (store == null || store.mode() == DragDataStore.Mode.DISABLED) return List.of();
        return store.typesList();
    }

    @Override
    public String getData(String format) {
        if (store == null) return "";
        DragDataStore.Mode mode = store.mode();
        if (mode != DragDataStore.Mode.READ_WRITE && mode != DragDataStore.Mode.READ_ONLY) return "";
        boolean convertUrl = format != null && "url".equals(format.toLowerCase(Locale.ROOT));
        String normalized = DragDataStore.normalizeFormat(format);
        for (DragDataStore.Entry e : store.entries()) {
            if ("string".equals(e.kind) && e.type.equals(normalized)) {
                return convertUrl ? DragDataStore.firstUrl(e.stringData) : (e.stringData != null ? e.stringData : "");
            }
        }
        return "";
    }

    @Override
    public void setData(String format, String data) {
        if (store == null || store.mode() != DragDataStore.Mode.READ_WRITE) return;
        store.putString(format, data);
    }

    @Override
    public void clearData() {
        if (store == null || store.mode() != DragDataStore.Mode.READ_WRITE) return;
        List<DragDataStore.Entry> list = store.entries();
        for (int i = list.size() - 1; i >= 0; i--) {
            if ("string".equals(list.get(i).kind)) {
                list.get(i).disable();
                list.remove(i);
            }
        }
    }

    @Override
    public void clearData(String format) {
        if (store == null || store.mode() != DragDataStore.Mode.READ_WRITE) return;
        String normalized = DragDataStore.normalizeFormat(format);
        List<DragDataStore.Entry> list = store.entries();
        for (int i = list.size() - 1; i >= 0; i--) {
            DragDataStore.Entry e = list.get(i);
            if ("string".equals(e.kind) && e.type.equals(normalized)) {
                e.disable();
                list.remove(i);
            }
        }
    }

    @Override
    public FileList getFiles() {
        return files;
    }

    /** {@link DataTransferItem} 実装。ストアから削除されると無効化される。 */
    final class ItemView implements DataTransferItem {
        private final DragDataStore.Entry entry;

        ItemView(DragDataStore.Entry entry) {
            this.entry = entry;
        }

        private @Nullable DragDataStore.Mode liveMode() {
            if (entry.disabled || store == null) return null;
            return store.mode();
        }

        @Override
        public String getKind() {
            return liveMode() == null ? "" : entry.kind;
        }

        @Override
        public String getType() {
            return liveMode() == null ? "" : entry.type;
        }

        @Override
        public void getAsString(@Nullable FunctionStringCallback callback) {
            if (callback == null) return;
            DragDataStore.Mode mode = liveMode();
            if (mode != DragDataStore.Mode.READ_WRITE && mode != DragDataStore.Mode.READ_ONLY) return;
            if (!"string".equals(entry.kind)) return;
            String captured = entry.stringData != null ? entry.stringData : "";
            if (microtasks != null) {
                microtasks.accept(() -> callback.call(captured));
            } else {
                callback.call(captured);
            }
        }

        @Nullable
        @Override
        public File getAsFile() {
            DragDataStore.Mode mode = liveMode();
            if (mode != DragDataStore.Mode.READ_WRITE && mode != DragDataStore.Mode.READ_ONLY) return null;
            return "file".equals(entry.kind) ? entry.fileData : null;
        }
    }

    private ItemView viewOf(DragDataStore.Entry e) {
        return itemViews.computeIfAbsent(e, ItemView::new);
    }

    private final class ItemListView implements DataTransferItemList {
        @Override
        public int getLength() {
            if (store == null || store.mode() == DragDataStore.Mode.DISABLED) return 0;
            return store.entries().size();
        }

        @Nullable
        @Override
        public DataTransferItem item(int index) {
            if (store == null || store.mode() == DragDataStore.Mode.DISABLED) return null;
            List<DragDataStore.Entry> list = store.entries();
            if (index < 0 || index >= list.size()) return null;
            return viewOf(list.get(index));
        }

        @Nullable
        @Override
        public DataTransferItem add(String data, String type) {
            if (store == null || store.mode() != DragDataStore.Mode.READ_WRITE) return null;
            String lower = type == null ? "" : type.toLowerCase(Locale.ROOT);
            for (DragDataStore.Entry e : store.entries()) {
                if ("string".equals(e.kind) && e.type.equals(lower)) {
                    throw new DOMException("An item with type '" + lower + "' already exists in the DataTransferItemList.", "NotSupportedError");
                }
            }
            DragDataStore.Entry entry = new DragDataStore.Entry("string", lower, data != null ? data : "", null);
            store.entries().add(entry);
            return viewOf(entry);
        }

        @Nullable
        @Override
        public DataTransferItem add(File data) {
            if (store == null || store.mode() != DragDataStore.Mode.READ_WRITE || data == null) return null;
            return viewOf(store.addFile(data));
        }

        @Override
        public void remove(int index) {
            if (store == null || store.mode() != DragDataStore.Mode.READ_WRITE) {
                throw new DOMException("The DataTransferItemList is not in read/write mode.", "InvalidStateError");
            }
            List<DragDataStore.Entry> list = store.entries();
            if (index < 0 || index >= list.size()) return;
            list.get(index).disable();
            list.remove(index);
        }

        @Override
        public void clear() {
            if (store == null || store.mode() != DragDataStore.Mode.READ_WRITE) return;
            List<DragDataStore.Entry> list = store.entries();
            for (DragDataStore.Entry e : list) e.disable();
            list.clear();
        }

        @Override
        public Iterator<DataTransferItem> iterator() {
            return new Iterator<>() {
                int i = 0;

                @Override
                public boolean hasNext() {
                    return i < getLength();
                }

                @Override
                public DataTransferItem next() {
                    if (i >= getLength()) throw new NoSuchElementException();
                    return item(i++);
                }
            };
        }
    }

    private final class FileListView implements FileList {
        private List<File> snapshot() {
            if (store == null) return List.of();
            DragDataStore.Mode mode = store.mode();
            if (mode != DragDataStore.Mode.READ_WRITE && mode != DragDataStore.Mode.READ_ONLY) return List.of();
            List<File> out = new ArrayList<>();
            for (DragDataStore.Entry e : store.entries()) {
                if ("file".equals(e.kind) && e.fileData != null) out.add(e.fileData);
            }
            return out;
        }

        @Override
        public int getLength() {
            return snapshot().size();
        }

        @Nullable
        @Override
        public File item(int index) {
            List<File> list = snapshot();
            return index >= 0 && index < list.size() ? list.get(index) : null;
        }

        @Override
        public Iterator<File> iterator() {
            return snapshot().iterator();
        }
    }
}
