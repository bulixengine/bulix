package io.github.bulixengine.host;


import java.nio.file.Path;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * 面に持ち込む書体 1 つ（TTF / OTF）。{@code font-family} にこの名前を書くと、同名の OS の書体より先に使われる。
 * {@code data} か {@code file} のどちらか 1 つを持つ（{@link #of}）。項目は後の版で増えるので record にしない（M6f-10）。
 *
 * <p><b>配列と比べ方</b>: {@code data} は写さずに持ち、{@link #equals} は配列の中身でなく参照の同一性で比べる。ビューを作った後に
 * 配列を書き換えない（エンジンは作るときに読む）。</p>
 */
@ApiStatus.AvailableSince("2.0")
public final class ViewFont {
    private final String family;
    private final byte @Nullable [] data;
    private final @Nullable Path file;
    private final int weight;
    private final boolean italic;

    private ViewFont(String family, byte @Nullable [] data, @Nullable Path file, int weight, boolean italic) {
        if (family == null || family.isBlank()) throw new IllegalArgumentException("family");
        if (weight < 1 || weight > 1000) throw new IllegalArgumentException("weight must be 1..1000");
        this.family = family;
        this.data = data;
        this.file = file;
        this.weight = weight;
        this.italic = italic;
    }

    public String family() { return family; }

    /** 書体の中身（ファイルから作ったなら null）。 */
    public byte @Nullable [] data() { return data; }

    /** 書体のファイル（中身から作ったなら null）。 */
    public @Nullable Path file() { return file; }

    /** 太さ（1〜1000）。 */
    public int weight() { return weight; }

    public boolean italic() { return italic; }

    public static ViewFont of(String family, byte[] data) {
        return new ViewFont(family, java.util.Objects.requireNonNull(data, "data"), null, 400, false);
    }

    public static ViewFont of(String family, Path file) {
        return new ViewFont(family, null, java.util.Objects.requireNonNull(file, "file"), 400, false);
    }

    /** 太さと斜体を指定した版（同じ名前で太字・斜体の面を足すとき）。 */
    public ViewFont withStyle(int weight, boolean italic) {
        return new ViewFont(family, data, file, weight, italic);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ViewFont f && family.equals(f.family) && data == f.data && java.util.Objects.equals(file, f.file)
                && weight == f.weight && italic == f.italic;
    }

    @Override
    public int hashCode() {
        return java.util.Objects.hash(family, System.identityHashCode(data), file, weight, italic);
    }

    @Override
    public String toString() {
        return "ViewFont[" + family + " " + weight + (italic ? " italic" : "") + ", " + (file != null ? file : data.length + " bytes") + "]";
    }
}
