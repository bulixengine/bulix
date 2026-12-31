package io.github.bulixengine.core.l1_base.primitives;

import org.jetbrains.annotations.Nullable;

/**
 * 持ち主 {@link Leases} が生きている間だけ中身を持つ券（BX-382）。利用者が持ち続けられる物（3D の取っ手・文書の要素）は、中身の代わりにこれを持つ:
 * 持ち主が終わると中身が外れるので、券がいくつ残っていても終わった物へは届かない。中身は券が直に持つので、券を手放せばそのまま回収できる
 * （中身から自分の券へ届いていてもよい）。
 */
public final class Lease<T> {
    private final Leases from;
    /** 中身（持ち主が終わったら null。描画の側のスレッドも読む）。 */
    @Nullable
    private volatile T content;

    Lease(Leases from, T content) {
        this.from = from;
        this.content = content;
    }

    /** 中身。持ち主が終わっていれば {@link IllegalStateException}。 */
    public T get() {
        T c = content;
        if (c == null) throw from.ended();
        return c;
    }

    /** 中身（持ち主が終わっていれば null）。 */
    @Nullable
    public T orNull() { return content; }

    public boolean isClosed() { return content == null; }

    boolean isFrom(Leases owner) { return from == owner; }

    void end() { content = null; }
}
