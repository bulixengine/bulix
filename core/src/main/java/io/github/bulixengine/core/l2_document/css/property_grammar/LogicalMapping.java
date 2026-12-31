package io.github.bulixengine.core.l2_document.css.property_grammar;

import io.github.bulixengine.core.l2_document.css.css_syntax.ParsedValue;
import java.util.LinkedHashMap;
import java.util.Map;

/** 論理プロパティ（CSS Logical 1）の、物理への写像の種類と、論理のショートハンドの展開器。宣言の表（{@code PropertySpecs}）が名前を渡す。 */
public final class LogicalMapping {
    private LogicalMapping() {}
    /** 論理の軸（{@link #size} の軸）。 */
    public static final int INLINE = 0, BLOCK = 1;

    /** 論理の辺（{@link #side} の辺）。 */
    public static final int INLINE_START = 0, INLINE_END = 1, BLOCK_START = 2, BLOCK_END = 3;

    public static final int SIDE = 0, SIZE = 1, CORNER = 2;

    /**
     * 物理への写像。{@code template} の {@code %s} に物理の辺（top / right / bottom / left）か軸（width / height）を入れた名前が写す先。
     * 角は {@code border-<縦の辺>-<横の辺>-radius}。
     */
    public record Mapping(int kind, int slot, String template) {}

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

    /** {@code margin-inline: <始め> <終わり>?}（1 値なら両方）。 */
    static Map<String, ParsedValue> pair(String start, String end, ParsedValue value) {
        return ShorthandExpanders.twoValues(value, start, end);
    }

    /** {@code border-inline-start: <width> || <style> || <color>}（{@code prefix} は {@code border-inline-start}）。 */
    static Map<String, ParsedValue> borderSide(String prefix, ParsedValue value) {
        return ShorthandExpanders.borderSide(prefix.substring("border-".length()), value);
    }

    /** {@code border-inline} は始めと終わりの辺のショートハンドへ同じ値を配る（辺のショートハンドがさらに分ける）。 */
    static Map<String, ParsedValue> both(String start, String end, ParsedValue value) {
        if (ShorthandExpanders.borderSide("top", value).isEmpty()) return Map.of();
        Map<String, ParsedValue> out = new LinkedHashMap<>();
        out.put(start, value);
        out.put(end, value);
        return out;
    }
}
