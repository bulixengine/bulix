package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.css.model.CssKeywords;
import com.nishiyu.enderframelib.core.css.model.PropertyKeywords;
import com.nishiyu.enderframelib.core.css.ValueComputer.CssWideKeyword;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * 論理プロパティ（CSS Logical 1）を第一級のプロパティとして扱う（M7-3a・計画書 §1.3 決定 CS）。
 *
 * <p>論理プロパティは宣言の表（{@code PropertySpecs}）に登録した本物のプロパティで、解析・{@code @supports}・{@code element.style} は物理の
 * プロパティと同じ文法で判定する。算出値は持たない: カスケードは論理の宣言を宣言の順のまま作業表（{@link StyleTable}）に重ね（物理の宣言との
 * 前後を覚える）、算出の前（{@link StyleFinalizer}）に要素の確定した {@code writing-mode}・{@code direction} で物理のプロパティへ写す
 * （{@link #resolve}）。後に書いた方が勝つ。{@code getComputedStyle} の論理の名前は、要素の算出値の向きで物理の名前へ読み替える
 * （{@link #physicalName}）。</p>
 *
 * <p>何が壊れていたか: 以前はカスケードの途中で、その時点までに宣言された（無ければ親の）{@code writing-mode} で物理へ写していた。
 * 後の規則・同じ規則の後ろで {@code writing-mode} を宣言すると古い向きで写り、論理プロパティは登録表に無いので {@code @supports}・
 * {@code getComputedStyle}・ショートハンド（{@code border-inline-start: 1px solid}）が効かなかった。</p>
 */
public final class LogicalProperties {
    private LogicalProperties() {}

    /** 論理の軸（{@link #size} の軸）。 */
    static final int INLINE = 0, BLOCK = 1;
    /** 論理の辺（{@link #side} の辺）。 */
    static final int INLINE_START = 0, INLINE_END = 1, BLOCK_START = 2, BLOCK_END = 3;
    private static final int SIDE = 0, SIZE = 1, CORNER = 2;

    /**
     * 物理への写像。{@code template} の {@code %s} に物理の辺（top / right / bottom / left）か軸（width / height）を入れた名前が写す先。
     * 角は {@code border-<縦の辺>-<横の辺>-radius}。
     */
    record Mapping(int kind, int slot, String template) {}

    /** 論理の辺 {@code slot} を物理の辺へ写す（{@code margin-inline-start} など）。 */
    static Mapping side(String template, int slot) {
        return new Mapping(SIDE, slot, template);
    }

    /** 論理の軸 {@code axis} の寸法を物理の幅・高さへ写す（{@code inline-size} など）。 */
    static Mapping size(String template, int axis) {
        return new Mapping(SIZE, axis, template);
    }

    /** 論理の角（ブロックの始め / 終わり × インラインの始め / 終わり）を物理の角の丸みへ写す。 */
    static Mapping corner(boolean blockEnd, boolean inlineEnd) {
        return new Mapping(CORNER, (blockEnd ? 2 : 0) | (inlineEnd ? 1 : 0), "border-%s-%s-radius");
    }

    // ---- 論理のショートハンドの展開器（宣言の表が名前を渡す）

    /** {@code margin-inline: <始め> <終わり>?}（1 値なら両方）。 */
    static Function<String, Map<String, String>> pair(String start, String end) {
        return value -> {
            List<String> parts = ShorthandExpanders.splitTopLevelTokens(value);
            if (parts.isEmpty() || parts.size() > 2) return Map.of();
            Map<String, String> out = new LinkedHashMap<>();
            out.put(start, parts.get(0));
            out.put(end, parts.get(parts.size() - 1));
            return out;
        };
    }

    /** {@code border-inline-start: <width> || <style> || <color>}（{@code prefix} は {@code border-inline-start}）。 */
    static Function<String, Map<String, String>> borderSide(String prefix) {
        return ShorthandExpanders.borderSide(prefix.substring("border-".length()));
    }

    /** {@code border-inline} は始めと終わりの辺のショートハンドへ同じ値を配る（辺のショートハンドがさらに分ける）。 */
    static Function<String, Map<String, String>> both(String start, String end) {
        return value -> {
            if (ShorthandExpanders.borderSide("top").apply(value).isEmpty()) return Map.of();
            Map<String, String> out = new LinkedHashMap<>();
            out.put(start, value);
            out.put(end, value);
            return out;
        };
    }

    // ---- 写す

    /** 書字の向き（{@link WritingModes} の流れ × 2 + rtl）ごとの、論理のロングハンドの写す先の添字（ショートハンドは -1）。 */
    private static final class Table {
        static final int[][] PHYSICAL = build();
        /** 物理の添字 → 論理から写りうる物理のプロパティの通し番号（写らないなら -1。作業表が書いた順を覚える欄）。 */
        static final int[] TARGET = targets(PHYSICAL);
        static final int TARGETS = count(TARGET);

        private static int[][] build() {
            Mapping[] mappings = PropertyRelations.logicalMappings();
            int[][] out = new int[10][mappings.length];
            for (int mode = 0; mode < out.length; mode++) {
                for (int k = 0; k < mappings.length; k++) {
                    Mapping m = mappings[k];
                    out[mode][k] = m == null ? -1 : ComputedStyle.idOf(physical(m, mode >> 1, (mode & 1) != 0));
                }
            }
            return out;
        }

        private static int[] targets(int[][] physical) {
            int[] out = new int[CssPropertyIndex.LOGICAL_FIRST];
            java.util.Arrays.fill(out, -1);
            int n = 0;
            for (int[] mode : physical) {
                for (int id : mode) {
                    if (id >= 0 && out[id] < 0) out[id] = n++;
                }
            }
            // var() を含み展開を保留した物理のショートハンド（margin: var(--m)）も、展開したロングハンドが書いた順を受け継ぐ
            for (int id = 0; id < out.length; id++) {
                if (out[id] >= 0 || !Shorthands.expands(id)) continue;
                for (String sub : PropertyRegistry.subproperties(ComputedStyle.CssPropertyId.name(id))) {
                    int subId = ComputedStyle.idOf(sub);
                    if (subId >= 0 && subId < out.length && out[subId] >= 0) {
                        out[id] = n++;
                        break;
                    }
                }
            }
            return out;
        }

        private static int count(int[] target) {
            int n = 0;
            for (int t : target) n = Math.max(n, t + 1);
            return n;
        }
    }

    /** 物理のプロパティ {@code id} が論理から写りうるなら、その通し番号（{@link StyleTable} が書いた順を覚える欄）。でなければ -1。 */
    static int targetSlot(int id) {
        return Table.TARGET[id];
    }

    /** 論理から写りうる物理のプロパティの数。 */
    static int targetCount() {
        return Table.TARGETS;
    }

    /** 論理プロパティの添字か（ロングハンドとショートハンド）。 */
    static boolean isLogical(int id) {
        return id >= CssPropertyIndex.LOGICAL_FIRST;
    }

    /**
     * 作業表 {@code t} の論理の宣言を物理のプロパティへ写し、論理の宣言を表から外す（算出の前に 1 回。{@code var()} の置き換えと
     * 保留したショートハンドの展開の後）。向きは要素の宣言、無ければ親の継承値（{@code parent}。null なら初期値）で決める。
     * 物理の宣言の方が後に書かれていれば物理が勝つ（カスケードの順）。
     */
    static void resolve(StyleTable t, Style parent) {
        if (t.logical == null) return;
        String wm = declared(t, CssPropertyIndex.WRITING_MODE, parent != null ? cssName(parent.inherited.writingMode) : null);
        String dir = declared(t, CssPropertyIndex.DIRECTION, parent != null ? cssName(parent.inherited.direction) : null);
        int[] physical = Table.PHYSICAL[mode(wm, dir)];
        SpecifiedValue[] logical = t.logical;
        for (int k = 0; k < logical.length; k++) {
            if (logical[k] != null && physical[k] >= 0) t.applyLogical(k, physical[k]);
        }
        t.dropLogical();
    }

    /**
     * {@code getComputedStyle} などが読む名前: 論理のロングハンドなら、算出スタイル {@code style} の向きで写した物理の名前。論理でなければ
     * そのまま。
     */
    public static String physicalName(String name, Style style) {
        int id = ComputedStyle.idOf(name);
        if (id < CssPropertyIndex.LOGICAL_FIRST) return name;
        int phys = Table.PHYSICAL[style == null ? 0 : WritingModes.flowOf(style.inherited.writingMode) * 2
                + (style.inherited.direction == PropertyKeywords.Direction.RTL ? 1 : 0)][id - CssPropertyIndex.LOGICAL_FIRST];
        return phys >= 0 ? ComputedStyle.CssPropertyId.name(phys) : name;
    }

    /** 宣言の字句（全域キーワードなら継承値か初期値）。宣言が無ければ {@code inherited}。 */
    private static String declared(StyleTable t, int id, String inherited) {
        SpecifiedValue v = t.value(id);
        if (v == null) return inherited;
        if (v.wide == null) return v.text;
        return v.wide == CssWideKeyword.INITIAL ? null : inherited; // writing-mode・direction は継承するので unset も継承値
    }

    private static String cssName(CssKeywords.Keyword k) {
        return k == null ? null : k.cssName();
    }

    private static int mode(String writingMode, String direction) {
        boolean rtl = direction != null && "rtl".equals(direction.trim().toLowerCase(Locale.ROOT));
        return WritingModes.flowOf(writingMode) * 2 + (rtl ? 1 : 0);
    }

    /** 書字の流れ {@code flow}（{@link WritingModes}）と向きで、写像 {@code m} の写す先の名前。 */
    static String physical(Mapping m, int flow, boolean rtl) {
        return switch (m.kind()) {
            case SIZE -> String.format(Locale.ROOT, m.template(),
                    (m.slot() == INLINE) == (flow == WritingModes.HORIZONTAL) ? "width" : "height");
            case CORNER -> {
                String block = sideName(flow, rtl, (m.slot() & 2) != 0 ? BLOCK_END : BLOCK_START);
                String inline = sideName(flow, rtl, (m.slot() & 1) != 0 ? INLINE_END : INLINE_START);
                boolean blockVertical = block.equals("top") || block.equals("bottom");
                yield String.format(Locale.ROOT, m.template(), blockVertical ? block : inline, blockVertical ? inline : block);
            }
            default -> String.format(Locale.ROOT, m.template(), sideName(flow, rtl, m.slot()));
        };
    }

    /** 論理の辺 {@code slot} の物理の辺（CSS Writing Modes 4 §6・CSS Logical 1 §4）。 */
    static String sideName(int flow, boolean rtl, int slot) {
        boolean inline = slot == INLINE_START || slot == INLINE_END;
        boolean start = slot == INLINE_START || slot == BLOCK_START;
        String first, second;
        if (flow == WritingModes.HORIZONTAL) {
            if (inline) {
                first = rtl ? "right" : "left";
                second = rtl ? "left" : "right";
            } else {
                first = "top";
                second = "bottom";
            }
        } else if (inline) {
            boolean bottomFirst = rtl != (flow == WritingModes.SIDEWAYS_LR); // sideways-lr は文字が下から上
            first = bottomFirst ? "bottom" : "top";
            second = bottomFirst ? "top" : "bottom";
        } else {
            boolean leftFirst = flow == WritingModes.VERTICAL_LR || flow == WritingModes.SIDEWAYS_LR;
            first = leftFirst ? "left" : "right";
            second = leftFirst ? "right" : "left";
        }
        return start ? first : second;
    }
}
