package io.github.bulixengine.core.l1_base.primitives;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.Nullable;

/**
 * 寿命のある持ち主（3D の世界・文書）が貸した中身の控え（BX-382）。貸した券 {@link Lease} を弱く覚えるだけなので、手放された券の中身を引き止めない。
 * {@link #close} が残っている券を全て切る。閉じる要る資源（GPU・ネイティブのメモリ・スレッド・購読）は {@code OwnedResources} が持つ。
 *
 * <p>貸す・終えるのは持ち主のスレッドだけ。券の中身はどのスレッドからも読める。</p>
 */
public final class Leases implements AutoCloseable {
    private static final int FIRST_SWEEP = 32;

    private final String message;
    /** 貸した券。終わった後は null。 */
    private List<WeakReference<Lease<?>>> lent = new ArrayList<>();
    /** 控えがこの数になったら、手放された券を除く（残った数の 2 倍まで貸せるので、1 枚あたりの手間は一定）。 */
    private int sweepAt = FIRST_SWEEP;

    /** @param message 終わった後に中身を求められたときの例外の文 */
    public Leases(String message) {
        this.message = Objects.requireNonNull(message, "message");
    }

    /** {@code content} を貸す。終わっていれば {@link IllegalStateException}。 */
    public <T> Lease<T> lend(T content) {
        if (lent == null) throw ended();
        if (lent.size() >= sweepAt) {
            lent.removeIf(r -> r.get() == null);
            sweepAt = Math.max(FIRST_SWEEP, 2 * lent.size());
        }
        Lease<T> lease = new Lease<>(this, Objects.requireNonNull(content, "content"));
        lent.add(new WeakReference<>(lease));
        return lease;
    }

    /** {@code lease} が、この持ち主の生きている券か。 */
    public boolean holds(@Nullable Lease<?> lease) { return lease != null && lease.isFrom(this) && !lease.isClosed(); }

    public boolean isClosed() { return lent == null; }

    IllegalStateException ended() { return new IllegalStateException(message); }

    /** 貸した券を全て切る（2 度目からは何もしない）。 */
    @Override
    public void close() {
        List<WeakReference<Lease<?>>> all = lent;
        if (all == null) return;
        lent = null;
        for (WeakReference<Lease<?>> r : all) {
            Lease<?> lease = r.get();
            if (lease != null) lease.end();
        }
    }
}
