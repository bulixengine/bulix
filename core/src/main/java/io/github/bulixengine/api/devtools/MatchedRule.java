package io.github.bulixengine.api.devtools;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * 要素に掛かった宣言の組の 1 つ（カスケードが重ねる順。{@link ElementReport#rules}）。
 *
 * @param source       出どころ
 * @param selector     規則の選択子（{@link Source#RULE} のときだけ）
 * @param origin       オリジン
 * @param layer        {@code @layer} の名前の道筋（層の無い規則は空）
 * @param important    {@code !important} の組か
 * @param declarations 有効な宣言（名前 → 書いた値。不正な値で読み飛ばした宣言は入らない）
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.Experimental
public record MatchedRule(Source source, @Nullable String selector, Origin origin, List<String> layer, boolean important,
        Map<String, String> declarations) {

    /** 組の出どころ。 */
    public enum Source { RULE, STYLE_ATTRIBUTE, PRESENTATIONAL_HINTS }

    /** カスケードのオリジン。 */
    public enum Origin { USER_AGENT, USER, AUTHOR }

    public MatchedRule {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(origin, "origin");
        layer = List.copyOf(layer);
        declarations = Map.copyOf(declarations);
    }
}
