package io.github.bulixengine.core.l4_paint.image_resources;

import io.github.bulixengine.core.l1_base.media.image_request.ImageAnswer;
import io.github.bulixengine.core.l1_base.media.image_request.ImageResult;
import io.github.bulixengine.core.l1_base.resource_access.ClasspathResources;
import io.github.bulixengine.core.l1_base.resource_access.SafeHttpClient;
import io.github.bulixengine.core.l1_base.resource_access.ResourceUrls;


import io.github.bulixengine.core.l1_base.media.VideoAudio;
import io.github.bulixengine.core.l1_base.media.video_frames.VideoSource;
import io.github.bulixengine.core.l1_base.media.VideoPlayer;
import io.github.bulixengine.core.l1_base.resource_access.DataUri;
import io.github.bulixengine.core.l1_base.resource_access.MediaUrls;
import io.github.bulixengine.core.l1_base.raster.image_decoding.GifAnimation;
import io.github.bulixengine.core.l1_base.raster.image_decoding.ExifOrientation;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l2_document.svg.SvgImage;
import io.github.bulixengine.core.l1_base.text.font.SystemFonts;
import io.github.bulixengine.api.NetworkPolicy;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import io.github.bulixengine.spi.media.AudioOutput;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;

/**
 * 画像項目（{@code <img>}・{@code background-image}）の {@code src} を画素に解決する差し込み口。
 * Minecraft のリソースや HTTP を引く実装は呼び出し側が差し替える。既定は {@link #standard()}。
 */
@FunctionalInterface
public interface ImageProvider {

    /**
     * 画像の画素と CSS px の固有サイズ。
     *
     * @param pixmap      事前乗算の画素（ファイルに保存された向きのまま）
     * @param cssW        固有の幅（CSS px。{@code srcset} の密度の画像などは画素の数と違う。保存された向きの幅）
     * @param orientation ファイルが持つ向き（EXIF の値 1〜8。{@link ExifOrientation}）。描画器が要素の {@code image-orientation} に従って
     *                    画素を直す（{@code from-image} なら直し、{@code none} なら保存のまま。BX-323B ②）。向きを持たない画像は 1
     */
    record Image(Pixmap pixmap, float cssW, float cssH, int orientation) {
        /** 向きを持たない画像。 */
        public Image(Pixmap pixmap, float cssW, float cssH) {
            this(pixmap, cssW, cssH, ExifOrientation.NORMAL);
        }
    }

    /**
     * {@code src} を引く。{@code boxW × boxH} は描く先の大きさ（デバイス画素）で、SVG のようにベクターの画像はこの大きさで
     * ラスタライズする。引けなければ（読み込み中・失敗・未対応）null。
     */
    Image load(String src, int boxW, int boxH);

    /** {@link #intrinsicSize} の答えの中の向きの位置（無ければ向きは 1）。 */
    int ORIENTATION = 2;

    /** 固有の画素数の答え {@code size}（{@link #intrinsicSize}）の向き。null・2 つの答えは 1。 */
    static int orientationOf(int[] size) {
        return size != null && size.length > ORIENTATION ? size[ORIENTATION] : ExifOrientation.NORMAL;
    }

    /** 寸法 {@code [w, h]} に向き {@code orientation} を足した答え（向きが 1 なら {@code [w, h]} のまま）。 */
    static int[] withOrientation(int[] size, int orientation) {
        if (size == null || orientation == ExifOrientation.NORMAL) return size;
        return new int[]{size[0], size[1], orientation};
    }

    /**
     * 画像の項目そのもの（種別・属性つき）を渡して引く。動画のように {@code src} だけでは決まらないものは
     * こちらを上書きする。既定は {@link #load(String, int, int)}。
     *
     * <p>返す {@link Image#pixmap()} を使い回して中身を書き換えるなら、そのたびに {@code Pixmap.markChanged()} を呼ぶ。
     */
    default Image load(io.github.bulixengine.core.l4_paint.paint_item.PaintItem item, int boxW, int boxH) {
        return load(item.text(), boxW, boxH); // <canvas> の画素は箱が写して描き手が直に読む（BX-366B。ここへは来ない）
    }

    /**
     * 画像 {@code src} の固有の画素数 {@code [w, h]}（画素を復号せずに分かるときだけ。ラスタの画像は頭から読む）。分からない・読み込み中・
     * SVG（寸法は SVG の文書から読む）なら null。レイアウトが {@code <img>} の固有の大きさに使う（BX-290・決定 BZ）。既定は答えない。
     * 寸法は保存された向きのもので、ファイルが向き（EXIF）を持てば 3 つめにその値を置く（{@code [w, h, orientation]}。{@link #ORIENTATION}。
     * 2 つなら向きは 1）。幅と高さを入れ替えるかは要素の {@code image-orientation} で読み手が決める（BX-323B ②）。
     */
    default int[] intrinsicSize(String src) {
        return null;
    }

    /**
     * 画像としての SVG の文書 {@code src}（{@code <img src="*.svg">}・{@code url(*.svg)} の層。BX-323B ②）。箱の組み立てが 1 度だけ引いて
     * 箱へ写し、寸法と描画が同じ文書を読む。読めない・読み込み中・SVG でなければ null。既定は {@code data:} の SVG だけ。
     */
    default SvgImage svg(String src) {
        return SvgImage.isSvgDataUri(src) ? SvgImage.cachedFromDataUri(src) : null;
    }

    /**
     * 論理の側が {@code src} の画素を引く（文書の中の SVG が描く画像。BX-396）。まだ無ければ null で、届いたら箱を組み直す知らせが出る
     * （{@link #load} の画像は描き直すだけ）。既定は {@link #load(String, int, int)}。
     */
    default Image pixels(String src) {
        return load(src, 0, 0);
    }

    /**
     * {@code <img>} の要求（BX-397）: 読み始めて、結果の読み口を返す。読めたかは頭（形式と寸法）で決め、画素の復号は待たない。箱の無い画像も読む。
     * 既定は、今分かる寸法だけで答える。
     */
    default ImageAnswer request(String src) {
        int[] size = intrinsicSize(src);
        return ImageAnswer.settled(size != null ? result(size) : result(svg(src)));
    }

    /** ホストが中身を替えた後の聞き直し（{@code DocumentOwner#imageAgain}）。ホストの出所を持たない読み方では null。 */
    default ImageAnswer again(String src, boolean fromHost) {
        return null;
    }

    /** 固有の画素数（{@link #intrinsicSize} の形）の結果。横に寝かせた写真（EXIF の 5〜8）は、立てた向きの幅と高さ。 */
    static ImageResult result(int[] size) {
        if (size == null) return ImageResult.FAILED;
        return orientationOf(size) >= 5 ? new ImageResult(size[1], size[0]) : new ImageResult(size[0], size[1]);
    }

    /** SVG の文書の結果。寸法が無く比だけあれば、300 × 150 に収まる大きさ（CSS Images 3 §5.2。Chrome の {@code naturalWidth} と同じ）。 */
    static ImageResult result(SvgImage svg) {
        if (svg == null) return ImageResult.FAILED;
        double w = svg.width(), h = svg.height(), ratio = svg.naturalRatio();
        if (Double.isNaN(svg.naturalWidth()) && Double.isNaN(svg.naturalHeight()) && ratio > 0) {
            w = Math.min(300, 150 * ratio);
            h = w / ratio;
        }
        return new ImageResult((int) Math.round(w), (int) Math.round(h));
    }

    /** 文書が使う画像の大きさを全て引き直した後の知らせ: 使われなくなった画像を手放してよい（{@link ImageFetcher#releaseUnasked}）。 */
    default void releaseUnasked() { }

    /** 頁の {@code <video>}・{@code <audio>} の {@code src} から決める、開く中身の名前（再生ごとに 1 度、論理の側で聞く。{@code View.Builder#mediaNames}。BX-404）。 */
    default String mediaName(String src) {
        return src;
    }

    /** ホストへ聞いた画像の名前（使い終えた画像の知らせをホストが受けないなら null で、使う数も数えない。BX-404）。 */
    default AskedImages asked() {
        return null;
    }

    /**
     * 既定の解決。次を引く: {@code data:} の SVG と PNG/JPEG/GIF・
     * クラスパス（{@code classpath:} か先頭 {@code /}）。ローカルのファイル（{@code file:}・絶対パス・相対パス）は読まない
     * （{@link #standard(Path)} で基準のディレクトリを渡したときだけ。BX-263 ⑥・決定 BO）。HTTP は引かない（{@link #web()} を使う）。
     *
     * <p>面を持たない描画器・道具・試験の読み方で、呼ぶたびに別の置き場を持ち、引いたスレッドで復号する（ビューは {@link #view} で、
     * エンジンの置き場と背景のスレッドを使う。経路は同じで、走らせる実行器だけが違う。BX-396）。</p>
     */
    static ImageProvider standard() {
        return standard(null, ClasspathResources.ENGINE_ONLY);
    }

    /**
     * {@link #standard()} に加えて、{@code directory} の下にあるローカルのファイルを読む。相対パスは {@code directory} からの相対で、
     * {@code file:} と絶対パスは {@code directory} の下にあるときだけ（{@code ..}・シンボリックリンクで外へ出るものは読まない）。
     *
     * @throws IllegalArgumentException {@code directory} がディレクトリでない
     */
    static ImageProvider standard(Path directory) {
        return standard(directory, ClasspathResources.ENGINE_ONLY);
    }

    private static ImageProvider standard(Path directory, ClasspathResources classpath) {
        return new Standard(new ImageFetcher(ImageStore.direct(), true, ImageFiles.under(directory, classpath), null, null), false);
    }

    /**
     * {@link #standard()} に加えて {@code http(s)://} の画像も引く（ローカル／LAN への接続は断る）。読むのも復号も背景のスレッドなので、初回は
     * null を返し、届いた次のフレームから見える（{@link Web#onArrival}）。窓のビューアのための入口で、画素の置き場は自分で持つ。
     */
    static Web web() {
        return new Web(false);
    }

    /** {@link #web()} に加えて、{@code directory} の下のローカルのファイルを読む（{@link #standard(Path)} と同じ規則）。 */
    static Web web(Path directory) {
        return new Web(false, directory);
    }

    /**
     * エンジンのビューの読み方（BX-396）: 画素はエンジンの置き場 {@code store} が持ち、背景のスレッドで読んで復号する。
     *
     * @param http      {@code http(s)://} の画像を引くか
     * @param videos    {@code <video>} を復号の口で再生するか（{@code View.Builder#videos}。BX-366C）。画像の取得をホストが自分の規則で受け持つ
     *                  面（Minecraft の MOD）は {@code http} を切ってこれだけを立てる。遠くの GIF はエンジンが取得しないので、復号の口へ動画として渡す
     * @param directory null でなければ、その下のローカルのファイルも読む
     * @param classpath クラスパスの資源を探す範囲（エンジン自身 → ビューの資源のクラスローダー。BX-367F）
     */
    static Web view(ImageStore store, boolean http, boolean videos, Path directory, ClasspathResources classpath) {
        return new Web(new ImageFetcher(store, false, ImageFiles.under(directory, classpath),
                http ? new SafeHttpClient(NetworkPolicy.publicOnly()) : null, null), videos);
    }

    /** 読み方 {@code p} の画像の表（{@link #standard()}・{@link Web} だけが持つ。ほかは {@link IllegalArgumentException}）。 */
    static ImageFetcher fetcherOf(ImageProvider p) {
        if (p instanceof Web w) return w.fetcher();
        if (p instanceof Standard s) return s.fetcher;
        throw new IllegalArgumentException("画像の表を持たない読み方: " + p);
    }

    /** 動画の項目ごとの、音の出口の作り手（{@link Web#audio}）。 */
    @FunctionalInterface
    interface AudioSinks {
        java.util.function.Supplier<? extends AudioOutput> of(io.github.bulixengine.core.l4_paint.paint_item.PaintItem video);
    }

    /** ビューの読み方（{@link #web()}・{@link #view}）。{@link #arrivals()}・{@link #repaints()} で、届いた画像を見られる。 */
    final class Web implements ImageProvider {
        private final ImageFetcher fetcher;
        private final Standard delegate;
        private volatile UnaryOperator<String> names = UnaryOperator.identity();

        /** 自分の置き場と取得のクライアントを持つ読み方（{@code allowPrivate} なら LAN・ループバックへも接続する。試験）。 */
        public Web(boolean allowPrivate) {
            this(allowPrivate, null);
        }

        /** {@code localDirectory} が null ならローカルのファイルは読まない。 */
        public Web(boolean allowPrivate, Path localDirectory) {
            this(new ImageFetcher(ImageStore.pooled(io.github.bulixengine.core.l4_paint.resource_budget.ResourcePool.unlimited()), true,
                    ImageFiles.under(localDirectory, ClasspathResources.ENGINE_ONLY),
                    new SafeHttpClient(allowPrivate ? NetworkPolicy.permissive() : NetworkPolicy.publicOnly()), null), true);
        }

        /** 読むことを表 {@code fetcher} に任せる（試験は呼び手のスレッドで走らせる表を渡して決定的にする）。 */
        public Web(ImageFetcher fetcher, boolean playsVideo) {
            this.fetcher = fetcher.forView();
            delegate = new Standard(fetcher, playsVideo);
        }

        /** 画像の表。 */
        public ImageFetcher fetcher() {
            return fetcher;
        }

        /**
         * 固有の大きさが新しく分かった数（取れた画像と、映像の大きさが分かった動画の和。増えたら論理の側が画像の要素の大きさを引き直す）。
         */
        public int arrivals() {
            return fetcher.arrivals() + delegate.videoSizes.get();
        }

        /** 画素だけが届いた数（増えたら描き直す。BX-396）。 */
        public int repaints() {
            return fetcher.repaints();
        }

        /** 画像が届いたら {@code wake} を呼ぶ。戻り値で外す。 */
        public Runnable onArrival(Runnable wake) {
            return fetcher.onArrival(wake);
        }

        /** GIF アニメーションの時計（テスト用に差し替えられる。既定は現在時刻）。 */
        public Web clock(java.util.function.DoubleSupplier clock) {
            delegate.clock = clock;
            return this;
        }

        /**
         * 描き直し続ける要る GIF・動画があるか（ビューアの起床の合図。BX-351）: 取得待ちか再生中の動画（一時停止・終わり・失敗は数えない。
         * ページの操作をまだ写していない動画は数える）と、まだ動く GIF。今の文書で使われているかは {@link #retainMedia} で絞る。
         */
        public boolean hasAnimation() {
            return delegate.hasAnimation();
        }

        /** 動画・GIF の再生を 1 つでも持っているか（{@link #retainMedia} を呼ぶ要るか）。 */
        public boolean holdsMedia() {
            return delegate.holdsMedia();
        }

        /**
         * 今の文書（確定したシーンの動画の命令。{@code SceneMedia#videos}）が使う再生の鍵 {@code keys}（{@code SceneVideo#key}: 要素の再生の
         * 状態か、GIF の画像は中身の指定）に無い動画・GIF の再生を閉じて忘れる（BX-351・BX-367B。文書の差し替え・要素の削除・{@code src} の
         * 変更で復号器と音の出口を放す。同じ URL でも別の要素・別の文書の再生は鍵が違うので閉じる）。{@code mutedKeys} は {@code muted} の
         * 要素の鍵（画面の外の要素の値。描かれる要素は描く拍にも知らせる）。描画のスレッドで呼ぶ。
         */
        public void retainMedia(java.util.Set<?> keys, java.util.Set<?> mutedKeys) {
            delegate.retainMedia(keys, mutedKeys);
        }

        /**
         * 開いている再生の音を流す（ビューの描く拍ごとに、動画の箱が見えているかに依らず。頁を開いている間は画面の外の動画も鳴り、ページの
         * 一時停止・位置の移動も届く。Chrome と同じ。BX-368 の実機の操作）。費用は開いている再生の数。描画のスレッドで、その拍の描画の前に呼ぶ。
         */
        public void pumpMedia() {
            delegate.pumpMedia();
        }

        /**
         * 動画の復号の口（ホストの SPI を {@code core.l5_host.host_media.VideoDecoderBridge} が写して渡す。既定は {@link VideoSource#NONE} で、{@code <video>} に「再生できない」と描く）。
         * 開く・閉じる仕事はエンジンの動画の実行器で走らせる。
         */
        public Web videoSource(VideoSource decoder) {
            return videoSource(decoder, Standard.VIDEO_IO);
        }

        /** {@link #videoSource(VideoSource)} の開く・閉じる仕事を {@code executor} で走らせる（テストは呼び手のスレッドを渡す）。 */
        public Web videoSource(VideoSource decoder, java.util.concurrent.Executor executor) {
            delegate.closeVideos();
            delegate.videoSource = decoder == null ? VideoSource.NONE : decoder;
            delegate.videoExecutor = executor;
            return this;
        }

        /**
         * 動画の音の出口（単体アプリ。BX-216）。渡すと音を読み捨てず、動画ごとに 1 つ作った出口へ流す（{@code sinks} は初めて描いた動画の項目を
         * 受け、音が要るときに呼ぶ作り手を返す）。null なら読み捨てる（既定）。再生中の動画は閉じる（次の描画で開き直す）。
         */
        public Web audio(AudioSinks sinks) {
            delegate.closeVideos();
            delegate.audio = sinks;
            return this;
        }

        /** 再生中の動画を閉じ、取得を止める（1 つが失敗しても残りを閉じる）。以後は動画を開かず、取得も始めない。2 度目からは何もしない。 */
        public void close() {
            delegate.closed = true;
            try (OwnedResources mine = new OwnedResources()) {
                mine.own(fetcher::close);
                mine.own(delegate::closeVideos);
            }
        }

        @Override
        public Image load(io.github.bulixengine.core.l4_paint.paint_item.PaintItem item, int boxW, int boxH) {
            return delegate.load(item, boxW, boxH);
        }

        @Override
        public Image load(String src, int boxW, int boxH) {
            return delegate.load(src, boxW, boxH);
        }

        @Override
        public int[] intrinsicSize(String src) {
            return delegate.intrinsicSize(src);
        }

        @Override
        public Image pixels(String src) {
            return delegate.pixels(src);
        }

        @Override
        public SvgImage svg(String src) {
            return delegate.svg(src);
        }

        @Override
        public ImageAnswer request(String src) {
            return delegate.request(src);
        }

        @Override
        public void releaseUnasked() {
            fetcher.releaseUnasked();
        }

        /** 頁の動画と音の名前の読み替えを付ける（ビューを作るとき。既定はそのまま）。 */
        public Web mediaNames(UnaryOperator<String> names) {
            this.names = names;
            return this;
        }

        @Override
        public String mediaName(String src) {
            return names.apply(src);
        }
    }

    final class Standard implements ImageProvider {
        /** 読んだ SVG の文書を覚える数の上限。 */
        private static final int MAX_SVGS = 128;
        /** 読めなかった SVG の印。 */
        private static final Object MISSING = new Object();
        /** 読んだ SVG の文書（読めなかったものは {@link #MISSING}。{@link #svg}）。 */
        private final Map<String, Object> svgs = new ConcurrentHashMap<>();

        /** 画像の表（読む・復号する・画素を借りるのは全てここ。BX-396）。 */
        final ImageFetcher fetcher;
        volatile java.util.function.DoubleSupplier clock = io.github.bulixengine.core.l1_base.primitives.Clock.SYSTEM::now;
        /** GIF の再生の位置と表示中の 1 枚（ビューのもの。鍵は {@link #videos} と同じ。全フレームの画素は {@link #fetcher} から描くたびに借りる）。 */
        private final Map<Object, GifAnimation.Player> gifs = new ConcurrentHashMap<>();
        volatile VideoSource videoSource = VideoSource.NONE;
        volatile java.util.concurrent.Executor videoExecutor;
        volatile AudioSinks audio;
        /** {@code <video>} を再生する面か（{@link Web}。{@link #standard()} は再生しない）。 */
        private final boolean playsVideo;
        /** {@link Web#close} の後（動画を開き直さない）。 */
        volatile boolean closed;
        /** 映像の大きさが分かった動画の数（{@link Web#arrivals}）と、数えた動画。 */
        final java.util.concurrent.atomic.AtomicInteger videoSizes = new java.util.concurrent.atomic.AtomicInteger();
        private final java.util.Set<VideoPlayer> sized = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
        /**
         * 開いている再生と音の流し先。鍵は再生の鍵（要素の再生の状態 {@code MediaPlayback} の参照。GIF の画像は中身の指定の文字列。
         * {@code SceneVideo#key}。BX-367B）。
         */
        private final Map<Object, VideoPlayer> videos = new ConcurrentHashMap<>();
        private final Map<Object, VideoAudio> sounds = new ConcurrentHashMap<>();
        /** 同時に開いておく再生の数の上限（越えた要素は閉じた再生が出るまで「再生できない」の画。開き直しを繰り返さない）。 */
        static final int MAX_PLAYERS = 16;
        private final VideoPlaceholder unsupportedVideo = new VideoPlaceholder();
        static final java.util.concurrent.Executor VIDEO_IO = java.util.concurrent.Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "bulix-video-io");
            t.setDaemon(true);
            return t;
        });

        Standard(ImageFetcher fetcher, boolean playsVideo) {
            this.fetcher = fetcher;
            this.playsVideo = playsVideo;
        }

        boolean hasAnimation() {
            for (GifAnimation.Player p : gifs.values()) if (p.isRunning()) return true;
            for (Map.Entry<Object, VideoPlayer> e : videos.entrySet()) {
                VideoPlayer v = e.getValue();
                if (v.isFailed() || v.isClosed()) continue; // 「再生できない」は動かない
                // 頼まれた再生・位置の移動は描いて写す
                if (v.isActive() || (e.getKey() instanceof io.github.bulixengine.core.l1_base.media.MediaPlayback p && p.pending(v))) return true;
            }
            return false;
        }

        boolean holdsMedia() {
            return !videos.isEmpty() || !gifs.isEmpty();
        }

        void retainMedia(java.util.Set<?> keys, java.util.Set<?> mutedKeys) {
            for (Map.Entry<Object, VideoAudio> e : sounds.entrySet()) e.getValue().mute(mutedKeys.contains(e.getKey()));
            if (!keys.containsAll(videos.keySet())) closeVideos(key -> !keys.contains(key));
            gifs.keySet().removeIf(key -> !keys.contains(key));
        }

        void pumpMedia() {
            if (videos.isEmpty()) return;
            double now = clock.getAsDouble();
            for (Map.Entry<Object, VideoPlayer> e : videos.entrySet()) {
                VideoPlayer v = e.getValue();
                if (v.isFailed() || v.isClosed() || v.isUnsupported()) continue;
                VideoAudio a = sounds.get(e.getKey());
                if (a == null) {
                    v.drainAudio(); // 出口の無い面
                    continue;
                }
                boolean moved = e.getKey() instanceof io.github.bulixengine.core.l1_base.media.MediaPlayback p && p.sync(v);
                a.pump(v, moved, now);
            }
        }

        void closeVideos() {
            closeVideos(key -> true);
        }

        /** 鍵が {@code gone} の再生とその音を手放して閉じる（1 つが閉じられなくても残りを閉じる）。 */
        private void closeVideos(java.util.function.Predicate<Object> gone) {
            try (OwnedResources closing = new OwnedResources()) {
                for (Object key : sounds.keySet()) if (gone.test(key)) closing.own(sounds.remove(key));
                for (Object key : videos.keySet()) if (gone.test(key)) closing.own(videos.remove(key));
            }
        }

        /**
         * 動画（{@link Web} だけ）。復号の口へ渡すのは {@code http(s)} と、ホストがローカルのディレクトリを渡したときのその下の実在のファイル
         * （{@code file:} の URI。{@link LocalFiles} の線引き）と、エンジンが定めない形のホストの資源の名前（{@link MediaUrls#isHostName}。
         * そのまま渡し、開くかはホストが決める。BX-368 の実機の操作）だけ。音の出口（{@link Web#audio}）があれば音を流し、無ければ読み捨てる。
         * 口が再生できない環境なら「再生できない」の画を描く（BX-261）。再生は要素の再生の状態ごとに 1 本（同じ URL の要素も別々に開く）で、
         * ページの操作をそこから写す。要素の再生を持たない項目（GIF の画像）は中身の指定ごとに 1 本を分け合う（BX-367B）。
         */
        private Image video(io.github.bulixengine.core.l4_paint.paint_item.PaintItem item, int boxW, int boxH) {
            io.github.bulixengine.core.l1_base.media.MediaPlayback playback = playback(item);
            String src = name(item);
            if (closed) return null;
            if (!playsVideo) return refused(item, "このビューは動画を再生しない（View.Builder#videos）", null);
            boolean external = MediaUrls.isSupportedExternalVideoUrl(src), named = !external && MediaUrls.isHostName(src);
            if (!external && !named && (fetcher.files().root() == null || ResourceUrls.isHttp(src) || DataUri.is(src))) {
                return refused(item, "動画として開けない指定: " + src, null);
            }
            VideoSource decoder = videoSource;
            if (!decoder.supported()) return refused(item, "動画の復号の口が無い", unsupportedVideo.at(boxW, boxH));
            AudioSinks sinks = audio;
            Object key = playback != null ? playback : src;
            VideoPlayer v = videos.get(key);
            if (v == null) {
                if (videos.size() >= MAX_PLAYERS) return unsupportedVideo.at(boxW, boxH);
                java.util.concurrent.Executor ex = videoExecutor;
                String target = external || named ? src : fetcher.files().videoUri(src);
                // 読めないローカルのパスは開かない再生（失敗）として覚え、拍ごとにファイルを引き直さない
                v = new VideoPlayer(target == null ? null : decoder, target == null ? src : target, sinks == null, ex == null ? VIDEO_IO : ex, playback,
                        fetcher::settled);
                videos.put(key, v);
                if (playback != null) playback.reopened(); // 外して戻した要素は今の位置から続ける
            }
            if (v.isUnsupported()) return unsupportedVideo.at(boxW, boxH);
            if (v.isFailed() || v.isClosed()) return null;
            v.applyAttributes(loops(item));
            boolean moved = playback != null && playback.sync(v);
            Pixmap frame = v.update();
            if (v.isInitialized() && v.width() > 0) {
                synchronized (sized) {
                    if (sized.add(v)) videoSizes.incrementAndGet(); // 遠くの GIF の <img> が固有の大きさを引き直す
                }
            }
            // 音は描く拍ごとに見えているかに依らず流す（pumpMedia）。ここでは要素の muted と位置の移動を知らせるだけ
            if (sinks != null) sounds.computeIfAbsent(key, k -> new VideoAudio(sinks.of(item))).note(moved, muted(item));
            return frame == null ? null : new Image(frame, v.width(), v.height());
        }

        /** 開かずに断った動画: 要素の再生へ失敗を 1 度書いて知らせ、代わりの絵 {@code shown} を返す（BX-397）。 */
        private Image refused(io.github.bulixengine.core.l4_paint.paint_item.PaintItem item, String problem, Image shown) {
            io.github.bulixengine.core.l1_base.media.MediaPlayback playback = playback(item);
            if (playback != null && playback.outcome() == null) {
                playback.finish(new io.github.bulixengine.core.l1_base.media.MediaOutcome(io.github.bulixengine.api.html.MediaError.MEDIA_ERR_SRC_NOT_SUPPORTED, problem));
                fetcher.settled();
            }
            return shown;
        }

        /** 動画の項目の要素の再生の状態（GIF の画像・要素の無い項目は null。BX-367B）。 */
        private static io.github.bulixengine.core.l1_base.media.MediaPlayback playback(io.github.bulixengine.core.l4_paint.paint_item.PaintItem item) {
            return item.content() instanceof io.github.bulixengine.core.l4_paint.paint_item.item_content.VideoContent v ? v.playback() : null;
        }

        /** 動画の項目の開く中身の名前: 要素の再生はホストが読み替えた名前（BX-404）、GIF の画像は中身の指定のまま。 */
        private static String name(io.github.bulixengine.core.l4_paint.paint_item.PaintItem item) {
            io.github.bulixengine.core.l1_base.media.MediaPlayback p = playback(item);
            return p != null ? p.name() : item.text();
        }

        /** 動画の項目の音を鳴らさないか（{@code muted} 属性。BX-366C）。 */
        private static boolean muted(io.github.bulixengine.core.l4_paint.paint_item.PaintItem item) {
            return item.content() instanceof io.github.bulixengine.core.l4_paint.paint_item.item_content.VideoContent v && v.muted();
        }

        /** 動画の項目が最後まで進んだら頭から繰り返すか（{@code loop} 属性。GIF は常に。BX-323B ②）。 */
        private static boolean loops(io.github.bulixengine.core.l4_paint.paint_item.PaintItem item) {
            return item.content() instanceof io.github.bulixengine.core.l4_paint.paint_item.item_content.VideoContent v && v.loop();
        }

        /**
         * 動画扱いの項目（リモートの {@code .gif}）は、GIF なら時刻でフレームを進める。{@code media-loop} が無ければ最後で止まる。
         * GIF でなければ（動画など）通常の画像の引き方。
         */
        @Override
        public Image load(io.github.bulixengine.core.l4_paint.paint_item.PaintItem item, int boxW, int boxH) {
            if (item.type() != io.github.bulixengine.core.l4_paint.paint_item.ElementType.VIDEO || item.text() == null) {
                return ImageProvider.super.load(item, boxW, boxH);
            }
            String src = name(item);
            // ホストの資源の名前の GIF は、エンジンには読めない（復号の口が開く。BX-404）
            if (!MediaUrls.mayBeGif(src) || gifByDecoder(src) || playsVideo && MediaUrls.isHostName(src)) return video(item, boxW, boxH);
            GifAnimation a = fetcher.gif(src);
            if (a == null) return load(src, boxW, boxH);
            Object playback = playback(item);
            GifAnimation.Player p = gifs.computeIfAbsent(playback != null ? playback : src, k -> new GifAnimation.Player(a));
            p.update(a, clock.getAsDouble(), loops(item));
            return new Image(p.pixmap(), a.width(), a.height());
        }

        /** 遠くの GIF を復号の口へ動画として渡すか（動画だけの面はエンジンが取得しない。{@link ImageProvider#media}）。 */
        private boolean gifByDecoder(String src) {
            return playsVideo && !fetcher.fetches() && ResourceUrls.isHttp(src);
        }

        @Override
        public Image load(String src, int boxW, int boxH) {
            if (src == null || src.isBlank()) return null;
            return SvgImage.looksLikeSvg(src) ? fromSvg(src, boxW, boxH) : fetcher.image(src);
        }

        @Override
        public Image pixels(String src) {
            if (src == null || src.isBlank()) return null;
            return SvgImage.looksLikeSvg(src) ? fromSvg(src, 0, 0) : fetcher.pixels(src);
        }

        /** 固有の画素数（BX-290。{@link ImageFetcher#size}）。復号の口が動画として開いた GIF は、映像の大きさ（開くまでは null）。 */
        @Override
        public int[] intrinsicSize(String src) {
            if (src == null || src.isBlank() || SvgImage.looksLikeSvg(src)) return null;
            if (gifByDecoder(src) && MediaUrls.mayBeGif(src)) {
                VideoPlayer v = videos.get(src);
                return v != null && v.isInitialized() && v.width() > 0 ? new int[]{v.width(), v.height()} : null;
            }
            return fetcher.size(src);
        }

        @Override
        public ImageAnswer request(String src) {
            if (src == null || src.isBlank()) return ImageAnswer.settled(ImageResult.FAILED);
            if (gifByDecoder(src) && MediaUrls.mayBeGif(src)) return ImageAnswer.of(() -> { // 描かれるときに、復号の口が動画として開く
                VideoPlayer v = videos.get(src);
                if (v == null || !v.isInitialized() && !v.isFailed()) return null;
                return v.isFailed() ? ImageResult.FAILED : new ImageResult(v.width(), v.height());
            });
            if (!SvgImage.looksLikeSvg(src)) return fetcher.request(src);
            if (!ResourceUrls.isHttp(src)) return ImageProvider.super.request(src);
            ImageAnswer text = fetcher.request(src);
            return ImageAnswer.of(() -> text.get() == null ? null : ImageProvider.result(svg(src)));
        }

        /** テスト用: {@code src} の結果（画像か「無い」）を覚えているか。 */
        boolean remembers(String src) {
            return fetcher.remembers(src);
        }

        /**
         * SVG の文書（{@code data:}・クラスパス・基準の下のファイル・取得済みの {@code http(s)}）。読んだ結果（読めないことも）を覚え、
         * 箱の組み立てと描画が同じ文書を引く。取得中の {@code http(s)} は覚えない（届いた後に引き直す）。
         */
        @Override
        public SvgImage svg(String src) {
            if (src == null || src.isBlank() || !SvgImage.looksLikeSvg(src)) return null;
            if (SvgImage.isSvgDataUri(src)) return SvgImage.cachedFromDataUri(src);
            Object cached = svgs.get(src);
            if (cached != null) {
                fetcher.touch(src); // 文書はここが覚えていて取得した本文を聞き直さない
                return cached instanceof SvgImage s ? s : null;
            }
            SvgImage svg = null;
            try {
                byte[] bytes = ResourceUrls.isHttp(src) ? fetcher.text(src) : fetcher.files().read(src);
                if (bytes == null && ResourceUrls.isHttp(src)) return null; // 取得中
                if (bytes != null && bytes.length <= SvgImage.MAX_BYTES) svg = SvgImage.parse(new String(bytes, StandardCharsets.UTF_8));
            } catch (IOException e) {
                return null; // ファイルは後から置かれうるので覚えない（ラスタの画像と同じ）
            } catch (RuntimeException e) {
                svg = null; // パスとして読めない名前・壊れた文書は何度引いても同じ
            }
            if (svgs.size() >= MAX_SVGS) svgs.clear();
            svgs.put(src, svg == null ? MISSING : svg);
            return svg;
        }

        private Image fromSvg(String src, int boxW, int boxH) {
            SvgImage svg = svg(src);
            if (svg == null) return null;
            Pixmap p = svg.rasterize(Math.max(1, boxW), Math.max(1, boxH), 0xFF000000, SystemFonts.system(),
                    io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.Gradients::tile);
            return p == null ? null : new Image(p, (float) svg.width(), (float) svg.height());
        }
    }
}
