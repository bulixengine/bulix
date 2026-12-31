package io.github.bulixengine.core.l2_document.css.stylesheet.declaration_block;

import io.github.bulixengine.core.l2_document.css.property_grammar.DeclarationCheck;
import io.github.bulixengine.core.l2_document.css.computed_style.Shorthands;
import io.github.bulixengine.core.l2_document.css.computed_style.SpecifiedValue;
import io.github.bulixengine.core.l2_document.css.css_syntax.ParsedValue;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 宣言の解析の結果の記憶（BX-240B。計画書 §2.3 の L1 の行）: {@code (プロパティ, 値の字句)} → 型付きの値（{@link SpecifiedValue}）・
 * 解析のときに展開したロングハンド（{@link Shorthands.Expansion}）。どちらも鍵だけで決まる不変の値。置き場は文書のシート
 * （{@code StyleSheet}）で、プロセスで共有しない（要素ごとの展開の静的な記憶 {@code ShorthandPlan.CACHE} を置き換えた）。
 * 要素ごとの {@code style} 属性は要素の数だけ解析するので、同じ宣言を書いた要素が値と展開を共有する。上限 {@link #LIMIT} 件を
 * 超えたら空にする（使い回しが無くなるだけで、答えは変わらない）。複数のスレッドが同じ文書を解いてもよい。
 */
public final class DeclarationMemo implements Shorthands.Memo {
    static final int LIMIT = 4096;

    /** 比べ方を手で書くのは、最初の頁で必ず呼ばれるから（record の自動の物は、初めて呼ぶと JVM がクラスを作り、起動が遅くなる）。 */
    private record Key(int id, String text) {
        @Override
        public boolean equals(Object o) {
            return this == o || o instanceof Key k && id == k.id && text.equals(k.text);
        }

        @Override
        public int hashCode() {
            return 31 * text.hashCode() + id;
        }
    }

    private final ConcurrentHashMap<Key, Object> entries = new ConcurrentHashMap<>();

    /** 添字 {@code id} のプロパティの読んだ値 {@code value}（{@link SpecifiedValue#of} と同じ値。鍵は字句）。 */
    @Override
    public SpecifiedValue value(int id, ParsedValue value) {
        return (SpecifiedValue) lookup(new Key(id, value.text()), k -> SpecifiedValue.of(id, value));
    }

    /** ショートハンド {@code id} の読んだ値 {@code value} の展開（{@link Shorthands#expand} と同じ値。ロングハンドの値もここから引く）。 */
    Shorthands.Expansion expansion(int id, ParsedValue value) {
        return (Shorthands.Expansion) lookup(new Key(-2 - id, value.text()), k -> Shorthands.expand(id, value, this));
    }

    /**
     * {@code var()} を置き換えた後のショートハンド {@code id} の値 {@code text} の展開（{@link Shorthands#expandSubstituted}）。置き換えた
     * 字句は新しい字句なので、記憶に無いときだけ 1 回読む。
     */
    @Override
    public Shorthands.Expansion substitutedExpansion(int id, String text) {
        return (Shorthands.Expansion) lookup(new Key(Integer.MIN_VALUE + 1 + id, text),
                k -> Shorthands.expandSubstituted(id, readSubstituted(text), this));
    }

    /**
     * {@code var()} を置き換えた後の添字 {@code id} の値 {@code text} の型付きの値。受け取れない値は {@code unset}（算出のときに無効。
     * CSS Variables 1 §3.1）。{@link #substitutedExpansion} と同じく、記憶に無いときだけ 1 回読む。
     */
    public SpecifiedValue substituted(int id, String text) {
        return (SpecifiedValue) lookup(new Key(SUBSTITUTED + id, text), k -> substitute(id, text));
    }

    /** {@link #substituted} の鍵の始まり（添字より大きい）。 */
    private static final int SUBSTITUTED = 1 << 16;

    /** 記憶を通さない {@link #substituted}。 */
    public static SpecifiedValue substitute(int id, String text) {
        ParsedValue value = readSubstituted(text);
        return DeclarationCheck.acceptsLonghand(id, value) ? SpecifiedValue.of(id, value) : SpecifiedValue.of(id, "unset");
    }

    /** {@code var()} を置き換えた字句を読む（置き換えて初めて在る字句なので、宣言のときに読んだ列が無い）。 */
    private static ParsedValue readSubstituted(String text) {
        return ParsedValue.parse(text);
    }

    /** {@code style} 属性の字句 {@code text} を解いた組（同じ字句を書いた要素が共有する。{@link InlineDeclarations#source} は書いた要素ごと）。 */
    InlineDeclarations inline(String text) {
        InlineDeclarations d = (InlineDeclarations) lookup(new Key(INLINE, text), k -> InlineDeclarations.parse(text, this));
        return d.source() == text ? d : d.of(text);
    }

    private static final int INLINE = Integer.MAX_VALUE;

    /** 表現の属性を写した宣言の字句 {@code text}（{@link PresentationalHints#text}）を前処理した組（BX-325 ⑤）。 */
    CompiledDeclarations hints(String text) {
        return (CompiledDeclarations) lookup(new Key(Integer.MIN_VALUE, text), k -> PresentationalHints.compile(text, this));
    }

    private Object lookup(Key key, java.util.function.Function<Key, Object> make) {
        Object v = entries.get(key);
        if (v != null) return v;
        v = make.apply(key); // 展開がロングハンドの値を引くので、computeIfAbsent の中では作らない
        if (entries.size() >= LIMIT) entries.clear();
        entries.put(key, v);
        return v;
    }
}
