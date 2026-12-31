package io.github.bulixengine.platform.window;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * OS との間のドラッグ＆ドロップで運ぶデータ一式（不変のメタデータと遅延供給。BX-361G）。
 *
 * <p>保護段階（{@code dragenter} / {@code dragover}）では {@link #formats()}・{@link #files()} のメタデータ・
 * {@link #allowedEffects()} だけを参照し、{@link #readString(String)} や {@link DragFile#readBytes()} は
 * 受け入れられた {@code drop} の直前まで呼ばない。</p>
 */
@ApiStatus.AvailableSince("2.0")
public final class DragData {
    private static final Set<DropEffect> ALL_EFFECTS =
            Collections.unmodifiableSet(EnumSet.of(DropEffect.COPY, DropEffect.MOVE, DropEffect.LINK));

    private final Set<DropEffect> allowedEffects;
    private final Map<String, Supplier<String>> stringEntries;
    private final List<DragFile> files;
    private final List<String> formats;

    private DragData(Set<DropEffect> allowedEffects, Map<String, Supplier<String>> stringEntries, List<DragFile> files) {
        EnumSet<DropEffect> allowed = EnumSet.noneOf(DropEffect.class);
        for (DropEffect e : allowedEffects) {
            if (e != null && e != DropEffect.NONE) allowed.add(e);
        }
        this.allowedEffects = Collections.unmodifiableSet(allowed);
        this.stringEntries = Collections.unmodifiableMap(new LinkedHashMap<>(stringEntries));
        this.files = List.copyOf(files);
        this.formats = List.copyOf(this.stringEntries.keySet());
    }

    /** ドラッグ元が許可した効果の集合（{@link DropEffect#NONE} は含まない）。 */
    public Set<DropEffect> allowedEffects() {
        return allowedEffects;
    }

    /** 文字列項目の形式名一覧（小文字正規化済み・挿入順）。 */
    public List<String> formats() {
        return formats;
    }

    /** 指定した文字列形式を含むか。 */
    public boolean hasFormat(String format) {
        return stringEntries.containsKey(normalizeFormat(format));
    }

    /** 指定した文字列形式の値を遅延読み取りで返す（存在しない形式は {@code null}）。 */
    @Nullable
    public String readString(String format) {
        Supplier<String> supplier = stringEntries.get(normalizeFormat(format));
        if (supplier == null) return null;
        String value = supplier.get();
        return value != null ? value : "";
    }

    /** ファイル項目の一覧（メタデータの参照では中身を読まない）。 */
    public List<DragFile> files() {
        return files;
    }

    /** 文字列項目もファイル項目も空か。 */
    public boolean isEmpty() {
        return stringEntries.isEmpty() && files.isEmpty();
    }

    /** {@link #allowedEffects()} を DOM の {@code DataTransfer#effectAllowed} 文字列へ写す。 */
    public String effectAllowedDomName() {
        boolean copy = allowedEffects.contains(DropEffect.COPY);
        boolean move = allowedEffects.contains(DropEffect.MOVE);
        boolean link = allowedEffects.contains(DropEffect.LINK);
        if (copy && move && link) return "all";
        if (copy && link) return "copyLink";
        if (copy && move) return "copyMove";
        if (link && move) return "linkMove";
        if (copy) return "copy";
        if (move) return "move";
        if (link) return "link";
        return "none";
    }

    /** DOM の {@code effectAllowed} 文字列を効果の集合へ写す。 */
    public static Set<DropEffect> parseEffectAllowed(@Nullable String domName) {
        if (domName == null) return ALL_EFFECTS;
        return switch (domName) {
            case "none" -> Set.of();
            case "copy" -> Set.of(DropEffect.COPY);
            case "move" -> Set.of(DropEffect.MOVE);
            case "link" -> Set.of(DropEffect.LINK);
            case "copyLink" -> Set.of(DropEffect.COPY, DropEffect.LINK);
            case "copyMove" -> Set.of(DropEffect.COPY, DropEffect.MOVE);
            case "linkMove" -> Set.of(DropEffect.LINK, DropEffect.MOVE);
            default -> ALL_EFFECTS;
        };
    }

    /** 文字列だけの {@link DragData}（{@code text/plain}）。 */
    public static DragData ofText(String text) {
        return builder().string("text/plain", text != null ? text : "").build();
    }

    /** URI だけの {@link DragData}（{@code text/uri-list}）。 */
    public static DragData ofUri(String uri) {
        return builder().string("text/uri-list", uri != null ? uri : "").build();
    }

    /** ファイルだけの {@link DragData}（既定で {@link DropEffect#COPY} を許可）。 */
    public static DragData ofFiles(List<DragFile> files) {
        return builder().allowedEffects(EnumSet.of(DropEffect.COPY)).files(files).build();
    }

    /** {@link Builder} を返す。 */
    public static Builder builder() {
        return new Builder();
    }

    private static String normalizeFormat(@Nullable String format) {
        if (format == null) return "";
        String lower = format.toLowerCase(Locale.ROOT);
        if ("text".equals(lower)) return "text/plain";
        if ("url".equals(lower)) return "text/uri-list";
        return lower;
    }

    /** {@link DragData} を組み立てるビルダー。 */
    @ApiStatus.AvailableSince("2.0")
    public static final class Builder {
        private Set<DropEffect> allowed = ALL_EFFECTS;
        private final Map<String, Supplier<String>> strings = new LinkedHashMap<>();
        private final List<DragFile> files = new ArrayList<>();

        private Builder() {}

        public Builder allowedEffects(Set<DropEffect> effects) {
            this.allowed = Objects.requireNonNull(effects, "effects");
            return this;
        }

        public Builder string(String format, String value) {
            Objects.requireNonNull(format, "format");
            String captured = value != null ? value : "";
            strings.put(normalizeFormat(format), () -> captured);
            return this;
        }

        public Builder lazyString(String format, Supplier<String> supplier) {
            Objects.requireNonNull(format, "format");
            Objects.requireNonNull(supplier, "supplier");
            strings.put(normalizeFormat(format), supplier);
            return this;
        }

        public Builder file(DragFile file) {
            files.add(Objects.requireNonNull(file, "file"));
            return this;
        }

        public Builder files(List<DragFile> list) {
            Objects.requireNonNull(list, "files");
            for (DragFile f : list) file(f);
            return this;
        }

        public DragData build() {
            return new DragData(allowed, strings, files);
        }
    }
}
