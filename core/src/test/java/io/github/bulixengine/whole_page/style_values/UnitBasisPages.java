package io.github.bulixengine.whole_page.style_values;

import io.github.bulixengine.test_support.page_samples.BorderImageSamples;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 長さか色を取る項目を 100×80 の区画に 1 つずつ並べた頁（{@link UnitBasisSweepTest} の見本。BX-399A）。同じ頁を、値の書き方・文脈・基準だけを
 * 替えて組めるので、項目を 1 行足せば全ての単位・文脈・基準で調べられる。
 *
 * <p>宣言と中身の {@code %s} が調べる値、{@code %i} が区画の番号。{@code %s} を書いたプロパティが、その項目の調べるプロパティである
 * （{@link Case#properties}）。長さと色を両方取るショートハンド（{@code border}・{@code background} ほか）には書かず、ロングハンドに書く。</p>
 */
final class UnitBasisPages {
    /** 頁の幅と高さ、区画の幅と高さ、1 段の区画の数。 */
    static final int W = 1000, H = 1250, CELL_W = 100, CELL_H = 80, COLUMNS = 10;
    /** 長さの項目に入れる px の値（{@link UnitBasisSweepTest} が各単位で同じ長さを書く）と、違いを見るための別の値。 */
    static final String PX = "10px", OTHER_PX = "6px";

    /**
     * 項目 1 つ。
     *
     * @param extra 調べる値と一緒に要る宣言
     * @param decl  調べる値を持つ宣言（空なら中身 {@code body} の {@code style} が持つ。そのときは要素の文脈だけで調べる）
     * @param aux   区画の包みに足す規則（{@code &} が包み {@code .w}。調べる値を持ってもよい。無ければ空）
     */
    record Case(String name, boolean color, String extra, String decl, String body, String aux) {
        private static final Pattern PROPERTY = Pattern.compile("([a-z-]+)\\s*:[^:;']*%s");

        /** 調べるプロパティの名前（{@code %s} を書いた宣言の名前）。 */
        List<String> properties() {
            List<String> out = new ArrayList<>();
            Matcher m = PROPERTY.matcher(decl + " " + body + " " + aux);
            while (m.find()) out.add(m.group(1));
            return out;
        }
    }

    /** 調べる文脈。 */
    enum Context {
        SELF, BEFORE, FIRST_LINE, FIRST_LETTER, MARKER, PLACEHOLDER, INHERIT, KEYFRAMES, TRANSITION;

        /** 項目を疑似要素に書く文脈か。 */
        boolean pseudo() {
            return this == BEFORE || this == FIRST_LINE || this == FIRST_LETTER || this == MARKER || this == PLACEHOLDER;
        }

        String css() {
            return name().toLowerCase(java.util.Locale.ROOT).replace('_', '-');
        }
    }

    private static final String TEXT = "ab cd<i></i> ef gh ij", IMAGE = "linear-gradient(red,blue)", MASK = "linear-gradient(#000 0 0)",
            BOX = "width:40px;height:40px;margin:15px", BLOCK = "<u style='display:block;width:70px;height:60px;background:lime'></u>",
            SVG = "<svg width=90 height=70>",
            SQUARE = "url(" + nineColors() + ")";

    static final List<Case> CASES = cases();

    private UnitBasisPages() { }

    /** 項目の表を組む（組む間だけの列）。 */
    private static List<Case> cases() {
        Builder b = new Builder();
        for (String p : List.of("margin-left", "margin-top", "padding-left", "padding-top", "min-width", "min-height")) {
            b.length(p, "overflow:hidden;width:5px;height:5px", p + ":%s", "");
        }
        b.length("margin-right", "float:left;width:20px;height:20px", "margin-right:%s", "").aux("&{overflow:hidden}&::after{content:'x'}");
        b.length("margin-bottom", "width:20px;height:20px", "margin-bottom:%s", "").aux("&::after{content:'x';display:block}");
        b.length("padding-right", "width:5px;height:5px", "padding-right:%s", "");
        b.length("padding-bottom", "width:5px;height:5px", "padding-bottom:%s", "");
        b.length("margin-block", "width:30px;height:30px", "margin-block-start:%s", "");
        b.length("width", "height:30px", "width:%s", "");
        b.length("height", "width:30px", "height:%s", "");
        b.length("max-width", "height:30px", "max-width:%s", "");
        b.length("max-height", "height:60px", "max-height:%s", "");
        for (String p : List.of("left", "top", "right", "bottom", "inset-inline-start")) {
            b.length(p, "position:absolute;width:30px;height:30px", p + ":%s", "");
        }
        b.length("relative top", "position:relative;width:30px;height:30px", "top:%s", "");
        b.length("sticky top", "height:60px;overflow:auto", "",
                "<div style='position:sticky;top:%s;width:30px;height:20px;background:lime'></div><div style='height:200px'></div>");
        for (String side : List.of("top", "right", "bottom", "left")) {
            b.length("border-" + side + "-width", "width:30px;height:30px;border:0 solid blue", "border-" + side + "-width:%s", "");
        }
        b.length("border-radius", BOX, "border-radius:%s", "");
        b.length("outline-width", BOX + ";outline:0 solid blue", "outline-width:%s", "");
        b.length("outline-offset", BOX + ";outline:2px solid blue", "outline-offset:%s", "");
        b.length("box-shadow", BOX, "box-shadow:%s %s 0 blue", "");
        b.length("box-shadow blur", BOX, "box-shadow:0 0 %s blue", "");
        b.length("box-shadow inset", BOX, "box-shadow:inset %s 0 0 blue", "");
        b.length("text-shadow", "", "text-shadow:%s %s 0 blue", TEXT);
        b.length("letter-spacing", "", "letter-spacing:%s", TEXT);
        b.length("word-spacing", "", "word-spacing:%s", TEXT);
        b.length("text-indent", "", "text-indent:%s", TEXT);
        b.length("tab-size", "white-space:pre", "tab-size:%s", "a\tb");
        b.length("line-height", "", "line-height:%s", TEXT);
        b.length("font-size", "", "font-size:%s", TEXT);
        b.length("vertical-align", "display:inline-block", "vertical-align:%s", "b")
                .aux("&::after{content:'';display:inline-block;width:5px;height:45px;background:red}");
        b.length("text-stroke", "-webkit-text-stroke-color:blue", "-webkit-text-stroke-width:%s", "ab");
        b.length("gap", "display:flex;flex-direction:column", "gap:%s", "<u>a</u><u>b</u>");
        b.length("flex-basis", "display:flex", "", "<u style='flex-grow:0;flex-shrink:0;flex-basis:%s;height:20px'></u><u>b</u>");
        b.length("grid-template-columns", "display:grid", "grid-template-columns:%s 30px", "<u>a</u><u>b</u>");
        b.length("grid-template-rows", "display:grid", "grid-template-rows:%s 30px", "<u></u><u>b</u>");
        b.length("grid-auto-rows", "display:grid", "grid-auto-rows:%s", "<u></u><u></u>");
        b.length("grid-auto-columns", "display:grid;grid-auto-flow:column;justify-content:start", "grid-auto-columns:%s", "<u>a</u><u>b</u>");
        b.length("column-gap (multicol)", "columns:2", "column-gap:%s", "<u>a</u><br><u>b</u>");
        b.length("column-width", "column-gap:0", "column-width:%s", "<u>a</u><br><u>b</u><br><u>c</u>");
        b.length("column-rule-width", "columns:2;column-gap:40px;column-rule:0 solid blue", "column-rule-width:%s", "<u>a</u><br><u>b</u>");
        b.length("border-spacing", "display:table", "border-spacing:%s",
                "<u style='display:table-cell'>a</u><u style='display:table-cell'>b</u>");
        b.length("list-style-image", "display:list-item;list-style-position:inside", "list-style-image:linear-gradient(90deg,red calc(%s - 5px),blue 0)", "a");
        b.length("content", "", "", "").aux("&::before{content:linear-gradient(90deg,red %s,blue 0);display:block;width:60px;height:30px}");
        layers(b);
        effects(b);
        svg(b);
        colors(b);
        if ((b.out.size() + COLUMNS - 1) / COLUMNS * CELL_H > H) throw new IllegalStateException("頁に入らない: " + b.out.size());
        return List.copyOf(b.out);
    }

    private static String nineColors() {
        try {
            return BorderImageSamples.nineColorPngDataUrl();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void layers(Builder b) {
        String area = "width:80px;height:60px", tile = area + ";background:" + IMAGE + " 0 0/30px 30px no-repeat";
        b.length("background-position", tile, "background-position:%s 0", "");
        b.length("background-size", tile, "background-size:%s %s", "");
        b.length("gradient stop", area, "background-image:linear-gradient(90deg,red %s,blue 0)", "");
        b.length("radial radius", area, "background-image:radial-gradient(circle %s at 40px 30px,red,blue)", "");
        b.length("radial center", area, "background-image:radial-gradient(circle 20px at %s 30px,red,blue)", "");
        b.length("conic center", area, "background-image:conic-gradient(at %s 30px,red,blue)", "");
        String framed = "margin:15px;width:30px;height:30px;border:20px solid;border-image:" + SQUARE + " 4";
        b.length("border-image-width", framed, "border-image-width:%s", "");
        b.length("border-image-outset", framed, "border-image-outset:%s", "");
        b.length("border-image-source", framed, "border-image-source:linear-gradient(90deg,red %s,blue 0)", "");
        String mask = area + ";mask:" + MASK + " 0 0/30px 30px no-repeat";
        b.length("mask-position", mask, "mask-position:%s 0", "");
        b.length("mask-size", mask, "mask-size:%s %s", "");
        b.length("mask-image", area, "mask-image:linear-gradient(90deg,#000 %s,transparent 0)", "");
        b.length("object-position", "", "", ("<img style='width:80px;height:60px;object-fit:none;object-position:%s 0' src=\"data:image/svg+xml,"
                + "%3Csvg xmlns=%22http://www.w3.org/2000/svg%22 width=%2230%22 height=%2230%22%3E%3Crect width=%2230%22 height=%2230%22 "
                + "fill=%22red%22/%3E%3C/svg%3E\">"));
    }

    private static void effects(Builder b) {
        String area = "width:60px;height:60px";
        b.length("clip-path inset", area, "clip-path:inset(%s)", "");
        b.length("clip-path circle", area, "clip-path:circle(%s at 30px 30px)", "");
        b.length("clip-path polygon", area, "clip-path:polygon(0 0,%s 0,60px 60px)", "");
        b.length("clip rect", "position:absolute;" + area, "clip:rect(%s 50px 50px 0)", "");
        b.length("transform", BOX, "transform:translateX(%s)", "");
        b.length("translate", BOX, "translate:%s", "");
        b.length("transform-origin", BOX + ";transform:rotate(30deg)", "transform-origin:%s 0", "");
        b.length("perspective()", BOX, "transform:perspective(calc(%s * 8)) rotateY(40deg)", "");
        b.length("perspective", "width:90px;height:60px", "perspective:%s", BLOCK.replace("background", "transform:rotateY(40deg);background"));
        b.length("filter blur", BOX, "filter:blur(%s)", "");
        b.length("filter drop-shadow", BOX, "filter:drop-shadow(%s %s 0 blue)", "");
        b.length("backdrop-filter", "background:none;position:absolute;left:10px;top:5px;" + area, "backdrop-filter:blur(%s)", "")
                .aux("&{height:80px;background:linear-gradient(90deg,red 50%,blue 0)}");
        b.length("contain-intrinsic-size", "display:inline-block;contain:size", "contain-intrinsic-size:%s", "");
    }

    private static void svg(Builder b) {
        b.length("svg stroke-width", "", "", SVG + "<path d='M5 30H80' stroke=blue style='stroke-width:%s'/></svg>");
        b.length("svg stroke-dasharray", "", "", SVG + "<path d='M5 30H80' stroke=blue stroke-width=6 style='stroke-dasharray:%s'/></svg>");
        b.length("svg rect width", "", "", SVG + "<rect width='%s' height=20 fill=blue /></svg>");
        b.length("svg rect x", "", "", SVG + "<rect x='%s' width=30 height=20 fill=blue /></svg>");
        b.length("svg circle r", "", "", SVG + "<circle cx=40 cy=30 r='%s' fill=blue /></svg>");
        b.length("svg use x", "", "", SVG + "<defs><rect id=q%i width=30 height=20 fill=blue /></defs><use href='#q%i' x='%s'/></svg>");
        b.length("svg font-size", "", "", SVG + "<text y=40 style='font-size:%s'>ab</text></svg>");
        b.length("svg clip-path", "", "", SVG + "<rect width=60 height=60 fill=blue style='clip-path:inset(%s)'/></svg>");
        b.length("svg transform", "", "", SVG + "<rect width=30 height=30 fill=blue style='transform:translateX(%s)'/></svg>");
        b.length("svg clipPath", "", "", SVG + "<clipPath id=p%i><rect x='%s' width=30 height=60 /></clipPath>"
                + "<rect width=80 height=60 fill=blue clip-path='url(#p%i)'/></svg>");
        b.length("svg mask", "", "", SVG + "<mask id=m%i maskUnits=userSpaceOnUse x='%s' y=0 width=40 height=60>"
                + "<rect width=90 height=70 fill=white /></mask><rect width=80 height=60 fill=blue mask='url(#m%i)'/></svg>");
    }

    private static void colors(Builder b) {
        b.color("color", "", "color:%s", TEXT);
        b.color("text-decoration color", "", "text-decoration:underline %s", TEXT);
        b.color("border-color", "width:30px;height:30px;border:8px solid", "border-color:%s", "");
        b.color("outline-color", BOX + ";outline:4px solid", "outline-color:%s", "");
        b.color("box-shadow color", BOX, "box-shadow:8px 8px 0 %s", "");
        b.color("text-shadow color", "", "text-shadow:9px 9px 0 %s", TEXT);
        b.color("gradient color", "width:80px;height:60px", "background-image:linear-gradient(%s,lime)", "");
        b.color("background-color", "width:40px;height:40px", "background-color:color-mix(in srgb,%s 50%,lime)", "");
        b.color("drop-shadow color", BOX, "filter:drop-shadow(8px 8px 0 %s)", "");
        b.color("text-stroke color", "-webkit-text-stroke-width:2px", "-webkit-text-stroke-color:%s", "ab");
        b.color("column-rule-color", "columns:2;column-gap:30px;column-rule:6px solid", "column-rule-color:%s", "<u>a</u><br><u>b</u>");
        b.color("accent-color", "", "", "<input type=checkbox checked style='width:40px;height:40px;accent-color:%s'>");
        b.color("svg fill", "", "", SVG + "<rect width=40 height=40 fill='%s'/></svg>");
    }

    private static final class Builder {
        final List<Case> out = new ArrayList<>();

        Builder length(String name, String extra, String decl, String body) { return add(name, false, extra, decl, body); }

        Builder color(String name, String extra, String decl, String body) { return add(name, true, extra, decl, body); }

        private Builder add(String name, boolean color, String extra, String decl, String body) {
            out.add(new Case(name, color, extra, decl, body, ""));
            return this;
        }

        /** 直前の項目に、区画の包みの規則を足す。 */
        void aux(String rules) {
            Case c = out.removeLast();
            out.add(new Case(c.name, c.color, c.extra, c.decl, c.body, rules));
        }
    }

    /** 区画 {@code i} に置いた項目の左上の座標。 */
    static int cellX(int i) { return i % COLUMNS * CELL_W; }

    static int cellY(int i) { return i / COLUMNS * CELL_H; }

    /**
     * 文脈 {@code ctx} で全ての項目を並べた頁。{@code length} は長さの項目に、{@code color} は色の項目に入れる値、{@code root} は基準の宣言、
     * {@code changed} は基準を変えた後の頁か（根の {@code class=z}）。
     */
    static String page(Context ctx, String length, String color, String root, boolean changed) {
        StringBuilder css = new StringBuilder("html{font-size:40px;line-height:50px}body{margin:0;font:20px/25px sans-serif}"
                + ".cell{position:absolute;width:100px;height:80px;overflow:hidden;color:blue}.b{background:#ccc}"
                + "i{display:inline-block;width:6px;height:9px;background:lime}u{text-decoration:none;background:lime}"
                + "input{font:inherit;line-height:inherit;color:inherit;border:0;padding:0;width:90px;display:block}svg{display:block}");
        // コンテナにするのは、コンテナの単位を調べる頁だけ（容器の中は大きさが変わると全て解き直されるので、解き直しの漏れが見えなくなる）
        if (length.contains("cq")) css.append(".cell{container-type:size}");
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < CASES.size(); i++) {
            Case k = CASES.get(i);
            String value = k.color ? color : length, start = k.color ? "red" : "4px", cell = "#c" + i + " ";
            String decl = k.decl.replace("%s", value), from = k.decl.replace("%s", start);
            String inner = k.body.replace("%s", value).replace("%i", Integer.toString(i));
            // 疑似要素を項目にすると番号を数える文書になり、何が変わっても全ての要素を解き直すので、ほかの項目の漏れが見えなくなる
            boolean counts = ctx.pseudo() && k.extra.contains("list-item");
            String extra = counts ? "" : k.extra;
            if (counts) decl = "";
            if (!k.aux.isEmpty()) css.append(k.aux.replace("&", cell + ".w").replace("%s", value));
            switch (ctx) {
                case SELF -> css.append(cell).append(".b{").append(extra).append(';').append(decl).append('}');
                case BEFORE -> {
                    css.append(cell).append(".b::before{content:'ab cd';display:block;background:#caa;").append(extra).append(';').append(decl).append('}');
                    inner = "";
                }
                case FIRST_LINE, FIRST_LETTER -> {
                    css.append(cell).append(".b::").append(ctx.css()).append('{').append(extra).append(';').append(decl).append('}');
                    inner = TEXT;
                }
                case MARKER -> {
                    css.append(cell).append(".b{display:list-item;list-style:inside '#ab '}").append(cell).append(".b::marker{")
                            .append(extra).append(';').append(decl).append('}');
                    inner = TEXT;
                }
                case PLACEHOLDER -> {
                    css.append(cell).append("input::placeholder{").append(extra).append(';').append(decl).append('}');
                    inner = "<input placeholder='ab cd'>";
                }
                case INHERIT -> {
                    css.append(cell).append(".w{").append(decl).append('}').append(cell).append(".b{").append(extra).append('}');
                    if (k.body.isEmpty()) inner = TEXT;
                }
                case KEYFRAMES -> css.append(cell).append(".b{").append(extra).append(";animation:k").append(i)
                        .append(" 1s linear -0.5s infinite paused}@keyframes k").append(i).append("{from{").append(from).append("}to{")
                        .append(decl).append("}}");
                case TRANSITION -> css.append(cell).append(".b{").append(extra).append(';').append(from)
                        .append(";transition:all 1s linear}.t ").append(cell).append(".b{").append(decl).append('}');
            }
            if (ctx != Context.SELF && k.decl.isEmpty()) inner = "";
            body.append("<div class=cell id=c").append(i).append(" style='left:").append(cellX(i)).append("px;top:").append(cellY(i))
                    .append("px'><div class=w><div class=b>").append(inner).append("</div></div></div>");
        }
        return "<html id=r" + (changed ? " class=z" : "") + "><head><style>" + css + root + "</style></head><body>" + body + "</body></html>";
    }
}
