package io.github.bulixengine.core.l4_paint.box_painting;

import io.github.bulixengine.core.l4_paint.box_painting.border_and_background.BorderImage;
import io.github.bulixengine.core.l4_paint.box_painting.border_and_background.BoxDecorations;
import io.github.bulixengine.core.l4_paint.box_painting.image_placement.PaintServices;
import io.github.bulixengine.core.l4_paint.box_painting.image_placement.RasterPainting;
import io.github.bulixengine.core.l4_paint.paint_item.PaintKeys;
import io.github.bulixengine.core.l4_paint.paint_item.PaintParts;
import io.github.bulixengine.core.l4_paint.paint_item.RenderMeta;
import io.github.bulixengine.core.l4_paint.paint_item.item_content.ImageCrop;
import io.github.bulixengine.core.l4_paint.paint_item.item_content.RasterImage;
import io.github.bulixengine.core.l4_paint.paint_item.item_content.StoredOrientation;
import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.Gradients;
import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.ShaderGradient;
import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.Tiling;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.BoxPaint;
import io.github.bulixengine.core.l2_document.css.keyword_types.AnimationSpec;
import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.LayerBoxes;
import io.github.bulixengine.core.l2_document.box_tree.box_node.LayerImages;
import io.github.bulixengine.core.l2_document.box_tree.box_types.NaturalSize;
import io.github.bulixengine.core.l2_document.box_tree.box_node.ReplacedInput;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.core.l1_base.raster.image_decoding.ExifOrientation;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ClipRect;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.Corners;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.core.l4_paint.paint_item.item_content.ImageFitMode;
import io.github.bulixengine.core.l2_document.svg.SvgImage;
import io.github.bulixengine.core.l2_document.svg.SvgReference;
import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.MaskModes;
import io.github.bulixengine.core.l4_paint.box_painting.BoxDecorationPainter.BorderSpec;
import java.util.List;
import static io.github.bulixengine.core.l4_paint.box_painting.PaintSupport.addElement;
import static io.github.bulixengine.core.l4_paint.box_painting.PaintSupport.intersectClip;

/**
 * 背景・マスクの画像の層（{@code url()} とグラデーション）と枠の画像（{@code border-image}）を描画項目にする（BX-323B で
 * {@link BoxDecorationPainter} から切り出した）。1 つの層は全てのタイルを敷き詰めの格子（{@link Tiling}）を持つ 1 項目にし、描画器が画素の位置を
 * 最初のタイルへ畳む。枠画像は区画ごとに 1 項目。描く場所は持ち主の {@link PaintBounds} を読む。
 */
final class LayerImagePainter {
    private final BoxDecorationPainter owner;
    private final PaintBounds bounds;
    private final ItemProps scratchGradientEvents = new ItemProps();
    /** 画像の層の項目の付帯情報（中身と敷き詰めの格子 {@link Tiling} を足した写し。BX-323B）。 */
    private final ItemProps scratchImageEvents = new ItemProps();

    LayerImagePainter(BoxDecorationPainter owner) {
        this.owner = owner;
        this.bounds = owner.bounds;
    }

    private static RenderMeta layerMeta(ClipRect clip, Corners radii, float fontHVal, float ox, float oy) {
        return new RenderMeta(clip, radii, null, fontHVal, ox, oy);
    }

    /**
     * 背景・マスクの層の画像の固有の大きさ: 箱を作るときにビューの画像の読み方から写した値（{@link LayerImages}。BX-323B）。後から届いた画像は
     * 届いたときに箱を作り直して写す（{@code EngineView#imagesArrived}。BX-366 で global の解決を引く道を消した）。分からなければ null
     * （配置領域の大きさで描く）。
     */
    private static NaturalSize imageSize(BoxPaint box, String url) {
        LayerImages sizes = images(box);
        return sizes != null ? sizes.of(url, ReplacedInput.fromImage(box.style.typed(), url)) : null;
    }

    /**
     * 画素数の答え {@code px}（{@code [w, h]} か {@code [w, h, EXIF の向き]}）を、{@code fromImage}（{@code image-orientation: from-image}）なら
     * ファイルの向きで幅と高さを入れ替えた {@code [w, h]} にする（BX-323B ②）。
     */
    private static int[] turned(int[] px, boolean fromImage) {
        if (px == null || !fromImage || !ExifOrientation.swapsAxes(ImageProvider.orientationOf(px))) return px;
        return new int[]{px[1], px[0]};
    }

    private static LayerImages images(BoxPaint box) {
        return box.box.extras.images();
    }

    /** {@code currentColor} になる色（要素の {@code color}）。 */
    private static int currentColor(BoxPaint box) {
        return box.style.typed().inheritedPaint.color;
    }

    void drawImageLayers(OpList elements, BoxPaint box, String id, List<BoxDecorations.BackgroundLayer> layers,
                                 String idInfix, int frag, ClipRect clip, Corners radii, BorderSpec border, ItemProps events,
                         float fontHVal, float ox, float oy) {
        drawLayers(elements, box, box, null, id, layers, idInfix, frag, clip, radii, border, events, fontHVal, ox, oy);
    }

    /**
     * キャンバスの背景の画像（CSS Backgrounds 3 §2.11.1。BX-323B ②）: 背景を譲った要素 {@code source} の背景の層を、根の要素 {@code root}（置いた層）の
     * 箱で大きさと位置を決め、描く範囲をキャンバスの全面 {@code canvas} にして描く（{@code background-clip} は読まない。文字で切る層も切らない）。
     * 項目の鍵は {@code source} の背景の層のもの（{@code source} の箱は自分の背景の画像を描かない。{@code BoxDecorationPainter#canvasOwner}）。
     * {@code events} は項目の付帯情報（親の錨。null なら何も持たず、キャンバスの色と同じく根の下に置く）。
     */
    void drawCanvasLayers(OpList elements, BoxPaint source, BoxPaint root, BoxDecorations.Rect canvas, ItemProps events) {
        drawLayers(elements, source, root, canvas, source.key(), BoxDecorations.layersView(source.style, owner.devicePixelRatio()), "_bgl", -1,
                null, null, null, events != null ? events : canvasEvents, Math.max(1f, source.style.fontSizePx()), 0.5f, 0.5f);
    }

    /** キャンバスの画像の項目の付帯情報（当たり判定はシーンの層が答えるので、何も持たない）。 */
    private final ItemProps canvasEvents = new ItemProps();

    /**
     * @param areaBox   大きさと位置の基準の箱（{@code background-origin} の箱を取る。ふつうは {@code box}）
     * @param paintArea 描く範囲（null なら {@code box} の {@code background-clip} の箱）
     */
    private void drawLayers(OpList elements, BoxPaint box, BoxPaint areaBox, BoxDecorations.Rect paintArea, String id,
                            List<BoxDecorations.BackgroundLayer> layers, String idInfix, int frag, ClipRect clip, Corners radii,
                            BorderSpec border, ItemProps events, float fontHVal, float ox, float oy) {
        float devicePixelRatio = owner.devicePixelRatio();
        boolean maskLayers = "_mask".equals(idInfix);
        boolean savedClipText = elements.clipText;
        try {
            for (int i = layers.size() - 1; i >= 0; i--) {
                BoxDecorations.BackgroundLayer layer = layers.get(i);
                // background-clip: text の層の項目は、走査器が文字の形で切る層にまとめる（BX-323B ②。DrawOps#CLIP_TEXT）
                elements.clipText = !maskLayers && paintArea == null && layer.clip() == LayerBoxes.Box.TEXT;
                String url = layer.url();
                io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.Gradient gradient = layer.gradient();
                if (url == null && gradient == null) continue;
                if (LayerImages.fragment(url) != null) { // 文書の中の <mask>（背景の層の #id は画像でないので描かない）
                    if (maskLayers) drawMaskReference(elements, box, url, i, clip, events, fontHVal, ox, oy);
                    continue;
                }

                // SVG の文書は箱の組み立てがビューの画像の読み方から引いて写したもの（大きさも文書から。BX-323B ②）
                LayerImages known = url != null && SvgImage.looksLikeSvg(url) ? images(box) : null;
                SvgImage svgLayer = known != null ? known.svg(url) : null;
                NaturalSize intrinsic = url == null ? null : imageSize(box, url);
                // image-set() の解像度（2x なら画像の画素数の半分が CSS px の大きさ）
                if (intrinsic != null) intrinsic = intrinsic.per(layer.density());
                BoxDecorations.Rect paint = paintArea != null ? paintArea : bounds.area(box, layer.clip());
                Corners paintRadii = paintArea != null ? null
                        : layer.clip() == LayerBoxes.Box.BORDER_BOX || layer.clip() == LayerBoxes.Box.TEXT ? radii : border.innerRadii();

                BoxDecorations.Grid grid = BoxDecorations.tiles(layer, bounds.area(areaBox, layer.origin()), paint, intrinsic);
                if (grid == null) continue;
                float offX = -elements.originX;
                float offY = -elements.originY;
                boolean localGradient = offX != 0f || offY != 0f;
                BoxDecorations.Rect first = grid.tile(0, 0), last = grid.tile(grid.nx() - 1, grid.ny() - 1);
                // 塗る範囲は格子と描画領域の交わり（格子の外は並べない軸の外。space の隙間は描画器が塗らない）
                float gx0 = Math.max(first.x(), paint.x()), gy0 = Math.max(first.y(), paint.y());
                float gx1 = Math.min(last.maxX(), paint.maxX()), gy1 = Math.min(last.maxY(), paint.maxY());
                if (gx1 <= gx0 || gy1 <= gy0) continue;
                boolean tiled = grid.nx() > 1 || grid.ny() > 1;
                // 角の無い描画領域の層（グラデーションと並べた画像）は、塗る範囲を項目の箱にし、縁を背景色と同じく画素に揃える（端数の幅の箱の右端が
                // 背景色と 1 画素ずれていた。BX-345 ㉓。以前は描画領域で切り抜き、縁に被覆率が掛かった）。角丸の描画領域の全体を塗る 1 枚のグラデーションも、
                // 形は描画領域そのもので、祖先のクリップは別に渡す。合成した 1 つの角丸矩形は、祖先の縁が円や角丸の箱を切ると、切り口の角に半径を当てて
                // 形を歪め、祖先が動くと矩形ごと動いてしまう。形（角丸）と切り取り（祖先）を分ければどちらも正確に描ける。ほかの層は描画領域で切り抜く
                // （1 枚だけの画像は、項目の箱が画像の箱で、置き場所が画素に揃う）
                boolean square = (url == null || tiled) && (paintRadii == null || Corners.ZERO.equals(paintRadii));
                boolean shape = url == null && !tiled && Math.abs(gx0 - paint.x()) < 0.01f && Math.abs(gy0 - paint.y()) < 0.01f
                        && Math.abs(gx1 - paint.maxX()) < 0.01f && Math.abs(gy1 - paint.maxY()) < 0.01f;
                RenderMeta layerMeta = square ? layerMeta(clip, null, fontHVal, ox, oy) : shape ? layerMeta(clip, paintRadii, fontHVal, ox, oy)
                        : layerMeta(intersectClip(elements, clip, paint, paintRadii, PaintSupport.partKey(box, PaintKeys.PART_NODE)), null, fontHVal, ox, oy);
                long bglPartKey = PaintSupport.partKey(box, frag >= 0 ? PaintParts.fragmentTile(frag, i, 0)
                        : maskLayers ? PaintParts.maskTile(i, 0) : PaintParts.backgroundTile(i, 0));
                if (url != null) {
                    // 画像は全てのタイルを 1 項目にする: 最初のタイルに画像を貼り、描画器が画素の位置を最初のタイルへ畳む（Tiling。BX-323B ②）。
                    // 以前は隙間なく並ぶ軸を 512 × 512 画素までの塊に、space は 1 枚ずつの項目にして、1 層 400 項目で打ち切った
                    boolean svg = SvgImage.looksLikeSvg(url);
                    RasterImage raster = null;
                    if (svg) {
                        // SVG はタイルの大きさで描いた画素を項目が持つ（拡大しても滲まない）。届くまでは描かない
                        if (svgLayer == null) continue;
                        raster = RasterPainting.svgImage(svgLayer.snapshot(), grid.w(), grid.h(), ImageFitMode.FILL, grid.w(), grid.h(),
                                currentColor(box), devicePixelRatio);
                        if (raster == null) continue;
                    }
                    if (!square) { // 切り抜きだけが縁に被覆率を掛ける
                        gx0 = first.x();
                        gy0 = first.y();
                        gx1 = last.maxX();
                        gy1 = last.maxY();
                    }
                    // image-orientation: none のラスタの画像は保存の向きのまま敷く（既定は描画器が EXIF の向きに直す。BX-323B ②）
                    boolean stored = !svg && !ReplacedInput.fromImage(box.style.typed(), url);
                    scratchImageEvents.copyFrom(events);
                    ItemProps tileEvents = scratchImageEvents.content(stored ? StoredOrientation.INSTANCE : raster)
                            .pixelated(!svg && box.style.typed().inherited.imageRendering.nearest())
                            .imageTiling(!tiled ? null : new Tiling(first.x(), first.y(), grid.nx() > 1 ? grid.stepX() : 0f,
                                    grid.ny() > 1 ? grid.stepY() : 0f, grid.w(), grid.h()));
                    addElement(elements, ElementType.IMAGE, ImageFitMode.FILL, gx0, gy0, gx1 - gx0, gy1 - gy0, svg ? "" : url,
                            0, 0, tileEvents, 0, 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE, layerMeta, bglPartKey);
                    continue;
                }
                // グラデーションは全てのタイルを 1 つの多段の命令にする: シェーダーが画素の位置を最初のタイルへ畳み、タイルの間の隙間は塗らない
                // （Tiling。BX-323B ②）。以前はタイルごとに 1 項目で、1 層 400 タイルより先を描かなかった
                ShaderGradient shader = Gradients.shaderGradient(gradient, first.x(), first.y(), first.w(), first.h(), currentColor(box),
                        offX, offY);
                if (shader == null) continue;
                if (tiled) {
                    shader = shader.tiled(new Tiling(first.x() + offX, first.y() + offY, grid.nx() > 1 ? grid.stepX() : 0f,
                            grid.ny() > 1 ? grid.stepY() : 0f, grid.w(), grid.h()));
                }
                scratchGradientEvents.copyFrom(events);
                scratchGradientEvents.shaderGradient(shader, localGradient);
                addElement(elements, ElementType.RECT, gx0, gy0, gx1 - gx0, gy1 - gy0, "",
                        0, 0, scratchGradientEvents, 0, 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE, layerMeta, bglPartKey);
            }
        } finally {
            elements.clipText = savedClipText;
        }
    }

    /**
     * {@code mask-image: url(#id)} の層（CSS Masking 1 §7.1。BX-323B ②）: 文書の中の {@code <mask>} の中身を、{@code <mask>} の領域（{@code x}・
     * {@code y}・{@code width}・{@code height} と {@code maskUnits}。枠の箱が基準）に描いた 1 項目。{@code mask-position}・{@code mask-size}・
     * {@code mask-repeat}・{@code mask-origin}・{@code mask-clip} は使わない（領域は枠の箱の外の影にも掛かる）。{@code <mask>} でない・無い要素を
     * 指す層は何も描かない（何も通さない層）。値は {@code mask-mode}（{@code match-source} なら {@code mask-type}。既定は明るさ）で
     * 不透明度に焼いた白の画素なので、描画先の明るさの切り方に依らず同じ値になる。領域がビューポートより遠くまで広いときは、枠の箱をビュー
     * ポートの分だけ広げた範囲で切る（画素数を抑える）。
     */
    private void drawMaskReference(OpList elements, BoxPaint box, String url, int layer, ClipRect clip, ItemProps events,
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
        boolean luminance = MaskModes.luminance(box.style.typed().visual.maskMode, layer, ref.luminanceType());
        RasterImage raster = RasterPainting.maskImage(ref, seen, bw, bh, luminance, currentColor(box), owner.devicePixelRatio());
        if (raster == null) return;
        scratchImageEvents.copyFrom(events);
        ItemProps itemEvents = scratchImageEvents.content(raster);
        RenderMeta meta = new RenderMeta(clip, null, null, fontHVal, ox, oy);
        addElement(elements, ElementType.IMAGE, ImageFitMode.FILL, bx + seen[0], by + seen[1], seen[2], seen[3], "",
                0, 0, itemEvents, 0, 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE, meta, PaintSupport.partKey(box, PaintParts.maskTile(layer, 0)));
    }

    /**
     * {@code border-image-source}（{@code url()}）があれば、9 つ以内の画像の項目（{@link BorderImage} の区画）として出す。
     * 画像の大きさが分からない（読み込み前・SVG・失敗）ときは何もせず false（通常の枠線を描く）。
     * 項目は {@code crop:} の src で元の画像の一部を指すので、どのバックエンドも画像の項目としてそのまま描ける。
     * {@code border-radius} は枠画像を切らない（仕様どおり）。
     */
    boolean drawBorderImage(OpList elements, BoxPaint box, String id, ClipRect clip, ItemProps events,
                                    float fontHVal, float ox, float oy) {
        String url = BorderImage.sourceUrl(box.style);
        if (url == null || url.isEmpty() || SvgImage.looksLikeSvg(url)) return false;
        // 切り出しの範囲は from-image ならファイルの向き（EXIF）に直した画像の画素（CSS Images 3 §5.4。BX-323B ②）
        boolean fromImage = ReplacedInput.fromImage(box.style.typed(), url);
        int[] size = turned(PaintServices.imagePixelSize(url), fromImage);
        if (size == null || size[0] <= 0 || size[1] <= 0) return false;
        List<BorderImage.Cell> cells = BorderImage.cells(box.style, size[0], size[1], bounds.x(box), bounds.y(box), bounds.w(box), bounds.h(box),
                new float[]{bounds.bT(box), bounds.bR(box), bounds.bB(box), bounds.bL(box)});
        if (cells.isEmpty()) return false;
        RenderMeta meta = new RenderMeta(clip, null, null, fontHVal, ox, oy);
        int part = 0;
        for (BorderImage.Cell c : cells) {
            long biKey = PaintSupport.partKey(box, PaintParts.borderImage(part++));
            scratchImageEvents.copyFrom(events);
            ItemProps cellEvents = scratchImageEvents.content(new ImageCrop(c.sx(), c.sy(), c.sw(), c.sh(), !fromImage)).imageTiling(c.tiling())
                    .pixelated(box.style.typed().inherited.imageRendering.nearest());
            addElement(elements, ElementType.IMAGE, ImageFitMode.FILL, c.dx(), c.dy(), c.dw(), c.dh(), url,
                    0, 0, cellEvents, 0, 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE, meta, biKey);
        }
        return true;
    }
}
