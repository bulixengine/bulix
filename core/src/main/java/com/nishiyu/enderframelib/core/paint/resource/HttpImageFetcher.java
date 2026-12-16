package com.nishiyu.enderframelib.core.paint.resource;

import com.nishiyu.enderframelib.core.net.HttpPolicy;
import com.nishiyu.enderframelib.core.net.SafeHttpClient;
import com.nishiyu.enderframelib.core.raster.DecodedBitmap;
import com.nishiyu.enderframelib.core.raster.GifAnimation;
import com.nishiyu.enderframelib.core.raster.ImageDecoder;
import com.nishiyu.enderframelib.core.raster.ImageHeader;
import com.nishiyu.enderframelib.core.raster.Pixmap;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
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
    private static final int MAX_ENTRIES = 256;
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

    private final SafeHttpClient http;
    private final Executor executor;
    /** 自分で作った取得のスレッド（{@link #close} で止める。差し込んだ実行器なら null）。 */
    private final ExecutorService ownPool;
    private final Map<String, Object> entries = new ConcurrentHashMap<>();
    private final AtomicInteger inFlight = new AtomicInteger();
    private final AtomicInteger completed = new AtomicInteger();
    /** 取得が終わるたびに（取得のスレッドで）呼ぶ口（眠っている窓を起こす。M6a-1）。 */
    private final CopyOnWriteArrayList<Runnable> arrivals = new CopyOnWriteArrayList<>();

    public HttpImageFetcher() {
        this(HttpPolicy.publicOnly());
    }

    /** テスト用: true なら LAN／ループバックへも接続する。 */
    HttpImageFetcher(boolean allowPrivate) {
        this(allowPrivate ? HttpPolicy.permissive() : HttpPolicy.publicOnly());
    }

    /** 設定値（許可・私設網の遮断・許可ドメイン）を {@code policy} から読む。Minecraft 側と同じ検査を通せる。 */
    public HttpImageFetcher(HttpPolicy policy) {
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
                Thread t = new Thread(r, "enderframe-http-image-" + n.incrementAndGet());
                t.setDaemon(true);
                return t;
            });
            this.executor = ownPool;
        }
    }

    /**
     * {@code url} の取得して復号した画像。初めて聞かれたら取得を始め（復号の口は聞いたスレッドの文脈の {@link ImageDecoder#standard()}）、
     * 取得中・失敗なら null。
     */
    public Fetched fetched(String url) {
        Object e = entries.get(url);
        if (e instanceof Fetched f) return f;
        if (e == null) start(url);
        return null;
    }

    /** {@code url} の取得が済んだ画像の画素の寸法 {@code [w, h]}（取得を始めない。取得中・失敗・分からなければ null）。 */
    public int[] size(String url) {
        return entries.get(url) instanceof Fetched f ? f.size() : null;
    }

    private void start(String url) {
        if (entries.size() >= MAX_ENTRIES) entries.clear();
        if (entries.putIfAbsent(url, PENDING) != null) return;
        ImageDecoder decoder = ImageDecoder.standard();
        inFlight.incrementAndGet();
        executor.execute(() -> {
            Object result = FAILED;
            try {
                byte[] data = http.fetchBytes(url, MAX_BYTES);
                if (data != null) result = decode(data, decoder);
            } catch (IOException | RuntimeException ex) {
                // 失敗は FAILED のまま
            } finally {
                entries.put(url, result);
                completed.incrementAndGet();
                inFlight.decrementAndGet();
                for (Runnable r : arrivals) r.run();
            }
        });
    }

    /** 取得のスレッドで復号する。ラスタの画像は画素だけを持ち、復号できない本文（SVG）はそのまま持つ。 */
    static Fetched decode(byte[] data, ImageDecoder decoder) throws IOException {
        int[] head = ImageHeader.size(data);
        if (head == null) return new Fetched(null, null, null, data); // ラスタでない（SVG）: 描く大きさで描画の側がラスタ化する
        GifAnimation gif = isGif(data) ? GifAnimation.decode(data, decoder) : null;
        DecodedBitmap bmp = decoder.decode(data);
        int orientation = com.nishiyu.enderframelib.core.raster.ExifOrientation.of(data); // 向きは描く側が image-orientation で直す（M9-3B ②）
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

    public void close() {
        arrivals.clear();
        if (ownPool != null) ownPool.shutdownNow();
    }
}
