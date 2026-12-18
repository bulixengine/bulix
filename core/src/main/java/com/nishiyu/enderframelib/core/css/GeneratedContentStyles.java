package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.css.model.StateLookup;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;

import java.util.Map;

/**
 * 生成内容（{@code ::before} / {@code ::after}・CSS のカウンタ）のスタイル側の入口（Engine v3 M2b-1）。css の外の層（{@code core/box}）が
 * {@link StyleResolver.PseudoType}・{@link StyleSheet.StyleRule} の入れ子型に触れずに使うためのトップレベルの関数。
 */
public final class GeneratedContentStyles {
    private GeneratedContentStyles() { }

    /**
     * {@code ::before}（{@code after} なら {@code ::after}）の算出スタイル（{@link StyleResolver#resolvePseudoStyle} そのまま）。
     * 箱を作らない（{@code content} が none / normal・{@code display: none}・規則が無い）なら null。
     */
    public static ComputedStyle resolve(HtmlNode owner, boolean after, StyleSheet sheet, StateLookup lookup, ComputedStyle ownerStyle,
                                        Map<String, String> env, float rootFontSize, float rootLineHeight, int viewportW, int viewportH) {
        return StyleResolver.resolvePseudoStyle(owner, after ? StyleResolver.PseudoType.AFTER : StyleResolver.PseudoType.BEFORE, sheet,
                lookup, ownerStyle, env, rootFontSize, rootLineHeight, viewportW, viewportH);
    }

    /** {@link #resolve} の、遷移・キーフレームの今の値 {@code animated} を宣言に重ねる版（疑似要素の補間。M9-4 ②）。 */
    public static ComputedStyle resolve(HtmlNode owner, boolean after, StyleSheet sheet, StateLookup lookup, ComputedStyle ownerStyle,
                                        Map<String, String> env, float rootFontSize, float rootLineHeight, int viewportW, int viewportH,
                                        Map<String, String> animated) {
        return StyleResolver.resolvePseudoStyle(owner, after ? StyleResolver.PseudoType.AFTER : StyleResolver.PseudoType.BEFORE, sheet,
                lookup, ownerStyle, env, rootFontSize, rootLineHeight, viewportW, viewportH, null, animated);
    }

    /**
     * {@link #resolve} の {@code @starting-style} の規則を加えた版（初めて箱を作る疑似要素の遷移の始まり。M9-4 ④）。当たる規則が無ければ null。
     */
    public static ComputedStyle resolveStarting(HtmlNode owner, boolean after, StyleSheet sheet, StateLookup lookup, ComputedStyle ownerStyle,
                                                Map<String, String> env, float rootFontSize, float rootLineHeight, int viewportW, int viewportH) {
        return StyleResolver.resolveStartingPseudoStyle(owner, after ? StyleResolver.PseudoType.AFTER : StyleResolver.PseudoType.BEFORE, sheet,
                lookup, ownerStyle, env, rootFontSize, rootLineHeight, viewportW, viewportH);
    }

    /**
     * {@code ::marker} の規則が宣言したスタイル（{@link StyleResolver#resolvePseudoStyle} の MARKER。規則が無ければ null）。
     * 箱のスタイルは持ち主の {@link ComputedStyle#derivedMarker} で UA の上書きを掛けて作る。
     */
    public static ComputedStyle markerDeclared(HtmlNode owner, StyleSheet sheet, StateLookup lookup, ComputedStyle ownerStyle,
                                               Map<String, String> env, float rootFontSize, float rootLineHeight, int viewportW, int viewportH) {
        return StyleResolver.resolvePseudoStyle(owner, StyleResolver.PseudoType.MARKER, sheet, lookup, ownerStyle, env, rootFontSize,
                rootLineHeight, viewportW, viewportH);
    }

    /** {@code ::first-line} の規則が宣言したスタイル（{@link StyleResolver#resolvePseudoStyle} の FIRST_LINE。規則が無ければ null）。 */
    public static ComputedStyle firstLineDeclared(HtmlNode owner, StyleSheet sheet, StateLookup lookup, ComputedStyle ownerStyle,
                                                  Map<String, String> env, float rootFontSize, float rootLineHeight, int viewportW, int viewportH) {
        return StyleResolver.resolvePseudoStyle(owner, StyleResolver.PseudoType.FIRST_LINE, sheet, lookup, ownerStyle, env, rootFontSize,
                rootLineHeight, viewportW, viewportH);
    }

    /**
     * {@code ::first-letter} の規則が宣言したスタイル（{@link StyleResolver#resolvePseudoStyle} の FIRST_LETTER。規則が無ければ null）。照合は持ち主
     * {@code owner} で、継承元 {@code parentStyle} は最初の文字を中に持つ箱（CSS Pseudo 4 §3.6。持ち主の中のインライン要素のこともある）。
     */
    public static ComputedStyle firstLetterDeclared(HtmlNode owner, StyleSheet sheet, StateLookup lookup, ComputedStyle parentStyle,
                                                    Map<String, String> env, float rootFontSize, float rootLineHeight, int viewportW, int viewportH) {
        return StyleResolver.resolvePseudoStyle(owner, StyleResolver.PseudoType.FIRST_LETTER, sheet, lookup, parentStyle, env, rootFontSize,
                rootLineHeight, viewportW, viewportH);
    }

    /** {@code ::backdrop} の規則が宣言したスタイル（{@link StyleResolver#resolvePseudoStyle} の BACKDROP。規則が無ければ null）。 */
    public static ComputedStyle backdropDeclared(HtmlNode owner, StyleSheet sheet, StateLookup lookup, ComputedStyle ownerStyle,
                                                 Map<String, String> env, float rootFontSize, float rootLineHeight, int viewportW, int viewportH) {
        return StyleResolver.resolvePseudoStyle(owner, StyleResolver.PseudoType.BACKDROP, sheet, lookup, ownerStyle, env, rootFontSize,
                rootLineHeight, viewportW, viewportH);
    }

    /** {@code list-style-position: inside}（マーカーを流れの中の原子にする）か。 */
    public static boolean markerInside(Style st) {
        return st.inherited.listStylePosition == com.nishiyu.enderframelib.core.css.model.CssKeywords.ListStylePosition.INSIDE;
    }
}
