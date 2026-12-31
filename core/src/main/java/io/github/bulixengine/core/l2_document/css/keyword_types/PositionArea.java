package io.github.bulixengine.core.l2_document.css.keyword_types;

import java.util.Locale;

/**
 * {@code position-area} の算出の値（BX-326 ④。以前は宣言の文字列のまま持ち、レイアウトが置くたびに語を分け直していた）。2 つの語を、それぞれの
 * 軸（物理の x・y か論理のブロック・インライン）と領域（アンカーの前・後・中央・またぐ）に分けて持つ（CSS Anchor Positioning 1 §3.1）。
 * 軸を持たない語（{@code start}・{@code center} など）は相手の語で軸を決める: 2 つとも軸を持たなければ前がブロック・後ろがインライン、
 * 1 語なら両方の軸に同じ語。軸を持つ 1 語なら、もう一方の軸は {@code span-all}。
 *
 * @param text   宣言の書き方（算出値の直列化）
 * @param first  1 つめの軸の語
 * @param second 2 つめの軸の語（{@code first} と違う軸）
 */
public record PositionArea(String text, Slot first, Slot second) {
    /** {@code none}。 */
    public static final PositionArea NONE = new PositionArea("none", null, null);

    /** 語の軸。{@link #NEUTRAL} は解いた値には残らない（相手の語で決める）。 */
    public enum Axis { X, Y, INLINE, BLOCK, NEUTRAL }

    /** 語の領域（軸の向きで、アンカーの前・後ろ・アンカーの上・前とアンカー・後ろとアンカー・全て）。 */
    public enum Region {
        START, END, CENTER, SPAN_START, SPAN_END, SPAN_ALL;

        /** 向きを裏返した領域。 */
        public Region mirror() {
            return switch (this) {
                case START -> END;
                case END -> START;
                case SPAN_START -> SPAN_END;
                case SPAN_END -> SPAN_START;
                default -> this;
            };
        }
    }

    /**
     * 1 つの軸の語。
     *
     * @param axis     軸（{@link Axis#NEUTRAL} でない）
     * @param region   領域（{@code physical} なら物理の向き〔左から右・上から下〕、それ以外は書字方向の向き）
     * @param physical {@code left}・{@code top} などの物理の語か
     * @param self     要素自身の書字方向で読む語（{@code self-start}・{@code x-self-end} など）か
     */
    public record Slot(Axis axis, Region region, boolean physical, boolean self) { }

    /** {@code none} か（宣言が無いのと同じ）。 */
    public boolean isNone() {
        return first == null;
    }

    /** 値 {@code value}（文法で確かめた字句）。読めなければ null。 */
    public static PositionArea parse(String value) {
        if (value == null) return null;
        String v = value.trim();
        if (v.isEmpty()) return null;
        if (v.equalsIgnoreCase("none")) return NONE;
        Slot[] s = slots(v.toLowerCase(Locale.ROOT).split("\\s+"));
        return s == null ? null : new PositionArea(v, s[0], s[1]);
    }

    /** 語の並び {@code words}（1 つか 2 つ）を 2 つの軸の語へ。読めなければ null（{@code position-try-fallbacks} の項も読む）。 */
    public static PositionArea ofWords(String text, String[] words) {
        Slot[] s = slots(words);
        return s == null ? null : new PositionArea(text, s[0], s[1]);
    }

    private static Slot[] slots(String[] words) {
        if (words.length == 0 || words.length > 2) return null;
        Slot a = word(words[0]);
        if (a == null) return null;
        if (words.length == 1) {
            return switch (a.axis) {
                case X -> new Slot[]{a, spanAll(Axis.Y)};
                case Y -> new Slot[]{spanAll(Axis.X), a};
                case BLOCK -> new Slot[]{a, spanAll(Axis.INLINE)};
                case INLINE -> new Slot[]{spanAll(Axis.BLOCK), a};
                case NEUTRAL -> new Slot[]{on(a, Axis.BLOCK), on(a, Axis.INLINE)};
            };
        }
        Slot b = word(words[1]);
        if (b == null) return null;
        if (a.axis == Axis.NEUTRAL && b.axis == Axis.NEUTRAL) return new Slot[]{on(a, Axis.BLOCK), on(b, Axis.INLINE)};
        if (a.axis == Axis.NEUTRAL) return pair(b, a, false);
        if (b.axis == Axis.NEUTRAL) return pair(a, b, true);
        if (other(a.axis) != b.axis) return null;
        return new Slot[]{a, b};
    }

    /** 軸を持つ語 {@code fixed} と軸を持たない語 {@code free}（{@code center}・{@code span-all} だけが相手になれる）。 */
    private static Slot[] pair(Slot fixed, Slot free, boolean fixedFirst) {
        if (free.region != Region.CENTER && free.region != Region.SPAN_ALL) return null;
        Slot f = on(free, other(fixed.axis));
        return fixedFirst ? new Slot[]{fixed, f} : new Slot[]{f, fixed};
    }

    private static Axis other(Axis a) {
        return switch (a) {
            case X -> Axis.Y;
            case Y -> Axis.X;
            case BLOCK -> Axis.INLINE;
            case INLINE -> Axis.BLOCK;
            case NEUTRAL -> Axis.NEUTRAL;
        };
    }

    private static Slot on(Slot s, Axis axis) {
        return new Slot(axis, s.region, false, s.self);
    }

    private static Slot spanAll(Axis axis) {
        return new Slot(axis, Region.SPAN_ALL, false, false);
    }

    /** 1 語（知らない語なら null）。 */
    private static Slot word(String w) {
        switch (w) {
            case "center": return new Slot(Axis.NEUTRAL, Region.CENTER, false, false);
            case "span-all": return new Slot(Axis.NEUTRAL, Region.SPAN_ALL, false, false);
            case "left": return new Slot(Axis.X, Region.START, true, false);
            case "right": return new Slot(Axis.X, Region.END, true, false);
            case "span-left": return new Slot(Axis.X, Region.SPAN_START, true, false);
            case "span-right": return new Slot(Axis.X, Region.SPAN_END, true, false);
            case "top": return new Slot(Axis.Y, Region.START, true, false);
            case "bottom": return new Slot(Axis.Y, Region.END, true, false);
            case "span-top": return new Slot(Axis.Y, Region.SPAN_START, true, false);
            case "span-bottom": return new Slot(Axis.Y, Region.SPAN_END, true, false);
            default: break;
        }
        boolean span = w.startsWith("span-");
        String rest = span ? w.substring(5) : w;
        Region region;
        if (rest.endsWith("-start") || rest.equals("start")) region = span ? Region.SPAN_START : Region.START;
        else if (rest.endsWith("-end") || rest.equals("end")) region = span ? Region.SPAN_END : Region.END;
        else return null;
        String head = rest.substring(0, rest.lastIndexOf(region == Region.START || region == Region.SPAN_START ? "start" : "end"));
        return switch (head) {
            case "" -> new Slot(Axis.NEUTRAL, region, false, false);
            case "self-" -> new Slot(Axis.NEUTRAL, region, false, true);
            case "x-" -> new Slot(Axis.X, region, false, false);
            case "x-self-" -> new Slot(Axis.X, region, false, true);
            case "y-" -> new Slot(Axis.Y, region, false, false);
            case "y-self-" -> new Slot(Axis.Y, region, false, true);
            case "block-" -> new Slot(Axis.BLOCK, region, false, false);
            case "self-block-" -> new Slot(Axis.BLOCK, region, false, true);
            case "inline-" -> new Slot(Axis.INLINE, region, false, false);
            case "self-inline-" -> new Slot(Axis.INLINE, region, false, true);
            default -> null;
        };
    }

    /** CSS の書き方（宣言のまま）。 */
    public String cssText() {
        return text;
    }
}
