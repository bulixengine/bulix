package io.github.bulixengine.core.paint.software;
import io.github.bulixengine.core.paint.resource.ImageProvider;

import io.github.bulixengine.core.paint.model.PaintItem;
import io.github.bulixengine.core.paint.model.ElementType;
import io.github.bulixengine.core.raster.DecodedBitmap;
import io.github.bulixengine.core.raster.ExifOrientation;
import io.github.bulixengine.core.raster.ImageDecoder;
import io.github.bulixengine.core.raster.ImageHeader;
import io.github.bulixengine.core.raster.Pixmap;
import io.github.bulixengine.core.raster.svg.SvgImage;
import io.github.bulixengine.core.text.font.SystemFonts;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * 呼び出し側の画像の出所（{@code src} → 画素かファイルの中身）を先に引き、無ければ基底の {@link ImageProvider} へ回す。
 * 9-slice の切り出し（{@code ImageCrop}）は描画器が元の画像を引いてから行うので、元の画像の取得にもこの差し替えが効く。
 *
 * <p>ファイルの中身（{@link Encoded}。公開の {@code EncodedImage}。M6f-7G）は既定の読み方と同じ規則で読む: SVG の名前の {@code src} は SVG の
 * 文書（寸法は文書から、描く大きさごとにラスタライズ）、ほかはラスタの画像（画素と EXIF の向き）。</p>
 */
public final class OverrideImages implements ImageProvider {

    /** 差し替え側の答え。 */
    public sealed interface Answer permits Raw, Encoded {}

    /** 差し替え側の画素（事前乗算でない ARGB）。 */
    public record Raw(int width, int height, int[] argb, float cssWidth, float cssHeight) implements Answer {}

    /** 差し替え側の画像のファイルの中身（エンジンが復号する）。 */
    public record Encoded(byte[] data) implements Answer {}

    /** 読む中身の上限（取得した画像の本文と同じ 20 MiB。超えれば画像が無い扱い）。 */
    static final int MAX_ENCODED_BYTES = io.github.bulixengine.core.paint.resource.HttpImageFetcher.MAX_BYTES;

    private final ImageProvider base;
    private final Function<String, ? extends Answer> override;

    public OverrideImages(ImageProvider base, Function<String, ? extends Answer> override) {
        this.base = java.util.Objects.requireNonNull(base, "base");
        this.override = java.util.Objects.requireNonNull(override, "override");
    }

    /** 動画の音の出口を基底の取得つきの読み方へ渡す（{@link ImageProvider.Web#audio}）。 */
    public void audio(ImageProvider.AudioSinks sinks) {
        if (base instanceof ImageProvider.Web w) w.audio(sinks);
    }

    /**
     * 差し替え側が返した中身（{@code argb}・{@code data} の配列の参照）→ 変換した画像・読んだ SVG の文書。差し替え側は描くたびに呼ばれ、
     * 同じ中身は同じ配列で返す（{@code ImageSource} の約束）ので、同じ配列なら前に変換した結果を使う（描くたびに変換・復号して GPU へ
     * 上げ直さない。M6f-7F）。画像の数で上限を切る（古いものから忘れる）。描画の側と論理の側（固有の大きさ）のどちらからも引く。
     * 復号できなかった中身も {@link #UNREADABLE} として覚える（同じ配列を毎フレーム復号し直さない）。
     */
    private final Map<String, Object> converted = new LinkedHashMap<>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Object> e) { return size() > MAX_CONVERTED; }
    };
    private final Map<String, Object> convertedFrom = new java.util.HashMap<>();
    private static final int MAX_CONVERTED = 512;
    private static final Object UNREADABLE = new Object();

    /** {@code src} の前の結果（同じ配列から作ったものだけ。無ければ null、読めなかったなら {@link #UNREADABLE}）。 */
    private Object remembered(String src, Object from) {
        synchronized (converted) {
            Object hit = converted.get(src);
            return hit != null && convertedFrom.get(src) == from ? hit : null;
        }
    }

    private Object remember(String src, Object from, Object result) {
        Object value = result == null ? UNREADABLE : result;
        synchronized (converted) {
            converted.put(src, value);
            convertedFrom.put(src, from);
            convertedFrom.keySet().retainAll(converted.keySet());
        }
        return result;
    }

    private Answer answer(String src) {
        if (src == null || src.isEmpty()) return null;
        Answer a = override.apply(src);
        if (a instanceof Encoded e && e.data().length > MAX_ENCODED_BYTES) return null;
        return a;
    }

    /** 差し替え側の画像（無ければ null。基底へ回す）。{@code boxW × boxH} は SVG をラスタライズする大きさ（デバイス画素）。 */
    private Image custom(String src, int boxW, int boxH) {
        Answer a = answer(src);
        if (a instanceof Raw r) return raw(src, r);
        if (a instanceof Encoded e) return SvgImage.looksLikeSvg(src) ? svgRaster(src, e, boxW, boxH) : bitmap(src, e);
        return null;
    }

    private Image raw(String src, Raw r) {
        if (remembered(src, r.argb()) instanceof Image hit && hit.cssW() == r.cssWidth() && hit.cssH() == r.cssHeight()) return hit;
        Pixmap pm = new Pixmap(r.width(), r.height());
        int[] px = pm.pixels();
        for (int i = 0; i < px.length; i++) px[i] = Pixmap.premultiply(r.argb()[i]);
        return (Image) remember(src, r.argb(), new Image(pm, r.cssWidth(), r.cssHeight()));
    }

    /** ラスタの画像の中身を復号する（既定の読み方と同じ復号器・向き）。読めなければ null。 */
    private Image bitmap(String src, Encoded e) {
        Object hit = remembered(src, e.data());
        if (hit != null) return hit instanceof Image img ? img : null;
        Image img = null;
        try {
            DecodedBitmap bmp = ImageDecoder.standard().decode(e.data());
            if (bmp != null) {
                img = new Image(Pixmap.fromStraightArgb(bmp.width(), bmp.height(), bmp.argb()), bmp.width(), bmp.height(),
                        ExifOrientation.of(e.data()));
            }
        } catch (java.io.IOException | RuntimeException ignored) {
            // 壊れた・対応しない形式は画像が無い扱い（同じ配列は読み直さない）
        }
        return (Image) remember(src, e.data(), img);
    }

    /** SVG の文書（同じ配列は 1 度だけ読む）。読めなければ null。 */
    private SvgImage svgOf(String src, Encoded e) {
        Object hit = remembered(src, e.data());
        if (hit != null) return hit instanceof SvgImage s ? s : null;
        SvgImage svg = null;
        if (e.data().length <= SvgImage.MAX_BYTES) {
            try {
                svg = SvgImage.parse(new String(e.data(), StandardCharsets.UTF_8));
            } catch (RuntimeException ignored) {
                // 壊れた文書は画像が無い扱い
            }
        }
        return (SvgImage) remember(src, e.data(), svg);
    }

    /** SVG を描く大きさでラスタライズする（既定の読み方の SVG と同じ。M9-3B ②）。 */
    private Image svgRaster(String src, Encoded e, int boxW, int boxH) {
        SvgImage svg = svgOf(src, e);
        if (svg == null) return null;
        Pixmap p = svg.rasterize(Math.max(1, boxW), Math.max(1, boxH), 0xFF000000, SystemFonts.system(),
                io.github.bulixengine.core.paint.model.Gradients::tile);
        return p == null ? null : new Image(p, (float) svg.width(), (float) svg.height());
    }

    @Override
    public Image load(String src, int boxW, int boxH) {
        Image c = custom(src, boxW, boxH);
        return c != null ? c : base.load(src, boxW, boxH);
    }

    @Override
    public Image load(PaintItem item, int boxW, int boxH) {
        if (item.type() == ElementType.IMAGE) {
            Image c = custom(item.text(), boxW, boxH);
            if (c != null) return c;
        }
        return base.load(item, boxW, boxH);
    }

    /**
     * 差し替え側の画像はその CSS px の大きさ（ファイルの中身はヘッダの寸法と向き。SVG は文書から読むので答えない）、それ以外は基底の答え
     * （M3f-8）。
     */
    @Override
    public int[] intrinsicSize(String src) {
        Answer a = answer(src);
        if (a instanceof Raw r) return new int[]{Math.round(r.cssWidth()), Math.round(r.cssHeight())};
        if (a instanceof Encoded e) {
            if (SvgImage.looksLikeSvg(src)) return null;
            return ImageProvider.withOrientation(ImageHeader.size(e.data()), ExifOrientation.of(e.data()));
        }
        return base.intrinsicSize(src);
    }

    /** 画像としての SVG の文書: 差し替え側のファイルの中身が先（SVG の名前の {@code src} だけ）、無ければ基底（M6f-7G）。 */
    @Override
    public SvgImage svg(String src) {
        if (SvgImage.looksLikeSvg(src) && answer(src) instanceof Encoded e) return svgOf(src, e);
        return base.svg(src);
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
