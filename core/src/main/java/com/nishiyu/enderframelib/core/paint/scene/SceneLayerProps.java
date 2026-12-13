package com.nishiyu.enderframelib.core.paint.scene;

import com.nishiyu.enderframelib.core.box.BoxKind;
import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.box.Display;
import com.nishiyu.enderframelib.core.box.DomValues;
import com.nishiyu.enderframelib.core.css.ComputedStyle;
import com.nishiyu.enderframelib.core.css.CssSyntax;
import com.nishiyu.enderframelib.core.css.LengthResolver;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.WillChange;
import com.nishiyu.enderframelib.core.css.VisualStyle;
import com.nishiyu.enderframelib.core.css.model.Overflow;
import com.nishiyu.enderframelib.core.css.model.Position;
import com.nishiyu.enderframelib.core.css.model.Visibility;
import com.nishiyu.enderframelib.core.dom.node.ElementTraits;
import com.nishiyu.enderframelib.core.media.ImageSources;
import com.nishiyu.enderframelib.core.paint.model.BlendMode;
import com.nishiyu.enderframelib.core.paint.model.ClipShape;
import com.nishiyu.enderframelib.core.paint.model.FilterOp;
import com.nishiyu.enderframelib.core.replaced.ReplacedElements;

import java.util.List;
import java.util.Locale;

/**
 * {@link SceneLayer} 1 つのスタイル派生値（重なりの種類・フラグ・クリップ・変形・合成効果・伝播層ビット）を
 * {@code (BoxNode, ComputedStyle, Display, 子の層)} から純粋に求める（M3b-2）。
 */
final class SceneLayerProps {
    private SceneLayerProps() { }

    record Computed(
            StackingKind kind,
            int zIndex,
            int layerFlags,
            int propagatedLayers,
            Transform2D transform,
            ClipShape clip,
            ClipShape corners,
            LayerEffects effects,
            StickyConstraint sticky
    ) { }

    static Computed compute(BoxNode lb, String tag, ComputedStyle style, Display display,
                            float w, float h, float bT, float bR, float bB, float bL, float pT, float pR, float pB, float pL,
                            float mT, float mR, float mB, float mL,
                            boolean anonymous, boolean interactive,
                            boolean parentInFlexOrGrid, boolean parentBlocksFloat, SceneChildren children,
                            boolean isRoot, int vw, int vh) {
        Style st = style.typed();
        VisualStyle v = st.visual;
        boolean isText = "#text".equals(tag) || (lb != null && lb.kind == BoxKind.TEXT);
        boolean isRootTag = "root".equals(tag);
        boolean displayNone = st.facts.displayNone || (display != null && display.isNone());
        boolean hidden = displayNone || ElementTraits.isOption(tag);

        Position pos = st.box.position;
        boolean absolute = pos == Position.ABSOLUTE || pos == Position.FIXED;
        boolean fixed = pos == Position.FIXED;
        boolean positioned = pos == Position.RELATIVE || pos == Position.ABSOLUTE || pos == Position.FIXED || pos == Position.STICKY;
        // Top Layer の所属と順は対話状態が決め、最新の箱が写す（M9-2A・決定 DE。以前は fixed と最大の z-index から推定した）。Top Layer の層の
        // 順の数は表示順の番号で、z-index は効かない
        boolean topLayer = lb != null && lb.topLayer() != 0;
        boolean zAuto = !Style.hasInteger(v.zIndex);
        int zIndex = topLayer ? lb.topLayer() : Style.integer(v.zIndex, 0);

        boolean floating = !absolute && !isText && st.facts.floating && !parentBlocksFloat;
        boolean atomicInline = !isText && ((display != null && display.isInlineLevel() && display.inner() != Display.Inner.FLOW)
                || (parentInFlexOrGrid && !absolute));

        float opacity = Style.num(v.opacity, 1f);
        // 走っている変形・不透明度の補間（M3g-7。値が none でも重ねの文脈。Chrome の HasCurrentTransformAnimation）
        boolean motionStacking = lb != null && lb.motionStacking;
        boolean masked = styleHasMask(style);
        BlendMode blend = BlendMode.of(v.mixBlendMode);
        // 重ねの文脈はスタイルの事実（StyleFacts#createsStackingContext。M8-4 ④）。描画だけが知るのは、走っている補間と、文字の形で切る
        // background-clip: text（中身を 1 つの面に描いてから切る）
        boolean createsStacking = createsStacking(lb, style, parentInFlexOrGrid);

        StackingKind kind = isRoot ? StackingKind.ROOT
                : createsStacking ? StackingKind.STACKING
                : positioned ? StackingKind.POSITIONED
                : floating ? StackingKind.FLOAT
                : atomicInline ? StackingKind.ATOMIC
                : (display != null && display.isInlineLevel()) ? StackingKind.INLINE
                : StackingKind.BLOCK;

        boolean scrollContainer = st.facts.scrollContainer;
        DomValues values = lb != null ? lb.values : DomValues.NONE;
        boolean panZoom = !values.attrs().isEmpty() && "true".equalsIgnoreCase(values.attrs().get("data-pan-zoom"));
        Overflow ox = st.facts.overflowX, oy = st.facts.overflowY; // 軸の組の読み替えは StyleFacts（M8-4 ④）
        boolean clipsX = panZoom || ox != Overflow.VISIBLE;
        boolean clipsY = panZoom || oy != Overflow.VISIBLE;
        boolean overflowScrollbars = ox == Overflow.SCROLL || ox == Overflow.AUTO || oy == Overflow.SCROLL || oy == Overflow.AUTO;
        boolean invisible = st.inherited.visibility != Visibility.VISIBLE;
        boolean wantsScrollbars = !isRootTag && w > 0f && h > 0f && overflowScrollbars && !invisible;

        boolean isOrigin = (display == null || !display.isInlineLevel() || display.inner() != Display.Inner.FLOW)
                || parentInFlexOrGrid || ReplacedElements.isReplacedTag(tag);

        boolean hasBlendDesc = children.propagatesBlend;
        boolean propagatesBlend = !hidden && (blend != BlendMode.NORMAL || (kind != StackingKind.STACKING && hasBlendDesc));

        int flags = 0;
        if (anonymous) flags |= SceneLayer.FLAG_ANONYMOUS;
        if (isText) flags |= SceneLayer.FLAG_TEXT;
        if (interactive) flags |= SceneLayer.FLAG_INTERACTIVE;
        if (scrollContainer) flags |= SceneLayer.FLAG_SCROLL_CONTAINER;
        if (clipsX) flags |= SceneLayer.FLAG_CLIPS_X;
        if (clipsY) flags |= SceneLayer.FLAG_CLIPS_Y;
        if (topLayer) flags |= SceneLayer.FLAG_TOP_LAYER;
        if (style.isContentVisibilityAuto()) flags |= SceneLayer.FLAG_CONTENT_VISIBILITY_AUTO;
        if (hasBlendDesc) flags |= SceneLayer.FLAG_BLEND_DESCENDANT;
        if (propagatesBlend) flags |= SceneLayer.FLAG_PROPAGATES_BLEND;
        if (wantsScrollbars) flags |= SceneLayer.FLAG_WANTS_SCROLLBARS;
        if (isOrigin) flags |= SceneLayer.FLAG_IS_ORIGIN;
        if (absolute) flags |= SceneLayer.FLAG_ABSOLUTE;
        if (fixed) flags |= SceneLayer.FLAG_FIXED;
        if (zAuto) flags |= SceneLayer.FLAG_Z_AUTO;
        if (displayNone) flags |= SceneLayer.FLAG_DISPLAY_NONE;
        Transform2D transform = isText ? null : Transform2D.parse(st, values, w, h, vw, vh);
        StickyConstraint sticky = isText ? null : StickyConstraint.of(st, mT, mR, mB, mL);
        // 包含矩形が描く位置・塗る範囲を表さない層（M3b-4c-2b-2c で content-visibility: auto〔描くかがビューポートで決まる〕を足した）。当たり判定と描くフレームのカリングはこの層を含むチャンクを飛ばさない。
        // 静的な変形は包含矩形に入れ、補間の宣言は別の印にした（M3b-4.26。動いている間だけ外す。計画書 §1.4 決定 Y）
        if (sticky != null || topLayer || children.hasDynamicBounds || style.isContentVisibilityAuto()) {
            flags |= SceneLayer.FLAG_DYNAMIC_BOUNDS;
        }
        if (hasAnimationOrTransition(v) || children.declaresMotion) flags |= SceneLayer.FLAG_DECLARES_MOTION;
        // will-change: transform・opacity の系（M3g-11）: 補間が無くても層割りの候補。重ねの文脈の層だけ（文字・匿名の層は持たない）
        if ((st.facts.willChange & WillChange.COMPOSITE) != 0 && !isText && kind == StackingKind.STACKING) flags |= SceneLayer.FLAG_OWN_LAYER_HINT;
        if ((flags & SceneLayer.FLAG_OWN_LAYER_HINT) != 0 || children.hintsLayer) flags |= SceneLayer.FLAG_HINTS_LAYER;

        ClipShape corners = isText ? null : cornersOf(style, w, h, vw, vh);
        ClipShape clip = null;
        LayerEffects effects = null;
        if (kind == StackingKind.STACKING && !anonymous) {
            float fontPx = st.inherited.fontSize, rootFontPx = st.inherited.rootFontSizePx;
            int fgColor = st.inheritedPaint.color;
            List<FilterOp> filters = FilterOp.parse(v.filter, new FilterOp.Context(vw, vh, fontPx, rootFontPx, fgColor));
            boolean isolate = hasBlendDesc;
            float[] border = {0f, 0f, w, h};
            float[] padding = {bL, bT, Math.max(0f, w - bL - bR), Math.max(0f, h - bT - bB)};
            float[] content = {padding[0] + pL, padding[1] + pT, Math.max(0f, padding[2] - pL - pR), Math.max(0f, padding[3] - pT - pB)};
            clip = ClipShape.parse(v.clipPath, ClipShape.Context.of(border, padding, content, vw, vh, fontPx, rootFontPx));
            boolean luminance = masked && maskIsLuminance(v.maskMode);
            List<FilterOp> backdropFilters = FilterOp.parse(v.backdropFilter, new FilterOp.Context(vw, vh, fontPx, rootFontPx, fgColor));
            ClipShape backdropShape = null;
            if (!backdropFilters.isEmpty()) { // 背景のフィルターを貼る形は枠の箱と角丸
                backdropShape = corners != null ? corners
                        : new ClipShape(ClipShape.Kind.INSET, new float[]{0f, 0f, w, h, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f}, false);
            }
            if (opacity < 1f || !filters.isEmpty() || blend != BlendMode.NORMAL || isolate
                    || clip != null || masked || !backdropFilters.isEmpty()) {
                effects = new LayerEffects(opacity, filters, blend, isolate, masked, luminance, backdropFilters, backdropShape);
            }
        }

        // 自分の節（錨）を出すか: 大きさのある箱と、大きさ 0 でも子孫へ効果・変形・補間を渡す箱（中身が流れの外か、はみ出すだけの箱。以前は
        // 大きさ 0 の箱が錨を出さず、子孫に不透明度も変形も掛からなかった）
        boolean hasSelf = !anonymous && ((w > 0f && h > 0f) || effects != null || transform != null || motionStacking);
        if (hasSelf) flags |= SceneLayer.FLAG_HAS_SELF;

        int propagated = computePropagatedLayers(kind, zIndex, hidden, hasSelf, topLayer,
                ElementTraits.isValueControl(tag), wantsScrollbars, children.propagatedLayers);

        return new Computed(kind, zIndex, flags, propagated, transform, clip, corners, effects, sticky);
    }

    /** 枠の箱 {@code w × h} の角丸（{@link SceneLayer#corners}。角丸が無ければ null）。 */
    private static ClipShape cornersOf(ComputedStyle style, float w, float h, int vw, int vh) {
        float[] r = LengthResolver.cornerRadiiXYShared(style, w, h, vw, vh);
        boolean any = false;
        for (int i = 0; i < 8 && !any; i++) any = r[i] != 0f;
        if (!any) return null;
        float[] d = new float[12];
        d[2] = w;
        d[3] = h;
        System.arraycopy(r, 0, d, 4, 8);
        return new ClipShape(ClipShape.Kind.INSET, d, false);
    }

    private static int computePropagatedLayers(StackingKind kind, int zIndex, boolean hidden, boolean hasSelf,
                                               boolean topLayer, boolean valueControl, boolean wantsScrollbars, int childLayers) {
        if (hidden) return 0;
        int kids = valueControl ? 0 : childLayers;
        int selfAfter = (!valueControl && wantsScrollbars) ? SceneLayer.LAYER_AFTER : 0;
        final int scMask = SceneLayer.LAYER_NEG | SceneLayer.LAYER_POS0 | SceneLayer.LAYER_POSZ | SceneLayer.LAYER_HOIST;
        return switch (kind) {
            case ROOT -> 0;
            case BLOCK -> (hasSelf ? SceneLayer.LAYER_BLOCK : 0) | kids | selfAfter;
            case INLINE -> (hasSelf ? SceneLayer.LAYER_INLINE : 0) | kids | selfAfter;
            case FLOAT -> SceneLayer.LAYER_FLOAT | (kids & scMask);
            case ATOMIC -> SceneLayer.LAYER_INLINE | (kids & scMask);
            case POSITIONED -> SceneLayer.LAYER_POS0 | (kids & scMask);
            case STACKING -> {
                int ownLayer = topLayer ? SceneLayer.LAYER_HOIST
                        : zIndex < 0 ? SceneLayer.LAYER_NEG
                        : zIndex > 0 ? SceneLayer.LAYER_POSZ
                        : SceneLayer.LAYER_POS0;
                yield ownLayer | (kids & SceneLayer.LAYER_HOIST);
            }
        };
    }

    /**
     * 箱 {@code lb}（スタイル {@code style}。flex・grid の子なら {@code parentInFlexOrGrid}）が重ねの文脈を作るか。Top Layer の箱は z-index に
     * よらず作る（CSS Position 4 §6。M9-2A で {@code ua.css} の最大の z-index をやめた）。
     */
    static boolean createsStacking(BoxNode lb, ComputedStyle style, boolean parentInFlexOrGrid) {
        boolean transformable = lb == null || lb.kind != com.nishiyu.enderframelib.core.box.BoxKind.INLINE; // 原子でないインラインの箱は変形が効かない
        return style.typed().facts.createsStackingContext(parentInFlexOrGrid, transformable) || (lb != null && (lb.motionStacking || lb.topLayer() != 0))
                || styleHasMask(style);
    }

    static boolean styleHasMask(ComputedStyle style) {
        VisualStyle v = style.typed().visual;
        if (v.backgroundClip != null) {
            for (String c : CssSyntax.parseCommaList(v.backgroundClip)) {
                if ("text".equalsIgnoreCase(c.trim())) return true;
            }
        }
        if (v.maskImage == null || v.maskImage.isBlank()) return false;
        for (String img : CssSyntax.parseCommaList(v.maskImage)) {
            String t = img.trim();
            String low = t.toLowerCase(Locale.ROOT);
            if (low.contains("gradient(") || (low.startsWith("url(") && t.endsWith(")"))
                    || (ImageSources.isImageSet(t) && ImageSources.selectImageSet(t, 1.0) != null)) {
                return true;
            }
        }
        return false;
    }

    private static boolean maskIsLuminance(String maskMode) {
        if (maskMode == null || maskMode.isBlank()) return false;
        List<String> list = CssSyntax.parseCommaList(maskMode);
        return !list.isEmpty() && "luminance".equalsIgnoreCase(list.getFirst().trim());
    }

    static boolean isNone(String value) {
        return value == null || "none".equals(value) || value.isBlank() || "none".equalsIgnoreCase(value.trim());
    }

    /** アニメーションか遷移を持つか（描く位置・形を補間が動かし得る）。 */
    public static boolean hasAnimationOrTransition(VisualStyle v) {
        return com.nishiyu.enderframelib.core.css.StyleFacts.declaresMotion(v);
    }
}
