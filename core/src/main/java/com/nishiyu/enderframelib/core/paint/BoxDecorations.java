package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.css.ColorParser;
import com.nishiyu.enderframelib.core.css.ComputedStyle;
import com.nishiyu.enderframelib.core.css.CssSyntax;
import com.nishiyu.enderframelib.core.css.CssGradient;
import com.nishiyu.enderframelib.core.css.ImageLayers;
import com.nishiyu.enderframelib.core.css.LayerBoxes;
import com.nishiyu.enderframelib.core.css.LayerBoxes.Box;
import com.nishiyu.enderframelib.core.css.LayerPositions;
import com.nishiyu.enderframelib.core.css.LayerRepeats;
import com.nishiyu.enderframelib.core.css.LayerSizes;
import com.nishiyu.enderframelib.core.css.LengthResolver;
import com.nishiyu.enderframelib.core.css.VisualStyle;
import com.nishiyu.enderframelib.core.media.ImageChoice;
import com.nishiyu.enderframelib.core.paint.model.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 箱の装飾（枠線・輪郭線の線種と背景のレイヤー）を矩形の並びに分ける純関数群。
 *
 * 描画側（{@code DisplayItemDrawer}）が知っているのは塗りの矩形・角丸・グラデーション・画像だけなので、
 * 線種の破線や点、背景のタイルはここで矩形に直してから {@code DisplayListBuilder} が要素にする。
 * Minecraft に依存しないので単体テストで形を確かめられる。
 */
public final class BoxDecorations {

    private BoxDecorations() {}

    public enum Side { TOP, RIGHT, BOTTOM, LEFT }

    /** 線の 1 片。{@code shade} は色の濃淡（-1 = 暗く、0 = そのまま。inset / groove などの立体表現）。 */
    public record Segment(float x, float y, float w, float h, int shade, boolean round) {}

    // ==========================================
    // 線種（border-style / outline-style）
    // ==========================================

    /**
     * 1 辺の線を線種に従って片に分ける。
     *
     * {@code (x, y, w, h)} は辺の帯（上辺なら箱の幅 × 線の太さ）。{@code startInset} / {@code endInset} は
     * 帯の両端に接する辺の太さで、{@code double} の内側の線を角で隣の辺の内側の線に揃えるのに使う。
     * 破線と点線は両端が線で終わるように間隔を伸び縮みさせる（ブラウザと同じ考え方。間隔の正確な値は UA 依存）。
     */
    public static List<Segment> sideSegments(String lineStyle, Side side, float x, float y, float w, float h,
                                             float startInset, float endInset) {
        boolean horizontal = side == Side.TOP || side == Side.BOTTOM;
        float thickness = horizontal ? h : w;
        float length = horizontal ? w : h;
        List<Segment> out = new ArrayList<>();
        if (thickness <= 0 || length <= 0) return out;
        String style = lineStyle == null ? "solid" : lineStyle.trim().toLowerCase(Locale.ROOT);

        switch (style) {
            case "none", "hidden" -> {}
            case "double" -> {
                if (thickness < 3) {
                    out.add(new Segment(x, y, w, h, 0, false));
                    break;
                }
                float stroke = thickness / 3f;
                // 外側の線は帯いっぱい、内側の線は隣の辺の内側の線と角で接するまで縮める
                float innerStart = startInset * 2f / 3f;
                float innerEnd = endInset * 2f / 3f;
                switch (side) {
                    case TOP -> {
                        out.add(new Segment(x, y, w, stroke, 0, false));
                        out.add(new Segment(x + innerStart, y + h - stroke, w - innerStart - innerEnd, stroke, 0, false));
                    }
                    case BOTTOM -> {
                        out.add(new Segment(x, y + h - stroke, w, stroke, 0, false));
                        out.add(new Segment(x + innerStart, y, w - innerStart - innerEnd, stroke, 0, false));
                    }
                    case LEFT -> {
                        out.add(new Segment(x, y, stroke, h, 0, false));
                        out.add(new Segment(x + w - stroke, y + innerStart, stroke, h - innerStart - innerEnd, 0, false));
                    }
                    case RIGHT -> {
                        out.add(new Segment(x + w - stroke, y, stroke, h, 0, false));
                        out.add(new Segment(x, y + innerStart, stroke, h - innerStart - innerEnd, 0, false));
                    }
                }
            }
            case "dashed" -> dashes(out, horizontal, x, y, w, h, BorderPath.dashLength(BorderPath.DASHED, thickness),
                    BorderPath.gapLength(BorderPath.DASHED, thickness), false);
            case "dotted" -> dashes(out, horizontal, x, y, w, h, thickness, thickness, thickness >= 2);
            case "inset", "outset" -> {
                boolean darkSide = (side == Side.TOP || side == Side.LEFT) == "inset".equals(style);
                out.add(new Segment(x, y, w, h, darkSide ? -1 : 0, false));
            }
            case "groove", "ridge" -> {
                // 外側の半分と内側の半分で濃淡を入れ替える（groove は彫り込み、ridge は盛り上がり）
                boolean outerDark = (side == Side.TOP || side == Side.LEFT) == "groove".equals(style);
                float half = thickness / 2f;
                switch (side) {
                    case TOP -> {
                        out.add(new Segment(x, y, w, half, outerDark ? -1 : 0, false));
                        out.add(new Segment(x, y + half, w, h - half, outerDark ? 0 : -1, false));
                    }
                    case BOTTOM -> {
                        out.add(new Segment(x, y + h - half, w, half, outerDark ? -1 : 0, false));
                        out.add(new Segment(x, y, w, h - half, outerDark ? 0 : -1, false));
                    }
                    case LEFT -> {
                        out.add(new Segment(x, y, half, h, outerDark ? -1 : 0, false));
                        out.add(new Segment(x + half, y, w - half, h, outerDark ? 0 : -1, false));
                    }
                    case RIGHT -> {
                        out.add(new Segment(x + w - half, y, half, h, outerDark ? -1 : 0, false));
                        out.add(new Segment(x, y, w - half, h, outerDark ? 0 : -1, false));
                    }
                }
            }
            default -> out.add(new Segment(x, y, w, h, 0, false));
        }
        return out;
    }

    /** 帯を {@code dash} の長さの片に分ける。片の数を決めてから、両端が片で終わるように間隔を均す。 */
    private static void dashes(List<Segment> out, boolean horizontal, float x, float y, float w, float h,
                               float dash, float gap, boolean round) {
        float length = horizontal ? w : h;
        if (length <= dash * 2 + gap) {
            out.add(new Segment(x, y, w, h, 0, false));
            return;
        }
        int count = Math.max(2, Math.round((length + gap) / (dash + gap)));
        float actualGap = (length - count * dash) / (count - 1);
        for (int i = 0; i < count; i++) {
            float offset = i * (dash + actualGap);
            if (horizontal) out.add(new Segment(x + offset, y, dash, h, 0, round));
            else out.add(new Segment(x, y + offset, w, dash, 0, round));
        }
    }

    /** 立体表現の暗い側の色（濃淡の正確な値は UA 依存。ここでは RGB を半分にする）。 */
    public static int shade(int argb, int shade) {
        if (shade >= 0) return argb;
        int a = argb >>> 24;
        int r = ((argb >>> 16) & 0xFF) / 2;
        int g = ((argb >>> 8) & 0xFF) / 2;
        int b = (argb & 0xFF) / 2;
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    // ==========================================
    // 背景のレイヤー（CSS Backgrounds 3 §2）
    // ==========================================

    /**
     * 1 枚のレイヤー。値はどれもそのレイヤーに対応するリストの要素（短いリストは繰り返して揃える）。値は算出値を組むときに型にしてあり
     * （M9-3B）、ここでは層の番号で引くだけ。
     */
    public record BackgroundLayer(ImageLayers images, int index, LayerPositions.Position position, LayerSizes.Size size,
                                  LayerRepeats.Repeat repeat, Box origin, Box clip, double dppx) {
        public boolean isGradient() {
            return images.gradient(index);
        }

        /** 層の勾配（宣言を読んだときに型にした値。勾配でない・読めない層は null。M9-3B ②）。 */
        public CssGradient.Gradient gradient() {
            return images.gradientOf(index);
        }

        /** {@code url(...)}（または {@code image-set()} が選んだ候補）の URL。画像でなければ null。 */
        public String url() {
            ImageChoice c = images.image(index, dppx);
            return c == null ? null : c.url();
        }

        /** 画像の画素数を割る密度（{@code image-set()} の選んだ解像度。それ以外は 1）。 */
        public double density() {
            ImageChoice c = images.image(index, dppx);
            return c == null ? 1.0 : c.density();
        }
    }

    /** 矩形（タイルや描画領域）。 */
    public record Rect(float x, float y, float w, float h) {
        float maxX() { return x + w; }
        float maxY() { return y + h; }
    }

    /**
     * 画像を持つレイヤーを上から順に返す（{@code background-image} の先頭が最前面）。
     * レイヤーの数は {@code background-image} のリストの長さで決まり、他のリストは繰り返して揃える（§2.3）。
     */
    public static List<BackgroundLayer> layers(ComputedStyle style) {
        return layers(style, 1.0);
    }

    /** @param dppx {@code image-set()} の候補を選ぶデバイスピクセル比 */
    public static List<BackgroundLayer> layers(ComputedStyle style, double dppx) {
        // スタイルだけで決まるので、スタイルごとに 1 回だけ組む。呼び出し側が並べ替えても壊れないよう、写しを返す
        return new ArrayList<>(layersView(style, dppx));
    }

    private static final LayerKey LAYERS_KEY_1X = new LayerKey(false, 1.0);
    private static final LayerKey MASK_LAYERS_KEY_1X = new LayerKey(true, 1.0);

    private static List<BackgroundLayer> computeLayers1x(ComputedStyle style) {
        return computeLayers(style, 1.0);
    }

    private static List<BackgroundLayer> computeMaskLayers1x(ComputedStyle style) {
        return computeMaskLayers(style, 1.0);
    }

    /** 読み取り専用のレイヤー一覧をそのまま返す（呼び出し側は変更しないこと）。 */
    @SuppressWarnings("unchecked")
    public static List<BackgroundLayer> layersView(ComputedStyle style, double dppx) {
        if (dppx == 1.0) return style.paintMemoSelf(LAYERS_KEY_1X, BoxDecorations::computeLayers1x);
        return (List<BackgroundLayer>) style.paintMemo(new LayerKey(false, dppx), k -> computeLayers(style, dppx));
    }

    /** 背景・マスクのレイヤー表のメモのキー。 */
    private record LayerKey(boolean mask, double dppx) {}

    private static List<BackgroundLayer> computeLayers(ComputedStyle style, double dppx) {
        VisualStyle v = style.typed().visual;
        ImageLayers images = ImageLayers.orNone(v.backgroundImage);
        BackgroundLayer[] out = new BackgroundLayer[images.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = new BackgroundLayer(images, i, LayerPositions.at(v.backgroundPosition, i), LayerSizes.at(v.backgroundSize, i),
                    LayerRepeats.at(v.backgroundRepeat, i), LayerBoxes.at(v.backgroundOrigin, i, Box.PADDING_BOX),
                    LayerBoxes.at(v.backgroundClip, i, Box.BORDER_BOX), dppx);
        }
        return List.of(out);
    }

    /**
     * {@code mask-image} のレイヤーを上から順に返す（先頭が最前面）。背景のレイヤーと同じ並びで、{@code mask-origin} /
     * {@code mask-clip} の既定は {@code border-box}。{@code no-clip} は {@code border-box} として扱う。
     */
    public static List<BackgroundLayer> maskLayers(ComputedStyle style) {
        return maskLayers(style, 1.0);
    }

    public static List<BackgroundLayer> maskLayers(ComputedStyle style, double dppx) {
        return new ArrayList<>(maskLayersView(style, dppx));
    }

    /** 読み取り専用のマスクレイヤー一覧をそのまま返す（呼び出し側は変更しないこと）。 */
    @SuppressWarnings("unchecked")
    public static List<BackgroundLayer> maskLayersView(ComputedStyle style, double dppx) {
        if (dppx == 1.0) return style.paintMemoSelf(MASK_LAYERS_KEY_1X, BoxDecorations::computeMaskLayers1x);
        return (List<BackgroundLayer>) style.paintMemo(new LayerKey(true, dppx), k -> computeMaskLayers(style, dppx));
    }

    private static final List<BackgroundLayer> NONE_MASK_LAYERS_1X = List.of(new BackgroundLayer(ImageLayers.orNone(null), 0,
            LayerPositions.ORIGIN, LayerSizes.AUTO, LayerRepeats.BOTH, Box.BORDER_BOX, Box.BORDER_BOX, 1.0));

    private static List<BackgroundLayer> computeMaskLayers(ComputedStyle style, double dppx) {
        VisualStyle v = style.typed().visual;
        if (dppx == 1.0 && v.maskImage == null && v.maskPosition == null && v.maskSize == null
                && v.maskRepeat == null && v.maskOrigin == null && v.maskClip == null) {
            return NONE_MASK_LAYERS_1X;
        }
        ImageLayers images = ImageLayers.orNone(v.maskImage);
        BackgroundLayer[] out = new BackgroundLayer[images.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = new BackgroundLayer(images, i, LayerPositions.at(v.maskPosition, i), LayerSizes.at(v.maskSize, i),
                    LayerRepeats.at(v.maskRepeat, i), maskBox(LayerBoxes.at(v.maskOrigin, i, Box.BORDER_BOX)),
                    maskBox(LayerBoxes.at(v.maskClip, i, Box.BORDER_BOX)), dppx);
        }
        return List.of(out);
    }

    /** マスクは文字の形で切らない（{@code text} は枠の箱）。 */
    private static Box maskBox(Box b) {
        return b == Box.TEXT ? Box.BORDER_BOX : b;
    }

    /** {@code background-clip: text}（{@code -webkit-} 付きも）のレイヤーがあるか。背景を文字の形で切る（箱の中身を文字のアルファでマスクする）。 */
    public static boolean clipsText(ComputedStyle style) {
        return LayerBoxes.anyText(style.typed().visual.backgroundClip);
    }

    /** 背景色が塗られる領域を決める箱（最後のレイヤーの {@code background-clip}）。 */
    public static Box colorClip(ComputedStyle style) {
        VisualStyle v = style.typed().visual;
        return LayerBoxes.at(v.backgroundClip, ImageLayers.orNone(v.backgroundImage).size() - 1, Box.BORDER_BOX);
    }

    /** {@code border-box} / {@code padding-box} / {@code content-box} の矩形（{@code text} は枠の箱）。 */
    public static Rect boxArea(float x, float y, float w, float h, float bL, float bT, float bR, float bB,
                               float pL, float pT, float pR, float pB, Box which) {
        if (which == Box.PADDING_BOX || which == Box.CONTENT_BOX) { x += bL; y += bT; w -= bL + bR; h -= bT + bB; }
        if (which == Box.CONTENT_BOX) { x += pL; y += pT; w -= pL + pR; h -= pT + pB; }
        return new Rect(x, y, Math.max(0, w), Math.max(0, h));
    }

    /** 1 レイヤーに出す項目の上限（グラデーションのタイル・画像の塊。巨大な箱に小さなタイルを敷いても項目が爆発しないように）。 */
    static final int MAX_TILES = 400;
    /** 1 軸に並べるタイルの数の上限（1 画素の画像を巨大な箱に敷いても、格子の数え方が溢れないように）。 */
    private static final int MAX_AXIS = 1 << 16;

    /**
     * 敷き詰めの格子: 横は {@code x0} から {@code stepX} おきに {@code nx} 枚、縦も同じ（タイルの大きさ {@code w × h}）。{@code repeat}・
     * {@code round} の軸は描画領域を覆う枚数だけで、間隔 = タイル（隙間なし）。{@code space} の軸は隙間を挟む。
     */
    public record Grid(float x0, float stepX, int nx, float y0, float stepY, int ny, float w, float h) {
        /** 列 {@code i}・行 {@code j} のタイル。 */
        public Rect tile(int i, int j) {
            return new Rect(x0 + i * stepX, y0 + j * stepY, w, h);
        }

        /** 横に隙間なく並ぶか（並べた画像を 1 枚にまとめてよいか）。 */
        public boolean contiguousX() {
            return stepX == w;
        }

        public boolean contiguousY() {
            return stepY == h;
        }
    }

    /** 層のタイルの格子。描く範囲 {@code paint} に掛からなければ null。 */
    public static Grid tiles(BackgroundLayer layer, Rect area, Rect paint, int[] intrinsic, float rootW, float rootH,
                             float fontSize, float rootFontSize) {
        if (area.w() <= 0 || area.h() <= 0 || paint.w() <= 0 || paint.h() <= 0) return null;

        float[] tile = tileSize(layer.size(), area, intrinsic, rootW, rootH, fontSize, rootFontSize);
        float tileW = tile[0], tileH = tile[1];
        if (tileW <= 0 || tileH <= 0) return null;

        LayerRepeats.Repeat repeat = layer.repeat();
        // round は敷き詰めの数が整数になるようにタイルを伸び縮みさせる（§3.4）
        if (repeat.x() == LayerRepeats.Style.ROUND) tileW = area.w() / Math.max(1, Math.round(area.w() / tileW));
        if (repeat.y() == LayerRepeats.Style.ROUND) tileH = area.h() / Math.max(1, Math.round(area.h() / tileH));

        // % は「領域 − タイル」に対する割合（§3.6）
        LayerPositions.Position pos = layer.position();
        float tx0 = area.x() + pos.x().resolve(area.w() - tileW, rootW, rootH, fontSize, rootFontSize);
        float ty0 = area.y() + pos.y().resolve(area.h() - tileH, rootW, rootH, fontSize, rootFontSize);
        boolean singleCoveringRepeat = repeat == LayerRepeats.BOTH
                && tx0 <= paint.x() + 1e-4f && tx0 + tileW >= paint.maxX() - 1e-4f
                && ty0 <= paint.y() + 1e-4f && ty0 + tileH >= paint.maxY() - 1e-4f;
        if (repeat.single() || singleCoveringRepeat) {
            if (tx0 < paint.maxX() && tx0 + tileW > paint.x() && ty0 < paint.maxY() && ty0 + tileH > paint.y()) {
                return new Grid(tx0, tileW, 1, ty0, tileH, 1, tileW, tileH);
            }
            return null;
        }
        float[] ax = axis(repeat.x(), area.x(), area.w(), paint.x(), paint.maxX(), tx0, tileW);
        float[] ay = axis(repeat.y(), area.y(), area.h(), paint.y(), paint.maxY(), ty0, tileH);
        return ax == null || ay == null ? null : new Grid(ax[0], ax[1], (int) ax[2], ay[0], ay[1], (int) ay[2], tileW, tileH);
    }

    /**
     * 1 軸の格子 {@code {始点, 間隔, 数}}。{@code repeat} は描画領域を覆うまで前後に、{@code space} は端から均等に並べる。描く範囲に
     * 掛かるタイルが無ければ null。
     */
    private static float[] axis(LayerRepeats.Style repeat, float areaStart, float areaLen, float paintMin, float paintMax,
                                float origin, float tile) {
        switch (repeat) {
            case REPEAT, ROUND -> {
                float first = origin - (float) Math.ceil((origin - paintMin) / tile) * tile;
                int count = (int) Math.ceil((paintMax - first) / tile);
                return new float[]{first, tile, Math.clamp(count, 1, MAX_AXIS)};
            }
            case SPACE -> {
                int count = (int) Math.floor(areaLen / tile);
                if (count >= 2) {
                    count = Math.min(count, MAX_AXIS);
                    float gap = (areaLen - count * tile) / (count - 1);
                    // 描く範囲に掛かるタイルだけ（始めと終わりを詰める）
                    float step = tile + gap;
                    int lo = Math.max(0, (int) Math.floor((paintMin - areaStart - tile) / step));
                    while (lo < count && areaStart + lo * step + tile <= paintMin) lo++;
                    int hi = count;
                    while (hi > lo && areaStart + (hi - 1) * step >= paintMax) hi--;
                    return hi > lo ? new float[]{areaStart + lo * step, step, hi - lo} : null;
                }
                return origin < paintMax && origin + tile > paintMin ? new float[]{origin, tile, 1} : null;
            }
            default -> {
                return origin < paintMax && origin + tile > paintMin ? new float[]{origin, tile, 1} : null;
            }
        }
    }

    /** {@code background-size}。固有サイズが無い（グラデーション・未読み込み）ときの auto は配置領域の寸法。 */
    private static float[] tileSize(LayerSizes.Size size, Rect area, int[] intrinsic, float rootW, float rootH,
                                    float fontSize, float rootFontSize) {
        boolean hasIntrinsic = intrinsic != null && intrinsic.length >= 2 && intrinsic[0] > 0 && intrinsic[1] > 0;
        float iw = hasIntrinsic ? intrinsic[0] : area.w();
        float ih = hasIntrinsic ? intrinsic[1] : area.h();
        if (size.auto()) return new float[]{iw, ih};
        if (size.fit() != LayerSizes.Fit.LENGTH) {
            if (!hasIntrinsic) return new float[]{area.w(), area.h()};
            float sx = area.w() / iw, sy = area.h() / ih;
            float s = size.fit() == LayerSizes.Fit.COVER ? Math.max(sx, sy) : Math.min(sx, sy);
            return new float[]{iw * s, ih * s};
        }
        // 片方だけ auto なら、固有の比率を保つ（比率が無ければ固有サイズか配置領域の寸法）
        if (!size.hasWidth()) {
            float h = size.heightPx(area.h(), rootW, rootH, fontSize, rootFontSize);
            return new float[]{hasIntrinsic ? h * iw / ih : iw, h};
        }
        float w = size.widthPx(area.w(), rootW, rootH, fontSize, rootFontSize);
        if (!size.hasHeight()) return new float[]{w, hasIntrinsic ? w * ih / iw : ih};
        return new float[]{w, size.heightPx(area.h(), rootW, rootH, fontSize, rootFontSize)};
    }

    // ==========================================
    // box-shadow（CSS Backgrounds 3 §7.1）
    // ==========================================

    /** 影 1 つ。長さは解いた px、色は ARGB。 */
    public record Shadow(float offsetX, float offsetY, float blur, float spread, int color, boolean inset) {}

    /**
     * {@code box-shadow} を影のリストに解く（先頭が最前面）。{@code <offset-x> <offset-y> [<blur> [<spread>]]}・
     * 色・{@code inset} を順不同で読み、色が無ければ {@code currentcolor}。長さが 2 つ未満の影は無効で、
     * 1 つでも無効な影があれば宣言全体が無効（空のリスト）。
     *
     * 何が壊れていたか: 以前は色だけを取り出し、オフセット・ぼかし・広がり・inset を無視して
     * 右下に 1〜3px ずらした矩形を 3 枚固定で描いていた。
     */
    public static List<Shadow> parseBoxShadows(String value, int currentColor, float rootW, float rootH,
                                               float fontSize, float rootFontSize) {
        if (value == null || value.isBlank() || "none".equalsIgnoreCase(value.trim())) return List.of();
        List<Shadow> out = new ArrayList<>();
        for (String part : CssSyntax.parseCommaList(value)) {
            List<Float> lengths = new ArrayList<>(4);
            Integer color = null;
            boolean inset = false;
            for (String token : splitTopLevelWhitespace(part)) {
                String t = token.toLowerCase(Locale.ROOT);
                if ("inset".equals(t)) {
                    inset = true;
                } else if (isLength(t)) {
                    lengths.add(LengthResolver.parseDim(t, 0, rootW, rootH, fontSize, rootFontSize));
                } else if (color != null || !ColorParser.isColor(t)) {
                    return List.of(); // 色が 2 つ、または色でも長さでもない語（以前は知らない語を白にしていた）
                } else {
                    color = "currentcolor".equals(t) ? currentColor : ColorParser.parseColor(t);
                }
            }
            if (lengths.size() < 2 || lengths.size() > 4) return List.of();
            float blur = lengths.size() > 2 ? Math.max(0, lengths.get(2)) : 0;
            float spread = lengths.size() > 3 ? lengths.get(3) : 0;
            out.add(new Shadow(lengths.get(0), lengths.get(1), blur, spread, color != null ? color : currentColor, inset));
        }
        return out;
    }

    /** 括弧の外の空白で分ける（{@code rgba(0, 0, 0, .5)} を 1 語に保つ）。 */
    static List<String> splitTopLevelWhitespace(String s) {
        List<String> out = new ArrayList<>();
        for (List<CssSyntax.ComponentValue> part : CssSyntax.splitOnWhitespace(CssSyntax.parseComponentValues(s))) {
            out.add(CssSyntax.serialize(part));
        }
        return out;
    }

    /** 長さ（寸法・割合・単位の無い 0）か数式の語か。 */
    private static boolean isLength(String t) {
        List<CssSyntax.ComponentValue> values = CssSyntax.trim(CssSyntax.parseComponentValues(t));
        if (values.size() != 1) return false;
        if (values.getFirst() instanceof CssSyntax.Function f) return LengthResolver.isMathFunction(f.name());
        CssSyntax.Token token = CssSyntax.tokenOf(values.getFirst());
        if (token == null) return false;
        return switch (token.type()) {
            case NUMBER, PERCENTAGE -> true;
            case DIMENSION -> LengthResolver.isLengthUnit(token.unit());
            default -> false;
        };
    }

    // ==========================================
    // クリップの交わり
    // ==========================================

    /**
     * 2 つのクリップ（{@code minX, minY, maxX, maxY, 左上, 右上, 右下, 左下の半径}）の交わり。{@code outer} は null 可。
     *
     * 角の半径は、その角が各クリップの角からどれだけ離れているかで残す: 角どうしが重なれば大きい方の丸み、
     * 離れればその距離だけ小さくした丸み（保守的な近似。2 つの角丸の正確な交わりは角丸矩形にならない）。
     * 交わりが空なら幅・高さ 0 に潰す。
     *
     * 何が壊れていたか: 以前は子のクリップの半径をそのまま使っていたので、角丸の親の中にある角丸の無い
     * スクロール領域で親の角が消え、交わらないときは幅・高さが負になっていた。
     */
    public static float[] intersectClip(float[] outer, float[] inner) {
        if (outer == null) return normalizeClip(inner.clone());
        float minX = Math.max(outer[0], inner[0]), minY = Math.max(outer[1], inner[1]);
        float maxX = Math.min(outer[2], inner[2]), maxY = Math.min(outer[3], inner[3]);
        maxX = Math.max(minX, maxX);
        maxY = Math.max(minY, maxY);
        float[] cornerX = {minX, maxX, maxX, minX}, cornerY = {minY, minY, maxY, maxY};
        boolean elliptical = outer.length >= 12 || inner.length >= 12;
        float[] out = new float[elliptical ? 12 : 8];
        out[0] = minX;
        out[1] = minY;
        out[2] = maxX;
        out[3] = maxY;
        for (int c = 0; c < 4; c++) {
            out[4 + c] = Math.max(cornerRadius(outer, c, cornerX[c], cornerY[c], false), cornerRadius(inner, c, cornerX[c], cornerY[c], false));
            if (elliptical) {
                out[8 + c] = Math.max(cornerRadius(outer, c, cornerX[c], cornerY[c], true), cornerRadius(inner, c, cornerX[c], cornerY[c], true));
            }
        }
        return normalizeClip(out);
    }

    /**
     * 矩形の角 {@code corner} に当たる半径。矩形の角から交わりの角までの距離（その軸）の分だけ小さくなる。
     * {@code vertical} なら縦の半径（楕円の角を持たない矩形は横と同じ）。
     */
    private static float cornerRadius(float[] clip, int corner, float x, float y, boolean vertical) {
        int index = vertical && clip.length >= 12 ? 8 + corner : 4 + corner;
        float r = clip.length > index ? clip[index] : 0;
        if (r <= 0) return 0;
        float cx = corner == 0 || corner == 3 ? clip[0] : clip[2];
        float cy = corner == 0 || corner == 1 ? clip[1] : clip[3];
        float dx = Math.abs(x - cx), dy = Math.abs(y - cy);
        if (clip.length < 12) {
            if (dx >= r || dy >= r) return 0;
            // 交わりの角が角丸矩形の内側にあれば、そこは切られていない直角の角（半径を当てると形が歪む）
            if (Math.hypot(r - dx, r - dy) <= r) return 0;
            return Math.max(0, r - Math.max(dx, dy));
        }
        // 楕円の角は軸ごとに縮める（横の半径は横の移動、縦の半径は縦の移動の分）
        float rx = clip[4 + corner], ry = clip[8 + corner];
        if (rx > 0 && ry > 0 && dx < rx && dy < ry) {
            double ux = (rx - dx) / rx, uy = (ry - dy) / ry;
            if (ux * ux + uy * uy <= 1.0) return 0;
        }
        return Math.max(0, r - (vertical ? dy : dx));
    }

    /** 逆転した矩形を空に潰し、半径を短い辺の半分までに収める。 */
    private static float[] normalizeClip(float[] c) {
        if (c[2] < c[0]) c[2] = c[0];
        if (c[3] < c[1]) c[3] = c[1];
        float halfW = Math.max(0, (c[2] - c[0]) / 2f), halfH = Math.max(0, (c[3] - c[1]) / 2f);
        if (c.length < 12) {
            float limit = Math.min(halfW, halfH);
            for (int i = 4; i < c.length; i++) c[i] = Math.clamp(c[i], 0, limit);
            return c;
        }
        // 楕円の角: 横は幅の半分、縦は高さの半分まで。どちらかが 0 の角は直角
        boolean elliptical = false;
        for (int i = 0; i < 4; i++) {
            c[4 + i] = Math.clamp(c[4 + i], 0, halfW);
            c[8 + i] = Math.clamp(c[8 + i], 0, halfH);
            if (c[4 + i] <= 0 || c[8 + i] <= 0) c[4 + i] = c[8 + i] = 0;
            if (c[4 + i] != c[8 + i]) elliptical = true;
        }
        return elliptical ? c : java.util.Arrays.copyOf(c, 8);
    }

    /**
     * スカラー引数から直接 {@link ClipRect} を交差・正規化して作る（配列の一時確保を避ける）。
     */
    public static ClipRect intersectClipRect(
            ClipRect outer,
            float inMinX, float inMinY, float inMaxX, float inMaxY,
            float rx0, float rx1, float rx2, float rx3,
            float ry0, float ry1, float ry2, float ry3,
            boolean inElliptical, String ownerId, List<ClipChainPart> chain) {
        if (outer == null) {
            return normalizeToClipRect(inMinX, inMinY, inMaxX, inMaxY,
                    rx0, rx1, rx2, rx3, ry0, ry1, ry2, ry3, inElliptical, ownerId, chain);
        }
        float minX = Math.max(outer.minX(), inMinX);
        float minY = Math.max(outer.minY(), inMinY);
        float maxX = Math.max(minX, Math.min(outer.maxX(), inMaxX));
        float maxY = Math.max(minY, Math.min(outer.maxY(), inMaxY));
        boolean outEll = outer.isElliptical();
        boolean anyEll = outEll || inElliptical;
        float outRx0 = Math.max(cornerRadiusScalar(outer, 0, minX, minY, false), cornerRadiusInline(inMinX, inMinY, inMaxX, inMaxY, rx0, ry0, inElliptical, 0, minX, minY, false));
        float outRx1 = Math.max(cornerRadiusScalar(outer, 1, maxX, minY, false), cornerRadiusInline(inMinX, inMinY, inMaxX, inMaxY, rx1, ry1, inElliptical, 1, maxX, minY, false));
        float outRx2 = Math.max(cornerRadiusScalar(outer, 2, maxX, maxY, false), cornerRadiusInline(inMinX, inMinY, inMaxX, inMaxY, rx2, ry2, inElliptical, 2, maxX, maxY, false));
        float outRx3 = Math.max(cornerRadiusScalar(outer, 3, minX, maxY, false), cornerRadiusInline(inMinX, inMinY, inMaxX, inMaxY, rx3, ry3, inElliptical, 3, minX, maxY, false));
        if (!anyEll) {
            return normalizeToClipRect(minX, minY, maxX, maxY,
                    outRx0, outRx1, outRx2, outRx3, 0f, 0f, 0f, 0f, false, ownerId, chain);
        }
        float outRy0 = Math.max(cornerRadiusScalar(outer, 0, minX, minY, true), cornerRadiusInline(inMinX, inMinY, inMaxX, inMaxY, rx0, ry0, inElliptical, 0, minX, minY, true));
        float outRy1 = Math.max(cornerRadiusScalar(outer, 1, maxX, minY, true), cornerRadiusInline(inMinX, inMinY, inMaxX, inMaxY, rx1, ry1, inElliptical, 1, maxX, minY, true));
        float outRy2 = Math.max(cornerRadiusScalar(outer, 2, maxX, maxY, true), cornerRadiusInline(inMinX, inMinY, inMaxX, inMaxY, rx2, ry2, inElliptical, 2, maxX, maxY, true));
        float outRy3 = Math.max(cornerRadiusScalar(outer, 3, minX, maxY, true), cornerRadiusInline(inMinX, inMinY, inMaxX, inMaxY, rx3, ry3, inElliptical, 3, minX, maxY, true));
        return normalizeToClipRect(minX, minY, maxX, maxY,
                outRx0, outRx1, outRx2, outRx3, outRy0, outRy1, outRy2, outRy3, true, ownerId, chain);
    }

    private static float cornerRadiusScalar(ClipRect clip, int corner, float x, float y, boolean vertical) {
        boolean ell = clip.isElliptical();
        float rx = switch (corner) {
            case 0 -> clip.radiusTopLeft();
            case 1 -> clip.radiusTopRight();
            case 2 -> clip.radiusBottomRight();
            default -> clip.radiusBottomLeft();
        };
        float ry = ell ? switch (corner) {
            case 0 -> clip.radiusTopLeftV();
            case 1 -> clip.radiusTopRightV();
            case 2 -> clip.radiusBottomRightV();
            default -> clip.radiusBottomLeftV();
        } : rx;
        float r = vertical && ell ? ry : rx;
        return cornerRadiusInline(clip.minX(), clip.minY(), clip.maxX(), clip.maxY(), rx, ry, ell, corner, x, y, vertical, r);
    }

    private static float cornerRadiusInline(float minX, float minY, float maxX, float maxY,
                                            float rx, float ry, boolean ell, int corner,
                                            float x, float y, boolean vertical) {
        float r = vertical && ell ? ry : rx;
        return cornerRadiusInline(minX, minY, maxX, maxY, rx, ry, ell, corner, x, y, vertical, r);
    }

    private static float cornerRadiusInline(float minX, float minY, float maxX, float maxY,
                                            float rx, float ry, boolean ell, int corner,
                                            float x, float y, boolean vertical, float r) {
        if (r <= 0f) return 0f;
        float cx = corner == 0 || corner == 3 ? minX : maxX;
        float cy = corner == 0 || corner == 1 ? minY : maxY;
        float dx = Math.abs(x - cx), dy = Math.abs(y - cy);
        if (!ell) {
            if (dx >= r || dy >= r) return 0f;
            if (Math.hypot(r - dx, r - dy) <= r) return 0f;
            return Math.max(0f, r - Math.max(dx, dy));
        }
        if (rx > 0f && ry > 0f && dx < rx && dy < ry) {
            double ux = (rx - dx) / rx, uy = (ry - dy) / ry;
            if (ux * ux + uy * uy <= 1.0) return 0f;
        }
        return Math.max(0f, r - (vertical ? dy : dx));
    }

    private static ClipRect normalizeToClipRect(
            float minX, float minY, float maxX, float maxY,
            float rx0, float rx1, float rx2, float rx3,
            float ry0, float ry1, float ry2, float ry3,
            boolean elliptical, String ownerId, List<ClipChainPart> chain) {
        if (maxX < minX) maxX = minX;
        if (maxY < minY) maxY = minY;
        float halfW = Math.max(0f, (maxX - minX) / 2f), halfH = Math.max(0f, (maxY - minY) / 2f);
        if (!elliptical) {
            float limit = Math.min(halfW, halfH);
            return new ClipRect(minX, minY, maxX, maxY,
                    Math.clamp(rx0, 0f, limit), Math.clamp(rx1, 0f, limit),
                    Math.clamp(rx2, 0f, limit), Math.clamp(rx3, 0f, limit),
                    ownerId, 0f, 0f, 0f, 0f, chain);
        }
        rx0 = Math.clamp(rx0, 0f, halfW); ry0 = Math.clamp(ry0, 0f, halfH);
        rx1 = Math.clamp(rx1, 0f, halfW); ry1 = Math.clamp(ry1, 0f, halfH);
        rx2 = Math.clamp(rx2, 0f, halfW); ry2 = Math.clamp(ry2, 0f, halfH);
        rx3 = Math.clamp(rx3, 0f, halfW); ry3 = Math.clamp(ry3, 0f, halfH);
        if (rx0 <= 0f || ry0 <= 0f) rx0 = ry0 = 0f;
        if (rx1 <= 0f || ry1 <= 0f) rx1 = ry1 = 0f;
        if (rx2 <= 0f || ry2 <= 0f) rx2 = ry2 = 0f;
        if (rx3 <= 0f || ry3 <= 0f) rx3 = ry3 = 0f;
        boolean stillEll = rx0 != ry0 || rx1 != ry1 || rx2 != ry2 || rx3 != ry3;
        return stillEll
                ? new ClipRect(minX, minY, maxX, maxY, rx0, rx1, rx2, rx3, ownerId, ry0, ry1, ry2, ry3, chain)
                : new ClipRect(minX, minY, maxX, maxY, rx0, rx1, rx2, rx3, ownerId, 0f, 0f, 0f, 0f, chain);
    }
}
