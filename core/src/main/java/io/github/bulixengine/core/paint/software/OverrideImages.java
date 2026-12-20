package io.github.bulixengine.core.paint.software;
import io.github.bulixengine.core.paint.resource.ImageProvider;

import io.github.bulixengine.core.paint.model.PaintItem;
import io.github.bulixengine.core.paint.model.ElementType;
import io.github.bulixengine.core.raster.Pixmap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * 呼び出し側の画像の出所（{@code src} → 画素）を先に引き、無ければ基底の {@link ImageProvider} へ回す。
 * 9-slice の切り出し（{@code ImageCrop}）は描画器が元の画像を引いてから行うので、元の画像の取得にもこの差し替えが効く。
 */
public final class OverrideImages implements ImageProvider {

    /** 差し替え側の結果（事前乗算でない ARGB）。 */
    public record Raw(int width, int height, int[] argb, float cssWidth, float cssHeight) {}

    private final ImageProvider base;
    private final Function<String, Raw> override;

    public OverrideImages(ImageProvider base, Function<String, Raw> override) {
        this.base = java.util.Objects.requireNonNull(base, "base");
        this.override = java.util.Objects.requireNonNull(override, "override");
    }

    /**
     * 差し替え側が返した画素（{@code argb} の配列の参照）→ 変換した画像。差し替え側は描くたびに呼ばれ、同じ中身は同じ配列で返す
     * （{@code ImageSource} の約束）ので、同じ配列なら前に変換した画素を使う（描くたびに変換して GPU へ上げ直さない。M6f-7F）。
     * 画像の数で上限を切る（古いものから忘れる）。描画の側と論理の側（固有の大きさ）のどちらからも引く。
     */
    private final Map<String, Image> converted = new LinkedHashMap<>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Image> e) { return size() > MAX_CONVERTED; }
    };
    private final Map<String, int[]> convertedFrom = new java.util.HashMap<>();
    private static final int MAX_CONVERTED = 512;

    private Image custom(String src) {
        if (src == null || src.isEmpty()) return null;
        Raw r = override.apply(src);
        if (r == null) return null;
        synchronized (converted) {
            Image hit = converted.get(src);
            if (hit != null && convertedFrom.get(src) == r.argb() && hit.cssW() == r.cssWidth() && hit.cssH() == r.cssHeight()) return hit;
        }
        Pixmap pm = new Pixmap(r.width(), r.height());
        int[] px = pm.pixels();
        for (int i = 0; i < px.length; i++) px[i] = Pixmap.premultiply(r.argb()[i]);
        Image img = new Image(pm, r.cssWidth(), r.cssHeight());
        synchronized (converted) {
            converted.put(src, img);
            convertedFrom.put(src, r.argb());
            convertedFrom.keySet().retainAll(converted.keySet());
        }
        return img;
    }

    @Override
    public Image load(String src, int boxW, int boxH) {
        Image c = custom(src);
        return c != null ? c : base.load(src, boxW, boxH);
    }

    @Override
    public Image load(PaintItem item, int boxW, int boxH) {
        if (item.type() == ElementType.CANVAS) return base.load(item, boxW, boxH);
        if (item.type() == ElementType.IMAGE) {
            Image c = custom(item.text());
            if (c != null) return c;
        }
        return base.load(item, boxW, boxH);
    }

    /** 差し替え側の画像はその CSS px の大きさ、それ以外は基底の答え（M3f-8）。 */
    @Override
    public int[] intrinsicSize(String src) {
        Raw r = src == null || src.isEmpty() ? null : override.apply(src);
        if (r != null) return new int[]{Math.round(r.cssWidth()), Math.round(r.cssHeight())};
        return base.intrinsicSize(src);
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
