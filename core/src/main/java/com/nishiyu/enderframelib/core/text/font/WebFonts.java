package com.nishiyu.enderframelib.core.text.font;

import com.nishiyu.enderframelib.core.text.font.sfnt.FontData;
import com.nishiyu.enderframelib.core.text.font.sfnt.MalformedFontException;
import com.nishiyu.enderframelib.core.text.font.sfnt.Woff;
import com.nishiyu.enderframelib.core.text.font.sfnt.Woff2;
import com.nishiyu.enderframelib.core.text.model.FontStyle;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * {@code @font-face} で読み込んだ書体の登録簿。
 *
 * 登録した TTF / OTF は OS の書体と同じ {@link SystemFonts.Face} として {@link SystemFonts} の照合に載るので、
 * 測定（{@link OutlineFontFace}）も描画（{@code OutlineTextRenderer}）も OS の書体と同じ経路を通る。
 * これで OS に依らず（書体ファイルが同じなら）同じ寸法・同じ字形になる。
 * 登録した名前は同名の OS の書体より優先する（CSS Fonts 4 §4.1: {@code @font-face} が先）。
 */
public final class WebFonts {

    private static final Map<String, List<SystemFonts.Face>> BY_FAMILY = new ConcurrentHashMap<>();
    /** 登録・削除のたびに増える。書体の解決結果を覚えている側が、古くなったかを見分ける。 */
    private static volatile int version;

    private WebFonts() {}

    /**
     * 書体ファイルを登録する。書体として読めないファイルは登録せず false。
     *
     * @param family {@code @font-face} の {@code font-family}（大文字小文字を区別しない）
     * @param weight {@code font-weight} 記述子（範囲指定は呼び出し側が下限に直す）
     * @param italic {@code font-style} が {@code italic} / {@code oblique} か
     */
    public static boolean register(String family, byte[] data, int weight, boolean italic) {
        return register(family, data, new Descriptors(weight, italic, FontStyle.NORMAL_STRETCH, null));
    }

    /** {@code @font-face} の照合の記述子（太さ・斜体・幅の百分率・{@code unicode-range}。範囲が無ければ null）。 */
    public record Descriptors(int weight, boolean italic, float stretch, UnicodeRange unicodeRange, String features) {

        /** {@code font-feature-settings} の記述子の無い面。 */
        public Descriptors(int weight, boolean italic, float stretch, UnicodeRange unicodeRange) {
            this(weight, italic, stretch, unicodeRange, null);
        }
    }

    /** 記述子つきで登録する。同じ記述子（範囲も）の面は置き換える（後の規則が勝つ）。 */
    public static boolean register(String family, byte[] data, Descriptors d) {
        int weight = d.weight();
        boolean italic = d.italic();
        if (family == null || family.isBlank() || data == null || data.length == 0) return false;
        String name = family.trim().toLowerCase(Locale.ROOT);
        try {
            // WOFF・WOFF2 は登録の前に 1 度だけ sfnt に戻す（開くたびに Brotli を解かない）
            FontData in = FontData.wrap(data);
            if (Woff.isWoff(in)) data = Woff.decode(in);
            else if (Woff2.isWoff2(in)) data = Woff2.decode(in);
        } catch (MalformedFontException e) {
            return false;
        }
        if (!probe(data)) return false;
        SystemFonts.Face face = new SystemFonts.Face(null, 0, Set.of(name), family.trim() + " (web)",
                Math.clamp(weight, 1, 1000), italic, SystemFonts.widthClassOf(d.stretch()), new SystemFonts.MemoryFont(data), d.unicodeRange(), d.features());
        add(name, face);
        return true;
    }

    /** 同じ記述子の再登録は置き換える（ホットリロードで同じ @font-face が何度も来る）。 */
    private static void add(String name, SystemFonts.Face face) {
        List<SystemFonts.Face> faces = BY_FAMILY.computeIfAbsent(name, k -> new CopyOnWriteArrayList<>());
        faces.removeIf(f -> f.weight() == face.weight() && f.italic() == face.italic() && f.widthClass() == face.widthClass()
                && java.util.Objects.equals(f.unicodeRange(), face.unicodeRange()));
        faces.add(face);
        version++;
    }

    /**
     * 書体ファイルをパスのまま登録する（{@link #register(String, byte[], int, boolean)} のメモリ写しを作らない版）。
     * 書体は OS のメモリマップで読むので、ヒープにバイト列の写しが残らない。
     * 開けない・拡大縮小できない書体は登録せず false。
     */
    public static boolean registerFile(String family, Path file, int weight, boolean italic) {
        return registerFile(family, file, new Descriptors(weight, italic, FontStyle.NORMAL_STRETCH, null));
    }

    public static boolean registerFile(String family, Path file, Descriptors d) {
        if (family == null || family.isBlank() || file == null) return false;
        if (!isUsableFile(file)) return false;
        String name = family.trim().toLowerCase(Locale.ROOT);
        add(name, new SystemFonts.Face(file.toAbsolutePath(), 0, Set.of(name), family.trim() + " (web)",
                Math.clamp(d.weight(), 1, 1000), d.italic(), SystemFonts.widthClassOf(d.stretch()), null, d.unicodeRange(), d.features()));
        return true;
    }

    /** データが拡大縮小できる書体として開けるか（登録はしない）。 */
    public static boolean isUsable(byte[] data) {
        return data != null && data.length > 0 && probe(data);
    }

    /** ファイルが拡大縮小またはカラービットマップの書体として開けるか（登録はしない）。 */
    public static boolean isUsableFile(Path file) {
        if (file == null) return false;
        return LoadedFace.openFont(new SystemFonts.Face(file.toAbsolutePath(), 0, Set.of(), "probe", 400, false, 5)) != null;
    }

    /** データが書体として開けるか。 */
    private static boolean probe(byte[] data) {
        return LoadedFace.openFont(new SystemFonts.Face(null, 0, Set.of(), "probe", 400, false, 5, new SystemFonts.MemoryFont(data))) != null;
    }

    /** 登録した面。無ければ空。 */
    static List<SystemFonts.Face> family(String lowerName) {
        List<SystemFonts.Face> faces = BY_FAMILY.get(lowerName);
        return faces == null ? List.of() : faces;
    }

    public static boolean has(String name) {
        return name != null && !family(name.trim().toLowerCase(Locale.ROOT)).isEmpty();
    }

    static boolean any() {
        return !BY_FAMILY.isEmpty();
    }

    public static int version() {
        return version;
    }

    /** 登録をすべて消す（資源の再読み込み、テスト）。 */
    public static void clear() {
        if (BY_FAMILY.isEmpty()) return;
        List<SystemFonts.Face> removed = new ArrayList<>();
        BY_FAMILY.values().forEach(removed::addAll);
        BY_FAMILY.clear();
        version++;
        LoadedFace.forget(removed);
    }
}
