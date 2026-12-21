package io.github.bulixengine.extension;

import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;

/**
 * 字形をホストが描く文字の片 1 つ（{@link HostFont#draw}）。値は全て論理の側が確定したもので、DOM・エンジンの内部の型は含まない。
 * 座標は片の矩形の左上を原点にした CSS px。
 *
 * <p><b>形</b>（M6f-7H-3）: エンジンが作って渡す値で、後の版で項目が増える（太さ・字間・装飾の色など）。record にすると項目を足すたびに
 * コンストラクタと分解のパターンが変わり、同じ型の項目（{@code bold}・{@code italic} など）の取り違えも型で止まらないので、名前で値を
 * 決める {@link #builder} と読み取りのメソッドだけを公開する。比べ方は全ての項目の値（{@link #equals}）。試験で自分で作るときも
 * {@link #builder} を使う。</p>
 */
@ApiStatus.AvailableSince("2.0")
public final class HostTextRun {
    private final String text;
    private final String family;
    private final float fontSize;
    private final float baseline;
    private final int color;
    private final boolean bold;
    private final boolean italic;
    private final boolean shadow;
    private final boolean underline;
    private final boolean lineThrough;
    private final float width;
    private final float height;
    private final int pixelWidth;
    private final int pixelHeight;

    private HostTextRun(Builder b) {
        if (!Float.isFinite(b.fontSize) || b.fontSize < 0f) throw new IllegalArgumentException("fontSize must be finite and >= 0: " + b.fontSize);
        if (!Float.isFinite(b.baseline)) throw new IllegalArgumentException("baseline must be finite: " + b.baseline);
        if (!Float.isFinite(b.width) || !Float.isFinite(b.height) || b.width < 0f || b.height < 0f) {
            throw new IllegalArgumentException("size must be finite and >= 0: " + b.width + "x" + b.height);
        }
        if (b.pixelWidth < 0 || b.pixelHeight < 0) throw new IllegalArgumentException("pixel size must be >= 0: " + b.pixelWidth + "x" + b.pixelHeight);
        text = b.text;
        family = b.family;
        fontSize = b.fontSize;
        baseline = b.baseline;
        color = b.color;
        bold = b.bold;
        italic = b.italic;
        shadow = b.shadow;
        underline = b.underline;
        lineThrough = b.lineThrough;
        width = b.width;
        height = b.height;
        pixelWidth = b.pixelWidth;
        pixelHeight = b.pixelHeight;
    }

    /**
     * 片を作る（試験やホストの側の下ごしらえ用。描くときはエンジンが作って渡す）。決めていない項目は既定値: 大きさ 16 px、色は不透明の黒、
     * ほかは 0 と偽。
     *
     * @param text   描く文字（論理の順）
     * @param family 書体を選んだ {@code font-family} の名前
     */
    public static Builder builder(String text, String family) {
        return new Builder(Objects.requireNonNull(text, "text"), Objects.requireNonNull(family, "family"));
    }

    /** この片の値から始める組み立て（一部だけ変えた片を作る）。 */
    public Builder toBuilder() {
        return new Builder(text, family).fontSize(fontSize).baseline(baseline).color(color).bold(bold).italic(italic).shadow(shadow)
                .underline(underline).lineThrough(lineThrough).size(width, height).pixelSize(pixelWidth, pixelHeight);
    }

    /** 描く文字（論理の順。{@code &nbsp;} は空白にしてある）。 */
    public String text() { return text; }

    /** この書体を選んだ {@code font-family} の名前（小文字・引用符なし）。 */
    public String family() { return family; }

    /** {@code font-size}（CSS px。0 以上）。 */
    public float fontSize() { return fontSize; }

    /** ベースラインの位置（片の上からの CSS px）。 */
    public float baseline() { return baseline; }

    /** 文字の色（ARGB。アルファは不透明度を掛ける前の値）。 */
    public int color() { return color; }

    /** 太字（{@code font-weight} が 600 以上）。 */
    public boolean bold() { return bold; }

    /** 斜体。 */
    public boolean italic() { return italic; }

    /** 文字の影を描くか（{@code text-shadow} がある）。 */
    public boolean shadow() { return shadow; }

    /** 下線。 */
    public boolean underline() { return underline; }

    /** 取り消し線。 */
    public boolean lineThrough() { return lineThrough; }

    /** 片の矩形の幅（CSS px。0 以上）。 */
    public float width() { return width; }

    /** 片の矩形の高さ（CSS px。0 以上）。 */
    public float height() { return height; }

    /** 求める画素の幅（片の幅にデバイスの拡大を掛けたもの。0 以上）。 */
    public int pixelWidth() { return pixelWidth; }

    /** 求める画素の高さ（0 以上）。 */
    public int pixelHeight() { return pixelHeight; }

    @Override
    public boolean equals(Object o) {
        return o instanceof HostTextRun r && text.equals(r.text) && family.equals(r.family) && Float.compare(fontSize, r.fontSize) == 0
                && Float.compare(baseline, r.baseline) == 0 && color == r.color && bold == r.bold && italic == r.italic && shadow == r.shadow
                && underline == r.underline && lineThrough == r.lineThrough && Float.compare(width, r.width) == 0
                && Float.compare(height, r.height) == 0 && pixelWidth == r.pixelWidth && pixelHeight == r.pixelHeight;
    }

    @Override
    public int hashCode() {
        int h = text.hashCode();
        h = 31 * h + family.hashCode();
        h = 31 * h + Float.hashCode(fontSize);
        h = 31 * h + Float.hashCode(baseline);
        h = 31 * h + color;
        h = 31 * h + (bold ? 1 : 0) + (italic ? 2 : 0) + (shadow ? 4 : 0) + (underline ? 8 : 0) + (lineThrough ? 16 : 0);
        h = 31 * h + Float.hashCode(width);
        h = 31 * h + Float.hashCode(height);
        h = 31 * h + pixelWidth;
        return 31 * h + pixelHeight;
    }

    @Override
    public String toString() {
        return "HostTextRun[text=" + text + ", family=" + family + ", fontSize=" + fontSize + ", baseline=" + baseline + ", color="
                + Integer.toHexString(color) + ", bold=" + bold + ", italic=" + italic + ", shadow=" + shadow + ", underline=" + underline
                + ", lineThrough=" + lineThrough + ", width=" + width + ", height=" + height + ", pixelWidth=" + pixelWidth
                + ", pixelHeight=" + pixelHeight + "]";
    }

    /** 片の組み立て（{@link #builder}）。値の検査は {@link #build} で行う。使い回してよいが、スレッドの間で分け合わない。 */
    @ApiStatus.AvailableSince("2.0")
    public static final class Builder {
        private final String text;
        private final String family;
        private float fontSize = 16f;
        private float baseline;
        private int color = 0xFF000000;
        private boolean bold;
        private boolean italic;
        private boolean shadow;
        private boolean underline;
        private boolean lineThrough;
        private float width;
        private float height;
        private int pixelWidth;
        private int pixelHeight;

        private Builder(String text, String family) {
            this.text = text;
            this.family = family;
        }

        public Builder fontSize(float fontSize) { this.fontSize = fontSize; return this; }

        public Builder baseline(float baseline) { this.baseline = baseline; return this; }

        public Builder color(int argb) { this.color = argb; return this; }

        public Builder bold(boolean bold) { this.bold = bold; return this; }

        public Builder italic(boolean italic) { this.italic = italic; return this; }

        public Builder shadow(boolean shadow) { this.shadow = shadow; return this; }

        public Builder underline(boolean underline) { this.underline = underline; return this; }

        public Builder lineThrough(boolean lineThrough) { this.lineThrough = lineThrough; return this; }

        /** 片の矩形の大きさ（CSS px）。 */
        public Builder size(float width, float height) { this.width = width; this.height = height; return this; }

        /** 求める画素の大きさ。 */
        public Builder pixelSize(int width, int height) { this.pixelWidth = width; this.pixelHeight = height; return this; }

        /** @throws IllegalArgumentException 大きさが有限でないか負 */
        public HostTextRun build() {
            return new HostTextRun(this);
        }
    }
}
