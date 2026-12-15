package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.dom.element.ControlKind;
import com.nishiyu.enderframelib.core.dom.element.ElementRole;
import com.nishiyu.enderframelib.core.paint.scene.SceneLayer;
import com.nishiyu.enderframelib.core.media.ImageChoice;
import com.nishiyu.enderframelib.core.css.SourceSizes;
import com.nishiyu.enderframelib.core.css.model.AnimationSpec;
import com.nishiyu.enderframelib.core.dom.element.CustomElementPainter;
import com.nishiyu.enderframelib.core.raster.svg.SvgSnapshot;
import com.nishiyu.enderframelib.core.css.ColorParser;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.model.AnimationSpec;
import com.nishiyu.enderframelib.core.paint.model.ObjectPosition;
import com.nishiyu.enderframelib.core.paint.model.ClipRect;
import com.nishiyu.enderframelib.core.paint.model.Corners;
import com.nishiyu.enderframelib.core.paint.model.ElementType;
import com.nishiyu.enderframelib.core.paint.model.ImageFitMode;
import com.nishiyu.enderframelib.core.paint.model.PaintKeys;
import com.nishiyu.enderframelib.core.paint.model.TextBlock;
import com.nishiyu.enderframelib.core.paint.model.TextProps;

import com.nishiyu.enderframelib.core.scene3d.Scene3DTags;
import java.util.List;
import java.util.Locale;
import com.nishiyu.enderframelib.core.raster.svg.SvgImage;
import com.nishiyu.enderframelib.core.paint.model.*;
import static com.nishiyu.enderframelib.core.paint.PaintSupport.addElement;
import static com.nishiyu.enderframelib.core.paint.PaintSupport.resolveLiveInputValue;
import com.nishiyu.enderframelib.core.paint.BoxDecorationPainter.BorderSpec;

/**
 * フォームの部品・メディア・シーン・フィールドセットを描画項目にする。枠や背景は {@link BoxDecorationPainter} に任せる。部品は原始的な命令だけを出す
 * （欄の文字は矩形の項目の文字と並べ方 {@link TextBlock}、UA の部品の印・溝・値は {@link NativeControls} の図形。M9-3C ②）。
 */
final class ControlPainter {
    private final BoxDecorationPainter decor;

    ControlPainter(BoxDecorationPainter decor) {
        this.decor = decor;
    }

    void drawSceneElement(OpList elements, SceneLayer box, String id, int color, int bgColor, int fallbackRadius,
                                  ItemProps partsEvents, ItemProps passiveBorderEvents,
                                  BorderSpec border, RenderMeta baseMeta, RenderMeta innerMeta, float rOff,
                                  int transDur, AnimationSpec colorBgAnim) {
        decor.drawBorder(elements, id, box, rOff, passiveBorderEvents, border, baseMeta, transDur);
        float innerX = decor.bounds.px() + border.bwLeft();
        float innerY = decor.bounds.py() + border.bwTop();
        float innerW = Math.max(0, box.w - border.bwLeft() - border.bwRight());
        float innerH = Math.max(0, box.h - border.bwTop() - border.bwBottom());

        ItemProps sceneEvents = partsEvents.copy();
        if (box.values().attrs().containsKey("data-blocks")) sceneEvents.put("data-blocks", box.values().attrs().get("data-blocks"));
        if (box.values().attrs().containsKey("slice-y")) sceneEvents.put("data-slice-y", box.values().attrs().get("slice-y"));
        else if (box.values().attrs().containsKey("data-slice-y")) sceneEvents.put("data-slice-y", box.values().attrs().get("data-slice-y"));
        if (box.values().attrs().containsKey("auto-rotate")) sceneEvents.put("data-auto-rotate", box.values().attrs().get("auto-rotate"));

        if (box.def.role() == ElementRole.SCENE) {
            // ビルトイン 3D ビューポート: バックエンドが Scene3DWorld を引くための識別（nodeId）と種類
            sceneEvents.put(Scene3DTags.KIND_ATTR, Scene3DTags.KIND_3D);
            sceneEvents.put(Scene3DTags.WORLD_ATTR, Long.toString(box.node.nodeId()));
            String orbit = box.values().attrs().get("data-orbit");
            if (orbit != null && (orbit.isEmpty() || orbit.equalsIgnoreCase("true") || orbit.equals("1"))) {
                sceneEvents.put(Scene3DTags.ORBIT_ATTR, "true");
            }
        }
        long sceneKey = PaintSupport.partKey(box, PaintKeys.PART_SCENE);
        addElement(elements, ElementType.SCENE, innerX, innerY, innerW, innerH, id, color, bgColor, sceneEvents, fallbackRadius, 1f, 0, 0, 1f, 1f, 0, transDur, colorBgAnim, innerMeta, sceneKey);
    }

    void drawMediaElement(OpList elements, SceneLayer box, String id, int color, int bgColor, int fallbackRadius,
                                  Corners radii, ClipRect normalizedClip, float fontHVal, float ox, float oy,
                                  ItemProps partsEvents, ItemProps passiveBorderEvents,
                                  BorderSpec border, RenderMeta baseMeta, RenderMeta innerMeta, float rOff,
                                  int transDur, AnimationSpec colorBgAnim) {
        Style st = box.style.typed();
        // img は srcset / sizes から密度に合う候補を選ぶ（無ければ src）
        ImageChoice chosen = box.def.role() == ElementRole.IMG
                ? SourceSizes.forImg(box.values().attrs(), decor.rootW(), decor.rootH(), decor.devicePixelRatio()) : null;
        String src = Style.or(st.rare.src, chosen != null ? chosen.url() : box.values().attrs().getOrDefault("src", ""));
        com.nishiyu.enderframelib.core.dom.element.CustomElementPainter hostPainter = box.def.host();
        if (hostPainter != null) src = hostPainter.resolveSrc(box.values().attrs(), src);

        boolean gif = box.def.role() == ElementRole.IMG && isRemoteGif(src);
        ElementType type = box.def.mediaPlayer() || gif ? ElementType.VIDEO : ElementType.IMAGE;
        ItemProps mediaEvents = partsEvents;
        if (type == ElementType.VIDEO) {
            mediaEvents = partsEvents.copy();
            // GIF は音の無い繰り返しの動画として扱う。video / audio は属性で決める
            if (gif || box.values().attrs().containsKey("loop")) mediaEvents.put("media-loop", "1");
            if (gif || box.values().attrs().containsKey("muted")) mediaEvents.put("media-muted", "1");
        }
        ImageFitMode fitMode = ImageFitMode.of(st.rare.objectFit);

        if (border.isCircle() && border.hasBorder()) {
            int thickness = border.maxThickness();
            String bData = thickness + ":" + border.bcTop() + "," + border.bcRight() + "," + border.bcBottom() + "," + border.bcLeft();
            CircleBorderSpec cbSpec = new CircleBorderSpec(thickness, border.bcTop(), border.bcRight(), border.bcBottom(), border.bcLeft());
            long cbKey = PaintSupport.partKey(box, PaintKeys.PART_CIRCLE_BORDER);
            addElement(elements, ElementType.CIRCLE_BORDER, decor.bounds.px(), decor.bounds.py(), box.w, box.h, bData, 0, 0, passiveBorderEvents, 0, 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE,
                    new RenderMeta(normalizedClip, radii, cbSpec, fontHVal, ox, oy, 1, false), cbKey);
        } else {
            decor.drawBorder(elements, id, box, rOff, passiveBorderEvents, border, baseMeta, transDur);
        }

        float innerX = decor.bounds.px() + border.bwLeft();
        float innerY = decor.bounds.py() + border.bwTop();
        float innerW = Math.max(0, box.w - border.bwLeft() - border.bwRight());
        float innerH = Math.max(0, box.h - border.bwTop() - border.bwBottom());

        // SVG は固有サイズ（viewBox）の縦横比で、描く大きさのビットマップにしてから置く。届くまでは何も描かない
        if (box.def.role() == ElementRole.IMG && SvgImage.looksLikeSvg(src)) {
            SvgImage svg = PaintServices.svg(src);
            src = svg == null ? "" : RasterPainting.svgSrc(svg.snapshot(), svg.width(), svg.height(), fitMode, innerW, innerH, color, decor.devicePixelRatio());
        }
        ItemProps imageEvents = mediaEvents;
        ObjectPosition position = objectPosition(box);
        if (position != ObjectPosition.CENTER) imageEvents = mediaEvents.copy().objectPosition(position);
        String hitAlpha = box.values().attrs().get("data-hit-alpha");
        if (hitAlpha != null && (box.def.role() == ElementRole.IMG)) {
            // 透明な部分のクリックを下へ通す（既定の閾値は半透明 = 128。値で 0〜255 を指定できる）
            if (imageEvents == mediaEvents) imageEvents = mediaEvents.copy();
            imageEvents.put("hit-alpha", hitAlpha.isBlank() ? "128" : hitAlpha.trim());
        }
        long mediaKey = PaintSupport.partKey(box, PaintKeys.PART_MEDIA);
        addElement(elements, type, fitMode, innerX, innerY, innerW, innerH, src, color, bgColor, imageEvents, fallbackRadius, 1f, 0, 0, 1f, 1f, 0, transDur, colorBgAnim, innerMeta, mediaKey);
    }

    /** 動画デコーダで再生する GIF（パスが .gif の http(s) URL）。それ以外は従来どおり静止画。 */
    static boolean isRemoteGif(String src) {
        if (src == null || !(src.startsWith("https://") || src.startsWith("http://"))) return false;
        int end = src.length();
        int cut = src.indexOf('?');
        if (cut >= 0) end = cut;
        cut = src.indexOf('#');
        if (cut >= 0 && cut < end) end = cut;
        return src.substring(0, end).toLowerCase(java.util.Locale.ROOT).endsWith(".gif");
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
        String src = svg == null ? "" : RasterPainting.svgSrc(svg, innerW, innerH, ImageFitMode.FILL, innerW, innerH, color, decor.devicePixelRatio());
        long svgKey = PaintSupport.partKey(box, com.nishiyu.enderframelib.core.paint.model.PaintParts.SVG);
        addElement(elements, ElementType.IMAGE, ImageFitMode.FILL, innerX, innerY, innerW, innerH, src, color, bgColor,
                partsEvents, fallbackRadius, 1f, 0, 0, 1f, 1f, 0, transDur, colorBgAnim, innerMeta, svgKey);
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
        // canvas の画素の大きさは width / height 属性（既定 300×150）。内容ボックスへは object-fit で収める
        ItemProps canvasEvents = partsEvents.copy();
        canvasEvents.put("canvas-width", box.values().attrs().getOrDefault("width", ""));
        canvasEvents.put("canvas-height", box.values().attrs().getOrDefault("height", ""));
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
        if (box.values().attrs().containsKey("data-syntax")) taEvents.put("data-syntax", box.values().attrs().get("data-syntax"));
        if (box.values().attrs().containsKey("data-line-numbers")) taEvents.put("data-line-numbers", box.values().attrs().get("data-line-numbers"));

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
                int swatchColor = ColorParser.parseColor(val.isEmpty() ? "#89b4fa" : val);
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
        String v = box.style.typed().inheritedPaint.accentColor;
        if (v == null) return null;
        v = v.trim();
        if (v.isEmpty() || "auto".equalsIgnoreCase(v)) return null;
        if ("currentcolor".equalsIgnoreCase(v)) return textColor;
        return ColorParser.isColor(v) ? ColorParser.parseColor(v) : null;
    }

    /** 値の属性 {@code val} の {@code min}〜{@code max} の中の割合（0〜1。読めない値は 50・0・100。範囲が空なら 0。{@link NativeControls} が読む）。 */
    static float valueRatio(String val, String min, String max) {
        float v = parseOr(val, 50f), lo = parseOr(min, 0f), hi = parseOr(max, 100f);
        return hi > lo ? Math.clamp((v - lo) / (hi - lo), 0f, 1f) : 0f;
    }

    /** {@code range} の値の割合（値が空なら中央。「値:最小:最大」の形なら値だけを読む）。 */
    static float rangeRatio(java.util.Map<String, String> attrs) {
        String val = attrs.getOrDefault("value", "");
        if (val.isEmpty()) val = "50";
        int colon = val.indexOf(':');
        if (colon > 0) val = val.substring(0, colon);
        return valueRatio(val, attrs.getOrDefault("min", "0"), attrs.getOrDefault("max", "100"));
    }

    private static float parseOr(String s, float fallback) {
        if (s == null || s.isEmpty()) return fallback;
        try {
            return Float.parseFloat(s.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** 部品の欄の文字の並べ方 {@code block} を載せた写し（{@code events} は変えない）。 */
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
                                     BorderSpec border, RenderMeta baseMeta, RenderMeta innerMeta, float rOff,
                                     int transDur, AnimationSpec colorBgAnim, List<BoxDecorations.Shadow> shadows) {
        SceneLayer legend = PaintSupport.renderedLegend(box, null);
        float shift = legend == null ? 0 : Math.max(0, (legend.h - box.bT) / 2);
        decor.withBounds(box, decor.bounds.px(), decor.bounds.py() + shift, box.w, Math.max(0, box.h - shift), false,
                () -> decor.drawDefaultBlockElement(elements, box, id, color, bgColor, fallbackRadius, radii, normalizedClip, fontHVal, ox, oy,
                        partsEvents, passiveBorderEvents, border, baseMeta, innerMeta, rOff, transDur, colorBgAnim, shadows));
    }

    /** 箱の {@code object-position} を要素の字の大きさとビューポートで解いた置き場所（M9-3B ②）。 */
    private ObjectPosition objectPosition(SceneLayer box) {
        return ObjectPosition.of(box.style.typed().visual.objectPosition, decor.rootW(), decor.rootH(),
                box.style.fontSizePx(), box.style.rootFontSizePx());
    }
}
