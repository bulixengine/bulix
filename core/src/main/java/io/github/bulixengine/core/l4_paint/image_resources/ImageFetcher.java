package io.github.bulixengine.core.l4_paint.image_resources;

import io.github.bulixengine.core.l1_base.media.image_request.ImageAnswer;
import io.github.bulixengine.core.l1_base.media.image_request.ImageResult;
import io.github.bulixengine.core.l1_base.resource_access.ResourceUrls;
import io.github.bulixengine.core.l1_base.resource_access.SafeHttpClient;
import io.github.bulixengine.core.l1_base.raster.image_decoding.ExifOrientation;
import io.github.bulixengine.core.l1_base.raster.image_decoding.GifAnimation;
import io.github.bulixengine.core.l1_base.raster.image_decoding.ImageDecoder;
import io.github.bulixengine.core.l1_base.raster.image_decoding.ImageHeader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.Nullable;

/**
 * ビュー 1 つの画像の表（BX-396。計画書 §2.4）: {@code src}（{@code data:}・クラスパス・ローカルのファイル・{@code http(s)}）とホストが渡した
 * 画像を、どれも同じ 1 本の経路で読む。読む・取得する・復号する・ホストの画素を写すのは全て背景のスレッドで、頼んだスレッド（描画・論理）は
 * 待たない: まだ無ければ null（中身の替わったホストの画像は前の画素）を返し、届いたら知らせる。画素はエンジンの置き場（{@link ImageStore}）が
 * 1 つ持ち、ここは {@code src} ごとの寸法・読めなかったこと・最後に使った時だけを持つ。
 *
 * <ul>
 *   <li><b>寸法は画素より長く残る</b>: 画素を手放しても、レイアウトは寸法を引き直さない。画素は、次に描くときに復号し直す。</li>
 *   <li><b>知らせは 2 種類</b>: 寸法が新しく分かった・論理の側が画素を待っている（{@link #arrivals}。箱を組み直す）と、画素だけが届いた
 *       （{@link #repaints}。描き直すだけ）。</li>
 *   <li><b>取得</b>は {@link SafeHttpClient}（SSRF 対策付き。検証した IP へ直に接続し、リダイレクトの各ホップを同じ検査にかける）で、
 *       復号の池とは別のスレッド（遅いサーバーがローカルの画像を待たせない）。取得した中身は引き直せないので、画素と一緒に持つ。</li>
 * </ul>
 */
public final class ImageFetcher {
    /** 1 枚のファイルの中身の上限。 */
    public static final int MAX_BYTES = 20 * 1024 * 1024;
    /** 使われていない画像の寸法と結果を覚えておく数の上限（{@link #releaseUnasked}）。使っている画像は、これを超えても手放さない。 */
    static final int MAX_ENTRIES = 256;
    /**
     * 「今描いている」とみなす、直近の描画の数。描く画像は描くたびに全て引かれるので 1 で足りるが、追加の出力は写す範囲と除く要素が違うので、
     * 出力の数だけ余らせる。
     */
    private static final int SHOWN_DRAWS = 8;

    /** 画像 1 つ（{@code src} ごと。ホストの画像は別の表）。 */
    private final class Entry implements ImageStore.User {
        final String src;
        /** 使っている中身（替わった中身を読んでいる間は前のもの。まだ・画像でないなら null）。 */
        volatile SharedImage content;
        /** {@link #content} を読んだ出所（ホストの配列〔{@link SharedImage.HostArray}〕。{@code src} から読むものは {@link #SELF}）。 */
        volatile Object loaded;
        /** 画素の無い結果に終わった出所（読めない・無い・SVG。同じ出所は読み直さない。形は {@link #loaded} と同じ）。 */
        volatile Object blank;
        /** 読んでいる出所（この実体の同期の中で書く）。 */
        volatile Object pending;
        /** 固有の画素数（{@link ImageProvider#intrinsicSize} の形）と、レイアウトがそれを聞いたか。 */
        volatile int[] size;
        volatile boolean sized;
        /** 論理の側が画素を聞いて待っている。 */
        volatile boolean laidOut;
        /** 復号しなかった本文（取得した SVG）。 */
        volatile byte[] text;
        /** ホストの画素の、CSS px の大きさをつけた答え。 */
        volatile ImageProvider.Image sizedImage;
        volatile int asked = round;
        volatile long drawn;
        /** 表から外した（この実体の同期の中で書く）。 */
        boolean dropped;

        Entry(String src) {
            this.src = src;
        }

        @Override public boolean shown() { return drawn > 0 && drawn >= shownSince; }

        @Override public long drawn() { return drawn; }

        SharedImage.Decoded decoded() {
            SharedImage c = content;
            return c == null ? null : c.decoded;
        }
    }

    /** {@code src} そのものが出所の印。 */
    private static final Object SELF = new Object();

    /** 出所 {@code from} を覚える形（ホストの配列は弱く持つ）と、覚えた {@code mark} がその出所か。 */
    private static Object mark(Object from) {
        return from == SELF ? SELF : new SharedImage.HostArray(from);
    }

    private static boolean marks(Object mark, Object from) {
        return mark == from || mark instanceof SharedImage.HostArray a && a.is(from);
    }

    private final ImageStore store;
    private final boolean ownsStore;
    private final ImageFiles files;
    /** 取得のクライアント（null なら {@code http(s)} の画像を引かない）と、取得を走らせる実行器。 */
    @Nullable
    private final SafeHttpClient http;
    private final Executor network;
    private final ExecutorService ownNetwork;

    private final Map<String, Entry> entries = new ConcurrentHashMap<>();
    private final Map<String, Entry> hosted = new ConcurrentHashMap<>();
    /** {@link #releaseUnasked} を呼んだ回数（書くのは論理のスレッドだけ。描画のスレッドも読む）。 */
    private volatile int round;
    /** 覚えている数がこれを超えたら、使っている画像を聞き直してもらう（{@link #arrivals} を進める）。 */
    private volatile int askAgainAt = MAX_ENTRIES;
    /** 今の描画の番号（{@link #forView} でない読み手では、引くたびに進む）と、直近の描画の番号・その最も古いもの。 */
    private volatile long draw;
    private volatile boolean drawsKnown;
    private final long[] recent = new long[SHOWN_DRAWS];
    private int recentAt;
    private volatile long shownSince;

    private volatile boolean closed;
    private final AtomicInteger fetching = new AtomicInteger();
    private final AtomicInteger arrived = new AtomicInteger(), repainted = new AtomicInteger();
    /** 取得を待たない仕事の残り（この錠の中で読み書きする。{@link #awaitLocal}）。 */
    private final Object waiting = new Object();
    private int local;
    /** 届くたびに（読んだスレッドで）呼ぶ口（眠っている窓を起こす。BX-338）。 */
    private final CopyOnWriteArrayList<Runnable> listeners = new CopyOnWriteArrayList<>();

    /**
     * @param store     画素の置き場（{@code ownsStore} ならこの表と一緒に閉じる）
     * @param http      取得のクライアント。null なら {@code http(s)} の画像を引かない
     * @param network   取得（と取れた画像の復号）を走らせる実行器。null なら自分で 4 本のスレッドを作る。試験は呼び手のスレッドで走らせて決定的にする
     */
    public ImageFetcher(ImageStore store, boolean ownsStore, ImageFiles files, @Nullable SafeHttpClient http, @Nullable Executor network) {
        this.store = store;
        this.ownsStore = ownsStore;
        this.files = files;
        this.http = http;
        if (http == null || network != null) {
            this.ownNetwork = null;
            this.network = network;
        } else {
            AtomicInteger n = new AtomicInteger();
            this.ownNetwork = Executors.newFixedThreadPool(4, r -> {
                Thread t = new Thread(r, "bulix-http-image-" + n.incrementAndGet());
                t.setDaemon(true);
                return t;
            });
            this.network = ownNetwork;
        }
    }

    /** ビューの表にする: 描画の始まりと終わり・聞き直しの知らせが来るので、引いた回数で古さを測らない（面を持たない読み手だけがそうする）。 */
    ImageFetcher forView() {
        drawsKnown = true;
        return this;
    }

    // ---------------------------------------------------------------- 引く

    /** 描く側が {@code src} の画素を引く。まだ無ければ読み始めて null。 */
    @Nullable
    ImageProvider.Image image(String src) {
        Entry e = entry(src);
        if (e == null) return null;
        shown(e);
        SharedImage.Decoded d = loaded(e);
        return d == null ? null : d.image();
    }

    /** 描く側が GIF {@code src} の全フレームを引く。まだ無い・GIF でないなら null。 */
    @Nullable
    GifAnimation gif(String src) {
        Entry e = entry(src);
        if (e == null) return null;
        shown(e);
        SharedImage.Decoded d = loaded(e);
        return d == null ? null : d.gif();
    }

    /** 論理の側が {@code src} の画素を引く（文書の中の SVG が描く画像）。まだ無ければ null を返し、届いたら箱を組み直す知らせを出す。 */
    @Nullable
    ImageProvider.Image pixels(String src) {
        Entry e = entry(src);
        if (e == null) return null;
        e.asked = round;
        e.laidOut = true;
        SharedImage.Decoded d = loaded(e);
        if (d == null) return null;
        e.laidOut = false;
        return d.image();
    }

    /**
     * {@code src} の固有の画素数（{@link ImageProvider#intrinsicSize} の形）。{@code http(s)} は取得が済むまで null（取得を始める）、ほかは頭だけを
     * 今読む（画素は復号しない）。分かった寸法は、画素を手放しても残る。
     */
    @Nullable
    int[] size(String src) {
        Entry e = entry(src);
        if (e == null) return null;
        e.asked = round;
        e.sized = true;
        if (e.size == null) {
            if (ResourceUrls.isHttp(src)) loaded(e);
            else e.size = files.size(src);
        }
        return e.size;
    }

    /**
     * {@code <img>} が {@code src} を要求する（BX-397）: 頭（形式と寸法）が分かれば読めたとする。{@code http(s)} は取得を始め（前に失敗していても、もう 1 度）、
     * ほかは頭だけを背景で読む（画素は、描くときに復号する）。分かったら {@link #onArrival} の口を呼ぶ。
     */
    ImageAnswer request(String src) {
        Entry e = entry(src);
        if (e == null) return ImageAnswer.settled(ImageResult.FAILED);
        e.asked = round;
        if (ResourceUrls.isHttp(src)) {
            synchronized (e) {
                if (e.size == null && e.text == null && e.blank == SELF) e.blank = null;
            }
            if (e.size == null && e.text == null) loaded(e);
            return ImageAnswer.of(() -> {
                boolean busy = e.pending != null; // 先に読む（取得は、寸法を書いてから pending を消す）
                return e.size != null ? ImageProvider.result(e.size) : busy ? null : ImageResult.FAILED;
            });
        }
        if (e.size != null) return ImageAnswer.settled(ImageProvider.result(e.size));
        AtomicReference<ImageResult> found = new AtomicReference<>();
        local(1);
        Runnable head = () -> {
            ImageResult read = ImageResult.FAILED; // 読む途中の例外も失敗（結果を決めないと、要素が待ち続ける）
            try {
                int[] size = closed ? null : files.size(src);
                if (size != null && e.size == null) e.size = size;
                read = ImageProvider.result(size);
            } finally {
                found.set(read);
                local(-1);
                settled();
            }
        };
        try {
            store.executor().execute(head);
        } catch (RejectedExecutionException ex) { // 聞いた直後に閉じた
            found.set(ImageResult.FAILED);
            local(-1);
        }
        return ImageAnswer.of(found::get);
    }

    /** 取得を待たない仕事の残りを {@code by} だけ変える。 */
    private void local(int by) {
        synchronized (waiting) {
            local += by;
            if (local == 0) waiting.notifyAll();
        }
    }

    /** 画像か動画の結果が分かった: 届いた知らせの口を呼ぶ（組み直しも描き直しも求めない）。 */
    void settled() {
        for (Runnable r : listeners) r.run();
    }

    /** 取得した {@code http(s)} の、画像として復号しない本文（SVG）。取得中・失敗・ラスタの画像なら null（取得を始める）。 */
    @Nullable
    byte[] text(String url) {
        Entry e = entry(url);
        if (e == null) return null;
        e.asked = round;
        loaded(e);
        return e.text;
    }

    /**
     * ホストの画像のファイルの中身 {@code data} を、{@code src} の画像として描く側（{@code draw}）か論理の側が引く。同じ配列は 1 度だけ復号する。
     * 配列が替われば読み直し、済むまでは前の画素を返す。
     */
    @Nullable
    public ImageProvider.Image hosted(String src, byte[] data, boolean draw) {
        Entry e = hostedEntry(src, draw);
        if (stale(e, data)) {
            ImageDecoder decoder = ImageDecoder.standard();
            start(e, data, store.executor(), false, () -> take(e, data, data, false, decoder));
        }
        SharedImage.Decoded d = e.decoded();
        if (d != null && !draw) e.laidOut = false;
        return d == null ? null : d.image();
    }

    /** {@link #hosted(String, byte[], boolean)} の、復号済みの画素（非事前乗算。固有の大きさは CSS px で {@code cssW × cssH}）。 */
    @Nullable
    public ImageProvider.Image hosted(String src, int[] argb, int width, int height, float cssW, float cssH, boolean draw) {
        Entry e = hostedEntry(src, draw);
        if (stale(e, argb)) {
            start(e, argb, store.executor(), false, () -> {
                if (SharedImage.shows(e.content, argb, width, height)) e.loaded = mark(argb); // 新しい配列でも画素は同じ: 写し直さず、描き直しも頼まない
                else hold(e, argb, SharedImage.key(argb, width), c -> c.premultiply(argb, width, height), null, e.size);
            });
        }
        SharedImage.Decoded d = e.decoded();
        if (d == null) return null;
        if (!draw) e.laidOut = false;
        ImageProvider.Image img = e.sizedImage;
        if (img == null || img.pixmap() != d.image().pixmap() || img.cssW() != cssW || img.cssH() != cssH) {
            e.sizedImage = img = new ImageProvider.Image(d.image().pixmap(), cssW, cssH);
        }
        return img;
    }

    private Entry hostedEntry(String src, boolean draw) {
        Entry e = hosted.get(src);
        if (e == null) e = added(hosted, src);
        if (draw) {
            shown(e);
        } else {
            e.asked = round;
            e.laidOut = true;
        }
        return e;
    }

    /** {@code src} を使っていると知らせる（結果を自分で覚えて聞き直さない読み手）。読み始めない。 */
    public void touch(String src) {
        Entry e = entries.get(src);
        if (e != null) e.asked = round;
        Entry h = hosted.get(src);
        if (h != null) h.asked = round;
    }

    @Nullable
    private Entry entry(String src) {
        Entry e = entries.get(src);
        if (e != null) return e;
        if (closed || http == null && ResourceUrls.isHttp(src)) return null;
        return added(entries, src);
    }

    private Entry added(Map<String, Entry> table, String src) {
        Entry e = table.computeIfAbsent(src, Entry::new);
        int n = entries.size() + hosted.size();
        if (!drawsKnown) {
            if (n > MAX_ENTRIES) dropOldest(e);
        } else if (n > askAgainAt) {
            askAgainAt = Integer.MAX_VALUE;
            arrived.incrementAndGet();
            for (Runnable r : listeners) r.run();
        }
        return e;
    }

    private void shown(Entry e) {
        e.asked = round;
        if (!drawsKnown) beginDraw();
        e.drawn = draw;
    }

    // ---------------------------------------------------------------- 読む

    /** {@code src} から読む画像 {@code e} の画素。無ければ読み始める（呼んだスレッドで走る実行器なら、読み終えた画素を返す）。 */
    private SharedImage.Decoded loaded(Entry e) {
        SharedImage.Decoded d = e.decoded();
        if (d != null || !stale(e, SELF)) return d;
        ImageDecoder decoder = ImageDecoder.standard(); // 頼んだスレッドの文脈の復号の口
        SharedImage c = e.content;
        byte[] kept = c == null ? null : c.encoded;
        if (!ResourceUrls.isHttp(e.src)) start(e, SELF, store.executor(), false, () -> take(e, SELF, files.read(e.src), false, decoder));
        else if (kept != null) start(e, SELF, store.executor(), false, () -> take(e, SELF, kept, true, decoder));
        else start(e, SELF, network, true, () -> take(e, SELF, http.fetchBytes(e.src, MAX_BYTES), true, decoder));
        return e.decoded();
    }

    /** 画像 {@code e} を出所 {@code from} から読む要るか（まだ読んでいない・替わった・画素を手放した）。 */
    private static boolean stale(Entry e, Object from) {
        return e.pending == null && !marks(e.blank, from) && (!marks(e.loaded, from) || e.decoded() == null);
    }

    private interface Work {
        void run() throws IOException;
    }

    /** 画像 {@code e} を出所 {@code from} から読む仕事を {@code on} で始める。{@code remote} は取得を待つ仕事（{@link #awaitLocal} が待たない）。 */
    private void start(Entry e, Object from, Executor on, boolean remote, Work work) {
        synchronized (e) {
            if (closed || e.dropped || !stale(e, from)) return;
            e.pending = from;
        }
        if (remote) {
            fetching.incrementAndGet();
        } else {
            local(1);
        }
        Runnable job = () -> {
            SharedImage.Decoded shown = e.decoded();
            int[] size = e.size;
            try {
                if (!closed) work.run();
            } catch (IOException ex) {
                // ファイルは後から置かれうるので、読めなかったことを覚えない（次に引いたときに読み直す）。中身が変わらないものは覚える
                if (remote || from != SELF || io.github.bulixengine.core.l1_base.resource_access.DataUri.is(e.src)) blank(e, from, null, null);
            } catch (RuntimeException | OutOfMemoryError ex) {
                // パスとして読めない名前（Windows の Path.of は "item:minecraft:beacon" の ':' で投げる）は、何度引いても同じ（BX-100）
                blank(e, from, null, null);
            } finally {
                done(e, remote, shown, size);
            }
        };
        try {
            on.execute(job);
        } catch (RejectedExecutionException ex) { // 聞いた直後に閉じた（close と競った）
            done(e, remote, e.decoded(), e.size);
        }
    }

    /** 仕事が終わった: 結果を見えるようにし、レイアウトか描画が変わるなら知らせる。{@code shown}・{@code before} は始める前の画素と寸法。 */
    private void done(Entry e, boolean remote, SharedImage.Decoded shown, int[] before) {
        synchronized (e) {
            e.pending = null;
        }
        if (!closed) {
            boolean relayout = remote || e.laidOut || e.sized && !Arrays.equals(before, e.size);
            e.laidOut = false;
            if (relayout) arrived.incrementAndGet();
            else if (e.decoded() != shown) repainted.incrementAndGet();
        }
        if (remote) {
            fetching.decrementAndGet();
        } else {
            local(-1);
        }
        settled();
    }

    /** 読んだファイルの中身 {@code data} を画像 {@code e} のものにする。{@code keep} は、引き直せない中身を画素と一緒に持つか。 */
    private void take(Entry e, Object from, byte[] data, boolean keep, ImageDecoder decoder) throws IOException {
        if (data == null) {
            blank(e, from, null, null);
            return;
        }
        int[] head = ImageHeader.size(data);
        if (head == null) { // ラスタでない（SVG）: 描く大きさで描画の側がラスタ化する
            blank(e, from, null, keep ? data : null);
            return;
        }
        hold(e, from, SharedImage.key(data, decoder), c -> c.decode(data, decoder), keep ? data : null,
                ImageProvider.withOrientation(head, ExifOrientation.of(data)));
    }

    /** 鍵 {@code key} の中身を画像 {@code e} のものにし、画素を {@code how} で作る（ほかのビューがもう作っていればそれを使う）。 */
    private void hold(Entry e, Object from, Object key, SharedImage.Decoding how, byte[] keep, int[] head) throws IOException {
        SharedImage c = store.claim(key, e);
        if (c == null) return; // 閉じた
        try {
            store.decode(c, how, keep);
        } finally {
            SharedImage was;
            SharedImage.Decoded d = c.decoded;
            synchronized (e) {
                was = e.content;
                if (e.dropped) {
                    was = c;
                } else if (d == null) { // 読めない: 前の画素も出さない
                    if (was == c) was = null;
                    e.content = null;
                    e.loaded = null;
                    e.blank = mark(from);
                    e.size = head;
                    store.release(c, e);
                } else {
                    e.content = c;
                    e.loaded = mark(from);
                    e.blank = null;
                    if (from == SELF) e.size = ImageProvider.withOrientation(new int[]{d.image().pixmap().width(), d.image().pixmap().height()}, d.image().orientation());
                }
            }
            if (was != null && (was != c || e.dropped)) store.release(was, e);
        }
    }

    /** 画像 {@code e} の出所 {@code from} には画素が無い（{@code size} は頭から読めた寸法、{@code text} は復号しない本文。どちらも null 可）。 */
    private void blank(Entry e, Object from, int[] size, byte[] text) {
        SharedImage was;
        synchronized (e) {
            was = e.content;
            e.content = null;
            e.loaded = null;
            e.blank = mark(from);
            e.text = text;
            if (size != null) e.size = size;
        }
        if (was != null) store.release(was, e);
    }

    // ---------------------------------------------------------------- 描画と、使わなくなった画像

    /** ビューの描画の始まり（描画のスレッド）: これより後に引かれた画像が、この描画の画像。 */
    public void beginDraw() {
        long d = store.nextDraw();
        synchronized (recent) {
            draw = d;
            shownSince = recent[recentAt];
            recent[recentAt] = d;
            recentAt = (recentAt + 1) % recent.length;
        }
    }

    /** ビューの描画の終わり。 */
    public void endDraw() {
        store.settle();
    }

    /**
     * 文書が使う画像を全て聞き直した後に呼ぶ: 前に呼んでから 1 度も聞かれていない画像を、覚えている数が {@link #MAX_ENTRIES} に収まるまで
     * 古い順に手放す。使っている画像は、画像が届くたびに全てが聞き直されるので、手放すと同じ画像をまた読み始めて終わらない。
     */
    void releaseUnasked() {
        int now = round;
        round = now + 1;
        record Old(Map<String, Entry> table, Entry entry, int asked) {}
        int over = entries.size() + hosted.size() - MAX_ENTRIES;
        if (over > 0) {
            List<Old> unasked = new ArrayList<>(); // 並べる間に描画のスレッドが聞いても順が崩れないよう、値を写す
            for (Map<String, Entry> table : List.of(entries, hosted)) {
                for (Entry e : table.values()) if (e.asked < now && e.pending == null && !e.shown()) unasked.add(new Old(table, e, e.asked));
            }
            unasked.sort(java.util.Comparator.comparingInt(Old::asked));
            for (int i = 0, n = Math.min(over, unasked.size()); i < n; i++) drop(unasked.get(i).table(), unasked.get(i).entry());
        }
        askAgainAt = entries.size() + hosted.size() + MAX_ENTRIES;
    }

    /** 聞き直しの無い読み手（面を持たない描画器）: 最後に引いたのが最も古い画像を手放す。 */
    private void dropOldest(Entry keep) {
        Entry oldest = null;
        for (Map<String, Entry> table : List.of(entries, hosted)) {
            for (Entry e : table.values()) if (e != keep && e.pending == null && (oldest == null || e.drawn < oldest.drawn)) oldest = e;
        }
        if (oldest != null) drop(entries.get(oldest.src) == oldest ? entries : hosted, oldest);
    }

    private void drop(Map<String, Entry> table, Entry e) {
        table.remove(e.src, e);
        SharedImage was;
        synchronized (e) {
            e.dropped = true;
            was = e.content;
            e.content = null;
        }
        if (was != null) store.release(was, e);
    }

    // ---------------------------------------------------------------- 知らせ

    /** 寸法か、論理の側の待つ画素が新しく分かった累計。変わったら、使う画像の大きさを引き直して組み直す。 */
    public int arrivals() {
        return arrived.get();
    }

    /** 画素だけが新しく届いた累計。変わったら描き直す（組み直しは要らない）。 */
    public int repaints() {
        return repainted.get();
    }

    /** 取得中の件数。 */
    public int pending() {
        return fetching.get();
    }

    /**
     * 取得を待たない画像（{@code data:}・クラスパス・ファイル・ホストの画像）が全て済むまで待つ。割り込まれたら、印を戻してすぐに戻る。
     *
     * @return 済んだか（割り込まれたら false）
     */
    public boolean awaitLocal() {
        synchronized (waiting) {
            try {
                while (local > 0) waiting.wait();
                return true;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
    }

    /** 届くたびに（読んだスレッドで）{@code listener} を呼ぶ（BX-338。眠っている窓を起こす）。返した口を呼ぶと外す。 */
    public Runnable onArrival(Runnable listener) {
        Runnable r = java.util.Objects.requireNonNull(listener, "listener");
        listeners.add(r);
        return () -> listeners.remove(r);
    }

    ImageFiles files() {
        return files;
    }

    /** {@code http(s)} の画像を取得する表か。 */
    boolean fetches() {
        return http != null;
    }

    /** 試験: {@code src} の結果（画素・寸法・読めなかったこと）を覚えているか。 */
    boolean remembers(String src) {
        Entry e = entries.get(src);
        return e != null && (e.content != null || e.blank != null);
    }

    /** 知らせる口を外し、読むのを止め、使っている画素を返す。まだ始まっていない仕事は何もせずに終える。2 度目からは何もしない。 */
    public void close() {
        closed = true;
        listeners.clear();
        if (ownNetwork != null) for (Runnable never : ownNetwork.shutdownNow()) never.run();
        for (Map<String, Entry> table : List.of(entries, hosted)) for (Entry e : table.values()) drop(table, e);
        if (ownsStore) store.close();
    }
}
