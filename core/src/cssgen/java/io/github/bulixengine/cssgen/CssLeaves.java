package io.github.bulixengine.cssgen;

import java.util.List;

/**
 * 生成するクラスの置き場（{@code core.l2_document.css} の下の葉。BX-419B）。葉は下から順に並び、生成物は自分より下の葉だけを読む。
 */
final class CssLeaves {
    private CssLeaves() {}

    static final String CSS = "io.github.bulixengine.core.l2_document.css.";
    /** 生成物が関わる葉（下から順）。 */
    private static final List<String> ORDER = List.of("syntax", "value.calc", "value.color", "value.shape", "value.effect", "value.image", "value.grid", "value.text", "property", "rule", "style");

    /** 生成物 {@code cls} の葉。 */
    private static String leafOf(String cls) {
        if (cls.equals("CssProperty") || cls.equals("CssPropertyIndex")) return "syntax";
        return cls.startsWith("Property") || cls.equals("ShorthandTable") ? "property" : "style";
    }

    static String packageOf(String cls) {
        return CSS + leafOf(cls);
    }

    /** 生成物 {@code cls} の書き出し: パッケージと、下の葉の import。 */
    static String open(String cls) {
        String leaf = leafOf(cls);
        StringBuilder s = new StringBuilder("package " + CSS + leaf + ";\n\n");
        for (String below : ORDER.subList(0, ORDER.indexOf(leaf))) s.append("import ").append(CSS).append(below).append(".*;\n");
        return s.append(leaf.equals("syntax") ? "" : "\n").toString();
    }
}
