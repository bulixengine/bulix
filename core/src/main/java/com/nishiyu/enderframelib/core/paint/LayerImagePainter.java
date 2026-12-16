package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.paint.scene.SceneLayer;
import com.nishiyu.enderframelib.core.css.model.AnimationSpec;
import com.nishiyu.enderframelib.core.css.LayerBoxes;
import com.nishiyu.enderframelib.core.box.LayerImages;
import com.nishiyu.enderframelib.core.box.NaturalSize;
import com.nishiyu.enderframelib.core.box.ReplacedInput;
import com.nishiyu.enderframelib.core.paint.resource.ImageProvider;
import com.nishiyu.enderframelib.core.raster.ExifOrientation;
import com.nishiyu.enderframelib.core.paint.model.ClipRect;
import com.nishiyu.enderframelib.core.paint.model.Corners;
import com.nishiyu.enderframelib.core.paint.model.ElementType;
import com.nishiyu.enderframelib.core.paint.model.ImageFitMode;
import com.nishiyu.enderframelib.core.raster.svg.SvgImage;
import com.nishiyu.enderframelib.core.raster.svg.SvgReference;
import com.nishiyu.enderframelib.core.css.MaskModes;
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
        return new RenderMeta(clip, radii, null, fontHVal, 0f, 0f, ox, oy, false, null);
    }

    /**
     * 背景・マスクの層の画像の固有の大きさ: 箱を作るときにビューの画像の読み方から写した値（{@link LayerImages}。M9-3B）。箱に無ければ
     * ホストの解決（MOD の画像の登録簿。箱を作った後に登録された画像）。分からなければ null（配置領域の大きさで描く）。
     */
    private static NaturalSize imageSize(SceneLayer box, String url) {
        LayerImages sizes = images(box);
        boolean fromImage = ReplacedInput.fromImage(box.style.typed());
        NaturalSize n = sizes != null ? sizes.of(url, fromImage) : null;
        if (n != null) return n;
        int[] px = turned(PaintServices.intrinsicSize(url), fromImage);
        return px != null && px.length >= 2 && px[0] > 0 && px[1] > 0 ? NaturalSize.ofPixels(px[0], px[1]) : null;
    }

    /**
     * 画素数の答え {@code px}（{@code [w, h]} か {@code [w, h, EXIF の向き]}）を、{@code fromImage}（{@code image-orientation: from-image}）なら
     * ファイルの向きで幅と高さを入れ替えた {@code [w, h]} にする（M9-3B ②）。
     */
    private static int[] turned(int[] px, boolean fromImage) {
        if (px == null || !fromImage || !ExifOrientation.swapsAxes(ImageProvider.orientationOf(px))) return px;
        return new int[]{px[1], px[0]};
    }

    private static LayerImages images(SceneLayer box) {
        return box.box != null ? box.box.extras.images() : null;
    }

    /** {@code currentColor} になる色（要素の {@code color}）。 */
    private static int currentColor(SceneLayer box) {
        return box.style.typed().inheritedPaint.color;
    }

    void drawImageLayers(OpList elements, SceneLayer box, String id, List<BoxDecorations.BackgroundLayer> layers,
                                 String idInfix, int frag, ClipRect clip, Corners radii, BorderSpec border, ItemProps events,
                         float fontHVal, float ox, float oy) {
        drawLayers(elements, box, box, null, id, layers, idInfix, frag, clip, radii, border, events, fontHVal, ox, oy);
    }

    /**
     * キャンバスの背景の画像（CSS Backgrounds 3 §2.11.1。M9-3B ②）: 背景を譲った要素 {@code source} の背景の層を、根の要素 {@code root}（置いた層）の
     * 箱で大きさと位置を決め、描く範囲をキャンバスの全面 {@code canvas} にして描く（{@code background-clip} は読まない。文字で切る層も切らない）。
     * 項目の鍵は {@code source} の背景の層のもの（{@code source} の箱は自分の背景の画像を描かない。{@code BoxDecorationPainter#canvasOwner}）。
     * {@code events} は項目の付帯情報（親の錨。null なら何も持たず、キャンバスの色と同じく根の下に置く）。
     */
    void drawCanvasLayers(OpList elements, SceneLayer source, SceneLayer root, BoxDecorations.Rect canvas, ItemProps events) {
        drawLayers(elements, source, root, canvas, source.key(), BoxDecorations.layersView(source.style, owner.devicePixelRatio()), "_bgl", -1,
                null, null, null, events != null ? events : canvasEvents, Math.max(1f, source.style.fontSizePx()), 0.5f, 0.5f);
    }

    /** キャンバスの画像の項目の付帯情報（当たり判定はシーンの層が答えるので、何も持たない）。 */
    private final ItemProps canvasEvents = new ItemProps();

    /**
     * @param areaBox   大きさと位置の基準の箱（{@code background-origin} の箱を取る。ふつうは {@code box}）
     * @param paintArea 描く範囲（null なら {@code box} の {@code background-clip} の箱）
     */
    private void drawLayers(OpList elements, SceneLayer box, SceneLayer areaBox, BoxDecorations.Rect paintArea, String id,
                            List<BoxDecorations.BackgroundLayer> layers, String idInfix, int frag, ClipRect clip, Corners radii,
                            BorderSpec border, ItemProps events, float fontHVal, float ox, float oy) {
        int rootW = owner.rootW(), rootH = owner.rootH();
        float devicePixelRatio = owner.devicePixelRatio();
        boolean maskLayers = "_mask".equals(idInfix);
        boolean savedClipText = elements.clipText;
        try {
            for (int i = layers.size() - 1; i >= 0; i--) {
                BoxDecorations.BackgroundLayer layer = layers.get(i);
                // background-clip: text の層の項目は、走査器が文字の形で切る層にまとめる（M9-3B ②。DrawOps#CLIP_TEXT）
                elements.clipText = !maskLayers && paintArea == null && layer.clip() == LayerBoxes.Box.TEXT;
                String url = layer.url();
                com.nishiyu.enderframelib.core.css.CssGradient.Gradient gradient = layer.gradient();
                if (url == null && gradient == null) continue;
                if (LayerImages.fragment(url) != null) { // 文書の中の <mask>（背景の層の #id は画像でないので描かない）
                    if (maskLayers) drawMaskReference(elements, box, url, i, clip, events, fontHVal, ox, oy);
                    continue;
                }

                // SVG の文書は箱の組み立てがビューの画像の読み方から引いて写したもの（大きさも文書から。M9-3B ②）
                LayerImages known = url != null && SvgImage.looksLikeSvg(url) ? images(box) : null;
                SvgImage svgLayer = known != null ? known.svg(url) : null;
                NaturalSize intrinsic = url == null ? null : imageSize(box, url);
                // image-set() の解像度（2x なら画像の画素数の半分が CSS px の大きさ）
                if (intrinsic != null) intrinsic = intrinsic.per(layer.density());
                BoxDecorations.Rect paint = paintArea != null ? paintArea : bounds.area(box, layer.clip());
                Corners paintRadii = paintArea != null ? null
                        : layer.clip() == LayerBoxes.Box.BORDER_BOX || layer.clip() == LayerBoxes.Box.TEXT ? radii : border.innerRadii();
                RenderMeta imageMeta = null;
                RenderMeta exactMeta = null;

                BoxDecorations.Grid grid = BoxDecorations.tiles(layer, bounds.area(areaBox, layer.origin()), paint,
                        intrinsic, rootW, rootH, box.style.fontSizePx(), box.style.rootFontSizePx());
                if (grid == null) continue;
                int part = 0;
                float offX = -elements.originX;
                float offY = -elements.originY;
                boolean localGradient = offX != 0f || offY != 0f;
                if (url != null) {
                    // 画像は隙間なく並ぶ軸を数枚ずつ 1 項目にまとめる（並べた画素は描画器が元の画素ごとに 1 度だけ作る）
                    boolean svg = SvgImage.looksLikeSvg(url);
                    NaturalSize px = svg ? null : imageSize(box, url);
                    int kx = px == null || !px.hasWidth() || !grid.contiguousX() ? 1 : Math.clamp(REPEAT_SIDE / Math.max(1, (int) px.width()), 1, grid.nx());
                    int ky = px == null || !px.hasHeight() || !grid.contiguousY() ? 1 : Math.clamp(REPEAT_SIDE / Math.max(1, (int) px.height()), 1, grid.ny());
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
                            RasterImage raster = null;
                            if (svg) {
                                // SVG はタイルの大きさで描いた画素を項目が持つ（拡大しても滲まない）。届くまでは描かない
                                tileSrc = "";
                                raster = svgLayer == null ? null : RasterPainting.svgImage(svgLayer.snapshot(), t.w(), t.h(), ImageFitMode.FILL, t.w(), t.h(),
                                        currentColor(box), devicePixelRatio);
                            }
                            if (imageMeta == null) {
                                ClipRect layerClip = intersectClip(elements, clip, paint, paintRadii, id);
                                imageMeta = new RenderMeta(layerClip, null, null, fontHVal, 0f, 0f, ox, oy, false, null);
                            }
                            long bglPartKey = PaintSupport.partKey(box, frag >= 0 ? PaintParts.fragmentTile(frag, i, part)
                                    : maskLayers ? PaintParts.maskTile(i, part) : PaintParts.backgroundTile(i, part));
                            part++;
                            ItemProps tileEvents = events;
                            // image-orientation: none のラスタの画像は保存の向きのまま敷く（既定は描画器が EXIF の向きに直す。M9-3B ②）
                            boolean stored = !svg && !ReplacedInput.fromImage(box.style.typed());
                            if (cx > 1 || cy > 1 || raster != null || stored) {
                                scratchImageEvents.copyFrom(events);
                                tileEvents = scratchImageEvents.content(stored ? StoredOrientation.INSTANCE : raster);
                                if (cx > 1 || cy > 1) tileEvents.imageRepeat(new ImageRepeat(cx, cy));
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
                    // グラデーションはシェーダーが画素ごとに計算して描く 1 つの多段の命令（帯・格子の継ぎ目や段が出ない。M9-3B ②）
                    ShaderGradient shader = Gradients.shaderGradient(gradient, t, currentColor(box), offX, offY, rootW, rootH,
                            box.style.fontSizePx(), box.style.rootFontSizePx());
                    if (shader == null) continue;
                    float gx0 = Math.max(t.x(), paint.x()), gy0 = Math.max(t.y(), paint.y());
                    float gx1 = Math.min(t.x() + t.w(), paint.x() + paint.w()), gy1 = Math.min(t.y() + t.h(), paint.y() + paint.h());
                    if (gx1 <= gx0 || gy1 <= gy0) continue;
                    boolean coversPaint = Math.abs(gx0 - paint.x()) < 0.01f && Math.abs(gy0 - paint.y()) < 0.01f
                            && Math.abs(gx1 - (paint.x() + paint.w())) < 0.01f && Math.abs(gy1 - (paint.y() + paint.h())) < 0.01f;
                    // 塗る範囲 = 描画領域のとき（ふつうの背景）、角丸の形は描画領域そのもので、祖先のクリップは別に渡す。
                    // 合成した 1 つの角丸矩形（layerClip）は、祖先の縁が円や角丸の箱を切ると、切り口の角に半径を当てて形を歪め、
                    // 祖先が動くと矩形ごと動いてしまう。形（角丸）と切り取り（祖先）を分ければどちらも正確に描ける
                    scratchGradientEvents.copyFrom(events);
                    scratchGradientEvents.shaderGradient(shader, localGradient);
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
        } finally {
            elements.clipText = savedClipText;
        }
    }

    /**
     * {@code mask-image: url(#id)} の層（CSS Masking 1 §7.1。M9-3B ②）: 文書の中の {@code <mask>} の中身を、{@code <mask>} の領域（{@code x}・
     * {@code y}・{@code width}・{@code height} と {@code maskUnits}。枠の箱が基準）に描いた 1 項目。{@code mask-position}・{@code mask-size}・
     * {@code mask-repeat}・{@code mask-origin}・{@code mask-clip} は使わない（領域は枠の箱の外の影にも掛かる）。{@code <mask>} でない・無い要素を
     * 指す層は何も描かない（何も通さない層）。値は {@code mask-mode}（{@code match-source} なら {@code mask-type}。既定は明るさ）で
     * 不透明度に焼いた白の画素なので、描画先の明るさの切り方に依らず同じ値になる。領域がビューポートより遠くまで広いときは、枠の箱をビュー
     * ポートの分だけ広げた範囲で切る（画素数を抑える）。
     */
    private void drawMaskReference(OpList elements, SceneLayer box, String url, int layer, ClipRect clip, ItemProps events,
                                   float fontHVal, float ox, float oy) {
        LayerImages known = images(box);
        SvgReference ref = known != null ? known.reference(url) : null;
        if (ref == null || !ref.isMask()) return;
        float bx = bounds.x(box), by = bounds.y(box), bw = bounds.w(box), bh = bounds.h(box);
        float[] region = ref.maskRegion(bw, bh);
        if (region == null) return;
        int rootW = owner.rootW(), rootH = owner.rootH();
        float x0 = Math.max(region[0], -rootW), y0 = Math.max(region[1], -rootH);
        float x1 = Math.min(region[0] + region[2], bw + rootW), y1 = Math.min(region[1] + region[3], bh + rootH);
        if (x1 <= x0 || y1 <= y0) return;
        float[] seen = {x0, y0, x1 - x0, y1 - y0};
        MaskModes.Mode mode = MaskModes.at(box.style.typed().visual.maskMode, layer);
        boolean luminance = mode == MaskModes.Mode.LUMINANCE || (mode == MaskModes.Mode.MATCH_SOURCE && ref.luminanceType());
        RasterImage raster = RasterPainting.maskImage(ref, seen, bw, bh, luminance, currentColor(box), owner.devicePixelRatio());
        if (raster == null) return;
        scratchImageEvents.copyFrom(events);
        ItemProps itemEvents = scratchImageEvents.content(raster);
        RenderMeta meta = new RenderMeta(clip, null, null, fontHVal, 0f, 0f, ox, oy, false, null);
        addElement(elements, ElementType.IMAGE, ImageFitMode.FILL, bx + seen[0], by + seen[1], seen[2], seen[3], "",
                0, 0, itemEvents, 0, 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE, meta, PaintSupport.partKey(box, PaintParts.maskTile(layer, 0)));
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
        // 切り出しの範囲は from-image ならファイルの向き（EXIF）に直した画像の画素（CSS Images 3 §5.4。M9-3B ②）
        boolean fromImage = ReplacedInput.fromImage(box.style.typed());
        int[] size = turned(PaintServices.imagePixelSize(url), fromImage);
        if (size == null || size[0] <= 0 || size[1] <= 0) return false;
        List<BorderImage.Cell> cells = BorderImage.cells(box.style, size[0], size[1], bounds.x(box), bounds.y(box), bounds.w(box), bounds.h(box),
                new float[]{bounds.bT(box), bounds.bR(box), bounds.bB(box), bounds.bL(box)}, owner.rootW(), owner.rootH());
        if (cells.isEmpty()) return false;
        RenderMeta meta = new RenderMeta(clip, null, null, fontHVal, ox, oy, false);
        int part = 0;
        for (BorderImage.Cell c : cells) {
            long biKey = PaintSupport.partKey(box, PaintParts.borderImage(part++));
            scratchImageEvents.copyFrom(events);
            ItemProps cellEvents = scratchImageEvents.content(new ImageCrop(c.sx(), c.sy(), c.sw(), c.sh(), !fromImage));
            if (c.nx() > 1 || c.ny() > 1) cellEvents.imageRepeat(new ImageRepeat(c.nx(), c.ny()));
            RenderMeta cellMeta = c.clip() == null ? meta
                    : new RenderMeta(intersectClip(elements, clip, c.clip(), null, id), null, null, fontHVal, ox, oy, false);
            addElement(elements, ElementType.IMAGE, ImageFitMode.FILL, c.dx(), c.dy(), c.dw(), c.dh(),
                    url,
                    0, 0, cellEvents, 0, 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE, cellMeta, biKey);
        }
        return true;
    }
}
