package io.github.bulixengine.core.l3_layout.absolute_position;

import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.LengthResolver;
import io.github.bulixengine.core.l2_document.css.keyword_types.PositionArea.Region;
import io.github.bulixengine.core.l3_layout.constraint_space.LogicalBox;

/**
 * アンカー配置の 1 つの候補（基本の位置か {@code position-try-fallbacks} の 1 項。BX-326 ④。旧は inset・寸法の宣言を文字列のまま持ち、
 * 反転のたびに {@code anchor()} の文字列を書き換えていた）。不変の値で、反転（{@link #flipBlock}・{@link #flipInline}・{@link #flipStart}）
 * と {@code @position-try} の規則の当て方（{@link AnchorTry}）は新しい候補を返す。
 *
 * <p>全て包含ブロックの書字方向の論理の枠（{@link AnchorLogical}）: 辺は {@link LogicalBox#TOP}（ブロックの始め）・{@link LogicalBox#BOTTOM}・
 * {@link LogicalBox#LEFT}（行の左）・{@link LogicalBox#RIGHT}、寸法は幅（インライン）・高さ（ブロック）。{@code anchor()} の辺は軸の始め
 * （x は行の左、y はブロックの始め）からの割合 {@link AnchorEdge#frac} で持つので、反転は割合を裏返すだけで済む。</p>
 *
 * @param insets      4 辺の inset（{@code LogicalBox} の辺の番号）
 * @param margins     4 辺の余白（解いた px）
 * @param autoMargins 4 辺の余白が auto か
 * @param sizes       寸法の値（{@link #W}・{@link #H}・{@link #MIN_W}・{@link #MAX_W}・{@link #MIN_H}・{@link #MAX_H}）
 * @param anchorName  既定のアンカーの名前（auto なら null）
 * @param area        {@code position-area}（無ければ null）
 * @param insetsOverridden {@code @position-try}・反転で inset を書き換えた
 * @param widthOverridden  幅を書き換えた
 * @param heightOverridden 高さを書き換えた
 */
record AnchorSpec(Value[] insets, float[] margins, boolean[] autoMargins, Value[] sizes, String anchorName, Area area,
                  boolean insetsOverridden, boolean widthOverridden, boolean heightOverridden) {
    static final int W = 0, H = 1, MIN_W = 2, MAX_W = 3, MIN_H = 4, MAX_H = 5;
    private static final int TOP = LogicalBox.TOP, RIGHT = LogicalBox.RIGHT, BOTTOM = LogicalBox.BOTTOM, LEFT = LogicalBox.LEFT;

    /** 候補の値。 */
    sealed interface Value permits Keyword, StyleLength, RuleLength, AnchorEdge, AnchorSize { }

    /** auto（inset・寸法）・none（最小・最大の寸法を効かせない）・内在の寸法（{@code min-content} など。自然な大きさのまま）。 */
    enum Keyword implements Value { AUTO, NONE, INTRINSIC }

    /** スタイルの群の長さ（{@code Style#boxPx} で解く）。 */
    record StyleLength(long len) implements Value { }

    /** {@code @position-try} の規則の長さ。 */
    record RuleLength(LengthResolver.CompiledLength len) implements Value { }

    /**
     * {@code anchor()}: アンカーの矩形の、inset の軸の始めから {@code frac} の位置（0 は始め・1 は終わり）。
     *
     * @param name     アンカーの名前（無ければ null）
     * @param frac     軸の始めからの割合
     * @param fallback アンカーが無いときの値（無ければ null で 0）
     */
    record AnchorEdge(String name, float frac, LengthResolver.CompiledLength fallback) implements Value {
        AnchorEdge mirror() {
            return new AnchorEdge(name, 1 - frac, fallback);
        }
    }

    /**
     * {@code anchor-size()}: アンカーの寸法。
     *
     * @param name     アンカーの名前（無ければ null）
     * @param axis     論理の枠の軸（0 は x〔インライン〕・1 は y〔ブロック〕・-1 は使うプロパティの軸）
     * @param fallback アンカーが無いときの値（無ければ null）
     */
    record AnchorSize(String name, int axis, LengthResolver.CompiledLength fallback) implements Value {
        AnchorSize swapAxes() {
            return axis < 0 ? this : new AnchorSize(name, 1 - axis, fallback);
        }
    }

    /** {@code position-area}: 論理の枠の x（行の左から）と y（ブロックの始めから）の領域。 */
    record Area(Region x, Region y) { }

    /** 書き換えた候補を作る入れ物（作るたびに配列を写す）。 */
    Builder edit() {
        return new Builder(this);
    }

    /** ブロックの軸で裏返す（{@code flip-block}）: 上下の inset・余白・領域を入れ替え、{@code anchor()} の割合を裏返す。 */
    AnchorSpec flipBlock() {
        Builder b = edit();
        b.insets[TOP] = mirror(insets[BOTTOM]);
        b.insets[BOTTOM] = mirror(insets[TOP]);
        b.swapMargins(TOP, BOTTOM);
        if (area != null) b.area = new Area(area.x(), area.y().mirror());
        b.insetsOverridden = true;
        return b.build();
    }

    /** インラインの軸で裏返す（{@code flip-inline}）。 */
    AnchorSpec flipInline() {
        Builder b = edit();
        b.insets[LEFT] = mirror(insets[RIGHT]);
        b.insets[RIGHT] = mirror(insets[LEFT]);
        b.swapMargins(LEFT, RIGHT);
        if (area != null) b.area = new Area(area.x().mirror(), area.y());
        b.insetsOverridden = true;
        return b.build();
    }

    /**
     * 始めの角の対角線で裏返す（{@code flip-start}）: ブロックの始め ↔ インラインの始め・ブロックの終わり ↔ インラインの終わり（包含ブロックの
     * 書字方向。rtl ならインラインの始めは行の右）、幅 ↔ 高さ（{@code anchor-size()} の軸も）。軸を移る {@code anchor()} の割合は始めの辺から
     * 測り直す（rtl のインラインの軸は行の右から）。
     */
    AnchorSpec flipStart(boolean rtl) {
        int is = rtl ? RIGHT : LEFT, ie = rtl ? LEFT : RIGHT;
        Builder b = edit();
        b.insets[TOP] = across(insets[is], rtl);
        b.insets[is] = across(insets[TOP], rtl);
        b.insets[BOTTOM] = across(insets[ie], rtl);
        b.insets[ie] = across(insets[BOTTOM], rtl);
        b.margins[TOP] = margins[is]; b.margins[is] = margins[TOP];
        b.margins[BOTTOM] = margins[ie]; b.margins[ie] = margins[BOTTOM];
        b.autoMargins[TOP] = autoMargins[is]; b.autoMargins[is] = autoMargins[TOP];
        b.autoMargins[BOTTOM] = autoMargins[ie]; b.autoMargins[ie] = autoMargins[BOTTOM];
        b.sizes[W] = swapAxes(sizes[H]); b.sizes[H] = swapAxes(sizes[W]);
        b.sizes[MIN_W] = swapAxes(sizes[MIN_H]); b.sizes[MIN_H] = swapAxes(sizes[MIN_W]);
        b.sizes[MAX_W] = swapAxes(sizes[MAX_H]); b.sizes[MAX_H] = swapAxes(sizes[MAX_W]);
        if (area != null) b.area = new Area(rtl ? area.y().mirror() : area.y(), rtl ? area.x().mirror() : area.x());
        b.insetsOverridden = b.widthOverridden = b.heightOverridden = true;
        return b.build();
    }

    private static Value mirror(Value v) {
        return v instanceof AnchorEdge e ? e.mirror() : v;
    }

    private static Value across(Value v, boolean mirror) {
        return mirror ? mirror(v) : v;
    }

    private static Value swapAxes(Value v) {
        return v instanceof AnchorSize s ? s.swapAxes() : v;
    }

    /** 候補を書き換える入れ物。 */
    static final class Builder {
        final Value[] insets;
        final float[] margins;
        final boolean[] autoMargins;
        final Value[] sizes;
        String anchorName;
        Area area;
        boolean insetsOverridden, widthOverridden, heightOverridden;

        Builder(AnchorSpec s) {
            insets = s.insets.clone();
            margins = s.margins.clone();
            autoMargins = s.autoMargins.clone();
            sizes = s.sizes.clone();
            anchorName = s.anchorName;
            area = s.area;
            insetsOverridden = s.insetsOverridden;
            widthOverridden = s.widthOverridden;
            heightOverridden = s.heightOverridden;
        }

        void swapMargins(int a, int b) {
            float m = margins[a]; margins[a] = margins[b]; margins[b] = m;
            boolean x = autoMargins[a]; autoMargins[a] = autoMargins[b]; autoMargins[b] = x;
        }

        AnchorSpec build() {
            return new AnchorSpec(insets, margins, autoMargins, sizes, anchorName, area, insetsOverridden, widthOverridden, heightOverridden);
        }
    }
}
