package io.github.bulixengine.core.l2_document.css.element_state;

import java.util.List;
import java.util.Map;

/**
 * 問い合わせコンテナの寸法・名前・カスタムプロパティの算出値。
 * 寸法の問い合わせに答えられるのは {@code container-type} が {@code normal} でない要素で、寸法はレイアウトの結果
 * （内容ボックス、px。測っていなければ NaN）。{@code style()} の問い合わせにはどの要素も答えられる。
 */
public record ContainerBox(float width, float height, ContainerType type, List<String> names,
                           Map<String, String> customProperties, boolean vertical) {

    /** 横書きのコンテナ。 */
    public ContainerBox(float width, float height, ContainerType type, List<String> names, Map<String, String> customProperties) {
        this(width, height, type, names, customProperties, false);
    }

    /** 行の寸法（横書きなら幅、縦書きなら高さ。CSS Contain 3 §6.1）。 */
    public float inlineSize() {
        return vertical ? height : width;
    }

    /** ブロックの寸法。 */
    public float blockSize() {
        return vertical ? width : height;
    }

    /** コンテナが無いときの寸法（幅も高さも NaN）。{@code cqw} などの単位はビューポートに戻る。 */
    public static final ContainerBox NONE_SIZE =
            new ContainerBox(Float.NaN, Float.NaN, ContainerType.NORMAL, List.of(), Map.of());

    /** 寸法の問い合わせ（{@code @container (min-width: …)}）に答えられるコンテナか。 */
    public boolean isSizeContainer() {
        return type != ContainerType.NORMAL;
    }

    public boolean hasName(String name) {
        return name.isEmpty() || names.contains(name);
    }
}
