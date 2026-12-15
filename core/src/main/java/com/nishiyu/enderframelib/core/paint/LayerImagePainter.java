package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.paint.scene.SceneLayer;
import com.nishiyu.enderframelib.core.css.model.AnimationSpec;
import com.nishiyu.enderframelib.core.css.LayerBoxes;
import com.nishiyu.enderframelib.core.box.LayerImageSizes;
import com.nishiyu.enderframelib.core.paint.model.ClipRect;
import com.nishiyu.enderframelib.core.paint.model.Corners;
import com.nishiyu.enderframelib.core.paint.model.ElementType;
import com.nishiyu.enderframelib.core.paint.model.ImageFitMode;
import com.nishiyu.enderframelib.core.raster.svg.SvgImage;
import com.nishiyu.enderframelib.core.paint.BoxDecorationPainter.BorderSpec;
import java.util.List;
import com.nishiyu.enderframelib.core.paint.model.ShaderGradient;
import com.nishiyu.enderframelib.core.paint.model.*;
import static com.nishiyu.enderframelib.core.paint.PaintSupport.addElement;
import static com.nishiyu.enderframelib.core.paint.PaintSupport.intersectClip;

/**
 * 背景・マスクの画像の層（{@code url()} とグラデーション）と枠の画像（{@code border-image}）を描画項目にする（M9-3B で
 * {@link BoxDecorationPainter} から切り出した）。敷き詰めは隙間なく並ぶ軸を格子に並べた 1 項目（{@link ImageRepeat}）にまとめ、
 * 1 層の項目は {@link BoxDecorations#MAX_TILES} まで。描く場所は持ち主の {@link PaintBounds} を読む。
 */
final class LayerImagePainter {
    private final BoxDecorationPainter owner;
    private final PaintBounds bounds;
    private final ItemProps scratchGradientEvents = new ItemProps();
    /** 画像を格子に並べた塊の付帯情報（{@link ImageRepeat} を足した写し。M9-3B）。 */
    private final ItemProps scratchImageEvents = new ItemProps();
    /** 並べた画像の 1 辺の画素の上限（塊 1 つの面を {@code 512 × 512} 画素までにする）。 */
    private static final int REPEAT_SIDE = 512;

    LayerImagePainter(BoxDecorationPainter owner) {
        this.owner = owner;
        this.bounds = owner.bounds;
    }

    private static RenderMeta layerMeta(ClipRect clip, Corners radii, float fontHVal, float ox, float oy) {
        return new RenderMeta(clip, radii, null, fontHVal, 0f, 0f, ox, oy, 1, false, null);
    }

    /**
     * 背景・マスクの層の画像の固有の画素数: 箱を作るときにビューの画像の読み方から写した値（{@link LayerImageSizes}。M9-3B）。箱に無ければ
     * ホストの解決（MOD の画像の登録簿。箱を作った後に登録された画像）。分からなければ null（配置領域の大きさで描く）。
     */
    private static int[] imageSize(SceneLayer box, String url) {
        LayerImageSizes sizes = box.box != null ? box.box.extras.images() : null;
        int[] px = sizes != null ? sizes.of(url) : null;
        return px != null ? px : PaintServices.intrinsicSize(url);
    }

    /** {@code currentColor} になる色（要素の {@code color}）。 */
    private static int currentColor(SceneLayer box) {
        return box.style.typed().inheritedPaint.color;
    }

    void drawImageLayers(OpList elements, SceneLayer box, String id, List<BoxDecorations.BackgroundLayer> layers,
                                 String idInfix, int frag, ClipRect clip, Corners radii, BorderSpec border, ItemProps events,
                         float fontHVal, float ox, float oy) {
        int rootW = owner.rootW(), rootH = owner.rootH();
        float devicePixelRatio = owner.devicePixelRatio();
        for (int i = layers.size() - 1; i >= 0; i--) {
            BoxDecorations.BackgroundLayer layer = layers.get(i);
            String url = layer.url();
            Gradients.Gradient gradient = layer.isGradient() ? Gradients.parse(com.nishiyu.enderframelib.core.css.ColorParser.withCurrentColor(layer.image(), currentColor(box))) : null;
            if (url == null && gradient == null) continue;

            int[] intrinsic = imageSize(box, url);
            if (intrinsic != null && layer.density() != 1.0) {
                // image-set() の解像度（2x なら画像の画素数の半分が CSS px の大きさ）
                intrinsic = new int[]{(int) Math.max(1, Math.round(intrinsic[0] / layer.density())),
                        (int) Math.max(1, Math.round(intrinsic[1] / layer.density()))};
            }
            SvgImage svgLayer = url != null && SvgImage.looksLikeSvg(url) ? PaintServices.svg(url) : null;
            if (svgLayer != null && intrinsic == null) {
                intrinsic = new int[]{(int) Math.max(1, Math.round(svgLayer.width() / layer.density())),
                        (int) Math.max(1, Math.round(svgLayer.height() / layer.density()))};
            }
            BoxDecorations.Rect paint = bounds.area(box, layer.clip());
            Corners paintRadii = layer.clip() == LayerBoxes.Box.BORDER_BOX || layer.clip() == LayerBoxes.Box.TEXT ? radii : border.innerRadii();
            RenderMeta imageMeta = null;
            RenderMeta exactMeta = null;

            BoxDecorations.Grid grid = BoxDecorations.tiles(layer, bounds.area(box, layer.origin()), paint,
                    intrinsic, rootW, rootH, box.style.fontSizePx(), box.style.rootFontSizePx());
            if (grid == null) continue;
            int part = 0;
            boolean maskLayers = "_mask".equals(idInfix);
            float offX = -elements.originX;
            float offY = -elements.originY;
            boolean localGradient = offX != 0f || offY != 0f;
            if (url != null) {
                // 画像は隙間なく並ぶ軸を数枚ずつ 1 項目にまとめる（並べた画素は描画器が元の画素ごとに 1 度だけ作る）
                boolean svg = SvgImage.looksLikeSvg(url);
                int[] px = svg ? null : imageSize(box, url);
                int kx = px == null || !grid.contiguousX() ? 1 : Math.clamp(REPEAT_SIDE / Math.max(1, px[0]), 1, grid.nx());
                int ky = px == null || !grid.contiguousY() ? 1 : Math.clamp(REPEAT_SIDE / Math.max(1, px[1]), 1, grid.ny());
                for (int by = 0; by < grid.ny() && part < BoxDecorations.MAX_TILES; by += ky) {
                    int cy = Math.min(ky, grid.ny() - by);
                    for (int bx = 0; bx < grid.nx() && part < BoxDecorations.MAX_TILES; bx += kx) {
                        int cx = Math.min(kx, grid.nx() - bx);
                        BoxDecorations.Rect first = grid.tile(bx, by);
                        float tw = cx == 1 ? grid.w() : (bx + cx - 1) * grid.stepX() + grid.w() - bx * grid.stepX();
                        float th = cy == 1 ? grid.h() : (by + cy - 1) * grid.stepY() + grid.h() - by * grid.stepY();
                        BoxDecorations.Rect t = new BoxDecorations.Rect(first.x(), first.y(), tw, th);
                        if (!(t.x() < paint.maxX() && t.maxX() > paint.x() && t.y() < paint.maxY() && t.maxY() > paint.y())) continue;
                        String tileSrc = url;
                        if (svg) {
                            // SVG はタイルの大きさで描く（拡大しても滲まない）。届くまでは描かない
                            tileSrc = svgLayer == null ? "" : RasterPainting.svgSrc(svgLayer.snapshot(), t.w(), t.h(), ImageFitMode.FILL, t.w(), t.h(), currentColor(box), devicePixelRatio);
                        }
                        if (imageMeta == null) {
                            ClipRect layerClip = intersectClip(elements, clip, paint, paintRadii, id);
                            imageMeta = new RenderMeta(layerClip, null, null, fontHVal, 0f, 0f, ox, oy, 1, false, null);
                        }
                        long bglPartKey = PaintSupport.partKey(box, frag >= 0 ? PaintParts.fragmentTile(frag, i, part)
                                : maskLayers ? PaintParts.maskTile(i, part) : PaintParts.backgroundTile(i, part));
                        part++;
                        ItemProps tileEvents = events;
                        if (cx > 1 || cy > 1) {
                            scratchImageEvents.copyFrom(events);
                            tileEvents = scratchImageEvents.imageRepeat(new ImageRepeat(cx, cy));
                        }
                        addElement(elements, ElementType.IMAGE, ImageFitMode.FILL, t.x(), t.y(), t.w(), t.h(), tileSrc,
                                0, 0, tileEvents, 0, 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE, imageMeta, bglPartKey);
                    }
                }
                continue;
            }
            int gradientTiles = 0;
            for (int ty = 0; ty < grid.ny() && gradientTiles < BoxDecorations.MAX_TILES; ty++) {
              for (int tx = 0; tx < grid.nx() && gradientTiles < BoxDecorations.MAX_TILES; tx++) {
                BoxDecorations.Rect t = grid.tile(tx, ty);
                if (!(t.x() < paint.maxX() && t.maxX() > paint.x() && t.y() < paint.maxY() && t.maxY() > paint.y())) continue;
                gradientTiles++;
                // グラデーションはシェーダーが画素ごとに計算して描く（帯・格子の継ぎ目や段が出ない）。
                // 停止点の多いものは区間ごとに同じ矩形へ重ねる（各区間は自分の範囲の外を捨てる）
                List<ShaderGradient> shaderGradients = Gradients.shaderGradients(gradient, t, offX, offY, rootW, rootH,
                        box.style.fontSizePx(), box.style.rootFontSizePx());
                float gx0 = Math.max(t.x(), paint.x()), gy0 = Math.max(t.y(), paint.y());
                float gx1 = Math.min(t.x() + t.w(), paint.x() + paint.w()), gy1 = Math.min(t.y() + t.h(), paint.y() + paint.h());
                if (gx1 <= gx0 || gy1 <= gy0) continue;
                boolean coversPaint = Math.abs(gx0 - paint.x()) < 0.01f && Math.abs(gy0 - paint.y()) < 0.01f
                        && Math.abs(gx1 - (paint.x() + paint.w())) < 0.01f && Math.abs(gy1 - (paint.y() + paint.h())) < 0.01f;
                // 塗る範囲 = 描画領域のとき（ふつうの背景）、角丸の形は描画領域そのもので、祖先のクリップは別に渡す。
                // 合成した 1 つの角丸矩形（layerClip）は、祖先の縁が円や角丸の箱を切ると、切り口の角に半径を当てて形を歪め、
                // 祖先が動くと矩形ごと動いてしまう。形（角丸）と切り取り（祖先）を分ければどちらも正確に描ける
                scratchGradientEvents.copyFrom(events);
                for (int si = 0, sn = shaderGradients.size(); si < sn; si++) {
                    ShaderGradient segment = shaderGradients.get(si);
                    scratchGradientEvents.shaderGradient(segment, localGradient);
                    long bglPartKey = PaintSupport.partKey(box, frag >= 0 ? PaintParts.fragmentTile(frag, i, part)
                            : maskLayers ? PaintParts.maskTile(i, part) : PaintParts.backgroundTile(i, part));
                    part++;
                    RenderMeta gradientMeta;
                    if (coversPaint) {
                        gradientMeta = layerMeta(clip, paintRadii, fontHVal, ox, oy);
                    } else {
                        if (imageMeta == null) imageMeta = layerMeta(intersectClip(elements, clip, paint, paintRadii, id), null, fontHVal, ox, oy);
                        gradientMeta = imageMeta;
                    }
                    addElement(elements, ElementType.RECT, gx0, gy0, gx1 - gx0, gy1 - gy0, "",
                            0, 0, scratchGradientEvents, 0, 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE, gradientMeta, bglPartKey);
                }
              }
            }
        }
    }

    /**
     * {@code border-image-source}（{@code url()}）があれば、9 つ以内の画像の項目（{@link BorderImage} の区画）として出す。
     * 画像の大きさが分からない（読み込み前・SVG・失敗）ときは何もせず false（通常の枠線を描く）。
     * 項目は {@code crop:} の src で元の画像の一部を指すので、どのバックエンドも画像の項目としてそのまま描ける。
     * {@code border-radius} は枠画像を切らない（仕様どおり）。
     */
    boolean drawBorderImage(OpList elements, SceneLayer box, String id, ClipRect clip, ItemProps events,
                                    float fontHVal, float ox, float oy) {
        String url = BorderImage.sourceUrl(box.style);
        if (url == null || url.isEmpty() || SvgImage.looksLikeSvg(url)) return false;
        int[] size = PaintServices.imagePixelSize(url);
        if (size == null || size[0] <= 0 || size[1] <= 0) return false;
        List<BorderImage.Cell> cells = BorderImage.cells(box.style, size[0], size[1], bounds.x(box), bounds.y(box), bounds.w(box), bounds.h(box),
                new float[]{bounds.bT(box), bounds.bR(box), bounds.bB(box), bounds.bL(box)});
        if (cells.isEmpty()) return false;
        RenderMeta meta = new RenderMeta(clip, null, null, fontHVal, ox, oy, 1, false);
        int part = 0;
        for (BorderImage.Cell c : cells) {
            long biKey = PaintSupport.partKey(box, PaintParts.borderImage(part++));
            ItemProps cellEvents = events;
            if (c.nx() > 1 || c.ny() > 1) {
                scratchImageEvents.copyFrom(events);
                cellEvents = scratchImageEvents.imageRepeat(new ImageRepeat(c.nx(), c.ny()));
            }
            RenderMeta cellMeta = c.clip() == null ? meta
                    : new RenderMeta(intersectClip(elements, clip, c.clip(), null, id), null, null, fontHVal, ox, oy, 1, false);
            addElement(elements, ElementType.IMAGE, ImageFitMode.FILL, c.dx(), c.dy(), c.dw(), c.dh(),
                    com.nishiyu.enderframelib.core.paint.CropSrc.of(c.sx(), c.sy(), c.sw(), c.sh(), url),
                    0, 0, cellEvents, 0, 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE, cellMeta, biKey);
        }
        return true;
    }
}
