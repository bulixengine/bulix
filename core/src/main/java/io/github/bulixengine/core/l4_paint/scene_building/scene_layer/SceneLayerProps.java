package io.github.bulixengine.core.l4_paint.scene_building.scene_layer;

import io.github.bulixengine.core.l2_document.css.style_derivation.CornerRadii;
import io.github.bulixengine.core.l2_document.css.computed_style.StyleFacts;
import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.LayerBoxes;
import io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementDefinition;
import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.box_tree.box_types.Display;
import io.github.bulixengine.core.l2_document.css.property_values.shape_and_corner.ClipPath;
import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.MaskComposites;
import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.MaskModes;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.WillChange;
import io.github.bulixengine.core.l2_document.css.computed_style.VisualStyle;
import io.github.bulixengine.core.l2_document.css.keyword_types.Overflow;
import io.github.bulixengine.core.l2_document.css.keyword_types.Position;
import io.github.bulixengine.core.l2_document.css.keyword_types.Visibility;
import io.github.bulixengine.core.l3_layout.constraint_space.UsedEdges;
import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.BlendMode;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ClipShape;
import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.CompositeOp;
import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.FilterOp;

import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.LayerEffects;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.StackingKind;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.StickyConstraint;
import java.util.List;

/**
 * {@link SceneLayer} 1 つのスタイル派生値（重なりの種類・フラグ・クリップ・変形・合成効果・伝播層ビット）を
 * {@code (BoxNode, ComputedStyle, Display, 子の層)} から純粋に求める（BX-196）。
 */
public final class SceneLayerProps {
    private SceneLayerProps() { }

    public record Computed(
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

    public static Computed compute(BoxNode lb, ElementDefinition def, ComputedStyle style, Display display,
                            float w, float h, UsedEdges edges,
                            boolean anonymous, boolean interactive,
                            boolean parentInFlexOrGrid, boolean parentBlocksFloat, SceneChildren children,
                            boolean isRoot) {
        Style st = style.typed();
        VisualStyle v = st.visual;
        boolean isText = def.role() == ElementRole.TEXT || (lb != null && lb.kind == BoxKind.TEXT);
        boolean displayNone = st.facts.displayNone || (display != null && display.isNone());
        boolean hidden = displayNone || def.role() == ElementRole.OPTION;

        Position pos = st.box.position;
        boolean absolute = pos == Position.ABSOLUTE || pos == Position.FIXED;
        boolean fixed = pos == Position.FIXED;
        boolean positioned = pos == Position.RELATIVE || pos == Position.ABSOLUTE || pos == Position.FIXED || pos == Position.STICKY;
        // Top Layer の所属と順は対話状態が決め、最新の箱が写す（BX-313A・決定 DE。以前は fixed と最大の z-index から推定した）。Top Layer の層の
        // 順の数は表示順の番号で、z-index は効かない
        boolean topLayer = lb != null && lb.topLayer() != 0;
        int zIndex = topLayer ? lb.topLayer() : Style.integer(v.zIndex, 0);

        boolean floating = !absolute && !isText && st.facts.floating && !parentBlocksFloat;
        boolean atomicInline = !isText && ((display != null && display.isInlineLevel() && display.inner() != Display.Inner.FLOW)
                || (parentInFlexOrGrid && !absolute));

        float opacity = Style.num(v.opacity, 1f);
        // 走っている変形・不透明度の補間（BX-306。値が none でも重ねの文脈。Chrome の HasCurrentTransformAnimation）
        boolean motionStacking = lb != null && lb.motionStacking;
        boolean masked = styleHasMask(style);
        BlendMode blend = BlendMode.of(v.mixBlendMode);
        // 重ねの文脈はスタイルの事実（StyleFacts#createsStackingContext。BX-325 ④）。描画だけが知るのは、走っている補間と Top Layer。
        // background-clip: text は重ねの文脈を作らない（背景の項目だけを文字の形で切る層にまとめる。DrawOps#CLIP_TEXT。BX-323B ②）
        boolean createsStacking = createsStacking(lb, style, parentInFlexOrGrid);

        StackingKind kind = isRoot ? StackingKind.ROOT
                : createsStacking ? StackingKind.STACKING
                : positioned ? StackingKind.POSITIONED
                : floating ? StackingKind.FLOAT
                : atomicInline ? StackingKind.ATOMIC
                : (display != null && display.isInlineLevel()) ? StackingKind.INLINE
                : StackingKind.BLOCK;

        // overflow（と paint containment の切り抜き）は原子でないインラインの箱に効かない（CSS Overflow 3 §3.1。BX-345 ㉓: 箱の中の原子をこの層が持つように
        // なり、行の高さしかない箱が原子を切っていた）
        boolean inlineBox = lb != null && lb.kind == BoxKind.INLINE;
        boolean scrollContainer = st.facts.scrollContainer && !inlineBox;
        Overflow ox = inlineBox ? Overflow.VISIBLE : st.facts.overflowX, oy = inlineBox ? Overflow.VISIBLE : st.facts.overflowY; // 軸の組の読み替えは StyleFacts（BX-325 ④）
        boolean clipsX = ox != Overflow.VISIBLE;
        boolean clipsY = oy != Overflow.VISIBLE;
        boolean overflowScrollbars = ox.userScrolls() || oy.userScrolls();
        boolean invisible = st.inherited.visibility != Visibility.VISIBLE;
        // ビューポート（文書の根の箱）のスクロールバーも内側の箱と同じ部品（BX-356）
        boolean wantsScrollbars = w > 0f && h > 0f && overflowScrollbars && !invisible;

        boolean isOrigin = (display == null || !display.isInlineLevel() || display.inner() != Display.Inner.FLOW)
                || parentInFlexOrGrid || def.atomic();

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
        if (propagatesBlend) flags |= SceneLayer.FLAG_PROPAGATES_BLEND;
        if (wantsScrollbars) flags |= SceneLayer.FLAG_WANTS_SCROLLBARS;
        if (isOrigin) flags |= SceneLayer.FLAG_IS_ORIGIN;
        if (absolute) flags |= SceneLayer.FLAG_ABSOLUTE;
        if (fixed) flags |= SceneLayer.FLAG_FIXED;
        if (displayNone) flags |= SceneLayer.FLAG_DISPLAY_NONE;
        if (st.facts.containsFixed) flags |= SceneLayer.FLAG_CONTAINS_FIXED;
        if (st.facts.containsFixed || st.facts.containsAbsolute || pos != Position.STATIC) flags |= SceneLayer.FLAG_CONTAINS_ABSOLUTE;
        if (st.facts.overflowX.userScrolls()) flags |= SceneLayer.FLAG_USER_SCROLLS_X;
        if (st.facts.overflowY.userScrolls()) flags |= SceneLayer.FLAG_USER_SCROLLS_Y;
        if (st.box.scrollbarWidth == CssKeywords.ScrollbarWidth.NONE) flags |= SceneLayer.FLAG_NO_SCROLLBARS;
        if (LayerBoxes.anyText(v.backgroundClip)) flags |= SceneLayer.FLAG_CLIPS_TEXT;
        Transform2D transform = isText ? null : Transform2D.parse(st, w, h, edges.bL() + edges.pL(), edges.bT() + edges.pT(), edges.bR() + edges.pR(), edges.bB() + edges.pB());
        StickyConstraint sticky = isText ? null : StickyConstraint.of(st, edges);
        // 包含矩形が描く位置・塗る範囲を表さない層（BX-227 で content-visibility: auto〔描くかがビューポートで決まる〕を足した）。当たり判定と描くフレームのカリングはこの層を含むチャンクを飛ばさない。
        // 静的な変形は包含矩形に入れ、補間の宣言は別の印にした（BX-236。動いている間だけ外す。計画書 §1.4 決定 Y）
        if (sticky != null || topLayer || children.hasDynamicBounds || style.isContentVisibilityAuto()) {
            flags |= SceneLayer.FLAG_DYNAMIC_BOUNDS;
        }
        if (StyleFacts.declaresMotion(v)) flags |= SceneLayer.FLAG_ANIMATES | SceneLayer.FLAG_DECLARES_MOTION;
        if (children.declaresMotion) flags |= SceneLayer.FLAG_DECLARES_MOTION;
        // will-change: transform・opacity の系（BX-297）: 補間が無くても層割りの候補。重ねの文脈の層だけ（文字・匿名の層は持たない）
        if ((st.facts.willChange & WillChange.COMPOSITE) != 0 && !isText && kind == StackingKind.STACKING) flags |= SceneLayer.FLAG_OWN_LAYER_HINT;
        if ((flags & SceneLayer.FLAG_OWN_LAYER_HINT) != 0 || children.hintsLayer) flags |= SceneLayer.FLAG_HINTS_LAYER;

        ClipShape corners = isText ? null : cornersOf(style, w, h);
        ClipShape clip = null;
        LayerEffects effects = null;
        if (kind == StackingKind.STACKING && !anonymous) {
            int fgColor = st.inheritedPaint.color;
            List<FilterOp> filters = FilterOp.resolve(v.filter, fgColor);
            // 背景を読む子孫の範囲を、will-change の挙げた効果も区切る（Filter Effects 2 §2.1。効果そのものを持つ箱は層なので区切れている）
            boolean isolate = hasBlendDesc || children.backdropBelow && (st.facts.willChange & WillChange.BACKDROP_ROOT) != 0;
            float[] border = {0f, 0f, w, h};
            float[] padding = {edges.bL(), edges.bT(), Math.max(0f, w - edges.bL() - edges.bR()), Math.max(0f, h - edges.bT() - edges.bB())};
            float[] content = {padding[0] + edges.pL(), padding[1] + edges.pT(), Math.max(0f, padding[2] - edges.pL() - edges.pR()),
                    Math.max(0f, padding[3] - edges.pT() - edges.pB())};
            clip = v.clipPath != null && v.clipPath.reference() != null ? ClipShape.ofReference(lb != null ? lb.extras.clip() : null, w, h)
                    : ClipShape.of(v.clipPath, ClipShape.Context.of(border, padding, content, new float[]{edges.mT(), edges.mR(), edges.mB(), edges.mL()}, corners));
            boolean luminance = masked && MaskModes.luminance(v.maskMode);
            List<CompositeOp> composites = masked ? maskComposites(v) : List.of();
            List<FilterOp> backdropFilters = FilterOp.resolve(v.backdropFilter, fgColor);
            ClipShape backdropShape = null;
            if (!backdropFilters.isEmpty()) { // 背景のフィルターを貼る形は枠の箱と角丸
                backdropShape = corners != null ? corners
                        : new ClipShape(ClipShape.Kind.INSET, new float[]{0f, 0f, w, h, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f}, false);
            }
            if (opacity < 1f || !filters.isEmpty() || blend != BlendMode.NORMAL || isolate
                    || clip != null || masked || !backdropFilters.isEmpty()) {
                effects = new LayerEffects(opacity, filters, blend, isolate, masked, luminance, composites, backdropFilters, backdropShape);
            }
        }

        // 古い clip（絶対・固定配置の箱だけ。CSS Masking 1 付録 A）: 重ねの文脈にも層にもせず、祖先の overflow と同じ切り抜きの列に足す矩形
        // LIMITATION(制約): clip-path と clip の両方を持つ箱は clip-path だけで切る
        if (clip == null && !anonymous && st.facts.outOfFlowPositioned && !ClipPath.isNone(v.clip)) {
            float[] border = {0f, 0f, w, h};
            clip = ClipShape.of(v.clip, ClipShape.Context.of(border, border, border, null, null));
            if (clip != null) flags |= SceneLayer.FLAG_CUTS_RECT;
        }

        // 自分を描くか: 大きさのある箱と、大きさ 0 でも外側の影（広がり・ぼかし・ずれ）を描く箱（BX-313G。以前は効果を持つ大きさ 0 の箱だけが
        // 影を描き、不透明度の有無で絵が変わった）。文字の箱は高さ 0 でも字形を描く（行の高さ 0 の行の字形は行の箱からはみ出して描く。CSS 2.2 §10.8.1。
        // BX-345 ⑥。以前は文字ごと描かなかった）
        boolean paintsSelf = !anonymous && ((w > 0f && (h > 0f || isText)) || !io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.ShadowList.isNone(v.boxShadow));
        // 自分の節（錨）を出すか: 自分を描く箱と、大きさ 0 でも子孫へ効果・変形・補間を渡す箱（中身が流れの外か、はみ出すだけの箱。以前は
        // 大きさ 0 の箱が錨を出さず、子孫に不透明度も変形も掛からなかった）。効果の判定は自分を描くかと別（BX-313G）
        boolean hasNode = paintsSelf || (!anonymous && (effects != null || transform != null || motionStacking));
        if (paintsSelf) flags |= SceneLayer.FLAG_HAS_SELF;
        if (hasNode) flags |= SceneLayer.FLAG_HAS_NODE;

        // 3D の板（BX-213J）は 2D の描画・当たり判定のどの段にも出ない（3D の描画と当たりが、板を根にしたシーンとしてたどる）
        int propagated = def.role() == ElementRole.SCENE_PANEL ? 0 : computePropagatedLayers(kind, zIndex, hidden, hasNode, topLayer,
                def.paintsValue(), wantsScrollbars, children.propagatedLayers);

        return new Computed(kind, zIndex, flags, propagated, transform, clip, corners, effects, sticky);
    }

    /** 枠の箱 {@code w × h} の角丸（{@link SceneLayer#corners}。角丸が無ければ null）。 */
    private static ClipShape cornersOf(ComputedStyle style, float w, float h) {
        float[] r = CornerRadii.shared(style, w, h);
        boolean any = false;
        for (int i = 0; i < 8 && !any; i++) any = r[i] != 0f;
        if (!any) return null;
        float[] d = new float[12];
        d[2] = w;
        d[3] = h;
        System.arraycopy(r, 0, d, 4, 8);
        return new ClipShape(ClipShape.Kind.INSET, d, false);
    }

    private static int computePropagatedLayers(StackingKind kind, int zIndex, boolean hidden, boolean hasNode,
                                               boolean topLayer, boolean paintsValue, boolean wantsScrollbars, int childLayers) {
        if (hidden) return 0;
        int kids = paintsValue ? 0 : childLayers;
        int selfAfter = (!paintsValue && wantsScrollbars) ? SceneLayer.LAYER_AFTER : 0;
        final int scMask = SceneLayer.LAYER_NEG | SceneLayer.LAYER_POS0 | SceneLayer.LAYER_POSZ | SceneLayer.LAYER_HOIST;
        return switch (kind) {
            case ROOT -> 0;
            case BLOCK -> (hasNode ? SceneLayer.LAYER_BLOCK : 0) | kids | selfAfter;
            case INLINE -> (hasNode ? SceneLayer.LAYER_INLINE : 0) | kids | selfAfter;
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
     * よらず作る（CSS Position 4 §6。BX-313A で {@code ua.css} の最大の z-index をやめた）。
     */
    public static boolean createsStacking(BoxNode lb, ComputedStyle style, boolean parentInFlexOrGrid) {
        boolean transformable = lb == null || lb.kind != io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind.INLINE; // 原子でないインラインの箱は変形が効かない
        return style.typed().facts.createsStackingContext(parentInFlexOrGrid, transformable) || (lb != null && (lb.motionStacking || lb.topLayer() != 0))
                || styleHasMask(style);
    }

    /** マスクの層ごとの {@code mask-composite} の演算（先頭が一番上の層）。全て {@code add} なら空（BX-323B ②）。 */
    private static List<CompositeOp> maskComposites(VisualStyle v) {
        int layers = v.maskImage == null ? 0 : v.maskImage.size();
        if (!MaskComposites.composites(v.maskComposite, layers)) return List.of();
        CompositeOp[] ops = new CompositeOp[layers];
        for (int i = 0; i < layers; i++) ops[i] = CompositeOp.values()[MaskComposites.op(v.maskComposite, i, layers)];
        return List.of(ops);
    }

    static boolean styleHasMask(ComputedStyle style) {
        VisualStyle v = style.typed().visual;
        // 描いて使える層（URL・勾配・1 倍の密度で選べる image-set()）は算出値を組むときに分けてある（BX-323A）
        return v.maskImage != null && v.maskImage.paints();
    }
}
