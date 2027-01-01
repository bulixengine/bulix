package io.github.bulixengine.api.devtools;

import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.api.frame.ElementHandle;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * 1 つの要素の診断（{@link Inspector#element}）。座標はビューの左上が原点の CSS px。
 *
 * @param selector        {@code div#main.card}（タグ・id・class）
 * @param borderBox       border box（変形の前。{@code getBoundingClientRect} と同じ座標）
 * @param margin          margin の幅
 * @param border          border の幅
 * @param padding         padding の幅
 * @param containingBlock 包含ブロックを作る要素（CSS 2 §10.1 を算出スタイルで辿る。初期包含ブロックなら null）
 * @param fragments       断片（行や段に分かれた箱ごとの矩形。{@code getClientRects} と同じ）
 * @param rules           掛かった宣言の組（カスケードが重ねる順。後ろの組が勝つ）
 * @param declarations    宣言の名前ごとに勝った宣言（ショートハンドが後から上書きしたロングハンドは入らない）
 * @param layer           描く層
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.Experimental
public record ElementReport(String selector, DOMRect borderBox, BoxEdges margin, BoxEdges border, BoxEdges padding,
        @Nullable ElementHandle containingBlock, List<DOMRect> fragments, List<MatchedRule> rules,
        Map<String, Declaration> declarations, LayerReport layer) {

    public ElementReport {
        Objects.requireNonNull(selector, "selector");
        Objects.requireNonNull(borderBox, "borderBox");
        fragments = List.copyOf(fragments);
        rules = List.copyOf(rules);
        declarations = java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(declarations));
        Objects.requireNonNull(layer, "layer");
    }
}
