package com.nishiyu.enderframelib.core.css;

import java.util.concurrent.ConcurrentHashMap;

/**
 * 宣言の解析の結果の記憶（M5-8b。計画書 §2.3 の L1 の行）: {@code (プロパティ, 値の字句)} → 型付きの値（{@link SpecifiedValue}）・
 * 解析のときに展開したロングハンド（{@link Shorthands.Expansion}）。どちらも鍵だけで決まる不変の値。置き場は文書のシート
 * （{@link StyleSheet}）で、プロセスで共有しない（要素ごとの展開の静的な記憶 {@code ShorthandPlan.CACHE} を置き換えた）。
 * 要素ごとの {@code style} 属性は要素の数だけ解析するので、同じ宣言を書いた要素が値と展開を共有する。上限 {@link #LIMIT} 件を
 * 超えたら空にする（使い回しが無くなるだけで、答えは変わらない）。複数のスレッドが同じ文書を解いてもよい。
 */
final class DeclarationMemo {
    static final int LIMIT = 4096;

    private record Key(int id, String text) {}

    private final ConcurrentHashMap<Key, Object> entries = new ConcurrentHashMap<>();

    /** 添字 {@code id} のプロパティの読んだ値 {@code value}（{@link SpecifiedValue#of} と同じ値。鍵は字句）。 */
    SpecifiedValue value(int id, ParsedValue value) {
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
    Shorthands.Expansion substitutedExpansion(int id, String text) {
        return (Shorthands.Expansion) lookup(new Key(Integer.MIN_VALUE + 1 + id, text),
                k -> Shorthands.expandSubstituted(id, ParsedValue.parse(text), this));
    }

    /** 表現の属性を写した宣言の字句 {@code text}（{@link PresentationalHints#text}）を前処理した組（M8-4 ⑤）。 */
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
