package io.github.bulixengine.core.paint.resource;

import io.github.bulixengine.host.NetworkPolicy;
import io.github.bulixengine.core.net.SafeHttpClient;
import io.github.bulixengine.core.raster.DecodedBitmap;
import io.github.bulixengine.core.raster.GifAnimation;
import io.github.bulixengine.core.raster.ImageDecoder;
import io.github.bulixengine.core.raster.ImageHeader;
import io.github.bulixengine.core.raster.Pixmap;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 画像の {@code http(s)://} を背景のスレッドで取得し、<b>同じスレッドで復号まで済ませて</b>覚える（M3f-8・決定 BZ。Chrome の非同期の
 * 復号）。描画のスレッドは復号しない: 取得中・失敗は null、済んだら復号した画素（{@link Fetched}）を返す（次のフレームから見える）。
 * レイアウトは済んだ画像の寸法（{@link #size}）を固有の大きさに使う。
 *
 * <p>取得は {@link SafeHttpClient}（SSRF 対策付き）に任せる。検証した IP へそのまま接続し（DNS の引き直しなし）、
 * リダイレクトは自動追従せず各ホップを同じ検査にかける。既定では LAN・ループバック等へ解決される URL は断る。
 * 本文は {@link #MAX_BYTES} まで。復号の画素数の上限は復号器（{@link ImageDecoder}・{@link GifAnimation}）が頭で断る。</p>
 */
public final class HttpImageFetcher {
    public static final int MAX_BYTES = 20 * 1024 * 1024;
    /** 使われていない画像を覚えておく数の上限（{@link #releaseUnasked}）。使っている画像と取得中の画像は、これを超えても手放さない。 */
    static final int MAX_ENTRIES = 256;
    private static final Object PENDING = new Object();
    private static final Object FAILED = new Object();

    /**
     * 取得して復号した 1 枚。
     *
     * @param image 復号した画素（ラスタの画像。復号できない形式〔SVG〕は null）
     * @param gif   GIF なら全フレーム（{@code <video>} の GIF の再生用。GIF でない・読めなければ null）
     * @param size  画素の寸法 {@code [w, h]}（復号した画素か頭から読んだもの。分からなければ null）
     * @param bytes 復号しなかった本文（SVG。ラスタの画像は画素だけを持ち本文は捨てる）
     */
    public record Fetched(ImageProvider.Image image, GifAnimation gif, int[] size, byte[] bytes) {}

    /** 1 つの URL の結果（{@link #PENDING}・{@link #FAILED}・{@link Fetched}）と、最後に聞かれた区切り（{@link #round}）。 */
    private static final class Entry {
        volatile Object result = PENDING;
        volatile int asked;
    }

    private final SafeHttpClient http;
    private final Executor executor;
    /** 自分で作った取得のスレッド（{@link #close} で止める。差し込んだ実行器なら null）。 */
    private final ExecutorService ownPool;
    private final Map<String, Entry> entries = new ConcurrentHashMap<>();
    /** {@link #releaseUnasked} を呼んだ回数（書くのは論理のスレッドだけ。描画のスレッドも読む）。 */
    private volatile int round;
    /** 閉じた（以後は取得を始めず、始まっていない取得は失敗で終える）。 */
    private volatile boolean closed;
    private final AtomicInteger inFlight = new AtomicInteger();
    private final AtomicInteger completed = new AtomicInteger();
    /** 取得が終わるたびに（取得のスレッドで）呼ぶ口（眠っている窓を起こす。M6a-1）。 */
    private final CopyOnWriteArrayList<Runnable> arrivals = new CopyOnWriteArrayList<>();

    public HttpImageFetcher() {
        this(NetworkPolicy.publicOnly());
    }

    /** テスト用: true なら LAN／ループバックへも接続する。 */
    HttpImageFetcher(boolean allowPrivate) {
        this(allowPrivate ? NetworkPolicy.permissive() : NetworkPolicy.publicOnly());
    }

    /** 設定値（許可・私設網の遮断・許可ドメイン）を {@code policy} から読む。Minecraft 側と同じ検査を通せる。 */
    public HttpImageFetcher(NetworkPolicy policy) {
        this(new SafeHttpClient(policy));
    }

    /** 外部メディアなど、ほかの取得と同じクライアントを共有する。 */
    public HttpImageFetcher(SafeHttpClient http) {
        this(http, null);
    }

    /**
     * 取得と復号を {@code executor} で走らせる（null なら自分で 4 本のスレッドを作る。テストは呼び手のスレッドで走らせる実行器
     * {@code Runnable::run} を渡して決定的にする）。
     */
    public HttpImageFetcher(SafeHttpClient http, Executor executor) {
        this.http = http;
        if (executor != null) {
            this.executor = executor;
            this.ownPool = null;
        } else {
            AtomicInteger n = new AtomicInteger();
            this.ownPool = Executors.newFixedThreadPool(4, r -> {
                Thread t = new Thread(r, "bulix-http-image-" + n.incrementAndGet());
                t.setDaemon(true);
                return t;
            });
            this.executor = ownPool;
        }
    }

    /**
     * {@code url} の取得して復号した画像。初めて聞かれたら取得を始め（復号の口は聞いたスレッドの文脈の {@link ImageDecoder#standard()}）、
     * 取得中・失敗なら null。{@link #close} の後は、済んでいる画像だけを答える。
     */
    public Fetched fetched(String url) {
        Entry e = entries.get(url);
        if (e == null) {
            start(url);
            return null;
        }
        e.asked = round;
        return e.result instanceof Fetched f ? f : null;
    }

    /** {@code url} を使っていると知らせる（結果を自分で覚えて {@link #fetched} を聞き直さない読み手。取得は始めない）。 */
    void touch(String url) {
        Entry e = entries.get(url);
        if (e != null) e.asked = round;
    }

    /**
     * 文書が使う画像を全て聞き直した後に呼ぶ: 前に呼んでから 1 度も聞かれていない画像を、覚えている数が {@link #MAX_ENTRIES} に収まるまで
     * 古い順に手放す。画像が届くたびに使っている画像の全てが聞き直されるので、使っているものを手放すと同じ画像をまた取り始めて終わらない。
     */
    void releaseUnasked() {
        int now = round;
        round = now + 1;
        int over = entries.size() - MAX_ENTRIES;
        if (over <= 0) return;
        List<Map.Entry<String, Integer>> unasked = new ArrayList<>(); // 並べる間に描画のスレッドが聞いても順が崩れないよう、値を写す
        for (Map.Entry<String, Entry> e : entries.entrySet()) {
            int asked = e.getValue().asked;
            if (asked < now && e.getValue().result != PENDING) unasked.add(Map.entry(e.getKey(), asked));
        }
        unasked.sort(Map.Entry.comparingByValue());
        for (int i = 0, n = Math.min(over, unasked.size()); i < n; i++) entries.remove(unasked.get(i).getKey());
    }

    /** {@code url} の取得が済んだ画像の画素の寸法 {@code [w, h]}（取得を始めない。取得中・失敗・分からなければ null）。 */
    public int[] size(String url) {
        Entry e = entries.get(url);
        return e != null && e.result instanceof Fetched f ? f.size() : null;
    }

    private void start(String url) {
        if (closed) return;
        Entry entry = new Entry();
        entry.asked = round;
        if (entries.putIfAbsent(url, entry) != null) return;
        ImageDecoder decoder = ImageDecoder.standard();
        inFlight.incrementAndGet();
        Runnable fetch = () -> {
            Object result = FAILED;
            try {
                byte[] data = closed ? null : http.fetchBytes(url, MAX_BYTES);
                if (data != null) result = decode(data, decoder);
            } catch (IOException | RuntimeException ex) {
                // 失敗は FAILED のまま
            } finally {
                entry.result = result;
                completed.incrementAndGet();
                inFlight.decrementAndGet();
                for (Runnable r : arrivals) r.run();
            }
        };
        try {
            executor.execute(fetch);
        } catch (RejectedExecutionException e) { // 聞いた直後に閉じた（close と競った）
            entry.result = FAILED;
            inFlight.decrementAndGet();
        }
    }

    /** 取得のスレッドで復号する。ラスタの画像は画素だけを持ち、復号できない本文（SVG）はそのまま持つ。 */
    static Fetched decode(byte[] data, ImageDecoder decoder) throws IOException {
        int[] head = ImageHeader.size(data);
        if (head == null) return new Fetched(null, null, null, data); // ラスタでない（SVG）: 描く大きさで描画の側がラスタ化する
        GifAnimation gif = isGif(data) ? GifAnimation.decode(data, decoder) : null;
        DecodedBitmap bmp = decoder.decode(data);
        int orientation = io.github.bulixengine.core.raster.ExifOrientation.of(data); // 向きは描く側が image-orientation で直す（M9-3B ②）
        ImageProvider.Image image = bmp == null ? null
                : new ImageProvider.Image(Pixmap.fromStraightArgb(bmp.width(), bmp.height(), bmp.argb()), bmp.width(), bmp.height(), orientation);
        int[] size = ImageProvider.withOrientation(bmp != null ? new int[]{bmp.width(), bmp.height()} : head, orientation);
        return new Fetched(image, gif, size, null);
    }

    private static boolean isGif(byte[] b) {
        return b.length > 4 && b[0] == 'G' && b[1] == 'I' && b[2] == 'F' && b[3] == '8';
    }

    /** 取得に使っている HTTP クライアント（動画のリレーなど、同じ検査を通したいものが共有する）。 */
    public SafeHttpClient client() {
        return http;
    }

    /** 取得中の件数。 */
    public int pending() {
        return inFlight.get();
    }

    /** 取得が終わった累計。変わったら描き直す・組み直す合図に使える。 */
    public int completedCount() {
        return completed.get();
    }

    /**
     * 取得が終わるたびに（取得のスレッドで）{@code listener} を呼ぶ（M6a-1。眠っている窓を起こす）。返した口を呼ぶと外す。
     */
    public Runnable onArrival(Runnable listener) {
        Runnable r = java.util.Objects.requireNonNull(listener, "listener");
        arrivals.add(r);
        return () -> arrivals.remove(r);
    }

    /** 取得を止める: 知らせる口を外し、まだ始まっていない取得は失敗で終え、自分で作ったスレッドを止める。2 度目からは何もしない。 */
    public void close() {
        closed = true;
        arrivals.clear();
        if (ownPool != null) for (Runnable waiting : ownPool.shutdownNow()) waiting.run();
    }
}
