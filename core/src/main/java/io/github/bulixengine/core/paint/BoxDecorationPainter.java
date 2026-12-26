package io.github.bulixengine.core.paint;

import io.github.bulixengine.core.dom.element.ElementRole;
import io.github.bulixengine.core.paint.scene.SceneLayer;
import io.github.bulixengine.core.css.model.AnimationSpec;
import io.github.bulixengine.core.css.BoxGeomStyle;
import io.github.bulixengine.core.css.ComputedStyle;
import io.github.bulixengine.core.css.LayerBoxes;
import io.github.bulixengine.core.css.Style;
import io.github.bulixengine.core.paint.model.ClipRect;
import io.github.bulixengine.core.paint.model.Corners;
import io.github.bulixengine.core.paint.model.ElementType;
import io.github.bulixengine.core.paint.model.PaintKeys;

import java.util.List;
import io.github.bulixengine.core.paint.model.*;
import io.github.bulixengine.core.css.model.BorderStyle;
import static io.github.bulixengine.core.paint.PaintSupport.addElement;
import static io.github.bulixengine.core.paint.PaintSupport.growRadius;
import static io.github.bulixengine.core.paint.PaintSupport.intersectClip;
import java.util.concurrent.atomic.AtomicInteger;

/** 箱の飾り（背景・枠線・影・輪郭線・インラインの断片）を描画項目にする。 */
public final class BoxDecorationPainter {
    /** ぼかした影の矩形が、ぼかしが消える所まで外へ広がる倍率（ぼかし半径に対して）。 */
    public static final float SHADOW_REACH = io.github.bulixengine.core.paint.scene.DrawOps.SHADOW_REACH;

    private int rootW;
    private int rootH;
    private final AtomicInteger fragIds;
    private final BorderSpec scratchBorder = new BorderSpec();
    private final int[] scratchBorderColors = new int[4];
    private final BorderStyle[] scratchBorderStyles = new BorderStyle[4];
    private final float[] scratchLegendAt = new float[2];
    /** 描いている層の置き場所と部分矩形の上書き（生成器で共有する。{@link BoxItemPainter#drawBox} が置く）。 */
    final PaintBounds bounds = new PaintBounds();
    /** 背景・マスクの画像の層と枠の画像（{@link LayerImagePainter}）。 */
    final LayerImagePainter layerImages = new LayerImagePainter(this);

    /** 背景をキャンバスに譲った箱を描く間は真（背景の画像の層は走査がキャンバスに描くので、自分の箱には描かない。M9-3B ②）。 */
    boolean canvasOwner;
    /** 背景を譲った要素とキャンバスの全面（次に描く根の要素が自分の背景の代わりにキャンバスの画像を描く。{@link BoxItemPainter#canvasImages}）。 */
    SceneLayer canvasImageSource;
    BoxDecorations.Rect canvasArea;

    void withBounds(SceneLayer box, float x, float y, float w, float h, boolean zeroEdges, Runnable action) {
        bounds.with(box, x, y, w, h, zeroEdges, action);
    }

    int rootW() { return rootW; }
    int rootH() { return rootH; }

    /** いま描いている木をレイアウトしたデバイスピクセル比（{@code DisplayListBuilder#render} が描画の頭で入れる）。 */
    private float devicePixelRatio = 1f;

    float devicePixelRatio() { return devicePixelRatio; }
    void setDevicePixelRatio(float dppx) { this.devicePixelRatio = dppx; }

    void setViewport(int rootW, int rootH) {
        this.rootW = rootW;
        this.rootH = rootH;
    }

    BoxDecorationPainter(int rootW, int rootH, AtomicInteger fragIds) {
        this.rootW = rootW;
        this.rootH = rootH;
        this.fragIds = fragIds;
    }

    /** 影の広がり {@code g} だけ膨らませた角（丸みの無い角は角のまま。§7.1.1）。 */
    private static Corners grow(Corners c, float g) {
        int[] h = {growRadius(c.topLeft(), g), growRadius(c.topRight(), g), growRadius(c.bottomRight(), g), growRadius(c.bottomLeft(), g)};
        int[] v = {growRadius(c.topLeftV(), g), growRadius(c.topRightV(), g), growRadius(c.bottomRightV(), g), growRadius(c.bottomLeftV(), g)};
        return c.isElliptical() ? Corners.ofEllipses(h, v) : new Corners(h[0], h[1], h[2], h[3]);
    }

    private static final BorderStyle[] SOLID_STYLES = {BorderStyle.SOLID, BorderStyle.SOLID, BorderStyle.SOLID, BorderStyle.SOLID};

    private static BorderStyle borderStyle(BoxGeomStyle b, int side) {
        BorderStyle s = switch (side) {
            case 0 -> b.borderTopStyle;
            case 1 -> b.borderRightStyle;
            case 2 -> b.borderBottomStyle;
            default -> b.borderLeftStyle;
        };
        return s == BorderStyle.NONE ? BorderStyle.SOLID : s;
    }

    /** 直前の内側の角（円）。値が同じなら同じ {@link Corners} を返し、毎フレームの作り直しを避ける（B9）。 */
    private Corners lastInner = Corners.ZERO;

    /** 円の角の {@link Corners}。全部 0 なら {@link Corners#ZERO}、直前と同じ値なら直前のものを返す。 */
    Corners innerCircular(int tl, int tr, int br, int bl) {
        if ((tl | tr | br | bl) == 0) return Corners.ZERO;
        Corners c = lastInner;
        if (c.topLeft() == tl && c.topRight() == tr && c.bottomRight() == br && c.bottomLeft() == bl && !c.isElliptical()) return c;
        return lastInner = new Corners(tl, tr, br, bl);
    }

    /**
     * 枠線の幅・色・線種。幅はレイアウトが決めた値（{@code box.bT} など）をそのまま使う（軸 1・3）。
     * 線種が none / hidden の辺は算出値の段で幅 0 になっている。色が無ければ {@code currentcolor}。
     *
     * 何が壊れていたか: 以前は描画が {@code border-<辺>} の文字列から幅と色を読み直しており、
     * 色を書かない {@code border: 1px solid} の枠が透明になり、線種は読まずに常に実線だった。
     */
    BorderSpec parseBorderSpec(SceneLayer box, int[] radii, Corners corners, int textColor) {
        float bwTop = box.bT, bwRight = box.bR, bwBottom = box.bB, bwLeft = box.bL;
        boolean hasBorder = box.collapsedBorders == null && (bwTop > 0f || bwRight > 0f || bwBottom > 0f || bwLeft > 0f); // 重ねた枠線は表が描く
        boolean anyRadius = radii[0] > 0 || radii[1] > 0 || radii[2] > 0 || radii[3] > 0;
        Style ax = box.style.typed();
        if (!hasBorder) {
            boolean isCircle = anyRadius
                    && radii[0] >= (box.w / 2) - 1 && radii[1] >= (box.w / 2) - 1
                    && radii[2] >= (box.w / 2) - 1 && radii[3] >= (box.w / 2) - 1
                    && box.w > 0 && box.h > 0 && Math.abs(box.w - box.h) <= 2;
            int bc0 = ax.borderColor(0, textColor);
            return scratchBorder.set(false, isCircle, false, 0f, 0f, 0f, 0f, bc0, bc0, bc0, bc0,
                    SOLID_STYLES, corners, BorderPath.SOLID);
        }
        int[] colors = scratchBorderColors;
        BorderStyle[] styles = scratchBorderStyles;
        for (int i = 0; i < 4; i++) {
            colors[i] = ax.borderColor(i, textColor);
            styles[i] = borderStyle(ax.box, i);
        }
        int bcTop = colors[0], bcRight = colors[1], bcBottom = colors[2], bcLeft = colors[3];

        // 4 辺が同じ線種（破線か点線）・太さ・色なら、角の円弧に沿って 1 本の経路として割り付ける（Blink と同じ）。
        // LIMITATION(制約): 辺ごとに線種・太さ・色が違う角丸の枠線は、線種を読まず実線で描き、角の中で隣り合う辺の色が
        // 切り替わる境目は斜めの線ではなく辺の太さの内側か外側かで決める。README の "Not supported" に対応。
        int dashKind = BorderPath.SOLID;
        if (anyRadius && bwTop > 0 && bwTop == bwRight && bwRight == bwBottom && bwBottom == bwLeft
                && bcTop == bcRight && bcRight == bcBottom && bcBottom == bcLeft
                && styles[0] == styles[1] && styles[1] == styles[2] && styles[2] == styles[3]) {
            dashKind = styles[0] == BorderStyle.DASHED ? BorderPath.DASHED : styles[0] == BorderStyle.DOTTED ? BorderPath.DOTTED : BorderPath.SOLID;
        }

        boolean isCircle = dashKind == BorderPath.SOLID
                && radii[0] >= (box.w / 2) - 1 && radii[1] >= (box.w / 2) - 1
                && radii[2] >= (box.w / 2) - 1 && radii[3] >= (box.w / 2) - 1
                && box.w > 0 && box.h > 0 && Math.abs(box.w - box.h) <= 2;
        boolean useRoundedBorder = (anyRadius || mitred(box, styles, colors)) && !isCircle;

        Corners innerRadii;
        if (corners.isElliptical()) {
            // 内側の角は外側の半径から、その軸に接する辺の太さを引いた楕円（CSS Backgrounds 3 §5.2）。どちらかが 0 なら直角
            int[] ih = {Math.round(corners.topLeft() - bwLeft), Math.round(corners.topRight() - bwRight),
                    Math.round(corners.bottomRight() - bwRight), Math.round(corners.bottomLeft() - bwLeft)};
            int[] iv = {Math.round(corners.topLeftV() - bwTop), Math.round(corners.topRightV() - bwTop),
                    Math.round(corners.bottomRightV() - bwBottom), Math.round(corners.bottomLeftV() - bwBottom)};
            for (int i = 0; i < 4; i++) {
                ih[i] = Math.max(0, ih[i]);
                iv[i] = Math.max(0, iv[i]);
            }
            innerRadii = Corners.ofEllipses(ih, iv);
        } else {
            innerRadii = innerCircular(
                    Math.max(0, Math.round(radii[0] - Math.max(bwTop, bwLeft))),
                    Math.max(0, Math.round(radii[1] - Math.max(bwTop, bwRight))),
                    Math.max(0, Math.round(radii[2] - Math.max(bwBottom, bwRight))),
                    Math.max(0, Math.round(radii[3] - Math.max(bwBottom, bwLeft))));
        }

        return scratchBorder.set(hasBorder, isCircle, useRoundedBorder,
                bwTop, bwRight, bwBottom, bwLeft, bcTop, bcRight, bcBottom, bcLeft, styles, innerRadii, dashKind);
    }

    /**
     * 直角の枠線の角を斜めの継ぎ目で分けるか（CSS Backgrounds 3 §4.3。{@code width: 0} の箱の「枠の三角形」もこれで描く）: 実線だけの枠で、
     * 太さのある隣り合う 2 辺の色が違うか、半透明。辺ごとの帯は角で重なるので、色が違えば片方が角の全体を塗り、半透明なら角が濃くなった
     * （M9-3B の 5）。同じ不透明な色の枠は帯のまま（角の絵が同じで、1 辺ずつの矩形が速い）。
     */
    private static boolean mitred(SceneLayer box, BorderStyle[] styles, int[] colors) {
        boolean mitred = false;
        for (int i = 0; i < 4; i++) {
            int j = (i + 1) & 3;
            if (borderWidth(box, i) <= 0f) continue;
            if (styles[i] != BorderStyle.SOLID) return false;
            mitred |= borderWidth(box, j) > 0f && (colors[i] != colors[j] || (colors[i] >>> 24) != 0xFF);
        }
        return mitred;
    }

    private static float borderWidth(SceneLayer box, int side) {
        return switch (side) { case 0 -> box.bT; case 1 -> box.bR; case 2 -> box.bB; default -> box.bL; };
    }

    /**
     * インラインボックスを行ごとの断片で描く。各断片は背景と上下の枠線を持ち、左の枠線と角丸は箱の最初の断片
     * （{@link io.github.bulixengine.core.paint.scene.DrawOps#runStartEdge}）、右は最後の断片（{@code endEdge}）だけが持つ
     * （{@code box-decoration-break: slice}）。背景の部品 {@code <id>_frag_<n>} がヒットテストを受ける。
     *
     * 何が壊れていたか: 以前は断片に背景色だけを塗って返していたので、{@code <code>} や {@code <kbd>} の枠線と
     * 角丸が描かれなかった。断片も語ごとにあり、背景が語の数だけ重なっていた。
     */
    void drawInlineFragments(OpList elements, SceneLayer box, String id, int color, int bgColor, int[] rawRadii,
                                     ClipRect clip, float fontHVal, float ox, float oy, boolean interactive,
                                     ItemProps partsEvents, ItemProps passiveBorderEvents,
                                     int transDur, AnimationSpec colorBgAnim) {
        BorderSpec border = parseBorderSpec(box, rawRadii, Corners.fromArray(rawRadii), color);
        BorderStyle[] styles = border.styles();
        int[] colors = {border.bcTop(), border.bcRight(), border.bcBottom(), border.bcLeft()};
        float opX = bounds.originX(), opY = bounds.originY();
        boolean clipText = BoxDecorations.colorClip(box.style) == LayerBoxes.Box.TEXT;
        long savedBase = elements.saveOrigin();
        elements.baseOriginParent(); // 断片は原点の節の座標（M3b-4a）
        try {
        io.github.bulixengine.core.paint.scene.DrawOps runs = elements.runsOf(box);
        for (int ri = 0, rn = runs.runCount(); ri < rn; ri++) {
            if (runs.runIsText(ri)) continue;
            float fx = runs.runX(ri) + opX, fy = runs.runY(ri) + opY, fw = runs.runW(ri), fh = runs.runH(ri);
            boolean startEdge = runs.runStartEdge(ri), endEdge = runs.runEndEdge(ri);
            // 始まりの辺は行の左（line-left）: 横書きは左、縦書きは上（sideways-lr は下）。M8-2
            int wm = runs.runWritingMode(ri);
            boolean vertical = io.github.bulixengine.core.css.WritingModes.isVertical(wm);
            boolean fromBottom = io.github.bulixengine.core.css.WritingModes.lineLeftAtBottom(wm);
            boolean top = vertical && (fromBottom ? endEdge : startEdge), bottom = vertical && (fromBottom ? startEdge : endEdge);
            int[] r = vertical ? new int[]{top ? rawRadii[0] : 0, top ? rawRadii[1] : 0, bottom ? rawRadii[2] : 0, bottom ? rawRadii[3] : 0}
                    : new int[]{startEdge ? rawRadii[0] : 0, endEdge ? rawRadii[1] : 0, endEdge ? rawRadii[2] : 0, startEdge ? rawRadii[3] : 0};
            Corners radii = Corners.fromArray(r);
            RenderMeta meta = new RenderMeta(clip, radii, null, fontHVal, 0f, box.lineHeight, ox, oy, interactive);
            int fragPart = fragIds.getAndIncrement();
            elements.clipText = clipText; // 文字の形で切る断片の背景色（DrawOps#CLIP_TEXT。M9-3B ②）
            addElement(elements, ElementType.RECT, fx, fy, fw, fh,
                    "", color, bgColor, partsEvents, r[0], 1f, 0, 0, 1f, 1f, 0, transDur, colorBgAnim, meta, PaintSupport.partKey(box, PaintParts.fragment(fragPart)));
            elements.clipText = false;
            drawFragmentImages(elements, box, id, fx, fy, fw, fh, clip, radii, border, passiveBorderEvents, fontHVal, ox, oy);

            float[] widths = vertical ? new float[]{top ? box.bT : 0, box.bR, bottom ? box.bB : 0, box.bL}
                    : new float[]{box.bT, endEdge ? box.bR : 0, box.bB, startEdge ? box.bL : 0};
            if (widths[0] <= 0 && widths[1] <= 0 && widths[2] <= 0 && widths[3] <= 0) continue;
            if (r[0] > 0 || r[1] > 0 || r[2] > 0 || r[3] > 0) {
                RoundedBorderSpec spec = new RoundedBorderSpec(widths[0], widths[1], widths[2], widths[3], colors[0], colors[1], colors[2], colors[3]);
                RenderMeta ringMeta = new RenderMeta(clip, radii, null, fontHVal, 0f, 0f, ox, oy, false, spec);
                int ringPart = fragIds.getAndIncrement();
                addElement(elements, ElementType.ROUNDED_BORDER, fx, fy, fw, fh,
                        "", 0, 0x00000000, passiveBorderEvents, 0, 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE, ringMeta,
                        PaintSupport.partKey(box, PaintParts.fragmentRing(ringPart)));
            } else {
                drawLines(elements, id, "_b_", fx, fy, fw, fh, widths, styles, colors, 0,
                        passiveBorderEvents, meta, transDur, true, box);
            }
        }
        } finally {
            elements.restoreOrigin(savedBase);
        }
    }

    /**
     * インラインボックスの 1 断片に、{@code background-image}（画像・グラデーション）を描く。断片の矩形を箱の大きさとして
     * 背景のレイヤーを並べる（{@code box-decoration-break: clone} 相当。断片ごとに最初から並べ直す）。
     * 何が壊れていたか: インラインの箱は背景色の矩形と枠線しか出さず、{@code background-image} と {@code background-clip: text} が効かなかった。
     */
    private void drawFragmentImages(OpList elements, SceneLayer box, String id, float fx, float fy, float fw, float fh,
                                    ClipRect clip, Corners radii, BorderSpec border, ItemProps events, float fontHVal, float ox, float oy) {
        List<BoxDecorations.BackgroundLayer> layers = BoxDecorations.layers(box.style, devicePixelRatio);
        boolean any = false;
        for (BoxDecorations.BackgroundLayer l : layers) any |= l.url() != null || l.gradient() != null;
        if (!any) return;
        int frag = fragIds.getAndIncrement();
        bounds.with(box, fx, fy, fw, fh, true, () -> layerImages.drawImageLayers(elements, box, id, layers, "_f" + frag + "_bgl", frag, clip, radii, border, events, fontHVal, ox, oy));
    }

    /**
     * 輪郭線。枠線の外側に {@code outline-offset} だけ離して描き、レイアウトには影響しない。
     * 付録 E は輪郭線を最後の層に描いてもよいとしているが、箱自身と一緒に描くのも認めている（こちらを取る）。
     *
     * LIMITATION(制約): 輪郭線は角丸に沿わず、インラインボックスでは行ごとの断片に描かない。
     * README の "Not supported" に対応。
     */
    void drawOutline(OpList elements, SceneLayer box, String id, int color,
                             ItemProps events, RenderMeta meta, int transDur) {
        Style st = box.style.typed();
        BorderStyle lineStyle = st.visual.outlineStyle;
        if (lineStyle == BorderStyle.NONE || lineStyle == BorderStyle.HIDDEN) return;
        float w = st.visPx(st.visual.outlineWidth, box.w, rootW, rootH);
        if (w <= 0) return;
        float offset = st.visPx(st.visual.outlineOffset, box.w, rootW, rootH);
        int c = st.outlineColor(color);
        if (lineStyle == BorderStyle.AUTO) lineStyle = BorderStyle.SOLID;

        float ow = box.w + 2 * (offset + w), oh = box.h + 2 * (offset + w);
        if (ow <= 0 || oh <= 0) return;
        drawLines(elements, id, "_o_", bounds.px() - offset - w, bounds.py() - offset - w, ow, oh,
                new float[]{w, w, w, w}, new BorderStyle[]{lineStyle, lineStyle, lineStyle, lineStyle},
                new int[]{c, c, c, c}, 0, events, meta, transDur, false, box);
    }

    /** 段組の列の間の線（{@code column-rule}。M3c）。矩形はレイアウトが列の間の中央に置き（{@link SceneLayer#columnRules}）、色だけをここで読む。 */
    void drawColumnRules(OpList elements, SceneLayer box, String id, int color, ItemProps events, RenderMeta meta, int transDur) {
        float[] r = box.columnRules();
        if (r == null) return;
        Style st = box.style.typed();
        BorderStyle ls = st.rare.columnRuleStyle;
        int c = st.columnRuleColor(color);
        for (int i = 0; i + 3 < r.length; i += 4) {
            drawLines(elements, id, "_cr_", bounds.px() + r[i], bounds.py() + r[i + 1], r[i + 2], r[i + 3], new float[]{0, 0, 0, r[i + 2]},
                    new BorderStyle[]{ls, ls, ls, ls}, new int[]{c, c, c, c}, 0, events, meta, transDur, true, box);
        }
    }

    /** {@code ::first-line} の背景色（透明以外なら 1 行目の領域に矩形を敷く）。 */
    void drawFirstLineBackground(OpList elements, SceneLayer box, String id, int fallbackColor,
                                 ItemProps events, RenderMeta meta, int transDur) {
        float[] rect = box.firstLineBgRect;
        if (rect == null || rect[2] <= 0 || rect[3] <= 0) return;
        io.github.bulixengine.core.css.ComputedStyle fl = box.firstLine;
        if (fl == null) return;
        int bg = fl.typed().backgroundColor();
        if ((bg >>> 24) == 0) return;
        int part = fragIds.getAndIncrement();
        long key = PaintSupport.partKey(box, PaintParts.firstLineBackground(part));
        addElement(elements, ElementType.RECT, rect[0] + bounds.px(), rect[1] + bounds.py(), rect[2], rect[3],
                "", 0, bg, events, 0, 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE, meta, key);
    }

    /**
     * 外側の影（{@code inset} でないもの）。リストの先頭が最前面なので後ろから描き、箱の背景より下に置く。
     * 影の形は箱をオフセットだけずらして広がりだけ膨らませた角丸矩形。ぼかしの有無によらず 1 枚の板で、箱そのもの（枠線ボックス）を
     * 穴として抜く（§7.1.1: 外側の影は枠線ボックスの外だけに描く）。部品の id は {@code <id>_shadow_<番号>}。
     */
    void drawOuterShadows(OpList elements, SceneLayer box, String id, List<BoxDecorations.Shadow> shadows,
                                  Corners radii, ClipRect clip, float fontHVal, float ox, float oy) {
        if (shadows.isEmpty()) return;
        ItemProps events = ItemProps.parent(id);
        int n = 0;
        for (int i = shadows.size() - 1; i >= 0; i--) {
            BoxDecorations.Shadow s = shadows.get(i);
            if (s.inset()) continue;
            // ぼかしはシェーダーが辺からの距離で滑らかに減衰させる。板は影の形から「ぼかしが消える所まで」広げた矩形
            // （ぼかしが 0 なら影の形そのもの）で、形の角丸は広がりの分だけ変える（丸みの無い角は角のまま。§7.1.1）
            float reach = SHADOW_REACH * s.blur();
            float grow = s.spread() + reach;
            float w = box.w + 2 * grow, h = box.h + 2 * grow;
            if (w <= 0 || h <= 0) continue;
            Corners r = grow(radii, s.spread());
            ItemProps shadowEvents = events.copy();
            shadowEvents.shadowBlur(s.blur());
            // 影は箱の外だけに出す（背景が透明・半透明の箱の内側に透けないよう、箱の形を穴として抜く）
            shadowEvents.shadowShape(new ShadowShape(false, bounds.px(), bounds.py(), bounds.px() + box.w, bounds.py() + box.h,
                    radii.topLeft(), radii.topRight(), radii.bottomRight(), radii.bottomLeft(),
                    radii.topLeftV(), radii.topRightV(), radii.bottomRightV(), radii.bottomLeftV()));
            addElement(elements, ElementType.RECT,
                    bounds.px() + s.offsetX() - grow, bounds.py() + s.offsetY() - grow, w, h, "", 0, s.color(), shadowEvents,
                    r.topLeft(), 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE,
                    new RenderMeta(clip, r, null, fontHVal, ox, oy, false), PaintSupport.partKey(box, PaintParts.shadow(n)));
            n++;
        }
    }

    /**
     * 内側の影。背景（色と画像）の上、枠線の下にパディングボックスの内側へ描く。影の無い「穴」は
     * パディングボックスをオフセットだけずらして広がりだけ縮めた角丸矩形（角丸はパディングボックスの内側の角丸から広がりだけ縮める）で、
     * パディングボックスのうち穴の外を、穴の辺からの距離で減衰するガウス近似の 1 枚で塗る。パディングボックスの角丸で切る。
     * ぼかしが 0 でも同じ経路で、辺は 0.5px だけにじませてアンチエイリアスにする。
     */
    void drawInsetShadows(OpList elements, SceneLayer box, String id, List<BoxDecorations.Shadow> shadows,
                                  BorderSpec border, ClipRect clip, float fontHVal, float ox, float oy) {
        boolean hasInset = false;
        for (int i = 0, sn = shadows.size(); i < sn; i++) {
            if (shadows.get(i).inset()) { hasInset = true; break; }
        }
        if (!hasInset) return;
        BoxDecorations.Rect pad = bounds.area(box, LayerBoxes.Box.PADDING_BOX);
        if (pad.w() <= 0 || pad.h() <= 0) return;
        ClipRect padClip = intersectClip(elements, clip, pad, border.innerRadii(), PaintSupport.partKey(box, PaintKeys.PART_NODE));
        ItemProps events = ItemProps.parent(id);
        Corners inner = border.innerRadii() != null ? border.innerRadii() : Corners.ZERO;
        int n = 0;
        for (int i = shadows.size() - 1; i >= 0; i--) {
            BoxDecorations.Shadow s = shadows.get(i);
            if (!s.inset()) continue;
            float px0 = pad.x(), py0 = pad.y(), px1 = pad.x() + pad.w(), py1 = pad.y() + pad.h();
            float hx0 = Math.clamp(px0 + s.offsetX() + s.spread(), px0, px1), hx1 = Math.clamp(px1 + s.offsetX() - s.spread(), px0, px1);
            float hy0 = Math.clamp(py0 + s.offsetY() + s.spread(), py0, py1), hy1 = Math.clamp(py1 + s.offsetY() - s.spread(), py0, py1);
            if (hx1 <= hx0 || hy1 <= hy0) {
                hx0 = hx1 = px0;
                hy0 = hy1 = py0;
            }
            float limitX = (hx1 - hx0) / 2f, limitY = (hy1 - hy0) / 2f, limit = Math.min(limitX, limitY);
            ItemProps shadowEvents = events.copy();
            shadowEvents.shadowBlur(Math.max(s.blur(), 0.5f));
            if (inner.isElliptical()) {
                // 楕円の角は軸ごとに、広がりの分だけ縮める。どちらかが 0 になれば直角
                float[] ih = {inner.topLeft(), inner.topRight(), inner.bottomRight(), inner.bottomLeft()};
                float[] iv = {inner.topLeftV(), inner.topRightV(), inner.bottomRightV(), inner.bottomLeftV()};
                float[] hh = new float[4], hv = new float[4];
                for (int c = 0; c < 4; c++) {
                    hh[c] = Math.min(Math.max(0, ih[c] - s.spread()), limitX);
                    hv[c] = Math.min(Math.max(0, iv[c] - s.spread()), limitY);
                    if (hh[c] <= 0 || hv[c] <= 0) hh[c] = hv[c] = 0;
                }
                shadowEvents.shadowShape(new ShadowShape(true, hx0, hy0, hx1, hy1,
                        hh[0], hh[1], hh[2], hh[3], hv[0], hv[1], hv[2], hv[3]));
            } else {
                shadowEvents.shadowShape(new ShadowShape(true, hx0, hy0, hx1, hy1,
                        Math.min(Math.max(0, inner.topLeft() - s.spread()), limit), Math.min(Math.max(0, inner.topRight() - s.spread()), limit),
                        Math.min(Math.max(0, inner.bottomRight() - s.spread()), limit), Math.min(Math.max(0, inner.bottomLeft() - s.spread()), limit)));
            }
            addElement(elements, ElementType.RECT, px0, py0, px1 - px0, py1 - py0, "", 0,
                    s.color(), shadowEvents, 0, 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE,
                    new RenderMeta(padClip, null, null, fontHVal, ox, oy, false), PaintSupport.partKey(box, PaintParts.insetShadow(n)));
            n++;
        }
    }

    void drawDefaultBlockElement(OpList elements, SceneLayer box, String id, int color, int bgColor, int fallbackRadius,
                                         Corners radii, ClipRect normalizedClip, float fontHVal, float ox, float oy,
                                         ItemProps partsEvents, ItemProps passiveBorderEvents,
                                         BorderSpec border, RenderMeta baseMeta, float rOff,
                                         int transDur, AnimationSpec colorBgAnim, List<BoxDecorations.Shadow> shadows) {
        long bgKey = PaintSupport.partKey(box, PaintKeys.PART_BG);

        if (border.isCircle() && border.hasBorder()) {
            int thickness = border.maxThickness();
            String bData = thickness + ":" + border.bcTop() + "," + border.bcRight() + "," + border.bcBottom() + "," + border.bcLeft();
            CircleBorderSpec cbSpec = new CircleBorderSpec(thickness, border.bcTop(), border.bcRight(), border.bcBottom(), border.bcLeft());
            addElement(elements, ElementType.RECT, bounds.x(box), bounds.y(box), bounds.w(box), bounds.h(box), "", color, bgColor, partsEvents, fallbackRadius, 1f, 0, 0, 1f, 1f, 0, transDur, colorBgAnim, baseMeta, bgKey);
            drawBackgroundImages(elements, box, id, normalizedClip, radii, border, passiveBorderEvents, fontHVal, ox, oy);
            drawInsetShadows(elements, box, id, shadows, border, normalizedClip, fontHVal, ox, oy);
            long cbKey = PaintSupport.partKey(box, PaintKeys.PART_CIRCLE_BORDER);
            addElement(elements, ElementType.CIRCLE_BORDER, bounds.x(box), bounds.y(box), bounds.w(box), bounds.h(box), bData, 0, 0, passiveBorderEvents, 0, 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE,
                    new RenderMeta(normalizedClip, radii, cbSpec, fontHVal, ox, oy, false), cbKey);
        } else {
            // background-clip が border-box でなければ、色は箱の内側だけに塗る。_bg はヒットテストと
            // 状態の受け口なので箱いっぱいのまま残し、色だけを切った矩形に移す
            LayerBoxes.Box colorClip = BoxDecorations.colorClip(box.style);
            int bgFill = bgColor;
            if (bgColor != 0x00000000 && colorClip != LayerBoxes.Box.BORDER_BOX) {
                bgFill = 0x00000000;
                BoxDecorations.Rect area = bounds.area(box, colorClip);
                Corners areaRadii = colorClip == LayerBoxes.Box.PADDING_BOX ? border.innerRadii() : null;
                int bglCount = BoxDecorations.layersView(box.style, 1.0).size();
                long bglKey = PaintSupport.partKey(box, PaintParts.backgroundTile(bglCount, 0));
                elements.clipText = colorClip == LayerBoxes.Box.TEXT; // 文字の形で切る色（DrawOps#CLIP_TEXT。M9-3B ②）
                addElement(elements, ElementType.RECT,
                        area.x(), area.y(), area.w(), area.h(), "", 0, bgColor, passiveBorderEvents, 0, 1f, 0, 0, 1f, 1f, 0, transDur, AnimationSpec.NONE,
                        new RenderMeta(normalizedClip, areaRadii, null, fontHVal, ox, oy, false), bglKey);
                elements.clipText = false;
            }
            // 角丸の箱でも背景は枠線ボックスいっぱい（枠線の下まで）に塗り、枠線をその上に重ねる（付録 E）
            addElement(elements, ElementType.RECT, bounds.x(box), bounds.y(box), bounds.w(box), bounds.h(box), "", color, bgFill, partsEvents, fallbackRadius, 1f, 0, 0, 1f, 1f, 0, transDur, colorBgAnim, baseMeta, bgKey);
            drawBackgroundImages(elements, box, id, normalizedClip, radii, border, passiveBorderEvents, fontHVal, ox, oy);
            drawInsetShadows(elements, box, id, shadows, border, normalizedClip, fontHVal, ox, oy);
            // border-image（9-slice）が描ければ、枠線の通常の描画に代わる（枠線の太さは配置にそのまま効く）
            if (!layerImages.drawBorderImage(elements, box, id, normalizedClip, passiveBorderEvents, fontHVal, ox, oy)) {
                drawBorder(elements, id, box, rOff, passiveBorderEvents, border, baseMeta, transDur);
            }
        }
    }

    /**
     * 背景の画像レイヤー（{@code url()} とグラデーション）。リストの末尾がいちばん下なので後ろから描く。
     * 各レイヤーは {@code background-origin} の箱を基準にタイルを並べ、{@code background-clip} の箱で切る。
     *
     * 何が壊れていたか: 以前は背景を色 1 つと 2 色のグラデーション 1 つしか持てず、
     * {@code background-image: url()} は描かれず、{@code background-size / position / repeat / clip / origin} も
     * 読んでいなかった。
     *
     * グラデーションは {@link io.github.bulixengine.core.paint.model.Gradients#shaderGradient} が多段の 1 命令にし、タイルごとに 1 部品にする。
     * タイルと区間は描画領域の角丸のクリップで切るので、小さいタイルも角の丸みに沿う。
     *
     * LIMITATION(制約): {@code background-attachment} は常に scroll、インラインボックスの断片には画像を描かない。
     * README の "Not supported" に対応。
     */
    void drawBackgroundImages(OpList elements, SceneLayer box, String id, ClipRect clip, Corners radii,
                                      BorderSpec border, ItemProps events, float fontHVal, float ox, float oy) {
        if (canvasImageSource != null && box == bounds.placed()) {
            layerImages.drawCanvasLayers(elements, canvasImageSource, box, canvasArea, events); // 根の錨の子（根のグループの中）
            return;
        }
        if (canvasOwner) return;
        layerImages.drawImageLayers(elements, box, id, BoxDecorations.layersView(box.style, devicePixelRatio), "_bgl", -1, clip, radii, border, events, fontHVal, ox, oy);
    }

    /**
     * {@code mask-image} のレイヤー。背景の画像と同じ描き方（位置・大きさ・繰り返し・箱）で、部品の id は
     * {@code <id>_mask<番号>_<タイル>}。レイヤーの終わりに足し、描画側がマスク用の描画先に描く（{@link LayerSpec#maskFrom}）。
     * マスクの部品はヒットテストを素通りさせる（子孫のクリックを覆わない）。
     *
     * {@code mask-composite} が {@code add} でない層は、走査がマスクの層の中の層にまとめ、描画器が層の全体を演算で下の層の結果へ重ねる
     * （{@code LayerSpec#maskComposites}。M9-3B ②）。
     *
     * LIMITATION(制約): {@code mask-border} は読まない。{@code mask-type} は文書の中の {@code <mask>} の参照の層だけが読む
     * （{@link LayerImagePainter}。M9-3B ②）。
     */
    void drawMaskLayers(OpList elements, SceneLayer box, String id, ClipRect clip, Corners radii,
                                BorderSpec border, float fontHVal, float ox, float oy) {
        ItemProps events = ItemProps.parent(id);
        events.pointerEventsNone();
        layerImages.drawImageLayers(elements, box, id, BoxDecorations.maskLayersView(box.style, devicePixelRatio), "_mask", -1, clip, radii, border, events, fontHVal, ox, oy);
    }

    /** 角丸なら枠の領域だけを塗る 1 部品、そうでなければ辺ごとの帯。 */
    void drawBorder(OpList elements, String id, SceneLayer box, float rOff, ItemProps events,
                            BorderSpec border, RenderMeta meta, int transDur) {
        float[] at = scratchLegendAt;
        SceneLayer legend = box.def.role() == ElementRole.FIELDSET ? PaintSupport.renderedLegend(box, at) : null;
        if (legend != null && border.hasBorder()) {
            drawBorderAroundLegend(elements, id, box, legend, bounds.px() + at[0], bounds.py() + at[1], rOff, events, border, meta, transDur);
            return;
        }
        if (border.useRoundedBorder()) drawRoundedBorder(elements, id, box, events, border, meta, transDur);
        else if (border.hasBorder()) drawStraightBorders(elements, id, box, rOff, events, border, meta, transDur);
    }

    /**
     * legend の後ろを空けた fieldset の枠線。空ける矩形は、横が legend の border box、縦が枠線の上端から
     * legend の下マージンの端と枠線の下端の低い方まで（HTML §15.3.13）。描画は矩形の切り抜きを持たないので、
     * 空ける矩形の左・右・下の 3 つのクリップで同じ枠線を描く（クリップは重ならないので半透明の色も二重にならない）。
     */
    void drawBorderAroundLegend(OpList elements, String id, SceneLayer box, SceneLayer legend, float legendX, float legendY, float rOff,
                                        ItemProps events, BorderSpec b, RenderMeta meta, int transDur) {
        float left = legendX, right = legendX + legend.w;
        float bottom = Math.max(legendY + legend.h + legend.mB, bounds.y(box) + b.bwTop());
        float bx = bounds.x(box), by = bounds.y(box), bw = bounds.w(box), bh = bounds.h(box);
        float x0 = bx - 1, y0 = by - 1, x1 = bx + bw + 1, y1 = by + bh + 1;
        float[][] regions = {{x0, y0, left, y1}, {right, y0, x1, y1}, {left, bottom, right, y1}};
        float[] widths = {b.bwTop(), b.bwRight(), b.bwBottom(), b.bwLeft()};
        int[] colors = {b.bcTop(), b.bcRight(), b.bcBottom(), b.bcLeft()};
        for (int i = 0; i < regions.length; i++) {
            if (regions[i][2] <= regions[i][0] || regions[i][3] <= regions[i][1]) continue;
            ClipRect clip = PaintSupport.intersectClip(elements, meta.clipRect(), new BoxDecorations.Rect(regions[i][0], regions[i][1], // 連鎖に fieldset の空間の
                    regions[i][2] - regions[i][0], regions[i][3] - regions[i][1]), null, PaintSupport.partKey(box, PaintKeys.PART_NODE)); // 矩形を足す（連鎖の無い矩形はフレームに固定され、スクロールの節が動くと上の枠線が切れた。T2）
            if (b.useRoundedBorder()) {
                RoundedBorderSpec spec = new RoundedBorderSpec(widths[0], widths[1], widths[2], widths[3],
                        colors[0], colors[1], colors[2], colors[3], b.dashKind());
                RenderMeta ringMeta = new RenderMeta(clip, meta.borderRadii(), null,
                        meta.fontHeight(), 0f, 0f, meta.originX(), meta.originY(), false, spec);
                long ringKey = PaintSupport.partKey(box, PaintParts.legendRing(i));
                addElement(elements, ElementType.ROUNDED_BORDER, bx, by, bw, bh, "", 0, 0x00000000,
                        events, 0, 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE, ringMeta, ringKey);
            } else {
                RenderMeta clipped = new RenderMeta(clip, meta.borderRadii(), null,
                        meta.fontHeight(), meta.originX(), meta.originY(), false);
                drawLines(elements, id, "_b_", bx, by, bw, bh, widths, b.styles(), colors, rOff,
                        events, clipped, transDur, true, box);
            }
        }
    }

    /**
     * 角丸の枠線。枠の領域（外側の角丸矩形 − パディングボックス）だけを塗る部品 {@code <id>_b_round} を 1 つ出す。
     * 描画器は外の角丸矩形から内の角丸矩形を抜いた形の値（CPU は {@code Ring#border}）で描く。
     *
     * 何が壊れていたか: 以前は箱全体を枠の色で塗った下地（{@code _bbg}）に内側の背景を重ねていたので、
     * 背景が透明な角丸の箱（{@code background: transparent; border: 1px solid; border-radius: 4px}）は
     * 中身ごと枠の色で塗りつぶされ、半透明の背景は枠の色と混ざっていた。
     */
    void drawRoundedBorder(OpList elements, String id, SceneLayer box, ItemProps events,
                                   BorderSpec b, RenderMeta meta, int transDur) {
        long borderKey = PaintSupport.partKey(box, PaintKeys.PART_BORDER);
        RoundedBorderSpec spec = new RoundedBorderSpec(b.bwTop(), b.bwRight(), b.bwBottom(), b.bwLeft(),
                b.bcTop(), b.bcRight(), b.bcBottom(), b.bcLeft(), b.dashKind());
        RenderMeta ringMeta = new RenderMeta(meta.clipRect(), meta.borderRadii(), null,
                meta.fontHeight(), 0f, 0f, meta.originX(), meta.originY(), false, spec);
        addElement(elements, ElementType.ROUNDED_BORDER, bounds.x(box), bounds.y(box), bounds.w(box), bounds.h(box), "", 0, 0x00000000,
                events, 0, 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE, ringMeta, borderKey);
    }

    void drawStraightBorders(OpList elements, String id, SceneLayer box, float rOff, ItemProps partsEvents, BorderSpec b, RenderMeta meta, int transDur) {
        float[] widths = {b.bwTop(), b.bwRight(), b.bwBottom(), b.bwLeft()};
        int[] colors = {b.bcTop(), b.bcRight(), b.bcBottom(), b.bcLeft()};
        drawLines(elements, id, "_b_", bounds.x(box), bounds.y(box), bounds.w(box), bounds.h(box), widths, b.styles(), colors, rOff, partsEvents, meta, transDur, false, box);
    }

    /**
     * 矩形の内側に沿った 4 辺の線（枠線と輪郭線で共有）。辺ごとに線種で片に分ける（{@link BoxDecorations}）。
     * 上下の辺は幅いっぱい、左右の辺は高さいっぱいの帯で、角は重ねて塗る（従来どおり）。
     *
     * 片の id は {@code <id><prefix><辺>} と、2 つ目からは {@code _<番号>} を足したもの
     * （{@code PaintItem#baseId()} がどちらも持ち主の id に戻す）。
     */
    /** {@code numbered} なら片の id をすべて番号付きにする（1 つの箱が複数の矩形に線を描くインラインの断片）。 */
    void drawLines(OpList elements, String id, String prefix, float x, float y, float w, float h,
                           float[] widths, BorderStyle[] styles, int[] colors, float rOff,
                           ItemProps events, RenderMeta meta, int transDur, boolean numbered, SceneLayer box) {
        float[][] bands = {
                {x + rOff, y, w - rOff * 2, widths[0]},
                {x + w - widths[1], y + rOff, widths[1], h - rOff * 2},
                {x + rOff, y + h - widths[2], w - rOff * 2, widths[2]},
                {x, y + rOff, widths[3], h - rOff * 2},
        };
        BoxDecorations.Side[] sides = BoxDecorations.Side.values();
        // 帯の両端に接する辺（上下は左右、左右は上下）
        float[][] insets = {{widths[3], widths[1]}, {widths[0], widths[2]}, {widths[3], widths[1]}, {widths[0], widths[2]}};
        for (int i = 0; i < 4; i++) {
            if (widths[i] <= 0) continue;
            float[] band = bands[i];
            List<BoxDecorations.Segment> segments = BoxDecorations.sideSegments(styles[i], sides[i],
                    band[0], band[1], band[2], band[3], insets[i][0], insets[i][1]);
            for (int k = 0; k < segments.size(); k++) {
                BoxDecorations.Segment seg = segments.get(k);
                int radius = seg.round() ? Math.round(Math.min(seg.w(), seg.h()) / 2f) : 0;
                Corners corners = radius > 0 ? new Corners(radius, radius, radius, radius) : null;
                RenderMeta segMeta = new RenderMeta(meta.clipRect(), corners, null,
                        meta.fontHeight(), meta.originX(), meta.originY(), false);
                long lineKey;
                if (numbered) {
                    int fid = fragIds.getAndIncrement();
                    lineKey = PaintSupport.partKey(box, PaintParts.fragmentSide(i, fid));
                } else {
                    lineKey = PaintSupport.partKey(box, "_o_".equals(prefix) ? PaintParts.outlineSide(i, k) : PaintParts.borderSide(i, k));
                }
                addElement(elements, ElementType.RECT, seg.x(), seg.y(), seg.w(), seg.h(),
                        "", 0, BoxDecorations.shade(colors[i], seg.shade()), events, radius, 1f, 0, 0, 1f, 1f, 0, 0,
                        AnimationSpec.NONE, segMeta, lineKey);
            }
        }
    }

    static final class BorderSpec {
        private boolean hasBorder, isCircle, useRoundedBorder;
        private float bwTop, bwRight, bwBottom, bwLeft;
        private int bcTop, bcRight, bcBottom, bcLeft;
        private BorderStyle[] styles;
        private Corners innerRadii;
        private int dashKind;

        BorderSpec set(boolean hasBorder, boolean isCircle, boolean useRoundedBorder,
                       float bwTop, float bwRight, float bwBottom, float bwLeft,
                       int bcTop, int bcRight, int bcBottom, int bcLeft,
                       BorderStyle[] styles, Corners innerRadii, int dashKind) {
            this.hasBorder = hasBorder;
            this.isCircle = isCircle;
            this.useRoundedBorder = useRoundedBorder;
            this.bwTop = bwTop;
            this.bwRight = bwRight;
            this.bwBottom = bwBottom;
            this.bwLeft = bwLeft;
            this.bcTop = bcTop;
            this.bcRight = bcRight;
            this.bcBottom = bcBottom;
            this.bcLeft = bcLeft;
            this.styles = styles;
            this.innerRadii = innerRadii;
            this.dashKind = dashKind;
            return this;
        }

        boolean hasBorder() { return hasBorder; }
        boolean isCircle() { return isCircle; }
        boolean useRoundedBorder() { return useRoundedBorder; }
        float bwTop() { return bwTop; }
        float bwRight() { return bwRight; }
        float bwBottom() { return bwBottom; }
        float bwLeft() { return bwLeft; }
        int bcTop() { return bcTop; }
        int bcRight() { return bcRight; }
        int bcBottom() { return bcBottom; }
        int bcLeft() { return bcLeft; }
        BorderStyle[] styles() { return styles; }
        Corners innerRadii() { return innerRadii; }
        int dashKind() { return dashKind; }

        int maxThickness() {
            return Math.round(Math.max(Math.max(bwTop, bwRight), Math.max(bwBottom, bwLeft)));
        }
    }
}
