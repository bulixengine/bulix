package io.github.bulixengine.core.l2_document.svg;

import io.github.bulixengine.core.l2_document.css.property_values.color.ColorParser;
import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.Gradient;
import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.ImageLayers;
import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.LayerBoxes;
import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.LayerPositions;
import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.LayerRepeats;
import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.LayerSizes;
import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.MaskComposites;
import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.MaskModes;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l1_base.media.image_request.ImageChoice;
import io.github.bulixengine.core.l1_base.raster.image_decoding.ExifOrientation;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;
import io.github.bulixengine.core.l1_base.raster.vector_path.Path2D;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.raster.canvas_2d.CanvasRenderingContext2D;

/**
 * SVG の要素のマスクの層（CSS Masking 1 §7。BX-323B ②。{@link SvgEffects} の委譲）: {@code mask-image} の層を下から順に、{@code mask-composite} の
 * 演算で 1 枚の覆い（不透明度を持つ白の画素）に重ねる。
 *
 * <p>層の中身は 4 通り。文書の中の {@code <mask>}（{@code url(#id)}。{@link SvgEffects#mask}。位置・大きさ・繰り返し・箱は掛からない）、文書の外の
 * 画像（写しが箱の組み立てで引いた {@link SvgSnapshot.Image}。{@code mask-origin} の箱を配置領域に、{@code mask-size}・{@code mask-position}・
 * {@code mask-repeat} で敷き、{@code mask-clip} の箱で切る）、CSS の勾配（固有の大きさの無い画像として同じく敷く。1 枚のタイルの画素は描き手を
 * 呼ぶ paint が渡す口 {@link GradientPainter} が HTML の箱の層と同じ値の解き方と塗り方で塗る）、{@code none}・引けない画像・{@code <mask>} で
 * ない参照・描けない画像の関数（透明な黒。CSS Masking 1 §7.1。
 * ただし層が 1 つだけで解けなければ、Chrome・Firefox と同じくマスクしない）。
 * 箱は CSS の箱を持たない要素の対応（{@link LayerBoxes#svgAt}。既定の {@code border-box} は {@code stroke-box}）。タイルの大きさと格子は HTML の箱の
 * 層と同じ 1 か所（{@link LayerSizes#at} のタイルの大きさ・{@link LayerRepeats#axis}）で決める。読み方は {@code mask-mode}（{@code match-source} は
 * {@code <mask>} なら {@code mask-type}、画像なら不透明度）。</p>
 *
 * <p>何が壊れていたか: 以前は {@code mask}（無ければ {@code mask-image}）の値を区切って {@code #id} の {@code <mask>} だけを {@code add} で足し、
 * 文書の外の画像の層・{@code none} の層・引けない層は数えず（全てがそうなら要素を素のまま描いた）、位置・大きさ・繰り返し・箱・読み方・合成を
 * 読まなかった。{@code mask} の短縮形に位置や繰り返しの語が混じると層を読めなかった（WPT {@code mask-image-3i}・{@code mask-repeat-*-svg}・
 * {@code mask-clip-2}・{@code bad-mask-image-svg}）。勾配の層は描き手が勾配を塗れなかったので数えなかった。</p>
 *
 */
final class SvgMaskLayers {

    /** 1 層のタイルの数の上限（1 画素の画像を大きな要素に敷いても描く回数が溢れないように）。 */
    private static final int MAX_TILES = 1 << 14;
    /**
     * 層の覆い（{@code pixels} が null なら透明な黒）。{@code counted} が偽の層は数えない（輪を閉じる参照・グラデーション）。{@code unresolved} は
     * 参照が解けない層（無い・{@code <mask>} でない要素・引けない画像）。
     */
    private record Layer(Pixmap pixels, boolean counted, boolean unresolved) {
        static final Layer SKIP = new Layer(null, false, false), TRANSPARENT = new Layer(null, true, false),
                UNRESOLVED = new Layer(null, true, true);

        static Layer of(Pixmap p) {
            return p == null ? TRANSPARENT : new Layer(p, true, false);
        }
    }

    private final SvgRenderer r;
    private final SvgEffects effects;

    SvgMaskLayers(SvgRenderer r, SvgEffects effects) {
        this.r = r;
        this.effects = effects;
    }

    /**
     * 要素 {@code el}（宣言 {@code st}。利用者空間は {@code user}）のマスクの宣言 {@code m} の覆い。層が無い・全ての層が {@code none}・数える層が
     * 無ければ null（マスクしない）。
     */
    Pixmap coverage(HtmlNode el, SvgStyle st, SvgStyle m, double[] ownBox, Matrix2D user, int depth) {
        ImageLayers layers = ImageLayers.parse(st.computed(m.local("mask-image")));
        if (ImageLayers.isNone(layers)) return null;
        int n = layers.size();
        Values v = new Values(m, st);
        Pixmap result = null;
        for (int i = n - 1; i >= 0; i--) { // 下の層から重ねる（先頭が一番上の層）
            Layer l = layer(layers, i, v, el, st, ownBox, user, depth);
            if (!l.counted()) continue;
            if (n == 1 && l.unresolved()) return null; // 層が 1 つだけで解けなければマスクしない（Chrome・Firefox。WPT bad-mask-image-svg-2・mask-image-1d）
            Pixmap one = l.pixels();
            if (result == null) {
                result = one != null ? one : r.newCanvas().bitmap();
            } else {
                composite(result, one, MaskComposites.op(v.composites, i, n));
            }
        }
        return result;
    }

    /** 層の値（区切って読むのは要素ごとに 1 度）。 */
    private record Values(LayerPositions positions, LayerSizes sizes, LayerRepeats repeats, LayerBoxes origins, LayerBoxes clips,
                          MaskModes modes, MaskComposites composites) {
        Values(SvgStyle m, SvgStyle st) {
            this(LayerPositions.parse(st.computed(m.local("mask-position"))), LayerSizes.parse(st.computed(m.local("mask-size"))),
                    LayerRepeats.parse(m.local("mask-repeat")),
                    LayerBoxes.parse(m.local("mask-origin")), LayerBoxes.parse(m.local("mask-clip")), MaskModes.parse(m.local("mask-mode")),
                    MaskComposites.parse(m.local("mask-composite")));
        }
    }

    /** 層 {@code i} の覆い。 */
    private Layer layer(ImageLayers layers, int i, Values v, HtmlNode el, SvgStyle st, double[] ownBox, Matrix2D user, int depth) {
        if (layers.none(i)) return Layer.TRANSPARENT;
        Gradient gradient = layers.gradientOf(i, 1.0);
        if (gradient != null) {
            if (r.gradients() == null) return Layer.UNRESOLVED;
            Pixmap p = tiles(null, null, gradient, i, 1.0, v, el, st, ownBox, user);
            if (p != null) SvgEffects.toMaskAlpha(p, MaskModes.luminance(v.modes, i, false));
            return Layer.of(p);
        }
        ImageChoice choice = layers.image(i, 1.0);
        if (choice == null) return Layer.UNRESOLVED; // 読めない勾配・描けない画像（透明な黒）
        String url = choice.url();
        if (url.startsWith("#")) {
            HtmlNode mk = r.ids.get(url.substring(1));
            if (mk == null || !mk.tag.equals("mask")) return Layer.UNRESOLVED;
            Pixmap p = effects.mask(mk, el, st, ownBox, user, depth, v.modes, i);
            return p == null ? Layer.SKIP : Layer.of(p);
        }
        SvgSnapshot.Image img = r.images.apply(url);
        if (img == null) return Layer.UNRESOLVED;
        Pixmap p = tiles(img, url, null, i, choice.density(), v, el, st, ownBox, user);
        if (p != null) SvgEffects.toMaskAlpha(p, MaskModes.luminance(v.modes, i, false));
        return Layer.of(p);
    }

    /**
     * 層 {@code i} の画像（文書の外の画像 {@code img}、null なら勾配 {@code gradient}）を配置領域に敷いて描いた画素（何も描かなければ null）。
     * 勾配は固有の大きさを持たない（既定のタイルは配置領域。CSS Images 3 §5.3）。
     */
    private Pixmap tiles(SvgSnapshot.Image img, String url, Gradient gradient, int i, double density, Values v, HtmlNode el,
                         SvgStyle st, double[] ownBox, Matrix2D user) {
        double[] area = box(v.origins, i, el, st, ownBox);
        if (area == null) return null;
        float ax = (float) area[0], ay = (float) area[1], aw = (float) (area[2] - area[0]), ah = (float) (area[3] - area[1]);
        if (!(aw > 0) || !(ah > 0)) return null;
        boolean turned = img != null && img.turned(url, st.get("image-orientation"));
        float nw, nh, nr;
        if (img == null) {
            nw = nh = nr = 0f;
        } else if (img.svg() != null) {
            nw = (float) (img.svg().naturalWidth() / density);
            nh = (float) (img.svg().naturalHeight() / density);
            nr = (float) img.svg().naturalRatio();
        } else {
            if (img.pixels() == null) return null;
            boolean swap = turned && ExifOrientation.swapsAxes(img.orientation());
            nw = (float) ((swap ? img.pixels().height() : img.pixels().width()) / density);
            nh = (float) ((swap ? img.pixels().width() : img.pixels().height()) / density);
            nr = nw / nh;
        }
        float[] t = LayerSizes.at(v.sizes, i).tile(aw, ah, nw, nh, nr);
        var repeat = LayerRepeats.at(v.repeats, i);
        t = LayerRepeats.fitRound(repeat, LayerSizes.at(v.sizes, i), t, aw, ah, nr > 0);
        float tw = t[0], th = t[1];
        if (!(tw > 0) || !(th > 0)) return null;
        var pos = LayerPositions.at(v.positions, i);
        float tx = ax + pos.x().resolve(aw - tw), ty = ay + pos.y().resolve(ah - th);
        boolean noClip = LayerBoxes.svgAt(v.clips, i) == null;
        double[] clip = noClip ? canvasBounds(user) : box(v.clips, i, el, st, ownBox);
        if (clip == null) return null;
        float[] gx = LayerRepeats.axis(repeat.x(), ax, aw, (float) clip[0], (float) clip[2], tx, tw);
        float[] gy = LayerRepeats.axis(repeat.y(), ay, ah, (float) clip[1], (float) clip[3], ty, th);
        if (gx == null || gy == null) return null;
        Pixmap tile = img != null ? tilePixels(img, turned, tw, th, user) : gradientPixels(gradient, st, tw, th, user);
        if (tile == null) return null;
        CanvasRenderingContext2D c = r.newCanvas();
        c.setTransform(user);
        if (!noClip) c.clip(new Path2D().rect(clip[0], clip[1], clip[2] - clip[0], clip[3] - clip[1]), false);
        int nx = (int) gx[2], ny = (int) gy[2];
        for (int y = 0, drawn = 0; y < ny; y++) {
            for (int x = 0; x < nx && drawn < MAX_TILES; x++, drawn++) c.drawImage(tile, gx[0] + x * gx[1], gy[0] + y * gy[1], tw, th);
        }
        return c.bitmap();
    }

    /** 1 枚のタイルの画素（利用者空間の {@code tw × th} を出力の画素の細かさで。SVG は描き、ラスタは向きを直す）。 */
    private Pixmap tilePixels(SvgSnapshot.Image img, boolean turned, float tw, float th, Matrix2D user) {
        if (img.svg() == null) return turned ? ExifOrientation.apply(img.pixels(), img.orientation()) : img.pixels();
        double sx = Math.hypot(user.a(), user.b()), sy = Math.hypot(user.c(), user.d());
        int pw = (int) Math.clamp(Math.round(tw * sx), 1, SvgImage.MAX_RASTER), ph = (int) Math.clamp(Math.round(th * sy), 1, SvgImage.MAX_RASTER);
        return img.svg().snapshot().render(pw, ph, tw, th, 0xFF000000, r.fonts(), r.gradients());
    }

    /** 勾配 {@code gradient} の 1 枚のタイルの画素（{@link GradientPainter}。HTML の箱の層と同じ値の解き方と塗り方）。 */
    private Pixmap gradientPixels(Gradient gradient, SvgStyle st, float tw, float th, Matrix2D user) {
        double sx = Math.hypot(user.a(), user.b()), sy = Math.hypot(user.c(), user.d());
        int pw = (int) Math.clamp(Math.round(tw * sx), 1, SvgImage.MAX_RASTER), ph = (int) Math.clamp(Math.round(th * sy), 1, SvgImage.MAX_RASTER);
        String color = st.get("color");
        int current = color != null && ColorParser.isColor(color) ? ColorParser.parseColor(color) : 0xFF000000;
        return r.gradients().tile(gradient, tw, th, pw, ph, current);
    }

    /**
     * 箱の値 {@code boxes} の層 {@code i} の箱（{@link LayerBoxes#svgAt}。{@code no-clip} は {@code stroke-box}）の {@code [x0, y0, x1, y1]}
     * （利用者空間）。{@code ownBox} は根の {@code svg} の CSS の箱。
     */
    private double[] box(LayerBoxes boxes, int i, HtmlNode el, SvgStyle st, double[] ownBox) {
        var kind = LayerBoxes.svgAt(boxes, i);
        if (kind == null) return ownBox != null ? ownBox : SvgBounds.of(r, el, st, true);
        return switch (kind) {
            case VIEW -> new double[]{0, 0, r.vpW, r.vpH};
            case FILL, CONTENT, PADDING -> ownBox != null ? ownBox : SvgBounds.of(r, el, st, false);
            default -> ownBox != null ? ownBox : SvgBounds.of(r, el, st, true);
        };
    }

    /** 出力の全体を利用者空間へ戻した外接の矩形（{@code no-clip} の描く範囲）。変換が逆を持たなければ null。 */
    private double[] canvasBounds(Matrix2D user) {
        if (!user.isInvertible()) return null;
        Matrix2D inv = user.invert();
        double w = r.ctx.width(), h = r.ctx.height();
        double[] xs = {inv.applyX(0, 0), inv.applyX(w, 0), inv.applyX(0, h), inv.applyX(w, h)};
        double[] ys = {inv.applyY(0, 0), inv.applyY(w, 0), inv.applyY(0, h), inv.applyY(w, h)};
        return new double[]{Math.min(Math.min(xs[0], xs[1]), Math.min(xs[2], xs[3])), Math.min(Math.min(ys[0], ys[1]), Math.min(ys[2], ys[3])),
                Math.max(Math.max(xs[0], xs[1]), Math.max(xs[2], xs[3])), Math.max(Math.max(ys[0], ys[1]), Math.max(ys[2], ys[3]))};
    }

    /**
     * 下の層を重ねた覆い {@code dst} に層 {@code src}（null は透明な黒）を演算 {@code op} で重ねる（不透明度 {@code s}・{@code d}。CSS Masking 1 §7.8:
     * {@code add} は s + d(1−s)、{@code subtract} は s(1−d)、{@code intersect} は s·d、{@code exclude} は s(1−d) + d(1−s)）。
     */
    static void composite(Pixmap dst, Pixmap src, int op) {
        int[] d = dst.pixels();
        int[] s = src == null ? null : src.pixels();
        for (int k = 0; k < d.length; k++) {
            int a = s == null ? 0 : s[k] >>> 24, b = d[k] >>> 24;
            int v = switch (op) {
                case MaskComposites.SUBTRACT -> Pixmap.div255(a * (255 - b));
                case MaskComposites.INTERSECT -> Pixmap.div255(a * b);
                case MaskComposites.EXCLUDE -> Pixmap.div255(a * (255 - b)) + Pixmap.div255(b * (255 - a));
                default -> a + Pixmap.div255(b * (255 - a));
            };
            v = Math.min(255, v);
            d[k] = v << 24 | v << 16 | v << 8 | v;
        }
        dst.markChanged();
    }
}
