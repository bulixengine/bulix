package com.nishiyu.enderframelib.core.raster.svg;

import com.nishiyu.enderframelib.core.css.StyleSheet;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.raster.Pixmap;
import com.nishiyu.enderframelib.core.text.model.FontResolver;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * 描く SVG の不変の写し（M8-8 ②・決定 F）: 木・要素ごとの規則の提示属性の宣言・内容の署名。描画はこの値を読むだけで、生きた DOM の木と
 * 文書のスタイルシートを読まない。
 *
 * <p>文書の中の {@code <svg>}（inline）は、箱の木を作るときに {@link #copyOf} が部分木を切り離して写し、規則は生きた木の祖先まで照らして
 * 写しの節に付ける（以前は描画が箱の DOM の節から部分木を辿り、描くたびに文書の {@code authorSheet} で照らし直して署名を取っていた。
 * 計画書 §1.5 ⑤）。署名が前回と同じなら前回の写しを使う（写し直さない）。画像の SVG（{@link SvgImage}）は自分の木を持つので写さない。</p>
 */
public final class SvgSnapshot {
    private final HtmlNode root;
    private final Map<HtmlNode, Map<String, String>> declared;
    private final long signature;

    private SvgSnapshot(HtmlNode root, Map<HtmlNode, Map<String, String>> declared, long signature) {
        this.root = root;
        this.declared = declared;
        this.signature = signature;
    }

    /**
     * 文書の中の {@code svg} 要素 {@code live} の写し。{@code sheet} は文書の作者のスタイルシート（無ければ null）。内容と規則の宣言の署名が
     * {@code prev} と同じなら {@code prev} を返す。
     */
    public static SvgSnapshot copyOf(HtmlNode live, StyleSheet sheet, SvgSnapshot prev) {
        Map<HtmlNode, Map<String, String>> liveDeclared = SvgCascade.of(live, sheet);
        long signature = SvgRenderer.signatureDeclared(live, liveDeclared);
        if (prev != null && prev.signature == signature) return prev;
        HtmlNode copy = live.cloneNode(true);
        Map<HtmlNode, Map<String, String>> declared = liveDeclared.isEmpty() ? Map.of() : new IdentityHashMap<>();
        if (!liveDeclared.isEmpty()) remap(live, copy, liveDeclared, declared);
        return new SvgSnapshot(copy, declared.isEmpty() ? Map.of() : Collections.unmodifiableMap(declared), signature);
    }

    /** 画像の SVG の木 {@code root}（文書に属さない。写さない）と、その SVG 自身の {@code <style>} の規則。 */
    static SvgSnapshot ofImage(HtmlNode root, StyleSheet sheet) {
        Map<HtmlNode, Map<String, String>> declared = SvgCascade.of(root, sheet);
        return new SvgSnapshot(root, declared, SvgRenderer.signatureDeclared(root, declared));
    }

    /** 生きた木の節の宣言を、同じ形の写しの木の節へ付け替える（{@code cloneNode(true)} は子の並びを保つ）。 */
    private static void remap(HtmlNode live, HtmlNode copy, Map<HtmlNode, Map<String, String>> from, Map<HtmlNode, Map<String, String>> to) {
        Map<String, String> d = from.get(live);
        if (d != null) to.put(copy, d);
        List<HtmlNode> a = live.children(), b = copy.children();
        for (int i = 0, n = Math.min(a.size(), b.size()); i < n; i++) remap(a.get(i), b.get(i), from, to);
    }

    /** 写しの木の根（{@link SvgReference} が {@code <clipPath>}・{@code <mask>} の中身を読む）。 */
    HtmlNode root() {
        return root;
    }

    /** 写しの節ごとの規則の提示属性の宣言。 */
    Map<HtmlNode, Map<String, String>> declared() {
        return declared;
    }

    /** 内容（要素名・属性・文字・規則の宣言）の署名。同じ署名・同じ大きさ・同じ currentColor なら同じ画素になる。 */
    public long signature() {
        return signature;
    }

    /** {@code pxW × pxH} に描く（{@code SvgRenderer#renderDeclared}）。 */
    public Pixmap render(int pxW, int pxH, int currentColor, FontResolver fonts) {
        return render(pxW, pxH, Double.NaN, Double.NaN, currentColor, fonts);
    }

    /** 具体的な大きさ {@code cssW × cssH}（CSS px。文書が寸法を持たないときのビューポート）の画像を {@code pxW × pxH} に描く（M9-3B ②）。 */
    public Pixmap render(int pxW, int pxH, double cssW, double cssH, int currentColor, FontResolver fonts) {
        return SvgRenderer.renderDeclared(root, pxW, pxH, cssW, cssH, currentColor, fonts, declared);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof SvgSnapshot s && s.signature == signature;
    }

    @Override
    public int hashCode() {
        return Long.hashCode(signature);
    }
}
