package io.github.bulixengine.spi.element;

import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;

/**
 * 描き手（{@link ElementRenderer}）へ描画の側から渡す、要素 1 つの描く枠。値は全て論理の側が確定したもので、DOM・エンジンの内部の型は
 * 含まない。
 *
 * <p><b>保証</b>: 画素の幅と高さは 1 以上、{@link #id} は null でない（無ければ空）、内容の大きさは有限で 0 以上、{@link #attributes} は
 * 変更できない写し（作った後に元の表を変えても変わらない）。</p>
 *
 * <p><b>形</b>（BX-367C）: エンジンが作って渡す値で、後の版で項目が増える（変形・倍率など）。項目を足してもコンストラクタと分解の
 * パターンが変わらないよう record にせず、名前で値を決める {@link #builder} と読み取りのメソッドだけを公開する。比べ方は全ての項目の値
 * （{@link #equals}）。試験で自分で作るときも {@link #builder} を使う。</p>
 */
@ApiStatus.AvailableSince("2.0")
public final class HostDrawSlot {
    private final long element;
    private final String id;
    private final float contentWidth;
    private final float contentHeight;
    private final int pixelWidth;
    private final int pixelHeight;
    private final long version;
    private final Map<String, String> attributes;

    private HostDrawSlot(Builder b) {
        if (b.pixelWidth < 1 || b.pixelHeight < 1) throw new IllegalArgumentException("pixel size must be >= 1: " + b.pixelWidth + "x" + b.pixelHeight);
        if (!Float.isFinite(b.contentWidth) || !Float.isFinite(b.contentHeight) || b.contentWidth < 0f || b.contentHeight < 0f) {
            throw new IllegalArgumentException("content size must be finite and >= 0: " + b.contentWidth + "x" + b.contentHeight);
        }
        element = b.element;
        id = b.id;
        contentWidth = b.contentWidth;
        contentHeight = b.contentHeight;
        pixelWidth = b.pixelWidth;
        pixelHeight = b.pixelHeight;
        version = b.version;
        attributes = Map.copyOf(b.attributes); // 既に Map.copyOf の表なら写さずにそのまま（エンジンは版が変わるときだけ写す）
    }

    /**
     * 枠を作る（試験用。描くときはエンジンが作って渡す）。画素の大きさ（{@link Builder#pixelSize}）は必ず決める。ほかの既定値は id が空、
     * 内容の大きさが 0、版が 0、属性が空。
     *
     * @param element 要素の番号
     */
    public static Builder builder(long element) {
        return new Builder(element);
    }

    /** この枠の値から始める組み立て（一部だけ変えた枠を作る）。 */
    public Builder toBuilder() {
        return new Builder(element).id(id).contentSize(contentWidth, contentHeight).pixelSize(pixelWidth, pixelHeight).version(version)
                .attributes(attributes);
    }

    /** 要素の番号（文書の中で変わらない。描き手が要素ごとの中身を覚える鍵）。 */
    public long element() { return element; }

    /** 要素の作者の {@code id}（箱を作るときに写したもの。無ければ空）。描き手が利用者の状態〈場面のカメラなど〉と結ぶ鍵。BX-365F。 */
    public String id() { return id; }

    /** 内容の矩形の幅（CSS px）。 */
    public float contentWidth() { return contentWidth; }

    /** 内容の矩形の高さ（CSS px）。 */
    public float contentHeight() { return contentHeight; }

    /** 求める画素の幅（内容の矩形にデバイスの拡大〈DPR・変形〉を掛けたもの。1 以上）。 */
    public int pixelWidth() { return pixelWidth; }

    /** 求める画素の高さ（1 以上）。 */
    public int pixelHeight() { return pixelHeight; }

    /**
     * 内容の版: 要素の属性が変わったか、ホストが {@code view.invalidate().paint(handle)} で知らせるたびに増える。同じ版の間は前に返した
     * 中身を返してよい。
     */
    public long version() { return version; }

    /**
     * 要素の属性（箱を作るときに写したもの。名前は小文字。変更できない。{@code id}・{@code class}・{@code style} は含まない: 見た目は
     * CSS が決める）。
     */
    public Map<String, String> attributes() { return attributes; }

    @Override
    public boolean equals(Object o) {
        return o instanceof HostDrawSlot s && element == s.element && id.equals(s.id) && Float.compare(contentWidth, s.contentWidth) == 0
                && Float.compare(contentHeight, s.contentHeight) == 0 && pixelWidth == s.pixelWidth && pixelHeight == s.pixelHeight
                && version == s.version && attributes.equals(s.attributes);
    }

    @Override
    public int hashCode() {
        int h = Long.hashCode(element);
        h = 31 * h + id.hashCode();
        h = 31 * h + Float.hashCode(contentWidth);
        h = 31 * h + Float.hashCode(contentHeight);
        h = 31 * h + pixelWidth;
        h = 31 * h + pixelHeight;
        h = 31 * h + Long.hashCode(version);
        return 31 * h + attributes.hashCode();
    }

    @Override
    public String toString() {
        return "HostDrawSlot[element=" + element + ", id=" + id + ", contentWidth=" + contentWidth + ", contentHeight=" + contentHeight
                + ", pixelWidth=" + pixelWidth + ", pixelHeight=" + pixelHeight + ", version=" + version + ", attributes=" + attributes + "]";
    }

    /** 枠の組み立て（{@link #builder}）。値の検査は {@link #build} で行う。使い回してよいが、スレッドの間で分け合わない。 */
    @ApiStatus.AvailableSince("2.0")
    public static final class Builder {
        private final long element;
        private String id = "";
        private float contentWidth;
        private float contentHeight;
        private int pixelWidth;
        private int pixelHeight;
        private long version;
        private Map<String, String> attributes = Map.of();

        private Builder(long element) {
            this.element = element;
        }

        /** 作者の {@code id}（無ければ空。null は渡さない）。 */
        public Builder id(String id) { this.id = Objects.requireNonNull(id, "id"); return this; }

        /** 内容の矩形の大きさ（CSS px）。 */
        public Builder contentSize(float width, float height) { this.contentWidth = width; this.contentHeight = height; return this; }

        /** 求める画素の大きさ（1 以上）。 */
        public Builder pixelSize(int width, int height) { this.pixelWidth = width; this.pixelHeight = height; return this; }

        public Builder version(long version) { this.version = version; return this; }

        /** 要素の属性（{@link #build} で写す。null の名前・値は渡さない）。 */
        public Builder attributes(Map<String, String> attributes) { this.attributes = Objects.requireNonNull(attributes, "attributes"); return this; }

        /** @throws IllegalArgumentException 画素の大きさが 1 未満か、内容の大きさが有限でないか負 */
        public HostDrawSlot build() {
            return new HostDrawSlot(this);
        }
    }
}
