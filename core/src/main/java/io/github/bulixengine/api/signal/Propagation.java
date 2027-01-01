package io.github.bulixengine.api.signal;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * 1 回の変化（1 つの {@code set}、または 1 つの {@link Batch}）の流れ。導いた値へは 1 度だけ「古い」の印を伝え、行き着いた効果を見つけた順に
 * 1 つずつ並べ、{@link #flush} で 1 回ずつ動かす（ひし形の依存でも同じ効果は 1 回）。流れはその変化の呼び手が持ち、プロセスに 1 つの列は無い。
 */
final class Propagation {

    /** 今の波（1 つの値の変化）で印を伝えた導いた値。 */
    private final Map<Object, Boolean> visited = new IdentityHashMap<>();
    /** 並べた効果（流れ全体で 1 回ずつ）。 */
    private final Map<Effect, Boolean> scheduled = new IdentityHashMap<>();
    private final List<Effect> effects = new ArrayList<>();

    /** 今の波で初めて訪れた導いた値なら true。 */
    boolean visit(Object node) {
        return visited.put(node, Boolean.TRUE) == null;
    }

    /**
     * 次の値の変化の波を始める（{@link Batch} が値を書くたび）。前の波の後に読まれて新しくなった導いた値へも、もう一度印を伝える。並べた効果はそのまま。
     */
    void nextWave() {
        visited.clear();
    }

    void schedule(Effect effect) {
        if (scheduled.put(effect, Boolean.TRUE) == null) effects.add(effect);
    }

    /**
     * 並んだ効果を 1 回ずつ動かす（依存の版が変わっていない効果は飛ばす）。1 つが投げても残りを動かし、最初の例外に後の例外を添えて投げる。
     */
    void flush() {
        RuntimeException first = null;
        for (int i = 0; i < effects.size(); i++) {
            try {
                effects.get(i).runIfChanged();
            } catch (RuntimeException e) {
                if (first == null) first = e;
                else if (first != e) first.addSuppressed(e); // 同じ失敗した導いた値を読む効果は同じ例外を投げる
            }
        }
        effects.clear();
        scheduled.clear();
        visited.clear();
        if (first != null) throw first;
    }
}
