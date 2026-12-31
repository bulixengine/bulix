package io.github.bulixengine.core.l4_paint.image_resources;

import java.util.Collection;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * ホストへ聞いた画像の名前のうち、使い終えたとまだ知らせていないもの（BX-404。公開の {@code ImageSource#unused}）。ビューに 1 つで、知らせを受ける
 * ホストのビューだけが持つ。
 *
 * <p>聞くのは論理の側と描く側、知らせるのは論理の側。名前は、ホストの答えが返った後に入れ、知らせる前に外す: 描く側が前の絵を描いていて、知らせと入れ違いに
 * 聞き直した名前は、ここへまた入り、次にもう 1 度知らせる。だから、どの名前も、最後の答えの後に必ず 1 度は知らせが届く。</p>
 */
public final class AskedImages {
    private final Consumer<String> unused;
    private final Set<String> asked = ConcurrentHashMap.newKeySet();
    /** 前に数えた後で、新しく聞いた名前（箱になる前に捨てた画像・前の絵の画像は、使う数が変わらないので、ここで見る）。 */
    private final Queue<String> fresh = new ConcurrentLinkedQueue<>();
    private volatile boolean ended;

    /** @param unused ホストの口（投げない） */
    public AskedImages(Consumer<String> unused) {
        this.unused = java.util.Objects.requireNonNull(unused, "unused");
    }

    /** {@code src} についての答えが返った（どのスレッドからでも）。 */
    public void answered(String src) {
        if (asked.add(src)) fresh.add(src);
        if (ended) tell(src); // 閉じるのと入れ違いに答えが返った
    }

    /** まだ数えていない名前があるか（どのスレッドからでも）。 */
    public boolean hasFresh() {
        return !fresh.isEmpty();
    }

    /** 使わなくなったかもしれない {@code gone} と新しく聞いた名前のうち、{@code used} でないものを知らせる（論理の側）。 */
    public void settle(Collection<String> gone, Predicate<String> used) {
        for (String src : gone) if (!used.test(src)) tell(src);
        for (String src; (src = fresh.poll()) != null; ) if (!used.test(src)) tell(src);
    }

    /** ビューを閉じる: 残りを全て知らせる（論理の側）。 */
    public void end() {
        ended = true;
        fresh.clear();
        for (String src : asked) tell(src);
    }

    private void tell(String src) {
        if (asked.remove(src)) unused.accept(src);
    }
}
