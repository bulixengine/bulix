package io.github.bulixengine.spi.lifetime;

import java.util.LinkedHashSet;
import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;

/**
 * 1 つの持ち主（装置・描画器・窓・ビュー）が開いた物の一覧（BX-382）。持ち主は開いた物を {@link #own} でここへ渡し、終わるときに {@link #close} を
 * 1 度呼ぶ。閉じる順と失敗の扱いを持ち主ごとに書かないので、組み立ての途中で失敗したとき（{@link #closeAfter}）も、普通に終わるときも、同じ経路を
 * 通る:
 *
 * <pre>{@code
 * OwnedResources mine = new OwnedResources();
 * try {
 *     context = mine.own(openContext());
 *     surface = mine.own(context.openSurface()); // ここで投げても context は閉じる
 * } catch (RuntimeException | Error e) {
 *     mine.closeAfter(e);
 *     throw e;
 * }
 * }</pre>
 *
 * <ul>
 *   <li>渡した逆の順に閉じる（後から開いた物は、先に開いた物を使っている）。</li>
 *   <li>1 つが投げても残りを閉じ、最初の失敗に残りの失敗を添えて投げる。</li>
 *   <li>閉じる前に一覧から外す: どの物も 1 度だけ閉じ、一覧は閉じた物の中身を持ち続けない。</li>
 * </ul>
 *
 * <p>スレッドの間では守らない。持ち主が 1 つのスレッドか、自分の錠の中で使う。</p>
 */
@ApiStatus.AvailableSince("2.0")
public final class OwnedResources implements AutoCloseable {
    /** 一覧の 1 件（値が等しくても、別の実体なら別の物）。 */
    private record Item(AutoCloseable thing) {
        @Override public boolean equals(Object o) { return o instanceof Item i && i.thing == thing; }

        @Override public int hashCode() { return System.identityHashCode(thing); }
    }

    private final LinkedHashSet<Item> open = new LinkedHashSet<>();
    private boolean closed;

    /**
     * 開いた物 {@code thing} の持ち主になり、それを返す（閉じるときにすることだけなら、ラムダを渡す）。
     *
     * @throws IllegalStateException もう閉じた（{@code thing} はその場で閉じる。残さない）
     */
    public <T extends AutoCloseable> T own(T thing) {
        Objects.requireNonNull(thing, "thing");
        if (closed) {
            IllegalStateException late = new IllegalStateException("閉じた持ち主に物を渡した");
            close(thing, late);
            throw late;
        }
        open.add(new Item(thing));
        return thing;
    }

    /** 1 つだけ先に閉じる（作り直すとき）。持っていない物・もう閉じた物・{@code null} なら何もしない。 */
    public void release(AutoCloseable thing) {
        if (open.remove(new Item(thing))) rethrow(close(thing, null));
    }

    /** まだ閉じていない物の数。 */
    public int size() {
        return open.size();
    }

    /** {@link #close} か {@link #closeAfter} を呼んだか。 */
    public boolean isClosed() {
        return closed;
    }

    /** 組み立てが {@code cause} で失敗した: それまでに開いた物を全て閉じる。閉じるときの失敗は {@code cause} に添える（投げない）。 */
    public void closeAfter(Throwable cause) {
        closeAll(Objects.requireNonNull(cause, "cause"));
    }

    /**
     * 全て閉じる。2 度目からは何もしない。検査例外は {@link IllegalStateException} で包む。
     */
    @Override
    public void close() {
        rethrow(closeAll(null));
    }

    private Throwable closeAll(Throwable first) {
        closed = true;
        while (!open.isEmpty()) first = close(open.removeLast().thing, first);
        return first;
    }

    /** {@code thing} を閉じ、これまでの最初の失敗 {@code first}（無ければ null）に今の失敗を合わせて返す。 */
    private static Throwable close(AutoCloseable thing, Throwable first) {
        try {
            thing.close();
        } catch (Throwable e) {
            if (first == null) return e;
            if (first != e) first.addSuppressed(e);
        }
        return first;
    }

    private static void rethrow(Throwable failure) {
        if (failure == null) return;
        if (failure instanceof RuntimeException e) throw e;
        if (failure instanceof Error e) throw e;
        throw new IllegalStateException(failure);
    }
}
