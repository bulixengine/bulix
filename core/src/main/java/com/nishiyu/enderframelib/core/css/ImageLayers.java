package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.css.CssSyntax.ComponentValue;
import com.nishiyu.enderframelib.core.css.CssSyntax.Token;
import com.nishiyu.enderframelib.core.css.CssSyntax.Type;
import com.nishiyu.enderframelib.core.media.ImageChoice;
import com.nishiyu.enderframelib.core.media.ImageSources;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * {@code background-image}・{@code mask-image} の算出値（{@code <image> | none} のカンマ区切りの層）を、層ごとの書き方と画像の種類に 1 回だけ
 * 分けた値（M9-3A）。種類は字句の木の先頭の関数・字句で決める（大文字・小文字に依らない）。{@code url()} の URL と {@code image-set()} の
 * 候補もここで 1 回だけ読み（M9-3B。描画は密度を選ぶだけ）、勾配も層ごとに 1 回だけ型にする（{@link CssGradient}。M9-3B ②）。
 *
 * <p>何が壊れていたか: 以前は算出値を文字列のまま持ち、層の費用の見積もり（{@code LayerCost}）が {@code "linear-gradient("} などの部分文字列を
 * 大文字・小文字を区別して数え（{@code LINEAR-GRADIENT(} は単色の重みだった）、マスクの有無は描画が層を組むたびに区切り直していた。</p>
 */
public final class ImageLayers {

    /** 層の画像の種類。{@code OTHER} は {@code cross-fade()}・{@code element()} ほか（描かない・知らない関数を含む）。 */
    public enum Kind { NONE, URL, IMAGE_SET, LINEAR_GRADIENT, RADIAL_GRADIENT, CONIC_GRADIENT, OTHER }

    private final String text;
    private final List<String> texts;
    private final Kind[] kinds;
    /** 層ごとの {@code url()} の URL（{@code URL} の層だけ。他は null）。 */
    private final String[] urls;
    /** 層ごとの {@code image-set()} の候補（{@code IMAGE_SET} の層だけ。他は null）。 */
    private final List<ImageSources.Candidate>[] sets;
    /** 層ごとの勾配（勾配の層で読めたものだけ。他は null）。 */
    private final CssGradient.Gradient[] gradients;
    /** 描いて使える層（URL・勾配・1 倍の密度で選べる {@code image-set()}）がある。マスクの有無（{@code SceneLayerProps}）。 */
    private final boolean paints;

    private ImageLayers(String text, List<String> texts, Kind[] kinds, String[] urls, List<ImageSources.Candidate>[] sets,
                        CssGradient.Gradient[] gradients, boolean paints) {
        this.text = text;
        this.texts = texts;
        this.kinds = kinds;
        this.urls = urls;
        this.sets = sets;
        this.gradients = gradients;
        this.paints = paints;
    }

    /** 字句がちょうど {@code none} の値（初期値・一括指定が配る値。要素ごとに解いて作らない）。 */
    @SuppressWarnings("unchecked")
    private static final ImageLayers NONE = new ImageLayers("none", List.of("none"), new Kind[]{Kind.NONE}, new String[1], new List[1],
            new CssGradient.Gradient[1], false);

    /** 値を読む。null は null。 */
    @SuppressWarnings("unchecked")
    public static ImageLayers parse(String value) {
        if (value == null) return null;
        if ("none".equals(value)) return NONE;
        List<String> texts = new ArrayList<>();
        List<Kind> kinds = new ArrayList<>();
        List<String> urls = new ArrayList<>();
        List<List<ImageSources.Candidate>> sets = new ArrayList<>();
        List<CssGradient.Gradient> gradients = new ArrayList<>();
        boolean paints = false;
        for (List<ComponentValue> part : CssSyntax.split(CssSyntax.parseComponentValues(value), Type.COMMA)) {
            List<ComponentValue> layer = CssSyntax.trim(part);
            String t = CssSyntax.serialize(layer).trim();
            if (t.isEmpty()) continue;
            Kind k = kindOf(layer);
            List<ImageSources.Candidate> set = k == Kind.IMAGE_SET ? ImageSources.imageSetCandidates(t) : null;
            texts.add(t);
            kinds.add(k);
            urls.add(k == Kind.URL ? urlOf(layer.getFirst()) : null);
            sets.add(set);
            boolean gradient = k == Kind.LINEAR_GRADIENT || k == Kind.RADIAL_GRADIENT || k == Kind.CONIC_GRADIENT;
            gradients.add(gradient && layer.getFirst() instanceof CssSyntax.Function f ? CssGradient.parse(f) : null);
            paints |= k == Kind.URL || k == Kind.LINEAR_GRADIENT || k == Kind.RADIAL_GRADIENT || k == Kind.CONIC_GRADIENT
                    || set != null && !set.isEmpty();
        }
        return new ImageLayers(value, List.copyOf(texts), kinds.toArray(Kind[]::new), urls.toArray(String[]::new),
                sets.toArray(List[]::new), gradients.toArray(CssGradient.Gradient[]::new), paints);
    }

    /** {@code url(a.png)}（字句 1 つ）・{@code url("a.png")}・{@code src("a.png")} の URL。 */
    private static String urlOf(ComponentValue v) {
        if (v instanceof CssSyntax.Function f) {
            for (ComponentValue a : f.args()) {
                Token t = CssSyntax.tokenOf(a);
                if (t != null && t.type() == Type.STRING) return t.value();
            }
            return null;
        }
        Token t = CssSyntax.tokenOf(v);
        return t != null && t.type() == Type.URL ? t.value() : null;
    }

    /**
     * 層 {@code i} の画像: {@code url()} の URL（密度 1）か、{@code image-set()} の候補から密度 {@code dppx} で選んだもの。勾配・{@code none}・
     * 読めない層は null。
     */
    public ImageChoice image(int i, double dppx) {
        if (urls[i] != null) return new ImageChoice(urls[i], 1.0);
        return sets[i] != null ? ImageSources.pick(sets[i], dppx) : null;
    }

    /** 層が引く全ての画像の URL（{@code url()} と {@code image-set()} の全ての候補）を {@code out} へ足す（箱が固有の大きさを写す。M9-3B）。 */
    public void collectUrls(List<String> out) {
        for (int i = 0; i < kinds.length; i++) {
            if (urls[i] != null) out.add(urls[i]);
            if (sets[i] != null) for (ImageSources.Candidate c : sets[i]) out.add(c.url());
        }
    }

    /** 層 {@code i} が勾配（線形・放射・円錐。{@code repeating-}・{@code -webkit-} を含む）か。 */
    public boolean gradient(int i) {
        Kind k = kinds[i];
        return k == Kind.LINEAR_GRADIENT || k == Kind.RADIAL_GRADIENT || k == Kind.CONIC_GRADIENT;
    }

    /** 層 {@code i} の勾配（読めない・勾配でない層は null。{@code -webkit-} の古い書き方は読まない）。 */
    public CssGradient.Gradient gradientOf(int i) {
        return gradients[i];
    }

    private static Kind kindOf(List<ComponentValue> layer) {
        if (layer.size() != 1) return Kind.OTHER;
        ComponentValue v = layer.getFirst();
        if (v instanceof CssSyntax.Function f) {
            String n = f.name().toLowerCase(Locale.ROOT);
            if (n.startsWith("-webkit-")) n = n.substring(8);
            if (n.startsWith("repeating-")) n = n.substring(10);
            return switch (n) {
                case "url", "src" -> Kind.URL;
                case "image-set" -> Kind.IMAGE_SET;
                case "linear-gradient" -> Kind.LINEAR_GRADIENT;
                case "radial-gradient" -> Kind.RADIAL_GRADIENT;
                case "conic-gradient" -> Kind.CONIC_GRADIENT;
                default -> Kind.OTHER;
            };
        }
        Token t = CssSyntax.tokenOf(v);
        if (t == null) return Kind.OTHER;
        if (t.type() == Type.URL) return Kind.URL;
        return t.type() == Type.IDENT && t.value().equalsIgnoreCase("none") ? Kind.NONE : Kind.OTHER;
    }

    /** 層の数（少なくとも 1 つとは限らない。空の値は 0）。 */
    public int size() {
        return kinds.length;
    }

    /** 層 {@code i} の画像の種類。 */
    public Kind kind(int i) {
        return kinds[i];
    }

    /** 層 {@code i} が {@code none} か。 */
    public boolean none(int i) {
        return kinds[i] == Kind.NONE;
    }

    /** 層 {@code i} が画像を引く層（{@code url()}・{@code image-set()}）か。 */
    public boolean picture(int i) {
        return kinds[i] == Kind.URL || kinds[i] == Kind.IMAGE_SET;
    }

    /** 層ごとの書き方（前後の空白を除いた字句。{@code none} の層も含む）。 */
    public List<String> texts() {
        return texts;
    }

    /** 層ごとの書き方。値が null か層が無ければ {@code ["none"]}（背景・マスクの層の表の数を決める）。 */
    public static List<String> texts(ImageLayers l) {
        return l == null || l.texts.isEmpty() ? List.of("none") : l.texts;
    }

    /** 値が null か層が無ければ {@code none} だけの値（背景・マスクの層の表の数は {@link #texts} と同じ）。 */
    public static ImageLayers orNone(ImageLayers l) {
        return l == null || l.texts.isEmpty() ? NONE : l;
    }

    /** {@code none} でない層があるか（重ねの文脈を作るマスク・背景を描く箱）。 */
    public boolean anyImage() {
        for (Kind k : kinds) if (k != Kind.NONE) return true;
        return false;
    }

    /** 描いて使える層（URL・勾配・1 倍の密度で選べる {@code image-set()}）があるか。 */
    public boolean paints() {
        return paints;
    }

    /** 値が null か、全ての層が {@code none} か。 */
    public static boolean isNone(ImageLayers l) {
        return l == null || !l.anyImage();
    }

    /** 算出値の書き方（宣言のまま）。 */
    public String cssText() {
        return text;
    }

    /** 同じ書き方なら等しい。 */
    @Override
    public boolean equals(Object o) {
        return o instanceof ImageLayers l && text.equals(l.text);
    }

    @Override
    public int hashCode() {
        return text.hashCode();
    }

    @Override
    public String toString() {
        return text;
    }
}
