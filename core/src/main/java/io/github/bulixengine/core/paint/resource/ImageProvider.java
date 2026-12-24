package io.github.bulixengine.core.paint.resource;

import io.github.bulixengine.core.net.ClasspathResources;
import io.github.bulixengine.core.net.ResourceUrls;

import io.github.bulixengine.core.paint.model.PaintItem;

import io.github.bulixengine.core.media.VideoAudio;
import io.github.bulixengine.core.media.VideoSource;
import io.github.bulixengine.core.media.VideoPlayer;
import io.github.bulixengine.core.net.DataUri;
import io.github.bulixengine.core.net.MediaUrls;
import io.github.bulixengine.core.raster.GifAnimation;
import io.github.bulixengine.core.raster.DecodedBitmap;
import io.github.bulixengine.core.raster.ExifOrientation;
import io.github.bulixengine.core.raster.ImageDecoder;
import io.github.bulixengine.core.raster.ImageHeader;
import io.github.bulixengine.core.raster.Pixmap;
import io.github.bulixengine.core.raster.svg.SvgImage;
import io.github.bulixengine.core.text.font.SystemFonts;
import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.platform.media.AudioOutput;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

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
     *                    画素を直す（{@code from-image} なら直し、{@code none} なら保存のまま。M9-3B ②）。向きを持たない画像は 1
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
    default Image load(io.github.bulixengine.core.paint.model.PaintItem item, int boxW, int boxH) {
        return load(item.text(), boxW, boxH); // <canvas> の画素は箱が写して描き手が直に読む（M6f-7G-2。ここへは来ない）
    }

    /**
     * 画像 {@code src} の固有の画素数 {@code [w, h]}（画素を復号せずに分かるときだけ。ラスタの画像は頭から読む）。分からない・読み込み中・
     * SVG（寸法は SVG の文書から読む）なら null。レイアウトが {@code <img>} の固有の大きさに使う（M3f-8・決定 BZ）。既定は答えない。
     * 寸法は保存された向きのもので、ファイルが向き（EXIF）を持てば 3 つめにその値を置く（{@code [w, h, orientation]}。{@link #ORIENTATION}。
     * 2 つなら向きは 1）。幅と高さを入れ替えるかは要素の {@code image-orientation} で読み手が決める（M9-3B ②）。
     */
    default int[] intrinsicSize(String src) {
        return null;
    }

    /**
     * 画像としての SVG の文書 {@code src}（{@code <img src="*.svg">}・{@code url(*.svg)} の層。M9-3B ②）。箱の組み立てが 1 度だけ引いて
     * 箱へ写し、寸法と描画が同じ文書を読む。読めない・読み込み中・SVG でなければ null。既定は {@code data:} の SVG だけ。
     */
    default SvgImage svg(String src) {
        return SvgImage.isSvgDataUri(src) ? SvgImage.cachedFromDataUri(src) : null;
    }

    /** 文書が使う画像の大きさを全て引き直した後の知らせ: 使われなくなった画像を手放してよい（{@link HttpImageFetcher#releaseUnasked}）。 */
    default void releaseUnasked() { }

    /**
     * 既定の解決。次を引く: {@code data:} の SVG と PNG/JPEG/GIF・
     * クラスパス（{@code classpath:} か先頭 {@code /}）。ローカルのファイル（{@code file:}・絶対パス・相対パス）は読まない
     * （{@link #standard(Path)} で基準のディレクトリを渡したときだけ。M6g ⑥・決定 BO）。HTTP は引かない（{@link #web()} を使う）。
     */
    static ImageProvider standard() {
        return Standard.INSTANCE;
    }

    /**
     * {@link #standard()} に加えて、{@code directory} の下にあるローカルのファイルを読む。相対パスは {@code directory} からの相対で、
     * {@code file:} と絶対パスは {@code directory} の下にあるときだけ（{@code ..}・シンボリックリンクで外へ出るものは読まない）。
     *
     * @throws IllegalArgumentException {@code directory} がディレクトリでない
     */
    static ImageProvider standard(Path directory) {
        return new Standard(null, LocalFiles.root(directory), false, ClasspathResources.ENGINE_ONLY);
    }

    /**
     * ビューの既定（M6f-7H-6）: {@link #standard()} のクラスパスの資源を {@code classpath} の範囲（エンジン自身 → ビューの資源のクラスローダー）で
     * 引き、{@code directory} が null でなければその下のローカルのファイルも読む。
     */
    static ImageProvider standard(Path directory, ClasspathResources classpath) {
        return new Standard(null, directory == null ? null : LocalFiles.root(directory), false, classpath);
    }

    /**
     * {@link #standard()} に加えて {@code http(s)://} の画像も引く（背景スレッドで取得するので、初回は null を返し、
     * 取れた次のフレームから見える。ローカル／LAN への接続は断る）。ウェブページを描くための入口。
     * 描き直しの合図には {@link HttpImageFetcher#completedCount()} が使える。
     */
    static Web web() {
        return new Web(false);
    }

    /** {@link #web()} に加えて、{@code directory} の下のローカルのファイルを読む（{@link #standard(Path)} と同じ規則）。 */
    static Web web(Path directory) {
        return new Web(false, directory);
    }

    /**
     * {@code <video>} を復号の口で再生するが、{@code http(s)://} の画像は引かない（{@code View.Builder#videos}。M6f-7G-3）。画像の取得を
     * ホストが自分の規則で受け持つ面（Minecraft の MOD）のための入口。遠くの GIF はエンジンが取得しないので、復号の口へ動画として渡す。
     */
    static Web media(Path directory) {
        return new Web(null, directory);
    }

    /** {@link #web(Path)}（{@code http} が true）か {@link #media}（false）を、クラスパスの資源の範囲 {@code classpath} で作る（M6f-7H-6）。 */
    static Web web(boolean http, Path directory, ClasspathResources classpath) {
        return new Web(http ? new HttpImageFetcher(false) : null, directory, classpath);
    }

    /** 動画の項目ごとの、音の出口の作り手（{@link Web#audio}）。 */
    @FunctionalInterface
    interface AudioSinks {
        java.util.function.Supplier<? extends AudioOutput> of(io.github.bulixengine.core.paint.model.PaintItem video);
    }

    /** {@link #web()}・{@link #media} の実体。{@link #arrivals()} で取得の進み具合を見られる。 */
    final class Web implements ImageProvider {
        private final HttpImageFetcher fetcher;
        private final Standard delegate;

        public Web(boolean allowPrivate) {
            this(allowPrivate, null);
        }

        /** {@code localDirectory} が null ならローカルのファイルは読まない。 */
        public Web(boolean allowPrivate, Path localDirectory) {
            this(new HttpImageFetcher(allowPrivate), localDirectory);
        }

        /**
         * 取得（と取得のスレッドでの復号）を {@code fetcher} に任せる（テストは呼び手のスレッドで走らせる取得を渡して決定的にする）。
         * null なら {@code http(s)://} の画像を引かず、動画だけを再生する（{@link ImageProvider#media}）。
         */
        public Web(HttpImageFetcher fetcher, Path localDirectory) {
            this(fetcher, localDirectory, ClasspathResources.ENGINE_ONLY);
        }

        /** クラスパスの資源を {@code classpath} の範囲で引く（M6f-7H-6）。 */
        public Web(HttpImageFetcher fetcher, Path localDirectory, ClasspathResources classpath) {
            this.fetcher = fetcher;
            delegate = new Standard(fetcher, localDirectory == null ? null : LocalFiles.root(localDirectory), true, classpath);
        }

        /** 画像の取得（{@link ImageProvider#media} は null）。 */
        public HttpImageFetcher fetcher() {
            return fetcher;
        }

        /**
         * 固有の大きさが新しく分かった数（取れた画像と、映像の大きさが分かった動画の和。増えたら論理の側が画像の要素の大きさを引き直す）。
         */
        public int arrivals() {
            return (fetcher == null ? 0 : fetcher.completedCount()) + delegate.videoSizes.get();
        }

        /** 画像が取れたら {@code wake} を呼ぶ（取得の無い面は何もしない）。戻り値で外す。 */
        public Runnable onArrival(Runnable wake) {
            return fetcher == null ? () -> { } : fetcher.onArrival(wake);
        }

        /** GIF アニメーションの時計（テスト用に差し替えられる。既定は現在時刻）。 */
        public Web clock(java.util.function.DoubleSupplier clock) {
            delegate.clock = clock;
            return this;
        }

        /**
         * 描き直し続ける要る GIF・動画があるか（ビューアの起床の合図。M6a-6）: 取得待ちか再生中の動画（一時停止・終わり・失敗は数えない。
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
         * 状態か、GIF の画像は中身の指定）に無い動画・GIF の再生を閉じて忘れる（M6a-6・M6f-7H-2。文書の差し替え・要素の削除・{@code src} の
         * 変更で復号器と音の出口を放す。同じ URL でも別の要素・別の文書の再生は鍵が違うので閉じる）。{@code mutedKeys} は {@code muted} の
         * 要素の鍵（画面の外の要素の値。描かれる要素は描く拍にも知らせる）。描画のスレッドで呼ぶ。
         */
        public void retainMedia(java.util.Set<?> keys, java.util.Set<?> mutedKeys) {
            delegate.retainMedia(keys, mutedKeys);
        }

        /**
         * 開いている再生の音を流す（ビューの描く拍ごとに、動画の箱が見えているかに依らず。頁を開いている間は画面の外の動画も鳴り、ページの
         * 一時停止・位置の移動も届く。Chrome と同じ。7H-7D）。費用は開いている再生の数。描画のスレッドで、その拍の描画の前に呼ぶ。
         */
        public void pumpMedia() {
            delegate.pumpMedia();
        }

        /**
         * 動画の復号の口（ホストの SPI を {@code common.VideoDecoderBridge} が写して渡す。既定は {@link VideoSource#NONE} で、{@code <video>} に「再生できない」と描く）。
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
         * 動画の音の出口（単体アプリ。M6i）。渡すと音を読み捨てず、動画ごとに 1 つ作った出口へ流す（{@code sinks} は初めて描いた動画の項目を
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
                if (fetcher != null) mine.own(fetcher::close);
                mine.own(delegate::closeVideos);
            }
        }

        @Override
        public Image load(io.github.bulixengine.core.paint.model.PaintItem item, int boxW, int boxH) {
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
        public SvgImage svg(String src) {
            return delegate.svg(src);
        }

        @Override
        public void releaseUnasked() {
            if (fetcher != null) fetcher.releaseUnasked();
        }
    }

    final class Standard implements ImageProvider {
        static final Standard INSTANCE = new Standard(null, null, false, ClasspathResources.ENGINE_ONLY);
        private static final int MAX_CACHE = 128;
        private static final Image MISSING = new Image(new Pixmap(0, 0), 0, 0);
        private final Map<String, Image> decoded = new ConcurrentHashMap<>();
        /** 読んだ SVG の文書（読めなかったものは {@link #MISSING}。{@link #svg}）。 */
        private final Map<String, Object> svgs = new ConcurrentHashMap<>();

        private final HttpImageFetcher remote;
        /** ローカルのファイルを読む基準のディレクトリ（実パス）。null なら読まない。 */
        private final Path localRoot;
        /** クラスパスの資源を探す範囲（M6f-7H-6）。 */
        private final ClasspathResources classpath;
        volatile java.util.function.DoubleSupplier clock = io.github.bulixengine.core.kernel.Clock.SYSTEM::now;
        private final Map<String, GifAnimation.Player> gifs = new ConcurrentHashMap<>();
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
         * {@code SceneVideo#key}。M6f-7H-2）。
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
        private static final GifAnimation.Player NOT_GIF = new GifAnimation.Player(GifAnimation.single());

        private Standard(HttpImageFetcher remote, Path localRoot, boolean playsVideo, ClasspathResources classpath) {
            this.remote = remote;
            this.localRoot = localRoot;
            this.playsVideo = playsVideo;
            this.classpath = classpath;
        }

        boolean hasAnimation() {
            for (GifAnimation.Player p : gifs.values()) if (p != NOT_GIF && p.isRunning()) return true;
            for (Map.Entry<Object, VideoPlayer> e : videos.entrySet()) {
                VideoPlayer v = e.getValue();
                if (v.isFailed() || v.isClosed()) continue; // 「再生できない」は動かない
                // 頼まれた再生・位置の移動は描いて写す
                if (v.isActive() || (e.getKey() instanceof io.github.bulixengine.core.media.MediaPlayback p && p.pending(v))) return true;
            }
            return false;
        }

        boolean holdsMedia() {
            return !videos.isEmpty() || !gifs.isEmpty();
        }

        void retainMedia(java.util.Set<?> keys, java.util.Set<?> mutedKeys) {
            for (Map.Entry<Object, VideoAudio> e : sounds.entrySet()) e.getValue().mute(mutedKeys.contains(e.getKey()));
            if (!keys.containsAll(videos.keySet())) closeVideos(key -> !keys.contains(key));
            gifs.keySet().removeIf(src -> !keys.contains(src));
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
                boolean moved = e.getKey() instanceof io.github.bulixengine.core.media.MediaPlayback p && p.sync(v);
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
         * そのまま渡し、開くかはホストが決める。7H-7D）だけ。音の出口（{@link Web#audio}）があれば音を流し、無ければ読み捨てる。
         * 口が再生できない環境なら「再生できない」の画を描く（M6e）。再生は要素の再生の状態ごとに 1 本（同じ URL の要素も別々に開く）で、
         * ページの操作をそこから写す。要素の再生を持たない項目（GIF の画像）は中身の指定ごとに 1 本を分け合う（M6f-7H-2）。
         */
        private Image video(io.github.bulixengine.core.paint.model.PaintItem item, int boxW, int boxH) {
            String src = item.text();
            if (!playsVideo || closed) return null;
            boolean external = MediaUrls.isSupportedExternalVideoUrl(src), named = !external && MediaUrls.isHostName(src);
            if (!external && !named && (localRoot == null || ResourceUrls.isHttp(src) || DataUri.is(src))) return null;
            VideoSource decoder = videoSource;
            if (!decoder.supported()) return unsupportedVideo.at(boxW, boxH);
            AudioSinks sinks = audio;
            io.github.bulixengine.core.media.MediaPlayback playback = playback(item);
            Object key = playback != null ? playback : src;
            VideoPlayer v = videos.get(key);
            if (v == null) {
                if (videos.size() >= MAX_PLAYERS) return unsupportedVideo.at(boxW, boxH);
                java.util.concurrent.Executor ex = videoExecutor;
                String target = external || named ? src : localVideo(src);
                // 読めないローカルのパスは開かない再生（失敗）として覚え、拍ごとにファイルを引き直さない
                v = new VideoPlayer(target == null ? null : decoder, target == null ? src : target, sinks == null, ex == null ? VIDEO_IO : ex);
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

        /** 動画の項目の要素の再生の状態（GIF の画像・要素の無い項目は null。M6f-7H-2）。 */
        private static io.github.bulixengine.core.media.MediaPlayback playback(io.github.bulixengine.core.paint.model.PaintItem item) {
            return item.content() instanceof io.github.bulixengine.core.paint.model.VideoContent v ? v.playback() : null;
        }

        /** 動画の項目の音を鳴らさないか（{@code muted} 属性。M6f-7G-3）。 */
        private static boolean muted(io.github.bulixengine.core.paint.model.PaintItem item) {
            return item.content() instanceof io.github.bulixengine.core.paint.model.VideoContent v && v.muted();
        }

        /** 動画の項目が最後まで進んだら頭から繰り返すか（{@code loop} 属性。GIF は常に。M9-3B ②）。 */
        private static boolean loops(io.github.bulixengine.core.paint.model.PaintItem item) {
            return item.content() instanceof io.github.bulixengine.core.paint.model.VideoContent v && v.loop();
        }

        /** ローカルの動画のパスを、基準のディレクトリの下の実在のファイルの {@code file:} の URI にする。読めなければ null。 */
        private String localVideo(String src) {
            try {
                Path real = LocalFiles.resolveMedia(localRoot, src);
                return real == null ? null : real.toUri().toString();
            } catch (IOException | RuntimeException e) {
                return null; // パスとして読めない名前
            }
        }

        /**
         * 動画扱いの項目（リモートの {@code .gif}）は、GIF なら時刻でフレームを進める。{@code media-loop} が無ければ最後で止まる。
         * GIF でなければ（動画など）通常の画像の引き方。
         */
        @Override
        public Image load(io.github.bulixengine.core.paint.model.PaintItem item, int boxW, int boxH) {
            if (item.type() == io.github.bulixengine.core.paint.model.ElementType.VIDEO && item.text() != null) {
                GifAnimation.Player p = MediaUrls.mayBeGif(item.text()) ? gifPlayer(item.text()) : null;
                if (p != null) {
                    p.update(clock.getAsDouble(), loops(item));
                    GifAnimation a = p.animation();
                    return new Image(p.pixmap(), a.width(), a.height());
                }
            }
            if (item.type() == io.github.bulixengine.core.paint.model.ElementType.VIDEO && item.text() != null
                    && (!MediaUrls.mayBeGif(item.text()) || gifByDecoder(item.text()))) {
                return video(item, boxW, boxH);
            }
            return ImageProvider.super.load(item, boxW, boxH);
        }

        /** 遠くの GIF を復号の口へ動画として渡すか（動画だけの面はエンジンが取得しない。{@link ImageProvider#media}）。 */
        private boolean gifByDecoder(String src) {
            return playsVideo && remote == null && ResourceUrls.isHttp(src);
        }

        private GifAnimation.Player gifPlayer(String src) {
            GifAnimation.Player p = gifs.get(src);
            if (p == null) {
                try {
                    GifAnimation anim;
                    if (ResourceUrls.isHttp(src)) { // 取得のスレッドが復号を済ませた（M3f-8）。取得中は覚えず、取れた次のフレームで引き直す
                        HttpImageFetcher.Fetched f = remote != null ? remote.fetched(src) : null;
                        if (f == null) return null;
                        anim = f.gif();
                    } else {
                        byte[] bytes = readBytes(src);
                        if (bytes == null) return null;
                        anim = GifAnimation.decode(bytes);
                    }
                    p = anim == null ? NOT_GIF : new GifAnimation.Player(anim);
                } catch (IOException | RuntimeException e) {
                    p = NOT_GIF;
                }
                if (gifs.size() >= 16) gifs.clear();
                gifs.put(src, p);
            }
            return p == NOT_GIF ? null : p;
        }

        @Override
        public Image load(String src, int boxW, int boxH) {
            if (src == null || src.isBlank()) return null;
            try {
                if (SvgImage.looksLikeSvg(src)) return fromSvg(src, boxW, boxH);
                if (ResourceUrls.isHttp(src)) { // 取得のスレッドが復号まで済ませた画素だけを使う（描画のスレッドで復号しない。M3f-8）
                    HttpImageFetcher.Fetched f = remote != null ? remote.fetched(src) : null;
                    return f != null ? f.image() : null;
                }
                Image cached = decoded.get(src);
                if (cached == null) {
                    try {
                        cached = decodeBitmap(src);
                    } catch (RuntimeException e) {
                        // パスとして読めない名前（Windows の Path.of は "item:minecraft:beacon" の ':' で投げる）は何度引いても同じ。
                        // 覚えないと、ホストの描き手が無い面で毎フレーム例外を作って読み直していた（B12）
                        cached = null;
                    } catch (IOException e) {
                        // data: の中身は URI そのものなので、読めない画像は何度引いても同じ。覚えないと毎フレーム復号し直す
                        // （壊れた 4 KB の PNG で 1 回 1.2 ms。M9-2K P2）。ファイルは後から置かれうるので覚えない
                        if (!DataUri.is(src)) throw e;
                        cached = null;
                    }
                    if (decoded.size() >= MAX_CACHE) decoded.clear();
                    decoded.put(src, cached == null ? MISSING : cached);
                }
                return cached == MISSING ? null : cached;
            } catch (RuntimeException | IOException e) {
                return null;
            }
        }

        /**
         * 固有の画素数（M3f-8）: {@code http(s)} は取得のスレッドが復号した寸法（取得を始める。済むまで
         * null）、{@code data:}・クラスパス・基準の下のファイルは頭だけを読む（画素は復号しない）。
         */
        @Override
        public int[] intrinsicSize(String src) {
            if (src == null || src.isBlank() || SvgImage.looksLikeSvg(src)) return null;
            try {
                if (ResourceUrls.isHttp(src)) {
                    if (gifByDecoder(src) && MediaUrls.mayBeGif(src)) { // 復号の口が開いた GIF の映像の大きさ（開くまでは null）
                        VideoPlayer v = videos.get(src);
                        return v != null && v.isInitialized() && v.width() > 0 ? new int[]{v.width(), v.height()} : null;
                    }
                    HttpImageFetcher.Fetched f = remote != null ? remote.fetched(src) : null;
                    return f != null ? f.size() : null;
                }
                byte[] head = readHead(src);
                return withOrientation(ImageHeader.size(head), ExifOrientation.of(head));
            } catch (IOException | RuntimeException e) {
                return null; // パスとして読めない名前・読めないファイル
            }
        }

        /** {@code src} の頭（{@link ImageHeader#HEAD_BYTES} まで。{@code data:} は全体）。読めなければ null。 */
        private byte[] readHead(String src) throws IOException {
            if (DataUri.is(src)) return DataUri.decode(src, HttpImageFetcher.MAX_BYTES);
            String resource = ResourceUrls.classpathResource(src);
            if (resource != null) {
                byte[] head = classpath.head(resource, ImageHeader.HEAD_BYTES);
                if (head != null) return head;
                if (ResourceUrls.isClasspath(src)) return null;
            }
            Path path = LocalFiles.resolve(localRoot, src);
            if (path == null) return null;
            try (InputStream in = Files.newInputStream(path)) {
                return in.readNBytes(ImageHeader.HEAD_BYTES);
            }
        }

        /** テスト用: {@code src} の結果（画像か「無い」）を覚えているか。 */
        boolean remembers(String src) {
            return decoded.containsKey(src);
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
                if (remote != null) remote.touch(src); // 文書はここが覚えていて取得した本文を聞き直さない
                return cached instanceof SvgImage s ? s : null;
            }
            SvgImage svg = null;
            try {
                byte[] bytes = readBytes(src);
                if (bytes == null && ResourceUrls.isHttp(src)) return null; // 取得中
                if (bytes != null && bytes.length <= SvgImage.MAX_BYTES) svg = SvgImage.parse(new String(bytes, StandardCharsets.UTF_8));
            } catch (IOException e) {
                return null; // ファイルは後から置かれうるので覚えない（ラスタの画像と同じ）
            } catch (RuntimeException e) {
                svg = null; // パスとして読めない名前・壊れた文書は何度引いても同じ
            }
            if (svgs.size() >= MAX_CACHE) svgs.clear();
            svgs.put(src, svg == null ? MISSING : svg);
            return svg;
        }

        private Image fromSvg(String src, int boxW, int boxH) {
            SvgImage svg = svg(src);
            if (svg == null) return null;
            Pixmap p = svg.rasterize(Math.max(1, boxW), Math.max(1, boxH), 0xFF000000, SystemFonts.system(),
                    io.github.bulixengine.core.paint.model.Gradients::tile);
            return p == null ? null : new Image(p, (float) svg.width(), (float) svg.height());
        }

        private Image decodeBitmap(String src) throws IOException {
            byte[] bytes = readBytes(src);
            if (bytes == null) return null;
            DecodedBitmap bmp = ImageDecoder.standard().decode(bytes);
            if (bmp == null) return null;
            return new Image(Pixmap.fromStraightArgb(bmp.width(), bmp.height(), bmp.argb()), bmp.width(), bmp.height(), ExifOrientation.of(bytes));
        }

        private byte[] readBytes(String src) throws IOException {
            if (DataUri.is(src)) return DataUri.decode(src, HttpImageFetcher.MAX_BYTES); // 復号の前に長さで断る（M6g ⑤）
            if (ResourceUrls.isHttp(src)) { // 復号しなかった本文（SVG）だけ。ラスタの画像は取得のスレッドが復号した画素を使う
                HttpImageFetcher.Fetched f = remote != null ? remote.fetched(src) : null;
                return f != null ? f.bytes() : null;
            }
            String resource = ResourceUrls.classpathResource(src);
            if (resource != null) {
                byte[] bytes = classpath.read(resource, HttpImageFetcher.MAX_BYTES);
                if (bytes != null) return bytes;
                // Linux / macOS の絶対パス（/tmp/a.gif など）も "/" で始まるので、リソースが無ければ実ファイルとして読む（基準の下だけ）
                if (ResourceUrls.isClasspath(src)) return null;
            }
            Path path = LocalFiles.resolve(localRoot, src);
            return path == null ? null : Files.readAllBytes(path);
        }
    }
}
