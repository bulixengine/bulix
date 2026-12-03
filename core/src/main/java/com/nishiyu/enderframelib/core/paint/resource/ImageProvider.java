package com.nishiyu.enderframelib.core.paint.resource;

import com.nishiyu.enderframelib.core.paint.model.PaintItem;
import com.nishiyu.enderframelib.core.paint.CropSrc;
import com.nishiyu.enderframelib.core.raster.RasterImageEntry;

import com.nishiyu.enderframelib.core.paint.PaintServices;
import com.nishiyu.enderframelib.core.paint.RasterPainting;
import com.nishiyu.enderframelib.core.media.NativeVideoApi;
import com.nishiyu.enderframelib.core.media.VideoPlayer;
import com.nishiyu.enderframelib.core.net.DataUri;
import com.nishiyu.enderframelib.core.net.MediaUrls;
import com.nishiyu.enderframelib.core.raster.GifAnimation;
import com.nishiyu.enderframelib.core.raster.DecodedBitmap;
import com.nishiyu.enderframelib.core.raster.ImageDecoder;
import com.nishiyu.enderframelib.core.raster.Pixmap;
import com.nishiyu.enderframelib.core.raster.RasterImageStore;
import com.nishiyu.enderframelib.core.raster.svg.SvgImage;
import com.nishiyu.enderframelib.core.text.font.SystemFonts;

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
     * @param pixmap 事前乗算の画素
     * @param cssW   固有の幅（CSS px。{@code raster:} の画像などは画素の数と違う）
     */
    record Image(Pixmap pixmap, float cssW, float cssH) {}

    /**
     * {@code src} を引く。{@code boxW × boxH} は描く先の大きさ（デバイス画素）で、SVG のようにベクターの画像はこの大きさで
     * ラスタライズする。引けなければ（読み込み中・失敗・未対応）null。
     */
    Image load(String src, int boxW, int boxH);

    /**
     * 画像の項目そのもの（種別・属性つき）を渡して引く。動画のように {@code src} だけでは決まらないものは
     * こちらを上書きする。既定は {@link #load(String, int, int)}。
     *
     * <p>返す {@link Image#pixmap()} を使い回して中身を書き換えるなら、そのたびに {@code Pixmap.markChanged()} を呼ぶ。
     */
    default Image load(com.nishiyu.enderframelib.core.paint.model.PaintItem item, int boxW, int boxH) {
        // <canvas> の text は要素の id で画像の出所ではない。画素を持つ側（ホスト）が上書きして渡す
        if (item.type() == com.nishiyu.enderframelib.core.paint.model.ElementType.CANVAS) return null;
        String src = item.text();
        if (CropSrc.isCrop(src)) { // 9-slice の区画: 元の画像を引いて一部を切り出す（元の画素ごとに使い回す）
            String inner = CropSrc.inner(src);
            return inner == null ? null : CropImages.crop(src, load(inner, boxW, boxH));
        }
        return load(src, boxW, boxH);
    }

    /**
     * 既定の解決。次を引く: {@code raster:}（{@link RasterImageStore}）・{@code data:} の SVG と PNG/JPEG/GIF・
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
        return new Standard(null, LocalFiles.root(directory));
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

    /** {@link #web()} の実体。{@link #fetcher()} で取得の進み具合を見られる。 */
    final class Web implements ImageProvider {
        private final HttpImageFetcher fetcher;
        private final Standard delegate;

        public Web(boolean allowPrivate) {
            this(allowPrivate, null);
        }

        /** {@code localDirectory} が null ならローカルのファイルは読まない。 */
        public Web(boolean allowPrivate, Path localDirectory) {
            fetcher = new HttpImageFetcher(allowPrivate);
            delegate = new Standard(fetcher, localDirectory == null ? null : LocalFiles.root(localDirectory));
        }

        public HttpImageFetcher fetcher() {
            return fetcher;
        }

        /** GIF アニメーションの時計（テスト用に差し替えられる。既定は現在時刻）。 */
        public Web clock(java.util.function.LongSupplier clock) {
            delegate.clock = clock;
            return this;
        }

        /** 再生中の GIF・動画があるか。true の間は描き直し続ける（ビューアの合図）。 */
        public boolean hasAnimation() {
            return delegate.hasAnimation();
        }

        /** 動画のデコーダを差し替える（テスト用。既定は同梱の DLL。使えなければ動画は描かない）。 */
        public Web nativeVideo(java.util.function.Supplier<NativeVideoApi> api) {
            delegate.nativeVideo = api;
            return this;
        }

        /** 再生中の動画を閉じ、取得を止める。 */
        public void close() {
            delegate.closeVideos();
            fetcher.close();
        }

        @Override
        public Image load(com.nishiyu.enderframelib.core.paint.model.PaintItem item, int boxW, int boxH) {
            return delegate.load(item, boxW, boxH);
        }

        @Override
        public Image load(String src, int boxW, int boxH) {
            return delegate.load(src, boxW, boxH);
        }
    }

    final class Standard implements ImageProvider {
        static final Standard INSTANCE = new Standard(null, null);
        private static final int MAX_CACHE = 128;
        private static final Image MISSING = new Image(new Pixmap(0, 0), 0, 0);
        private final Map<String, Image> decoded = new ConcurrentHashMap<>();

        private final HttpImageFetcher remote;
        /** ローカルのファイルを読む基準のディレクトリ（実パス）。null なら読まない。 */
        private final Path localRoot;
        volatile java.util.function.LongSupplier clock = System::currentTimeMillis;
        private final Map<String, GifAnimation.Player> gifs = new ConcurrentHashMap<>();
        volatile java.util.function.Supplier<NativeVideoApi> nativeVideo =
                () -> NativeVideoApi.shared(new java.io.File("enderframelib"));
        private final Map<String, VideoPlayer> videos = new ConcurrentHashMap<>();
        private static final java.util.concurrent.Executor VIDEO_INIT = java.util.concurrent.Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "enderframe-video-init");
            t.setDaemon(true);
            return t;
        });
        private static final GifAnimation.Player NOT_GIF = new GifAnimation.Player(GifAnimation.single());

        private Standard(HttpImageFetcher remote, Path localRoot) {
            this.remote = remote;
            this.localRoot = localRoot;
        }

        boolean hasAnimation() {
            for (GifAnimation.Player p : gifs.values()) if (p != NOT_GIF && p.isAnimated()) return true;
            for (VideoPlayer v : videos.values()) if (!v.isFailed() && !v.isClosed()) return true;
            return false;
        }

        void closeVideos() {
            for (VideoPlayer v : videos.values()) v.close();
            videos.clear();
        }

        /** 動画（{@code http(s)} のみ。ローカルのパスをデコーダへ渡さない）。映像だけを窓に出す。 */
        private Image video(com.nishiyu.enderframelib.core.paint.model.PaintItem item) {
            String src = item.text();
            if (remote == null || !MediaUrls.isSupportedExternalVideoUrl(src)) return null;
            VideoPlayer v = videos.get(src);
            if (v == null) {
                if (videos.size() >= 8) closeVideos();
                v = new VideoPlayer(nativeVideo.get(), remote.client(), src, 512L * 1024 * 1024,
                        () -> false, new java.io.File("enderframelib"), VIDEO_INIT);
                videos.put(src, v);
            }
            if (v.isFailed() || v.isClosed()) return null;
            v.applyAttributes(item.events() != null && item.events().containsKey("media-loop"));
            Pixmap frame = v.update();
            return frame == null ? null : new Image(frame, v.width(), v.height());
        }

        /**
         * 動画扱いの項目（リモートの {@code .gif}）は、GIF なら時刻でフレームを進める。{@code media-loop} が無ければ最後で止まる。
         * GIF でなければ（動画など）通常の画像の引き方。
         */
        @Override
        public Image load(com.nishiyu.enderframelib.core.paint.model.PaintItem item, int boxW, int boxH) {
            if (item.type() == com.nishiyu.enderframelib.core.paint.model.ElementType.VIDEO && item.text() != null) {
                GifAnimation.Player p = mayBeGif(item.text()) ? gifPlayer(item.text()) : null;
                if (p != null) {
                    boolean loop = item.events() != null && item.events().containsKey("media-loop");
                    p.update(clock.getAsLong(), loop);
                    GifAnimation a = p.animation();
                    return new Image(p.pixmap(), a.width(), a.height());
                }
            }
            if (item.type() == com.nishiyu.enderframelib.core.paint.model.ElementType.VIDEO && item.text() != null
                    && !mayBeGif(item.text())) {
                return video(item);
            }
            return ImageProvider.super.load(item, boxW, boxH);
        }

        /** 名前から GIF と見込めるか（動画を丸ごと取得して GIF か調べないため）。 */
        static boolean mayBeGif(String src) {
            if (src.startsWith("data:")) return src.regionMatches(true, 0, "data:image/gif", 0, 14);
            int end = src.length();
            int cut = src.indexOf('?');
            if (cut >= 0) end = cut;
            cut = src.indexOf('#');
            if (cut >= 0 && cut < end) end = cut;
            return src.substring(0, end).toLowerCase(java.util.Locale.ROOT).endsWith(".gif");
        }

        private GifAnimation.Player gifPlayer(String src) {
            GifAnimation.Player p = gifs.get(src);
            if (p == null) {
                try {
                    byte[] bytes = readBytes(src);
                    if (bytes == null) return null; // 取得中。取れた次のフレームで引き直す
                    GifAnimation anim = GifAnimation.decode(bytes);
                    p = anim == null ? NOT_GIF : new GifAnimation.Player(anim);
                } catch (IOException | RuntimeException e) {
                    p = NOT_GIF;
                }
                if (gifs.size() >= 16) gifs.clear();
                gifs.put(src, p);
            }
            return p == NOT_GIF ? null : p;
        }

        private static boolean isHttp(String src) {
            return src.startsWith("http://") || src.startsWith("https://");
        }

        @Override
        public Image load(String src, int boxW, int boxH) {
            if (src == null || src.isBlank()) return null;
            try {
                if (RasterImageStore.isRasterSrc(src)) return fromRaster(src);
                if (SvgImage.looksLikeSvg(src)) return fromSvg(src, boxW, boxH);
                Image cached = decoded.get(src);
                if (cached == null) {
                    // 取得中は「無い」と覚えない（取れた次のフレームで引き直す）
                    if (isHttp(src) && (remote == null || remote.get(src) == HttpImageFetcher.PENDING)) return null;
                    try {
                        cached = decodeBitmap(src);
                    } catch (RuntimeException e) {
                        // パスとして読めない名前（Windows の Path.of は "item:minecraft:beacon" の ':' で投げる）は何度引いても同じ。
                        // 覚えないと、ホストの描き手が無い面で毎フレーム例外を作って読み直していた（B12）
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

        /** テスト用: {@code src} の結果（画像か「無い」）を覚えているか。 */
        boolean remembers(String src) {
            return decoded.containsKey(src);
        }

        private static Image fromRaster(String src) {
            RasterImageEntry e = RasterImageStore.get(RasterPainting.keyOf(src));
            if (e == null) return null;
            int[] css = RasterPainting.cssSizeOf(src);
            Pixmap p = e.pixmap();
            return new Image(p, css != null ? css[0] : p.width(), css != null ? css[1] : p.height());
        }

        private Image fromSvg(String src, int boxW, int boxH) throws IOException {
            SvgImage svg = SvgImage.isSvgDataUri(src) ? PaintServices.svg(src) : null;
            if (svg == null) {
                byte[] bytes = readBytes(src);
                if (bytes == null) return null;
                svg = SvgImage.parse(new String(bytes, StandardCharsets.UTF_8));
            }
            if (svg == null) return null;
            Pixmap p = svg.rasterize(Math.max(1, boxW), Math.max(1, boxH), 0xFF000000, SystemFonts.system());
            return p == null ? null : new Image(p, (float) svg.width(), (float) svg.height());
        }

        private Image decodeBitmap(String src) throws IOException {
            byte[] bytes = readBytes(src);
            if (bytes == null) return null;
            DecodedBitmap bmp = ImageDecoder.standard().decode(bytes);
            if (bmp == null) return null;
            return new Image(Pixmap.fromStraightArgb(bmp.width(), bmp.height(), bmp.argb()), bmp.width(), bmp.height());
        }

        private byte[] readBytes(String src) throws IOException {
            if (DataUri.is(src)) return DataUri.decode(src, HttpImageFetcher.MAX_BYTES); // 復号の前に長さで断る（M6g ⑤）
            if (isHttp(src)) {
                if (remote == null) return null;
                byte[] got = remote.get(src);
                return got == HttpImageFetcher.PENDING ? null : got;
            }
            if (src.startsWith("classpath:") || src.startsWith("/")) {
                String path = src.startsWith("classpath:") ? src.substring(10) : src;
                try (InputStream in = ImageProvider.class.getResourceAsStream(path.startsWith("/") ? path : "/" + path)) {
                    if (in != null) return in.readAllBytes();
                }
                // Linux / macOS の絶対パス（/tmp/a.gif など）も "/" で始まるので、リソースが無ければ実ファイルとして読む（基準の下だけ）
                if (src.startsWith("classpath:")) return null;
            }
            Path path = LocalFiles.resolve(localRoot, src);
            return path == null ? null : Files.readAllBytes(path);
        }
    }
}
