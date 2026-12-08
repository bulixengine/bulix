package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.css.PositionTryRule;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.model.PositionTryFallbacks;
import com.nishiyu.enderframelib.core.kernel.LayoutUnit;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * アンカー配置の候補を作る（Engine v3 M2b-5。CSS Anchor Positioning 1 §5）。基本の候補はスタイルから、{@code position-try-fallbacks} の
 * 項は基本の候補に {@code @position-try} の規則と反転（{@code flip-block}・{@code flip-inline}・{@code flip-start}）を当てて作る。
 * 値は型にした {@link AnchorSpec}（M8-5 ④。旧は宣言を文字列のまま持ち、項と語を分け直し、反転で文字列を書き換えていた）。
 */
final class AnchorTry {
    private AnchorTry() { }

    /**
     * スタイルどおりの基本の候補（包含ブロックの書字方向の論理の枠。{@link AnchorLogical}。余白は解いた値で、{@code g} は同じ書字方向で
     * 読んだもの）。
     */
    static AnchorSpec base(Style st, BoxGeometry g, AnchorLogical.Frame f) {
        int wm = f.wm();
        AnchorSpec.Value[] insets = new AnchorSpec.Value[4];
        for (int side = 0; side < 4; side++) insets[side] = AnchorLogical.inset(st, LogicalBox.inset(st, side, wm), side, f);
        AnchorSpec.Value[] sizes = {
                AnchorLogical.size(st, LogicalBox.width(st, wm), true, f), AnchorLogical.size(st, LogicalBox.height(st, wm), false, f),
                AnchorLogical.limit(st, LogicalBox.minWidth(st, wm), false), AnchorLogical.limit(st, LogicalBox.maxWidth(st, wm), true),
                AnchorLogical.limit(st, LogicalBox.minHeight(st, wm), false), AnchorLogical.limit(st, LogicalBox.maxHeight(st, wm), true)};
        var pa = st.rare.positionAnchor;
        return new AnchorSpec(insets, new float[]{g.mT, g.mR, g.mB, g.mL}, new boolean[]{g.autoMT, g.autoMR, g.autoMB, g.autoML}, sizes,
                pa != null ? pa.name() : null, AnchorLogical.area(st.rare.positionArea, f), false, false, false);
    }

    /** {@code position-try-fallbacks} の候補（未定義の {@code @position-try} を名指す項は飛ばす）。 */
    static List<AnchorSpec> fallbacks(PositionTryFallbacks value, AnchorSpec base, Map<String, PositionTryRule> rules, Style st, float cbW,
                                      AnchorLogical.Frame f, LayoutSession s) {
        List<AnchorSpec> out = new ArrayList<>(value.options().size());
        for (PositionTryFallbacks.Option o : value.options()) {
            AnchorSpec spec = option(o, base, rules, st, cbW, f, s);
            if (spec != null) out.add(spec);
        }
        return out;
    }

    private static AnchorSpec option(PositionTryFallbacks.Option o, AnchorSpec base, Map<String, PositionTryRule> rules, Style st, float cbW,
                                     AnchorLogical.Frame f, LayoutSession s) {
        if (o.area() != null) { // <position-area> 単体
            AnchorSpec.Builder b = base.edit();
            b.area = AnchorLogical.area(o.area(), f);
            return b.build();
        }
        AnchorSpec spec = base;
        if (o.rule() != null) {
            PositionTryRule rule = rules != null ? rules.get(o.rule()) : null;
            if (rule == null) return null;
            spec = applyRule(spec, rule, st, cbW, f, s);
        }
        for (PositionTryFallbacks.Tactic t : o.tactics()) {
            spec = switch (t) {
                case FLIP_BLOCK -> spec.flipBlock();
                case FLIP_INLINE -> spec.flipInline();
                case FLIP_START -> spec.flipStart(f.rtl());
            };
        }
        return spec;
    }

    /** {@code @position-try} の規則を当てた候補（論理の名前は要素の向きで物理へ、物理の辺と寸法は包含ブロックの論理の枠へ）。 */
    private static AnchorSpec applyRule(AnchorSpec spec, PositionTryRule rule, Style st, float cbW, AnchorLogical.Frame f, LayoutSession s) {
        AnchorSpec.Builder b = spec.edit();
        for (PositionTryRule.Declaration d : rule.typed()) {
            switch (d.target()) {
                case INSET -> {
                    int side = AnchorLogical.ruleSide(d.slot(), f);
                    b.insets[side] = AnchorLogical.rule(d.value(), side, f);
                    b.insetsOverridden = true;
                }
                case MARGIN -> {
                    int side = AnchorLogical.ruleSide(d.slot(), f);
                    boolean auto = !(d.value() instanceof PositionTryRule.Length);
                    b.autoMargins[side] = auto;
                    b.margins[side] = auto ? 0 : LayoutUnit.snap(((PositionTryRule.Length) d.value()).length()
                            .resolve(cbW, s.viewportW(), s.viewportH(), st.inherited.fontSize, st.inherited.rootFontSizePx));
                }
                case SIZE -> {
                    boolean x = AnchorLogical.ruleHorizontal(d.slot(), f);
                    b.sizes[x ? AnchorSpec.W : AnchorSpec.H] = AnchorLogical.rule(d.value(), -1, f);
                    if (x) b.widthOverridden = true;
                    else b.heightOverridden = true;
                }
                case MIN_SIZE -> b.sizes[AnchorLogical.ruleHorizontal(d.slot(), f) ? AnchorSpec.MIN_W : AnchorSpec.MIN_H] =
                        AnchorLogical.rule(d.value(), -1, f);
                case MAX_SIZE -> b.sizes[AnchorLogical.ruleHorizontal(d.slot(), f) ? AnchorSpec.MAX_W : AnchorSpec.MAX_H] =
                        AnchorLogical.rule(d.value(), -1, f);
                case POSITION_ANCHOR -> b.anchorName = ((PositionTryRule.Name) d.value()).anchor().name();
                case POSITION_AREA -> b.area = AnchorLogical.area(((PositionTryRule.Area) d.value()).area(), f);
            }
        }
        return b.build();
    }
}
