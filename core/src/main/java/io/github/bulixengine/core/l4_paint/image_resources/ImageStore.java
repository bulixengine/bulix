package io.github.bulixengine.core.l4_paint.image_resources;

import io.github.bulixengine.core.l4_paint.resource_budget.ResourceAccount;
import io.github.bulixengine.core.l4_paint.resource_budget.ResourcePool;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 復号した画像の置き場（BX-396。計画書 §2.3・§2.4）。エンジンが 1 つ持ち、ビューの画像の表（{@link ImageFetcher}）へ画素を貸す: 同じ中身
 * （{@link SharedImage}）は、いくつのビューが使っても 1 度だけ復号して 1 つだけ持つ。プロセスに 1 つの表ではない。
 *
 * <p><b>いつ手放すか</b>: 使うビューが無くなった中身はその場で。使っているが今は描いていない画素（{@link User#shown} が偽。画面の外）は、合計が
 * 上限（{@link #KEEP_BYTES} と、予算の残りの小さいほう）を超えたら、最後に描いたのが古い順に。今描いている画素は上限を超えても手放さない:
 * 手放すと次の描画がまた復号を頼み、いつまでも終わらない。画素を手放しても寸法はビューの表に残り、描くときだけ復号し直す。</p>
 *
 * <p>スレッドセーフ（表と使うものの一覧はこの実体で、画素を作るのは中身 1 つごとに同期する。後者の中から前者を取る）。</p>
 */
public final class ImageStore implements AutoCloseable {
    /** 今は描いていない画素を持っておくバイトの上限（予算が小さければその残り）。 */
    public static final long KEEP_BYTES = 128L << 20;
    private static final int THREADS = 4;

    /** 中身を使うもの（ビューの画像の表の 1 件）。 */
    interface User {
        /** 今描いているか（そのビューの直近の描画が引いた）。 */
        boolean shown();

        /** 最後に描いた描画の番号（{@link #nextDraw}。まだなら 0）。 */
        long drawn();
    }

    /** 復号する実行器（自分で作った池なら {@link #close} で止める）。 */
    private final Executor executor;
    private final ThreadPoolExecutor ownPool;
    private final ResourceAccount account;
    private final long keep;
    private final Map<Object, SharedImage> contents = new HashMap<>();
    /** 画素を持っている中身。 */
    private final Set<SharedImage> loaded = new LinkedHashSet<>();
    private long held;
    private boolean closed;
    private final AtomicLong draws = new AtomicLong();
    private final AtomicInteger decodes = new AtomicInteger();

    private ImageStore(Executor executor, ResourceAccount account, long keep) {
        this.ownPool = executor == null ? pool() : null;
        this.executor = executor == null ? ownPool : executor;
        this.account = account;
        this.keep = keep;
        account.onPending(this::reclaim);
    }

    /** エンジンの置き場: 復号は自分の池（4 本。使わない間は止まる）で、使用量は予算 {@code pool} に数える。 */
    public static ImageStore pooled(ResourcePool pool) {
        return new ImageStore(null, pool.openShared("images"), KEEP_BYTES);
    }

    /** 呼んだスレッドで復号する置き場（面を持たない描画器・道具・試験。1 つの読み方だけが使う）。 */
    public static ImageStore direct() {
        return on(Runnable::run, ResourcePool.unlimited(), KEEP_BYTES);
    }

    /** 復号の実行器と、描いていない画素の上限を渡す置き場（試験）。 */
    public static ImageStore on(Executor executor, ResourcePool pool, long keep) {
        return new ImageStore(executor, pool.openShared("images"), keep);
    }

    private static ThreadPoolExecutor pool() {
        AtomicInteger n = new AtomicInteger();
        ThreadPoolExecutor p = new ThreadPoolExecutor(THREADS, THREADS, 5, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), r -> {
            Thread t = new Thread(r, "bulix-image-" + n.incrementAndGet());
            t.setDaemon(true);
            return t;
        });
        p.allowCoreThreadTimeOut(true);
        return p;
    }

    Executor executor() {
        return executor;
    }

    /** どこかのビューの描画の始まり: 描画の番号（ビューの間で通し）。 */
    long nextDraw() {
        return draws.incrementAndGet();
    }

    /** 鍵 {@code key} の中身を {@code user} が使う（無ければ作る）。{@link #release} まで持ち続ける。閉じた置き場なら null。 */
    synchronized SharedImage claim(Object key, User user) {
        if (closed) return null;
        SharedImage c = contents.computeIfAbsent(key, SharedImage::new);
        if (!c.users.contains(user)) c.users.add(user);
        return c;
    }

    /** {@code user} が中身 {@code c} を使い終えた。使うものが無くなれば画素ごと手放す。 */
    synchronized void release(SharedImage c, User user) {
        if (!c.users.remove(user) || !c.users.isEmpty()) return;
        contents.remove(c.key);
        drop(c);
        c.encoded = null;
        count(c);
        publish();
    }

    /**
     * 中身 {@code c} の画素を作る。持っていれば何もしない。ほかのスレッドが作っていれば、終わるのを待ってそれを使う。{@code keep} は引き直せない
     * ファイルの中身（引き直せるなら null）。
     */
    void decode(SharedImage c, SharedImage.Decoding how, byte[] keep) throws IOException {
        synchronized (c) {
            if (keep != null) c.encoded = keep;
            if (c.decoded == null) {
                decodes.incrementAndGet();
                c.decoded = how.run(c);
            }
        }
        synchronized (this) {
            if (c.users.isEmpty()) { // 作っている間に、使うものが無くなった
                c.decoded = null;
                c.encoded = null;
            }
            if (c.decoded != null) loaded.add(c);
            count(c);
            shrink(limit());
            publish();
        }
    }

    /** 描画の終わり: 予算が縮んで上限を超えていれば、描いていない画素を手放す。 */
    void settle() {
        synchronized (this) {
            if (held <= limit()) return;
            shrink(limit());
            publish();
        }
    }

    /** 予算の知らせ（{@code limits}・{@code trim}。呼んだスレッドで）。 */
    private void reclaim() {
        int want = account.takeReclaim();
        if (want == ResourceAccount.NONE) return;
        synchronized (this) {
            shrink(want == ResourceAccount.TRIM ? 0 : limit());
            publish();
        }
    }

    private long limit() {
        return Math.min(keep, account.headroom(ResourceAccount.CPU_IMAGES));
    }

    /** 描いていない画素を、最後に描いたのが古い順に、合計が {@code limit} に収まるまで手放す。 */
    private void shrink(long limit) {
        if (held <= limit) return;
        record Idle(SharedImage image, long drawn) {}
        List<Idle> idle = new ArrayList<>();
        for (SharedImage c : loaded) if (!c.shown()) idle.add(new Idle(c, c.drawn()));
        idle.sort(java.util.Comparator.comparingLong(Idle::drawn));
        long before = held;
        for (Idle i : idle) {
            if (held <= limit) break;
            drop(i.image());
        }
        account.count(0, before - held);
    }

    private void drop(SharedImage c) {
        loaded.remove(c);
        c.decoded = null;
        count(c);
    }

    /** 中身 {@code c} の今のバイトを数え直す（描く間に、切り出した画素が増えることがある）。 */
    private void count(SharedImage c) {
        SharedImage.Decoded d = c.decoded;
        byte[] file = c.encoded;
        long now = (d == null ? 0 : d.bytes()) + (file == null ? 0 : file.length);
        held += now - c.counted;
        c.counted = now;
    }

    private void publish() {
        account.hold(ResourceAccount.CPU_IMAGES, held);
    }

    /** 今持っているバイト。 */
    public synchronized long bytes() {
        return held;
    }

    /** 復号した回数（試験）。 */
    public int decodes() {
        return decodes.get();
    }

    /** 今持っている中身の数（画素を手放したものを含む。試験）。 */
    public synchronized int size() {
        return contents.size();
    }

    /** 全て手放し、池を止める（始まっていない仕事は、頼んだ表が失敗で終える）。2 度目からは何もしない。 */
    @Override
    public void close() {
        List<Runnable> waiting = ownPool == null ? List.of() : ownPool.shutdownNow();
        synchronized (this) {
            closed = true;
            for (SharedImage c : contents.values()) {
                c.decoded = null;
                c.encoded = null;
                c.users.clear();
            }
            contents.clear();
            loaded.clear();
            held = 0;
            account.close();
        }
        for (Runnable r : waiting) r.run();
    }
}
