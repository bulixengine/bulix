package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.paint.scene.SceneLayer;
import com.nishiyu.enderframelib.core.css.ComputedStyle;
import com.nishiyu.enderframelib.core.css.LengthResolver;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.model.AnimationSpec;
import com.nishiyu.enderframelib.core.css.model.CssKeywords;
import com.nishiyu.enderframelib.core.css.model.Keyframes;
import com.nishiyu.enderframelib.core.dom.node.ElementTraits;
import com.nishiyu.enderframelib.core.paint.BoxAnimation.TransitionSpec;
import com.nishiyu.enderframelib.core.paint.BoxDecorationPainter.BorderSpec;
import com.nishiyu.enderframelib.core.paint.model.ClipRect;
import com.nishiyu.enderframelib.core.paint.model.Corners;
import com.nishiyu.enderframelib.core.paint.model.PaintKeys;
import com.nishiyu.enderframelib.core.paint.model.ElementType;
import com.nishiyu.enderframelib.core.paint.model.LayerSpec;
import com.nishiyu.enderframelib.core.paint.model.RenderMeta;
import com.nishiyu.enderframelib.core.replaced.ReplacedElements;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static com.nishiyu.enderframelib.core.paint.BoxAnimation.applyTransitionEvents;
import static com.nishiyu.enderframelib.core.paint.BoxAnimation.parseTransitionSpec;
import static com.nishiyu.enderframelib.core.paint.ControlPainter.isPlainRange;
import static com.nishiyu.enderframelib.core.paint.ControlPainter.isPlainToggle;
import static com.nishiyu.enderframelib.core.paint.ControlPainter.rangeData;
import static com.nishiyu.enderframelib.core.paint.PaintSupport.addElement;
import static com.nishiyu.enderframelib.core.paint.PaintSupport.isInvisible;
import static com.nishiyu.enderframelib.core.paint.PaintSupport.parseFloatAttr;
import static com.nishiyu.enderframelib.core.paint.PaintSupport.resolveLiveInputValue;

/**
 * 箱 1 つ自身の描画項目（節の錨・背景・枠線・影・部品・文字の行）を作る（M2c ②。旧 {@code DisplayListBuilder} の箱ごとの描画を
 * 取り出したもの）。読むのは {@link SceneLayer}（描画用の木の見え方）だけで、描く順・クリップ・記憶は呼び出し側（{@code TreePainter}）が
 * 決める。
 *
 * <p>部品の ID の通し番号 {@link #fragIds} は呼び出し側が箱ごとに 0 にする（他の箱の増減に左右されない）。</p>
 */
final class BoxItemPainter {
    int rootW, rootH;
    /** 箱の部品の ID に振る通し番号（{@link BoxDecorationPainter} と共有）。 */
    final AtomicInteger fragIds;
    final BoxAnimation anim;
    final BoxDecorationPainter decor;
    private final ControlPainter controls;
    /** 文字の行の項目を作る道具。 */
    private final TextRunPainter text = new TextRunPainter(this);
    private final ItemProps scratchAnchorProps = new ItemProps();
    private final ItemProps scratchPartsProps = new ItemProps();
    private final ItemProps scratchPassiveProps = new ItemProps();
    private final int[] scratchRawRadii = new int[4];

    BoxItemPainter(int rootW, int rootH, Map<String, Keyframes> keyframes, AtomicInteger fragIds) {
        this.rootW = rootW;
        this.rootH = rootH;
        this.fragIds = fragIds;
        this.anim = new BoxAnimation(rootW, rootH, keyframes);
        this.decor = new BoxDecorationPainter(rootW, rootH, fragIds);
        this.controls = new ControlPainter(decor);
    }

    /** ビューポートの大きさ（{@code vw} などの基準）が変わった。 */
    void setViewport(int rootW, int rootH) {
        this.rootW = rootW;
        this.rootH = rootH;
        anim.setViewport(rootW, rootH);
        decor.setViewport(rootW, rootH);
    }

    private static final Object UNSCALED_CORNERS_KEY = new Object();

    /**
     * 読み取り専用の丸め済み {@link Corners}。縮めない絶対の長さの半径（{@link LengthResolver#unscaledCornerRadii}）ならスタイルごとに
     * 1 度だけ作った値（スタイルだけで決まる。M3f-3）、それ以外は箱の寸法で解いた半径から作る。
     */
    private static Corners cornersShared(ComputedStyle style, float w, float h, float rootW, float rootH) {
        if (!LengthResolver.hasNonZeroCornerRadius(style)) return Corners.ZERO;
        float[] r = LengthResolver.cornerRadiiXYShared(style, w, h, rootW, rootH);
        if (r == LengthResolver.unscaledCornerRadii(style)) {
            return style.paintMemoSelf(UNSCALED_CORNERS_KEY, st -> Corners.ofFloatXY(LengthResolver.unscaledCornerRadii(st)));
        }
        return Corners.ofFloatXY(r);
    }

    /** 段組の列で切り出した断片は、切り口に接する角を直角にする（{@code box-decoration-break: slice}。M8-7）。 */
    private static Corners sliceCorners(SceneLayer box, Corners c) {
        if (c == Corners.ZERO || box.frag == null) return c;
        Corners k = c.keeping(SceneLayer.sliceKeep(box.frag));
        return k.equals(Corners.ZERO) ? Corners.ZERO : k;
    }

    /** マスクの文字に描く子孫の文字の層と、その原点の節の左上（{@link #drawMask}。走査の側が描く順に集める）。 */
    record MaskText(SceneLayer layer, float originX, float originY) { }

    /**
     * 箱の {@code mask-image} のレイヤーを項目にして足す（背景画像と同じ手順。クリップは箱の外へは出さない）。{@code ownNode} は箱の項目が
     * 自分の節を原点にする（親相対）か。{@code background-clip: text} なら、{@code texts}（子孫の文字の層を描く順に）を白い文字で出す。
     */
    void drawMask(OpList elements, SceneLayer box, float x, float y, boolean ownNode, List<MaskText> texts) {
        long savedOrigin = elements.saveOrigin();
        if (ownNode) elements.originSelf();
        decor.bounds.place(box, x, y, 0f, 0f);
        try {
            Corners radii = sliceCorners(box, cornersShared(box.style, box.w, box.h, rootW, rootH));
            int[] rawRadii;
            if (radii == Corners.ZERO) {
                rawRadii = Corners.ZERO_RAW;
            } else {
                rawRadii = scratchRawRadii;
                rawRadii[0] = Math.min(radii.topLeft(), radii.topLeftV());
                rawRadii[1] = Math.min(radii.topRight(), radii.topRightV());
                rawRadii[2] = Math.min(radii.bottomRight(), radii.bottomRightV());
                rawRadii[3] = Math.min(radii.bottomLeft(), radii.bottomLeftV());
            }
            int color = box.style.typed().inheritedPaint.color;
            BorderSpec border = decor.parseBorderSpec(box, rawRadii, radii, color);
            float fontHVal = Math.max(1.0f, box.style.fontSizePx());
            decor.drawMaskLayers(elements, box, box.key(), null, radii, border, fontHVal, 0.5f, 0.5f);
            if (BoxDecorations.clipsText(box.style)) {
                // background-clip: text: 子孫の文字を白（不透明）で出す。これがマスクになり、箱の背景が文字の形だけに残る
                ItemProps textEvents = ItemProps.parent(box.key());
                textEvents.pointerEventsNone();
                suppressTextShadow = true;
                try {
                    for (MaskText t : texts) {
                        float fontH = Math.max(1f, t.layer().style.fontSizePx());
                        text.drawTextNodeElement(elements, t.layer(), t.originX(), t.originY(), box.key(), 0xFFFFFFFF, 0, null, fontH,
                                0.5f, 0.5f, textEvents, 0, AnimationSpec.NONE);
                    }
                } finally {
                    suppressTextShadow = false;
                }
            }
        } finally {
            elements.restoreOrigin(savedOrigin);
            decor.bounds.clear();
        }
    }

    /**
     * {@code ::backdrop}（旧 {@code PaintOrder.drawBackdrop} の移植）: 背景色の矩形をビューポート全面に置く（固定配置の箱と同じく
     * スクロールしない。クリップは掛けない）。色か不透明度が 0 なら何も出さない。
     */
    void drawBackdrop(OpList elements, SceneLayer box, com.nishiyu.enderframelib.core.css.Style bd, boolean ownNode) {
        int color = bd.backgroundColor();
        float opacity = com.nishiyu.enderframelib.core.css.Style.num(bd.visual.opacity, 1.0f);
        if ((color >>> 24) == 0 || opacity <= 0f) return;
        long savedOrigin = elements.saveOrigin();
        if (ownNode) elements.originSelf();
        try {
            String key = box.key();
            int handle = box.node != null ? box.node.paintHandle() : 0;
            ItemProps props = new ItemProps().parentId(key, handle > 0 ? PaintKeys.nodeKeyOf(handle) : 0L);
            PaintSupport.addElement(elements, ElementType.RECT, 0, 0, rootW, rootH, "", 0, color, props, 0,
                    opacity, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE, null, PaintSupport.partKey(box, com.nishiyu.enderframelib.core.paint.model.PaintParts.BACKDROP));
        } finally {
            elements.restoreOrigin(savedOrigin);
        }
    }

    /** 文字の影を出さない（マスクに影が混ざらないように）。 */
    private boolean suppressTextShadow;

    boolean suppressTextShadow() { return suppressTextShadow; }

    private static RenderMeta meta(ClipRect clipRect, Corners borderRadii, float fontHeight, float lineHeight,
                                   float originX, float originY, int itemCount, boolean interactiveState) {
        return new RenderMeta(clipRect, borderRadii, null, fontHeight, 0f, lineHeight, originX, originY,
                itemCount, interactiveState, null);
    }

    /**
     * 箱 1 つ自身の項目（節の錨・背景・枠線・部品・文字）を {@code elements} へ足す（M3b-4c-1a: 読むのは層 {@code box} の値と、明示した
     * 置き場所だけ。層の記憶は層を位置 0・原点の節 0 に置いて作る）。
     *
     * @param x                層の左上（項目の座標の空間）
     * @param y                同じく上
     * @param originX          層の原点の節（文字・インラインの断片の座標の基準）の左上。無ければ 0
     * @param originY          同じく上
     * @param hasOriginNode    項目の座標の原点にする祖先の節があるか（親相対のとき。無ければ絶対座標）
     * @param ownNode          箱の項目が自分の節を原点にする（親相対で、自分の節を持つ）か
     * @param canvasBackground 背景をキャンバスに譲った要素（html か body）か（自分の箱には背景色を描かない）
     */
    void drawBox(OpList elements, SceneLayer box, float x, float y, float originX, float originY,
                 ClipRect clipRect, String parentId, boolean hasOriginNode, boolean ownNode, boolean canvasBackground) {
        decor.bounds.place(box, x, y, originX, originY);
        try {
            drawPlacedBox(elements, box, clipRect, parentId, hasOriginNode, ownNode, canvasBackground);
        } finally {
            decor.bounds.clear();
        }
    }

    private void drawPlacedBox(OpList elements, SceneLayer box, ClipRect clipRect, String parentId,
                               boolean hasOriginNode, boolean ownNode, boolean canvasBackground) {
        Corners radii = sliceCorners(box, cornersShared(box.style, box.w, box.h, rootW, rootH));
        // 円しか持たない所（インラインの断片・円判定）には、横と縦の小さい方の円で近似した半径を渡す
        int[] rawRadii;
        if (radii == Corners.ZERO) {
            rawRadii = Corners.ZERO_RAW;
        } else {
            rawRadii = scratchRawRadii;
            rawRadii[0] = Math.min(radii.topLeft(), radii.topLeftV());
            rawRadii[1] = Math.min(radii.topRight(), radii.topRightV());
            rawRadii[2] = Math.min(radii.bottomRight(), radii.bottomRightV());
            rawRadii[3] = Math.min(radii.bottomLeft(), radii.bottomLeftV());
        }
        int fallbackRadius = radii.topLeft();
        float rOff = Math.min(fallbackRadius, Math.min(box.w, box.h) / 2);

        Style st = box.style.typed();
        // 何が壊れていたか: 以前は 0x00000000 をオフホワイトに書き換えていたので、color: transparent の文字が
        // 白で描かれていた。color は継承するので、宣言の無い箱にも親か初期値（black）が届いている
        int color = st.inheritedPaint.color;

        // 背景色と画像のレイヤーは別物（色はいちばん下）。background ショートハンドは算出の段で
        // ロングハンドに展開済み。キャンバスに背景を譲った要素は色を描かない
        int bgColor = canvasBackground ? 0x00000000 : st.backgroundColor();

        String id = box.key();

        float opacity = Style.num(st.visual.opacity, 1.0f);
        float[] tr = anim.transformOf(box);
        float tx = tr[0] + parseFloatAttr(box.values().attrs(), "data-pan-x", 0f);
        float ty = tr[1] + parseFloatAttr(box.values().attrs(), "data-pan-y", 0f);
        float zoom = parseFloatAttr(box.values().attrs(), "data-zoom", 1.0f);
        float sx = tr[2] * zoom;
        float sy = tr[3] * zoom;
        float rot = tr[4];

        TransitionSpec transSpec = parseTransitionSpec(box.style);
        AnimationSpec animDef = anim.parseAnimationDef(box.style, box.w, box.h, color, bgColor);
        AnimationSpec colorBgAnim = animDef.isEmpty() ? AnimationSpec.NONE : animDef.withChannels(AnimationSpec.CH_COLOR | AnimationSpec.CH_BG_COLOR);
        int transDur = transSpec.durationMs();
        boolean interactive = box.interactive();

        float ox = 0.5f, oy = 0.5f;
        ItemProps anchorEvents = scratchAnchorProps.reset();
        if (parentId != null) anchorEvents.parentId(parentId);
        if (tr.length > 5 && tr[5] != 0f) anchorEvents.skew(tr[5]);
        applyTransitionEvents(anchorEvents, transSpec);
        if (st.visual.transformOrigin != null) {
            float[] origin = st.visual.transformOrigin.fractions(box.w, box.h, rootW, rootH, st.inherited.fontSize, st.inherited.rootFontSizePx);
            ox = origin[0];
            oy = origin[1];
        }

        // 算出済みの font-size をそのまま運ぶ。描画側は書体の em からの倍率に直す。
        // 以前は 16 倍した「倍率」を渡し、描画側が 12 で割るという二重の換算だった。
        float fontHVal = Math.max(1.0f, st.inherited.fontSize);
        int itemCount = (int) parseFloatAttr(box.values().attrs(), "data-count", 1f);

        boolean pointerEventsNone = st.inheritedPaint.pointerEvents == CssKeywords.PointerEvents.NONE;
        if (pointerEventsNone) anchorEvents.pointerEventsNone();

        boolean useRel = ownNode;
        if (useRel) anchorEvents.relativeOrigin();
        ClipRect normalizedClip = clipRect;
        RenderMeta anchorMeta = meta(normalizedClip, radii, fontHVal, box.lineHeight, ox, oy,
                itemCount, interactive);
        long nodeKey = PaintSupport.partKey(box, PaintKeys.PART_NODE);
        long savedOrigin = elements.saveOrigin();
        elements.originNode(hasOriginNode);
        try {
            addElement(elements, ElementType.NODE, decor.bounds.px(), decor.bounds.py(), box.w, box.h, "", color, bgColor, anchorEvents, 0, opacity, tx, ty, sx, sy, rot, transDur, animDef, anchorMeta, nodeKey);
            elements.markAnchor();

            // visibility: hidden の箱は場所だけを取る。錨（NODE）は子孫の変形と不透明度の親として残す
            // 何が壊れていたか: 以前は visibility を読んでおらず、hidden の箱が描かれクリックも受けていた
            if (isInvisible(box) || box.isEmptyCellHidden()) return;

            if (useRel) elements.originSelf();

            ItemProps partsEvents = ItemProps.populateForParts(scratchPartsProps, box, id, transSpec, null);
            if (pointerEventsNone) partsEvents.pointerEventsNone();
            if ("#text".equals(box.tag)) {
                // 祖先の文字色のアニメーションは祖先を読むので、組み立てで解く（M3b-4a。4c-1a から毎フレーム作る箱も同じ）
                AnimationSpec own = animDef.withChannels(AnimationSpec.CH_COLOR);
                AnimationSpec textAnim = own.isEmpty() ? OpList.TEXT_COLOR_ANIM_FROM_ANCESTORS : own;
                text.drawTextNodeElement(elements, box, decor.bounds.runsOriginX(), decor.bounds.runsOriginY(), id, color, bgColor, normalizedClip,
                        fontHVal, ox, oy, partsEvents, transDur, textAnim);
                return;
            }
            ItemProps passiveBorderEvents = ItemProps.populateForPassiveBorder(scratchPassiveProps, id, nodeKey, transSpec);
            // 何が壊れていたか: 以前は pointer-events を部品に載せていなかったので、ヒットテストの
            // pointer-events: none の判定は常に偽だった
            if (pointerEventsNone) {
                passiveBorderEvents.pointerEventsNone();
            }

            if (elements.runsOf(box).runCount() > 0 && !ElementTraits.isNonFragmented(box.tag) && !ReplacedElements.isHost(box.tag)
                && !PaintSupport.atomicInline(box) && !ReplacedElements.isReplacedTag(box.tag)) {
                decor.drawInlineFragments(elements, box, id, color, bgColor, rawRadii, normalizedClip, fontHVal, ox, oy, itemCount, interactive,
                        partsEvents, passiveBorderEvents, transDur, colorBgAnim);
                return;
            }

            RenderMeta baseMeta = meta(normalizedClip, radii, fontHVal, box.lineHeight, ox, oy,
                    itemCount, interactive);

            List<BoxDecorations.Shadow> shadows = BoxDecorations.parseBoxShadows(st.visual.boxShadow, color,
                    rootW, rootH, st.inherited.fontSize, st.inherited.rootFontSizePx);
            decor.drawOuterShadows(elements, box, id, shadows, radii, normalizedClip, fontHVal, ox, oy);

            BorderSpec border = decor.parseBorderSpec(box, rawRadii, radii, color);
            RenderMeta innerMeta = border.innerRadii().equals(radii)
                    ? baseMeta
                    : meta(normalizedClip, border.innerRadii(), fontHVal, box.lineHeight, ox, oy,
                            itemCount, interactive);

            switch (box.tag) {
                case "img", "video", "audio" -> controls.drawMediaElement(elements, box, id, color, bgColor, fallbackRadius, radii, normalizedClip, fontHVal, ox, oy, partsEvents, passiveBorderEvents, border, baseMeta, innerMeta, rOff, transDur, colorBgAnim);
                case "progress", "meter" -> {
                    String val = box.values().attrs().getOrDefault("value", "0");
                    String min = box.values().attrs().getOrDefault("min", "0");
                    String max = box.values().attrs().getOrDefault("max", "100");
                    // 何が壊れていたか: ここが RANGE を出していたため、progress / meter が
                    // つまみ付きのスライダーとして描かれていた。進捗バーの描画実装
                    // (ControlElementRenderer.renderProgressElement) は呼ばれない死にコードだった。
                    long progressKey = PaintSupport.partKey(box, PaintKeys.PART_PROGRESS);
                    addElement(elements, ElementType.PROGRESS, decor.bounds.px(), decor.bounds.py(), box.w, box.h, val + ":" + min + ":" + max, color, bgColor, partsEvents, fallbackRadius, 1f, 0, 0, 1f, 1f, 0, transDur, colorBgAnim, baseMeta, progressKey);
                }
                case "svg" -> controls.drawSvgElement(elements, box, id, color, bgColor, fallbackRadius, partsEvents, passiveBorderEvents, border, baseMeta, innerMeta, rOff, transDur, colorBgAnim);
                case "canvas" -> controls.drawCanvasElement(elements, box, id, color, bgColor, fallbackRadius, partsEvents, passiveBorderEvents, border, baseMeta, innerMeta, rOff, transDur, colorBgAnim);
                case "textarea" -> controls.drawTextareaElement(elements, box, id, color, bgColor, fallbackRadius, partsEvents, passiveBorderEvents, border, baseMeta, innerMeta, rOff, transDur, colorBgAnim);
                case "select" -> controls.drawSelectElement(elements, box, id, color, bgColor, fallbackRadius, partsEvents, passiveBorderEvents, border, baseMeta, innerMeta, rOff, transDur, colorBgAnim);
                case "input" -> {
                    if (isPlainRange(box)) {
                        // appearance: none のレンジは作者の CSS で描いた箱に、つまみ（::-webkit-slider-thumb は部品のまま）だけを重ねる
                        decor.drawDefaultBlockElement(elements, box, id, color, bgColor, fallbackRadius, radii, normalizedClip, fontHVal, ox, oy, partsEvents, passiveBorderEvents, border, baseMeta, innerMeta, rOff, transDur, colorBgAnim, shadows);
                        controls.drawNativeRange(elements, box, id, rangeData(box, resolveLiveInputValue(id, box.values().attrs().getOrDefault("value", ""))),
                                color, false, partsEvents, border, baseMeta, transDur, colorBgAnim);
                    } else if (isPlainToggle(box)) {
                        // appearance: none のチェックボックス・ラジオボタンは普通の箱（作者の枠線・背景だけで描き、印は無い）
                        decor.drawDefaultBlockElement(elements, box, id, color, bgColor, fallbackRadius, radii, normalizedClip, fontHVal, ox, oy, partsEvents, passiveBorderEvents, border, baseMeta, innerMeta, rOff, transDur, colorBgAnim, shadows);
                    } else {
                        controls.drawInputElement(elements, box, id, color, bgColor, fallbackRadius, fontHVal, partsEvents, passiveBorderEvents, border, baseMeta, innerMeta, rOff, transDur, colorBgAnim);
                    }
                }
                case "fieldset" -> controls.drawFieldsetElement(elements, box, id, color, bgColor, fallbackRadius, radii, normalizedClip, fontHVal, ox, oy, partsEvents, passiveBorderEvents, border, baseMeta, innerMeta, rOff, transDur, colorBgAnim, shadows);
                default -> {
                    if (ReplacedElements.isHostScene(box.tag)) {
                        controls.drawSceneElement(elements, box, id, color, bgColor, fallbackRadius, partsEvents, passiveBorderEvents, border, baseMeta, innerMeta, rOff, transDur, colorBgAnim);
                    } else if (ReplacedElements.isHostImageLike(box.tag)) {
                        controls.drawMediaElement(elements, box, id, color, bgColor, fallbackRadius, radii, normalizedClip, fontHVal, ox, oy, partsEvents, passiveBorderEvents, border, baseMeta, innerMeta, rOff, transDur, colorBgAnim);
                    } else if (TablePartBackground.cells(box) instanceof float[] cells) { // 行・行グループの背景はセルの中だけ（M8-9 ④）
                        TablePartBackground.draw(decor, elements, box, id, color, bgColor, normalizedClip, radii, border, fontHVal, ox, oy, partsEvents,
                                passiveBorderEvents, baseMeta, transDur, colorBgAnim, cells);
                    } else {
                        decor.drawDefaultBlockElement(elements, box, id, color, bgColor, fallbackRadius, radii, normalizedClip, fontHVal, ox, oy, partsEvents, passiveBorderEvents, border, baseMeta, innerMeta, rOff, transDur, colorBgAnim, shadows);
                    }
                }
            }
            decor.drawColumnRules(elements, box, id, color, passiveBorderEvents, innerMeta, transDur);
            decor.drawFirstLineBackground(elements, box, id, color, partsEvents, innerMeta, transDur);
            decor.drawOutline(elements, box, id, color, passiveBorderEvents, baseMeta, transDur);
        } finally {
            elements.restoreOrigin(savedOrigin);
        }
    }
}
