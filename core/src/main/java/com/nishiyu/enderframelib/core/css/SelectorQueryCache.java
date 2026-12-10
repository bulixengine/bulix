package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.css.SelectorMatcher.SelectorEngine;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 1 つの文書の {@code querySelector}・{@code querySelectorAll}・{@code matches} が解いたセレクタの記憶（M8-8 ③。Chrome の文書ごとの
 * {@code SelectorQueryCache} と同じ置き場）。鍵はセレクタの文字列で、値は文字列だけで決まる解析の結果（計画書 §2.3 の L1）。
 * 文書の対話状態（{@code InteractionState}）が持ち、ビューを閉じれば文書と一緒に消える。鍵は作者のコードが作る文字列なので、
 * {@link #LIMIT} 件を超えたら空にして数え直す。
 *
 * <p>以前はプロセスに 1 つの {@code static} の表（{@code SelectorEngine#SELECTOR_CACHE}。512 件で足すのをやめる）で、ビューを閉じても残り、
 * 計画書 §3.2 の凍結した例外だった。DOM の操作は文書の論理のスレッドから呼ぶので、表は同期しない。</p>
 */
public final class SelectorQueryCache {
    /** 覚えるセレクタの数の上限（Chrome の {@code kMaximumSelectorQueryCacheSize} と同じ 256）。 */
    public static final int LIMIT = 256;
    /** 解けないセレクタの印（正しいリストは空にならない）。 */
    private static final List<Selector> INVALID = List.of();

    private final Map<String, List<Selector>> parsed = new HashMap<>();

    /** {@code selector} を解いたリスト（無効なら null。{@link SelectorEngine#parse} と同じ値）。 */
    public List<Selector> get(String selector) {
        String key = selector == null ? "" : selector;
        List<Selector> hit = parsed.get(key);
        if (hit == null) {
            List<Selector> list = SelectorEngine.parse(key);
            hit = list == null ? INVALID : list;
            if (parsed.size() >= LIMIT) parsed.clear();
            parsed.put(key, hit);
        }
        return hit == INVALID ? null : hit;
    }

    /** 覚えているセレクタの数（テストが上限を確かめる）。 */
    public int size() {
        return parsed.size();
    }
}
