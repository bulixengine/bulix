package io.github.bulixengine.core.paint;

import io.github.bulixengine.core.dom.element.ControlKind;
import io.github.bulixengine.core.dom.element.ElementRole;
import io.github.bulixengine.core.paint.scene.SceneLayer;
import io.github.bulixengine.core.css.model.AnimationSpec;
import io.github.bulixengine.core.dom.element.CustomElementPainter;
import io.github.bulixengine.core.raster.svg.SvgSnapshot;
import io.github.bulixengine.core.css.Style;
import io.github.bulixengine.core.css.model.AnimationSpec;
import io.github.bulixengine.core.paint.model.ObjectPosition;
import io.github.bulixengine.core.paint.model.ClipRect;
import io.github.bulixengine.core.paint.model.Corners;
import io.github.bulixengine.core.paint.model.ElementType;
import io.github.bulixengine.core.paint.model.ImageFitMode;
import io.github.bulixengine.core.paint.model.PaintKeys;
import io.github.bulixengine.core.paint.model.TextBlock;
import io.github.bulixengine.core.paint.model.TextProps;

import java.util.List;
import java.util.Locale;
import io.github.bulixengine.core.raster.svg.SvgImage;
import io.github.bulixengine.core.paint.model.*;
import static io.github.bulixengine.core.paint.PaintSupport.addElement;
import static io.github.bulixengine.core.paint.PaintSupport.resolveLiveInputValue;
import io.github.bulixengine.core.paint.BoxDecorationPainter.BorderSpec;

/**
 * フォームの部品・メディア・シーン・フィールドセットを描画項目にする。枠や背景は {@link BoxDecorationPainter} に任せる。部品は原始的な命令だけを出す
 * （欄の文字は矩形の項目の文字と並べ方 {@link TextBlock}、UA の部品の印・溝・値は {@link NativeControls} の図形。M9-3C ②）。
 */
final class ControlPainter {
    private final BoxDecorationPainter decor;

    ControlPainter(BoxDecorationPainter decor) {
        this.decor = decor;
    }

    /**
     * 場面（3D のビューポート・ホストと拡張の置換要素）の中身。箱の背景・枠は呼び手が既定の箱と同じ形で先に描き（画像と同じ）、中身の項目は
     * 内容の箱（padding の内側）に背景色を持たずに置く（M6f-5C。以前は枠と背景をここで描き、背景と中身が padding の上まで広がった）。
     */
    void drawSceneElement(OpList elements, SceneLayer box, String id, int color, int fallbackRadius, ItemProps partsEvents,
                          BorderSpec border, RenderMeta innerMeta, int transDur, AnimationSpec colorBgAnim) {
        float innerX = decor.bounds.px() + border.bwLeft() + box.pL;
        float innerY = decor.bounds.py() + border.bwTop() + box.pT;
        float innerW = Math.max(0, box.w - border.bwLeft() - border.bwRight() - box.pL - box.pR);
        float innerH = Math.max(0, box.h - border.bwTop() - border.bwBottom() - box.pT - box.pB);
        if ((box.pL != 0 || box.pT != 0 || box.pR != 0 || box.pB != 0) && innerMeta.borderRadii() != null && innerMeta.borderRadii().hasRadius()) {
            innerMeta = new RenderMeta(innerMeta.clipRect(), contentRadii(innerMeta.borderRadii(), box), innerMeta.circleBorder(), innerMeta.fontHeight(),
                    innerMeta.baseline(), innerMeta.lineHeight(), innerMeta.originX(), innerMeta.originY(), innerMeta.interactiveState(), innerMeta.roundedBorder());
        }

        // 3D のビューポートは描画器が Scene3DWorld を引く番号（節の番号）、拡張の描き手を持つ要素は描き手と属性の写し（M6f-5C）。
        // 固有の大きさだけの要素は中身を持たない（M6f-7F。以前はホストが読む属性の写し HostSceneContent を載せ、MOD がフレームごとに描いた）
        // 描き手は要素が持つ物の参照（箱の写し。目印の core.dom.element.HostDrawer）で、描く口（SceneDrawer）を描画の層へ渡す
        io.github.bulixengine.core.box.ReplacedInput replaced = box.replaced();
        var drawer = replaced != null && replaced.drawer() instanceof io.github.bulixengine.core.paint.model.SceneDrawer d ? d : null;
        ItemProps sceneEvents = partsEvents.copy().content(box.def.role() == ElementRole.SCENE ? new WorldContent(box.nodeId)
                : drawer != null ? new io.github.bulixengine.core.paint.model.DrawnSceneContent(box.nodeId, box.authorId(), box.values().attrs(), drawer)
                : null);
        long sceneKey = PaintSupport.partKey(box, PaintKeys.PART_SCENE);
        addElement(elements, ElementType.SCENE, innerX, innerY, innerW, innerH, id, color, 0, sceneEvents, fallbackRadius, 1f, 0, 0, 1f, 1f, 0, transDur, colorBgAnim, innerMeta, sceneKey);
    }

    /**
     * 画像・動画の中身（箱の背景・枠は呼び手が既定の箱と同じ形で先に描く。{@code BoxDecorationPainter#drawDefaultBlockElement}）。中身の項目は
     * 背景色を持たない: 以前は箱の背景色を中身の項目に載せ、背景が枠の内側だけに塗られ、{@code background-image} は描かれなかった。
     */
    void drawMediaElement(OpList elements, SceneLayer box, int color, int fallbackRadius, ItemProps partsEvents, BorderSpec border,
                          RenderMeta innerMeta, int transDur, AnimationSpec colorBgAnim) {
        Style st = box.style.typed();
        // 中身の出どころは箱の組み立てが 1 度だけ選んだ値（img の srcset の候補・ホストの解決。寸法と透過の当たり判定も同じ値。M9-3B ②）。
        // 置換要素でない audio は src 属性
        io.github.bulixengine.core.box.ReplacedInput r = box.replaced();
        String src = r != null ? r.source() : box.values().attr("src", "");
        boolean gif = r != null && r.gif();
        boolean poster = r != null && r.poster(); // 動画の無い video のポスターは画像
        ElementType type = (box.def.mediaPlayer() && !poster) || gif ? ElementType.VIDEO : ElementType.IMAGE;
        ItemProps mediaEvents = partsEvents;
        if (type == ElementType.VIDEO) { // GIF は音の無い繰り返しの動画として扱う。video / audio は属性で決める
            // 要素の再生の状態（GIF の img は持たない）がホストの再生の鍵（M6f-7H-2）
            mediaEvents = partsEvents.copy().content(VideoContent.of(gif || box.values().has("loop"), gif || box.values().has("muted"),
                    gif ? null : box.values().media()));
        }
        ImageFitMode fitMode = ImageFitMode.of(st.rare.objectFit);

        // 置換の中身は内容の箱に置く（padding の内側。CSS Images 3 §5.5 の object-fit・object-position も内容の箱で解く）。以前は枠の内側に
        // 置き、padding のある img は中身が padding の上に広がった（WPT の object-fit-*-png/svg）。角は padding の分だけ小さくする
        float innerX = decor.bounds.px() + border.bwLeft() + box.pL;
        float innerY = decor.bounds.py() + border.bwTop() + box.pT;
        float innerW = Math.max(0, box.w - border.bwLeft() - border.bwRight() - box.pL - box.pR);
        float innerH = Math.max(0, box.h - border.bwTop() - border.bwBottom() - box.pT - box.pB);
        if ((box.pL != 0 || box.pT != 0 || box.pR != 0 || box.pB != 0) && innerMeta.borderRadii() != null && innerMeta.borderRadii().hasRadius()) {
            innerMeta = new RenderMeta(innerMeta.clipRect(), contentRadii(innerMeta.borderRadii(), box), innerMeta.circleBorder(), innerMeta.fontHeight(),
                    innerMeta.baseline(), innerMeta.lineHeight(), innerMeta.originX(), innerMeta.originY(), innerMeta.interactiveState(), innerMeta.roundedBorder());
        }

        // SVG は固有サイズ（viewBox）の縦横比で、描く大きさのビットマップにしてから置く。文書は箱の組み立てがビューの画像の読み方から
        // 引いて写したもの（寸法と同じ文書。M9-3B ②）。届くまでは何も描かない
        ItemProps imageEvents = mediaEvents;
        if ((box.def.role() == ElementRole.IMG || poster) && SvgImage.looksLikeSvg(src)) {
            SvgImage svg = r != null ? r.svg() : null;
            // 置く大きさは固有の大きさを既定の物の大きさ（内容の箱）で補ったもの（CSS Images 3 §5.3。比だけなら箱に収める。M9-3B ②）
            float[] natural = svg == null ? null : LayerTileSize.defaultSize(Float.NaN, Float.NaN, LayerTileSize.of(svg), innerW, innerH);
            RasterImage raster = svg == null ? null
                    : RasterPainting.svgImage(svg.snapshot(), natural[0], natural[1], fitMode, innerW, innerH, color, decor.devicePixelRatio());
            src = "";
            imageEvents = mediaEvents.copy().content(raster);
        }
        // image-orientation: none はファイルの画素を保存の向きのまま描く（既定の from-image は描画器が EXIF の向きに直す。M9-3B ②）
        if (type == ElementType.IMAGE && imageEvents == mediaEvents && !src.isEmpty()
                && !io.github.bulixengine.core.box.ReplacedInput.fromImage(st, src)) {
            imageEvents = mediaEvents.copy().content(io.github.bulixengine.core.paint.model.StoredOrientation.INSTANCE);
        }
        ObjectPosition position = objectPosition(box);
        if (position != ObjectPosition.CENTER) imageEvents = (imageEvents == mediaEvents ? mediaEvents.copy() : imageEvents).objectPosition(position);
        long mediaKey = PaintSupport.partKey(box, PaintKeys.PART_MEDIA);
        addElement(elements, type, fitMode, innerX, innerY, innerW, innerH, src, color, 0, imageEvents, fallbackRadius, 1f, 0, 0, 1f, 1f, 0, transDur,
                colorBgAnim.withChannels(AnimationSpec.CH_COLOR), innerMeta, mediaKey);
    }

    /** 枠の内側の角 {@code c} から padding を引いた内容の箱の角（横は左右、縦は上下の padding。CSS Backgrounds 3 §5.2）。 */
    private static Corners contentRadii(Corners c, SceneLayer box) {
        return Corners.ofEllipses(
                new int[]{Math.round(c.topLeft() - box.pL), Math.round(c.topRight() - box.pR), Math.round(c.bottomRight() - box.pR), Math.round(c.bottomLeft() - box.pL)},
                new int[]{Math.round(c.topLeftV() - box.pT), Math.round(c.topRightV() - box.pT), Math.round(c.bottomRightV() - box.pB), Math.round(c.bottomLeftV() - box.pB)});
    }

    /** インライン {@code <svg>}。内容は SVG の木から描く画素にして、画像と同じ経路で置く。 */
    void drawSvgElement(OpList elements, SceneLayer box, String id, int color, int bgColor, int fallbackRadius,
                        ItemProps partsEvents, ItemProps passiveBorderEvents,
                        BorderSpec border, RenderMeta baseMeta, RenderMeta innerMeta, float rOff,
                        int transDur, AnimationSpec colorBgAnim) {
        decor.drawBorder(elements, id, box, rOff, passiveBorderEvents, border, baseMeta, transDur);
        float innerX = decor.bounds.px() + border.bwLeft();
        float innerY = decor.bounds.py() + border.bwTop();
        float innerW = Math.max(0, box.w - border.bwLeft() - border.bwRight());
        float innerH = Math.max(0, box.h - border.bwTop() - border.bwBottom());
        SvgSnapshot svg = box.values().svg(); // 箱の木が写した部分木と規則の宣言（M8-8 ②）
        RasterImage raster = RasterPainting.svgImage(svg, innerW, innerH, ImageFitMode.FILL, innerW, innerH, color, decor.devicePixelRatio());
        long svgKey = PaintSupport.partKey(box, io.github.bulixengine.core.paint.model.PaintParts.SVG);
        addElement(elements, ElementType.IMAGE, ImageFitMode.FILL, innerX, innerY, innerW, innerH, "", color, bgColor,
                raster == null ? partsEvents : partsEvents.copy().content(raster), fallbackRadius, 1f, 0, 0, 1f, 1f, 0, transDur, colorBgAnim, innerMeta, svgKey);
    }

    void drawCanvasElement(OpList elements, SceneLayer box, String id, int color, int bgColor, int fallbackRadius,
                                   ItemProps partsEvents, ItemProps passiveBorderEvents,
                                   BorderSpec border, RenderMeta baseMeta, RenderMeta innerMeta, float rOff,
                                   int transDur, AnimationSpec colorBgAnim) {
        decor.drawBorder(elements, id, box, rOff, passiveBorderEvents, border, baseMeta, transDur);
        float innerX = decor.bounds.px() + border.bwLeft();
        float innerY = decor.bounds.py() + border.bwTop();
        float innerW = Math.max(0, box.w - border.bwLeft() - border.bwRight());
        float innerH = Math.max(0, box.h - border.bwTop() - border.bwBottom());
        // canvas の画素の大きさは箱の組み立てが width / height 属性から決めた固有の大きさ（既定 300×150）。内容ボックスへは object-fit で収める
        io.github.bulixengine.core.box.ReplacedInput r = box.replaced();
        // 画素は箱の組み立てが要素の描く文脈から写したもの（M6f-7G-2。描画は DOM を読まない）
        ItemProps canvasEvents = partsEvents.copy().content(r != null ? CanvasContent.of(r.width(), r.height()).with(r.canvas())
                : new CanvasContent(CanvasContent.DEFAULT_WIDTH, CanvasContent.DEFAULT_HEIGHT));
        Style st = box.style.typed();
        canvasEvents.objectPosition(objectPosition(box));
        ImageFitMode fitMode = ImageFitMode.of(st.rare.objectFit);
        long canvasKey = PaintSupport.partKey(box, PaintKeys.PART_CANVAS);
        addElement(elements, ElementType.CANVAS, fitMode, innerX, innerY, innerW, innerH, id, color, bgColor, canvasEvents, fallbackRadius, 1f, 0, 0, 1f, 1f, 0, transDur, colorBgAnim, innerMeta, canvasKey);
    }

    void drawTextareaElement(OpList elements, SceneLayer box, String id, int color, int bgColor, int fallbackRadius,
                                     ItemProps partsEvents, ItemProps passiveBorderEvents,
                                     BorderSpec border, RenderMeta baseMeta, RenderMeta innerMeta, float rOff,
                                     int transDur, AnimationSpec colorBgAnim) {
        String val = box.values().attrs().getOrDefault("value", box.values().text());
        float innerX = decor.bounds.px() + border.bwLeft();
        float innerY = decor.bounds.py() + border.bwTop();
        float innerW = Math.max(0, box.w - border.bwLeft() - border.bwRight());
        float innerH = Math.max(0, box.h - border.bwTop() - border.bwBottom());
        // 最初の行の文字のベースラインはレイアウトが記録した値（M8-8 ⑤。項目の上端から）
        float tb = box.textBaseline();
        baseMeta = baseMeta.withBaseline(tb);
        innerMeta = innerMeta.withBaseline(tb - border.bwTop());

        ItemProps taEvents = field(partsEvents, TextBlock.LINES);

        long taKey = PaintSupport.partKey(box, PaintKeys.PART_TEXTAREA);
        if (border.useRoundedBorder()) {
            decor.drawRoundedBorder(elements, id, box, passiveBorderEvents, border, baseMeta, transDur);
            addElement(elements, ElementType.RECT, innerX, innerY, innerW, innerH, val, color, bgColor, taEvents, fallbackRadius, 1f, 0, 0, 1f, 1f, 0, transDur, colorBgAnim, innerMeta, taKey);
        } else {
            addElement(elements, ElementType.RECT, decor.bounds.px(), decor.bounds.py(), box.w, box.h, val, color, bgColor, taEvents, fallbackRadius, 1f, 0, 0, 1f, 1f, 0, transDur, colorBgAnim, baseMeta, taKey);
            if (border.hasBorder()) decor.drawStraightBorders(elements, id, box, rOff, passiveBorderEvents, border, baseMeta, transDur);
        }
    }

    void drawSelectElement(OpList elements, SceneLayer box, String id, int color, int bgColor, int fallbackRadius,
                                   ItemProps partsEvents, ItemProps passiveBorderEvents,
                                   BorderSpec border, RenderMeta baseMeta, RenderMeta innerMeta, float rOff,
                                   int transDur, AnimationSpec colorBgAnim) {
        String label = box.values().text(); // 箱の木が写した今の値の選択肢の文字（M8-8 ②）
        String displayLabel = (label != null ? label : box.values().attrs().getOrDefault("value", "")) + " \u25be";
        float innerX = decor.bounds.px() + border.bwLeft(), innerY = decor.bounds.py() + border.bwTop();
        float innerW = Math.max(0, box.w - border.bwLeft() - border.bwRight()), innerH = Math.max(0, box.h - border.bwTop() - border.bwBottom());
        float tb = box.textBaseline(); // 文字のベースラインはレイアウトが記録した値（M8-8 ⑤）
        baseMeta = baseMeta.withBaseline(tb);
        innerMeta = innerMeta.withBaseline(tb - border.bwTop());

        long selKey = PaintSupport.partKey(box, PaintKeys.PART_SELECT);
        ItemProps selEvents = field(partsEvents, TextBlock.FIELD);
        if (border.useRoundedBorder()) {
            decor.drawRoundedBorder(elements, id, box, passiveBorderEvents, border, baseMeta, transDur);
            addElement(elements, ElementType.RECT, innerX, innerY, innerW, innerH, displayLabel, color, bgColor, selEvents, fallbackRadius, 1f, 0, 0, 1f, 1f, 0, transDur, colorBgAnim, innerMeta, selKey);
        } else {
            addElement(elements, ElementType.RECT, decor.bounds.px(), decor.bounds.py(), box.w, box.h, displayLabel, color, bgColor, selEvents, fallbackRadius, 1f, 0, 0, 1f, 1f, 0, transDur, colorBgAnim, baseMeta, selKey);
            if (border.hasBorder()) decor.drawStraightBorders(elements, id, box, rOff, passiveBorderEvents, border, baseMeta, transDur);
        }
    }

    /** {@code ::placeholder} に色の規則が無いときの文字色。 */
    static final int DEFAULT_PLACEHOLDER_COLOR = 0xFFAAAAAA;

    void drawInputElement(OpList elements, SceneLayer box, String id, int color, int bgColor, int fallbackRadius, float fontHVal,
                                  ItemProps partsEvents, ItemProps passiveBorderEvents,
                                  BorderSpec border, RenderMeta baseMeta, RenderMeta innerMeta, float rOff,
                                  int transDur, AnimationSpec colorBgAnim) {
        String val = resolveLiveInputValue(id, box.values().attrs().getOrDefault("value", ""));

        float innerX = decor.bounds.px() + border.bwLeft();
        float innerY = decor.bounds.py() + border.bwTop();
        float innerW = Math.max(0, box.w - border.bwLeft() - border.bwRight());
        float innerH = Math.max(0, box.h - border.bwTop() - border.bwBottom());
        // 値と placeholder の文字のベースラインはレイアウトが記録した値（M8-8 ⑤。項目の上端から。描画は書体の指標から決め直さない）
        float tb = box.textBaseline();
        baseMeta = baseMeta.withBaseline(tb);
        innerMeta = innerMeta.withBaseline(tb - border.bwTop());

        ControlKind kind = box.def.control(); // 部品の種類は要素の定義（input の型の変種。M9-3C）
        switch (kind) {
            case RADIO, CHECKBOX -> NativeControls.drawToggle(elements, decor.bounds, box, kind == ControlKind.RADIO, color,
                    partsEvents, passiveBorderEvents, border, baseMeta, transDur, colorBgAnim);
            case RANGE -> NativeControls.drawRange(elements, decor.bounds, box, color, true, partsEvents, border, baseMeta, transDur, colorBgAnim);
            case COLOR -> {
                int swatchColor = box.values().color(); // 値の色は要素の写しが HTML の規則で解いた（M9-3B ②）
                drawBorderedControl(elements, id, box, innerX, innerY, innerW, innerH, val, color, swatchColor, fallbackRadius, field(partsEvents, TextBlock.FIELD), passiveBorderEvents, border, baseMeta, innerMeta, rOff, transDur, colorBgAnim);
            }
            default -> {
                drawBorderedControl(elements, id, box, innerX, innerY, innerW, innerH, val, color, bgColor, fallbackRadius, field(partsEvents, TextBlock.FIELD), passiveBorderEvents, border, baseMeta, innerMeta, rOff, transDur, colorBgAnim);
                if (box.values().attrs().containsKey("placeholder")) {
                    String placeholderText = val.isEmpty() ? box.values().attrs().get("placeholder") : "";
                    // 入力欄の内容領域をそのまま渡す。縦の位置は値と同じく記録したベースライン（innerMeta）
                    float phX = decor.bounds.px() + border.bwLeft() + 4;
                    ItemProps phEvents = passiveBorderEvents.copy();
                    phEvents.pointerEventsNone();
                    String phLang = box.style.typed().inherited.language;
                    if (phLang != null) {
                        phEvents.text(TextProps.font(400, false, 0f, null, io.github.bulixengine.core.text.model.FontStyle.NORMAL_STRETCH, phLang));
                    }
                    // UA の既定の色（#aaa）。LIMITATION(制約): ::placeholder の color は描画に届いていない（M2c で箱の木が
                    // ::placeholder の算出スタイルを持たなくなってから既定の色だけ。4c-1a で読まない口を消した）
                    int placeholderColor = DEFAULT_PLACEHOLDER_COLOR;
                    long phKey = PaintSupport.partKey(box, PaintKeys.PART_PLACEHOLDER);
                    addElement(elements, ElementType.TEXT, phX, innerY, innerW, innerH, placeholderText, placeholderColor, 0x00000000, phEvents, 0, 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE, innerMeta, phKey);
                }
            }
        }
    }

    /** 1 行の入力欄: 背景の矩形と欄の文字（{@link TextBlock#FIELD}）の 1 項目と、枠。 */
    void drawBorderedControl(OpList elements, String id, SceneLayer box,
                                     float innerX, float innerY, float innerW, float innerH, String text, int color, int bgColor, int fallbackRadius,
                                     ItemProps fieldEvents, ItemProps passiveBorderEvents,
                                     BorderSpec border, RenderMeta baseMeta, RenderMeta innerMeta, float rOff,
                                     int transDur, AnimationSpec colorBgAnim) {
        long ctrlKey = PaintSupport.partKey(box, PaintKeys.PART_INPUT);
        if (border.useRoundedBorder()) {
            decor.drawRoundedBorder(elements, id, box, passiveBorderEvents, border, baseMeta, transDur);
            addElement(elements, ElementType.RECT, innerX, innerY, innerW, innerH, text, color, bgColor, fieldEvents, fallbackRadius, 1f, 0, 0, 1f, 1f, 0, transDur, colorBgAnim, innerMeta, ctrlKey);
        } else {
            addElement(elements, ElementType.RECT, decor.bounds.px(), decor.bounds.py(), box.w, box.h, text, color, bgColor, fieldEvents, fallbackRadius, 1f, 0, 0, 1f, 1f, 0, transDur, colorBgAnim, baseMeta, ctrlKey);
            if (border.hasBorder()) decor.drawStraightBorders(elements, id, box, rOff, passiveBorderEvents, border, baseMeta, transDur);
        }
    }

    /** {@code accent-color}（部品の強調色。{@link NativeControls} が読む）。auto（UA の既定）なら null。 */
    static Integer accentColor(SceneLayer box, int textColor) {
        Style st = box.style.typed();
        return st.hasAccentColor() ? st.accentColor(textColor) : null;
    }

    /** 部品の欄の文字の並べ方 {@code block} を載せた写し（ほかの付帯情報は変えない）。 */
    private static ItemProps field(ItemProps events, TextBlock block) {
        ItemProps p = events.copy();
        TextProps t = p.text();
        return p.text((t != null ? t : TextProps.DEFAULT).withBlock(block));
    }

    /**
     * fieldset の背景と枠線（HTML §15.3.13）。legend が上の枠線より高ければ、枠線を legend の中央の高さへ下げ、
     * 背景もそこから塗る。枠線は legend の後ろ（legend の border box の横幅）を描かない。
     *
     * 下げた矩形で描くために、描く間だけ箱の y と高さを差し替える（背景・画像・内側の影・枠線の描き方は
     * どれも箱の矩形を読むので、普通の箱と同じ道を通す）。
     */
    void drawFieldsetElement(OpList elements, SceneLayer box, String id, int color, int bgColor, int fallbackRadius,
                                     Corners radii, ClipRect normalizedClip, float fontHVal, float ox, float oy,
                                     ItemProps partsEvents, ItemProps passiveBorderEvents,
                                     BorderSpec border, RenderMeta baseMeta, float rOff,
                                     int transDur, AnimationSpec colorBgAnim, List<BoxDecorations.Shadow> shadows) {
        SceneLayer legend = PaintSupport.renderedLegend(box, null);
        float shift = legend == null ? 0 : Math.max(0, (legend.h - box.bT) / 2);
        decor.withBounds(box, decor.bounds.px(), decor.bounds.py() + shift, box.w, Math.max(0, box.h - shift), false,
                () -> decor.drawDefaultBlockElement(elements, box, id, color, bgColor, fallbackRadius, radii, normalizedClip, fontHVal, ox, oy,
                        partsEvents, passiveBorderEvents, border, baseMeta, rOff, transDur, colorBgAnim, shadows));
    }

    /** 箱の {@code object-position} を要素の字の大きさとビューポートで解いた置き場所（M9-3B ②）。 */
    private ObjectPosition objectPosition(SceneLayer box) {
        return ObjectPosition.of(box.style.typed().visual.objectPosition, decor.rootW(), decor.rootH(),
                box.style.fontSizePx(), box.style.rootFontSizePx());
    }
}
