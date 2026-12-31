package io.github.bulixengine.core.l1_base.text.text_types;

/**
 * 折り返しの厳しさ。CSS の {@code line-break}（CSS Text 3 §5.3。BX-345）に対応する。
 *
 * <p>{@code AUTO} は {@code STRICT} と同じ規則（小書きの仮名・長音の手前で割らない。ICU の既定と同じ）。{@code NORMAL} は小書きの仮名・
 * 長音・和文のハイフン（{@code 〜}・{@code ゠}・{@code ‐}・{@code –}）の手前で割れる。{@code LOOSE} はさらに踊り字・中黒などの中点の
 * 約物・リーダーの間・幅の広い接尾の記号の手前と接頭の記号の後ろで割れる。{@code ANYWHERE} は書記素のまとまりごとに割れる。</p>
 */
public enum LineBreak {
    AUTO, LOOSE, NORMAL, STRICT, ANYWHERE
}
