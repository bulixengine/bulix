package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster;

import io.github.bulixengine.core.l1_base.media.image_request.ImageAnswer;
import io.github.bulixengine.core.l4_paint.image_resources.AskedImages;
import io.github.bulixengine.core.l4_paint.image_resources.ImageFetcher;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;

import io.github.bulixengine.core.l4_paint.paint_item.PaintItem;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.core.l1_base.raster.image_decoding.ExifOrientation;
import io.github.bulixengine.core.l1_base.raster.image_decoding.ImageHeader;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l2_document.svg.SvgImage;
import io.github.bulixengine.core.l1_base.text.font.SystemFonts;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * 呼び出し側の画像の出所（{@code src} → 画素かファイルの中身）を先に引き、無ければ基底の {@link ImageProvider} へ回す。
 * 9-slice の切り出し（{@code ImageCrop}）は描画器が元の画像を引いてから行うので、元の画像の取得にもこの差し替えが効く。
 *
 * <p>ファイルの中身（{@link Encoded}。公開の {@code EncodedImage}。BX-366）は既定の読み方と同じ規則で読む: SVG の名前の {@code src} は SVG の
 * 文書（寸法は文書から、描く大きさごとにラスタライズ）、ほかはラスタの画像（画素と EXIF の向き）。</p>
 *
 * <p>復号も画素の写しも、基底と同じ画像の表（{@link ImageFetcher}）が背景のスレッドで行い、画素はエンジンの置き場が 1 つだけ持つ（BX-396。以前は
 * 引いたスレッドがビューごとに写しを作った）。差し替え側は描くたびに呼ばれ、同じ中身は同じ配列で返す（{@code ImageSource} の約束）。</p>
 */
public final class OverrideImages implements ImageProvider {

    /** 差し替え側の答え。 */
    public sealed interface Answer permits Raw, Encoded {}

    /** 差し替え側の画素（事前乗算でない ARGB）。 */
    public record Raw(int width, int height, int[] argb, float cssWidth, float cssHeight) implements Answer {}

    /** 差し替え側の画像のファイルの中身（エンジンが復号する）。 */
    public record Encoded(byte[] data) implements Answer {}

    /** 読む中身の上限（取得した画像の本文と同じ 20 MiB。超えれば画像が無い扱い）。 */
    static final int MAX_ENCODED_BYTES = ImageFetcher.MAX_BYTES;

    /** 読んだ SVG の文書を覚える数の上限。 */
    private static final int MAX_SVGS = 128;

    private final ImageProvider base;
    private final ImageFetcher fetcher;
    private final Function<String, ? extends Answer> override;
    private final Predicate<String> pending;
    /** 差し替え側へ聞いた名前（使い終えた知らせを受けないなら null。BX-404）。 */
    private final AskedImages asked;

    /** {@code base} は {@link ImageProvider#standard()}・{@link ImageProvider.Web}（画像の表を持つ読み方）。 */
    public OverrideImages(ImageProvider base, Function<String, ? extends Answer> override) {
        this(base, override, src -> false, null);
    }

    /**
     * {@code pending} は、差し替え側が取り寄せている途中か（答えの無い {@code src} について聞く。BX-397）。{@code unused} は、ビューが使い終えた {@code src} を知らせる口
     * （投げない。null なら知らせず、数えない。BX-404）。
     */
    public OverrideImages(ImageProvider base, Function<String, ? extends Answer> override, Predicate<String> pending, Consumer<String> unused) {
        this.asked = unused == null ? null : new AskedImages(unused);
        this.pending = java.util.Objects.requireNonNull(pending, "pending");
        this.base = java.util.Objects.requireNonNull(base, "base");
        this.fetcher = ImageProvider.fetcherOf(base);
        this.override = java.util.Objects.requireNonNull(override, "override");
    }

    /** 動画の音の出口を基底の取得つきの読み方へ渡す（{@link ImageProvider.Web#audio}）。 */
    public void audio(ImageProvider.AudioSinks sinks) {
        if (base instanceof ImageProvider.Web w) w.audio(sinks);
    }

    @Override
    public String mediaName(String src) {
        return base.mediaName(src);
    }

    /** 読んだ SVG の文書と、その元の配列（読めなければ {@code doc} は null。同じ配列は読み直さない。配列はホストの物なので、弱く持つ。BX-404）。 */
    private record Svg(WeakReference<byte[]> from, SvgImage doc) {}

    /** {@code src} → 読んだ SVG の文書。古いものから忘れる。描画の側と論理の側のどちらからも引く。 */
    private final Map<String, Svg> svgs = new LinkedHashMap<>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Svg> e) { return size() > MAX_SVGS; }
    };

    private Answer answer(String src) {
        if (src == null || src.isEmpty()) return null;
        Answer a;
        try {
            a = override.apply(src);
        } finally {
            if (asked != null) asked.answered(src); // 答えの無い・投げた名前も（ホストは、名前ごとに物を持ちうる）
        }
        if (a instanceof Encoded e && e.data().length > MAX_ENCODED_BYTES) return null;
        return a;
    }

    @Override
    public AskedImages asked() {
        return asked;
    }

    /**
     * 差し替え側の答え {@code a} の画像（まだ・読めないなら null）。{@code boxW × boxH} は SVG をラスタライズする大きさ（デバイス画素）、
     * {@code draw} は描く側が引くか（偽なら論理の側が画素を待つ。{@link ImageProvider#pixels}）。
     */
    private Image custom(String src, Answer a, int boxW, int boxH, boolean draw) {
        return switch (a) {
            case Raw r -> fetcher.hosted(src, r.argb(), r.width(), r.height(), r.cssWidth(), r.cssHeight(), draw);
            case Encoded e -> SvgImage.looksLikeSvg(src) ? svgRaster(src, e, boxW, boxH) : fetcher.hosted(src, e.data(), draw);
        };
    }

    /** SVG の文書（同じ配列は 1 度だけ読む）。読めなければ null。 */
    private SvgImage svgOf(String src, Encoded e) {
        synchronized (svgs) {
            Svg hit = svgs.get(src);
            if (hit != null && hit.from().refersTo(e.data())) return hit.doc();
        }
        SvgImage svg = null;
        if (e.data().length <= SvgImage.MAX_BYTES) {
            try {
                svg = SvgImage.parse(new String(e.data(), StandardCharsets.UTF_8));
            } catch (RuntimeException ignored) {
                // 壊れた文書は画像が無い扱い
            }
        }
        synchronized (svgs) {
            svgs.put(src, new Svg(new WeakReference<>(e.data()), svg));
        }
        return svg;
    }

    /** SVG を描く大きさでラスタライズする（既定の読み方の SVG と同じ。BX-323B ②）。 */
    private Image svgRaster(String src, Encoded e, int boxW, int boxH) {
        SvgImage svg = svgOf(src, e);
        if (svg == null) return null;
        Pixmap p = svg.rasterize(Math.max(1, boxW), Math.max(1, boxH), 0xFF000000, SystemFonts.system(),
                io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.Gradients::tile);
        return p == null ? null : new Image(p, (float) svg.width(), (float) svg.height());
    }

    @Override
    public Image load(String src, int boxW, int boxH) {
        Answer a = answer(src);
        return a != null ? custom(src, a, boxW, boxH, true) : base.load(src, boxW, boxH);
    }

    @Override
    public Image load(PaintItem item, int boxW, int boxH) {
        Answer a = item.type() == ElementType.IMAGE ? answer(item.text()) : null;
        return a != null ? custom(item.text(), a, boxW, boxH, true) : base.load(item, boxW, boxH);
    }

    @Override
    public Image pixels(String src) {
        Answer a = answer(src);
        return a != null ? custom(src, a, 0, 0, false) : base.pixels(src);
    }

    /**
     * 差し替え側の画像はその CSS px の大きさ（ファイルの中身はヘッダの寸法と向き。SVG は文書から読むので答えない）、それ以外は基底の答え
     * （BX-290）。
     */
    @Override
    public int[] intrinsicSize(String src) {
        Answer a = answer(src);
        if (a != null) fetcher.touch(src);
        if (a instanceof Raw r) return new int[]{Math.round(r.cssWidth()), Math.round(r.cssHeight())};
        if (a instanceof Encoded e) {
            if (SvgImage.looksLikeSvg(src)) return null;
            return ImageProvider.withOrientation(ImageHeader.size(e.data()), ExifOrientation.of(e.data()));
        }
        return base.intrinsicSize(src);
    }

    /** 画像としての SVG の文書: 差し替え側のファイルの中身が先（SVG の名前の {@code src} だけ）、無ければ基底（BX-366）。 */
    @Override
    public SvgImage svg(String src) {
        if (SvgImage.looksLikeSvg(src) && answer(src) instanceof Encoded e) return svgOf(src, e);
        return base.svg(src);
    }

    /**
     * 差し替え側に答えがあれば、その頭で決める。まだ取り寄せている途中（{@link #pending}）なら、届いた知らせで聞き直すまで待ち、どちらでもなければ基底に聞く。
     */
    @Override
    public ImageAnswer request(String src) {
        ImageAnswer host = hostAnswer(src);
        return host != null ? host : base.request(src);
    }

    @Override
    public ImageAnswer again(String src, boolean fromHost) {
        ImageAnswer host = hostAnswer(src);
        return host == null && fromHost ? base.request(src) : host;
    }

    /** 差し替え側の答えの結果（取り寄せている途中なら、まだ分からない結果。答えないなら null）。 */
    private ImageAnswer hostAnswer(String src) {
        if (answer(src) != null) return new ImageAnswer(ImageProvider.super.request(src).result(), true);
        return pending.test(src) ? new ImageAnswer(() -> null, true) : null;
    }

    @Override
    public void releaseUnasked() {
        base.releaseUnasked();
    }

    /** 基底が HTTP 取得つきなら、その取得の進み具合を見るために返す。 */
    public ImageProvider.Web web() {
        return base instanceof ImageProvider.Web w ? w : null;
    }

    /** 基底が閉じられるもの（{@link ImageProvider.Web}）なら閉じる。 */
    public void close() {
        if (base instanceof ImageProvider.Web w) w.close();
    }
}
