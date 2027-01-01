package io.github.bulixengine.api.ui;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 描いた部分木が持つ購読（効果と子の範囲）。{@link Mount} が根の範囲を持ち、{@link UI#dynamic} の子は 1 つずつ子の範囲を持つ。閉じると持ち物を
 * 後ろから閉じ、親の一覧から自分を外す（入れ替えた子の範囲が親に積もらない）。範囲は呼び手が引数で渡し、「今の範囲」をどこにも置かない。
 */
final class Scope implements AutoCloseable {

    private final Scope parent;
    private final Set<AutoCloseable> owned = new LinkedHashSet<>();
    private boolean closed;

    Scope(Scope parent) {
        this.parent = parent;
    }

    Scope child() {
        Scope c = new Scope(this);
        own(c);
        return c;
    }

    /** {@code thing} を持つ（閉じた範囲なら直ちに閉じる）。 */
    void own(AutoCloseable thing) {
        if (closed) {
            closeQuietly(thing);
            return;
        }
        owned.add(thing);
    }

    boolean isClosed() {
        return closed;
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        if (parent != null) parent.owned.remove(this);
        List<AutoCloseable> things = new ArrayList<>(owned);
        owned.clear();
        for (int i = things.size() - 1; i >= 0; i--) closeQuietly(things.get(i));
    }

    /** 持ち物の数（子の範囲の中身を含む。試験が積もりを数える）。 */
    int size() {
        int n = 0;
        for (AutoCloseable t : owned) n += t instanceof Scope s ? 1 + s.size() : 1;
        return n;
    }

    private static void closeQuietly(AutoCloseable thing) {
        try {
            thing.close();
        } catch (Exception e) {
            throw new IllegalStateException("購読を外せなかった: " + thing, e); // 持ち物は効果と範囲だけで、どちらも投げない
        }
    }
}
