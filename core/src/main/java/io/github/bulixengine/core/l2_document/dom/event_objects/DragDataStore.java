package io.github.bulixengine.core.l2_document.dom.event_objects;

import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.transfer.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.Nullable;

/**
 * ドラッグデータストア（HTML §6.11.2。BX-361F）。
 * 1 つのドラッグ操作（または合成 {@code DataTransfer}）が保持する項目・モード・許可効果・ドラッグ像を持つ。
 */
public final class DragDataStore {

    /** データの保管段階（HTML §6.11.2 drag data store mode）。 */
    public enum Mode {
        READ_WRITE,
        READ_ONLY,
        PROTECTED,
        DISABLED
    }

    /** ストア内の 1 項目（string または file）。 */
    public static final class Entry {
        final String kind;
        final String type;
        final @Nullable String stringData;
        final @Nullable File fileData;
        boolean disabled;

        Entry(String kind, String type, @Nullable String stringData, @Nullable File fileData) {
            this.kind = kind;
            this.type = type;
            this.stringData = stringData;
            this.fileData = fileData;
        }

        void disable() {
            this.disabled = true;
        }

        public String kind() {
            return kind;
        }

        public String type() {
            return type;
        }

        @Nullable
        public String stringData() {
            return stringData;
        }

        @Nullable
        public File fileData() {
            return fileData;
        }
    }

    private Mode mode;
    private final List<Entry> entries = new ArrayList<>();
    private @Nullable Element dragImageElement;
    private int dragImageX;
    private int dragImageY;
    private String effectAllowed = "uninitialized";
    private String defaultKind = "";

    public DragDataStore(Mode mode) {
        this.mode = mode;
    }

    /** 今の項目だけの写し（元が後で変わっても、終わっても変わらない）。 */
    public DragDataStore copy(Mode mode) {
        DragDataStore out = new DragDataStore(mode);
        for (Entry e : entries) out.entries.add(new Entry(e.kind, e.type, e.stringData, e.fileData));
        return out;
    }

    public Mode mode() {
        return mode;
    }

    public void setMode(Mode mode) {
        this.mode = mode;
    }

    public List<Entry> entries() {
        return entries;
    }

    @Nullable
    public Element dragImageElement() {
        return dragImageElement;
    }

    public int dragImageX() {
        return dragImageX;
    }

    public int dragImageY() {
        return dragImageY;
    }

    public void setDragImage(@Nullable Element image, int x, int y) {
        this.dragImageElement = image;
        this.dragImageX = x;
        this.dragImageY = y;
    }

    public String effectAllowed() {
        return effectAllowed;
    }

    public void setEffectAllowedRaw(String effectAllowed) {
        this.effectAllowed = effectAllowed;
    }

    public String defaultKind() {
        return defaultKind;
    }

    public void setDefaultKind(String defaultKind) {
        this.defaultKind = defaultKind != null ? defaultKind : "";
    }

    /** 文字列項目を設定（同一正規化形式があれば置換、無ければ末尾に追加）。 */
    public void putString(String rawFormat, String data) {
        String format = normalizeFormat(rawFormat);
        String value = data != null ? data : "";
        for (int i = 0; i < entries.size(); i++) {
            Entry e = entries.get(i);
            if ("string".equals(e.kind) && e.type.equals(format)) {
                Entry replaced = new Entry("string", format, value, null);
                e.disable();
                entries.set(i, replaced);
                return;
            }
        }
        entries.add(new Entry("string", format, value, null));
    }

    /** ファイル項目を追加する。 */
    public Entry addFile(File file) {
        String type = file.getType() != null ? file.getType().toLowerCase(Locale.ROOT) : "";
        Entry entry = new Entry("file", type, null, file);
        entries.add(entry);
        return entry;
    }

    /** 保護段階用の文字列プレースホルダを追加する（形式名だけを保持し、実体はドロップ直前に埋める）。 */
    public void addPlaceholderString(String rawFormat) {
        String format = normalizeFormat(rawFormat);
        for (Entry e : entries) {
            if ("string".equals(e.kind) && e.type.equals(format)) return;
        }
        entries.add(new Entry("string", format, "", null));
    }

    /** 保護段階用のファイルプレースホルダを追加する（{@code types} に {@code "Files"}、{@code items} に型だけを公開）。 */
    public void addPlaceholderFile(@Nullable String mimeType) {
        String type = mimeType != null ? mimeType.toLowerCase(Locale.ROOT) : "";
        entries.add(new Entry("file", type, null, null));
    }

    /** すべての項目を無効化して取り除く（ドロップ直前の実体化用）。 */
    public void clearAllEntries() {
        for (Entry e : entries) e.disable();
        entries.clear();
    }

    /** 形式名の正規化（HTML §6.11.3: ASCII 小文字化、{@code text}→{@code text/plain}、{@code url}→{@code text/uri-list}）。 */
    public static String normalizeFormat(String format) {
        String lower = format == null ? "" : format.toLowerCase(Locale.ROOT);
        if ("text".equals(lower)) return "text/plain";
        if ("url".equals(lower)) return "text/uri-list";
        return lower;
    }

    /** {@code dropEffect} に代入可能な 4 値か（大文字小文字を区別）。 */
    public static boolean isValidDropEffect(@Nullable String v) {
        if (v == null) return false;
        return switch (v) {
            case "none", "copy", "link", "move" -> true;
            default -> false;
        };
    }

    /** {@code effectAllowed} に代入可能な 8 値か（{@code uninitialized} は代入不可）。 */
    public static boolean isValidEffectAllowedForSet(@Nullable String v) {
        if (v == null) return false;
        return switch (v) {
            case "none", "copy", "copyLink", "copyMove", "link", "linkMove", "move", "all" -> true;
            default -> false;
        };
    }

    /** {@code effectAllowed} が {@code dropEffect} を許可するか（HTML §6.11.5）。 */
    public static boolean isEffectAllowed(String effectAllowed, String dropEffect) {
        if ("none".equals(dropEffect)) return true;
        if (effectAllowed == null) return false;
        return switch (effectAllowed) {
            case "uninitialized", "all" -> true;
            case "copy" -> "copy".equals(dropEffect);
            case "link" -> "link".equals(dropEffect);
            case "move" -> "move".equals(dropEffect);
            case "copyLink" -> "copy".equals(dropEffect) || "link".equals(dropEffect);
            case "copyMove" -> "copy".equals(dropEffect) || "move".equals(dropEffect);
            case "linkMove" -> "link".equals(dropEffect) || "move".equals(dropEffect);
            default -> false;
        };
    }

    /** {@code effectAllowed} と修飾キーから {@code dragover} 前の初期 {@code dropEffect} を決める（HTML §6.11.5）。 */
    public static String initialDropEffect(String effectAllowed, boolean ctrl, boolean shift, boolean alt) {
        if ("none".equals(effectAllowed)) return "none";
        if (ctrl && shift && isEffectAllowed(effectAllowed, "link")) return "link";
        if (ctrl && isEffectAllowed(effectAllowed, "copy")) return "copy";
        if (shift && isEffectAllowed(effectAllowed, "move")) return "move";
        if (alt && isEffectAllowed(effectAllowed, "link")) return "link";
        return switch (effectAllowed == null ? "uninitialized" : effectAllowed) {
            case "copy", "copyLink", "copyMove", "all", "uninitialized" -> "copy";
            case "link", "linkMove" -> "link";
            case "move" -> "move";
            default -> "none";
        };
    }

    /** 文字列項目から形式一覧（重複除去・挿入順）と {@code "Files"} を組み立てる。 */
    public List<String> typesList() {
        List<String> out = new ArrayList<>();
        boolean hasFile = false;
        for (Entry e : entries) {
            if ("string".equals(e.kind)) {
                if (!out.contains(e.type)) out.add(e.type);
            } else if ("file".equals(e.kind)) {
                hasFile = true;
            }
        }
        if (hasFile) out.add("Files");
        return List.copyOf(out);
    }

    /** {@code text/plain} が含まれるか。 */
    public boolean hasPlainText() {
        for (Entry e : entries) {
            if ("string".equals(e.kind) && "text/plain".equals(e.type)) return true;
        }
        return false;
    }

    /** {@code text/plain} の文字列（無ければ null）。 */
    @Nullable
    public String plainText() {
        for (Entry e : entries) {
            if ("string".equals(e.kind) && "text/plain".equals(e.type)) return e.stringData;
        }
        return null;
    }

    /** 現在の {@code text/uri-list} からコメント行（{@code #}）を除いた最初の非空行を返す。 */
    static String firstUrl(@Nullable String uriList) {
        if (uriList == null || uriList.isEmpty()) return "";
        String[] lines = uriList.replace("\r\n", "\n").replace('\r', '\n').split("\n");
        for (String line : lines) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty() && !trimmed.startsWith("#")) return trimmed;
        }
        return "";
    }
}
