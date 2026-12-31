package io.github.bulixengine.core.l2_document.css.value;

import io.github.bulixengine.core.l2_document.css.syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.syntax.CssSyntax.ComponentValue;
import io.github.bulixengine.core.l2_document.css.syntax.CssSyntax.Token;
import io.github.bulixengine.core.l2_document.css.syntax.CssSyntax.Type;
import io.github.bulixengine.core.l1_base.media.ImageChoice;
import io.github.bulixengine.core.l1_base.kernel.style.CssUnits;
import io.github.bulixengine.core.l1_base.media.ImageSources;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * {@code background-image}・{@code mask-image} の算出値（{@code <image> | none} のカンマ区切りの層）を、層ごとの書き方と画像の種類に 1 回だけ
 * 分けた値（BX-323A）。種類は字句の木の先頭の関数・字句で決める（大文字・小文字に依らない）。{@code url()} の URL と {@code image-set()} の
 * 候補もここで 1 回だけ読み（BX-323B。描画は密度を選ぶだけ）、勾配も層ごとに 1 回だけ型にする（{@link CssGradient}。BX-323B ②）。層の画像は
 * 密度を決めれば URL（{@link #image}）か勾配（{@link #gradientOf}）のどちらか 1 つになる（{@code image(<color>)} は停止点が 1 つの勾配。
 * {@code image-set()} は候補の中のどちらか）。
 *
 * <p>何が壊れていたか: 以前は算出値を文字列のまま持ち、層の費用の見積もり（{@code LayerCost}）が {@code "linear-gradient("} などの部分文字列を
 * 大文字・小文字を区別して数え（{@code LINEAR-GRADIENT(} は単色の重みだった）、マスクの有無は描画が層を組むたびに区切り直していた。</p>
 */
public final class ImageLayers {

    /** 層の画像の種類。{@code COLOR} は {@code image(<color>)}、{@code OTHER} は {@code cross-fade()}・{@code element()} ほか（描かない・知らない関数を含む）。 */
    public enum Kind { NONE, URL, IMAGE_SET, LINEAR_GRADIENT, RADIAL_GRADIENT, CONIC_GRADIENT, COLOR, OTHER }

    /** 描ける画像 1 つ（{@code url} か {@code gradient} のどちらか）と、画像の画素数を割る密度（{@code image-set()} の解像度。他は 1）。 */
    private record Option(String url, Gradient gradient, double density) {}

    private static final Option[] NOTHING = {};
    /** {@code image-set()} の {@code type()} で選べる画像の種類（エンジンの復号器と SVG の描き手が読むもの）。 */
    private static final Set<String> SUPPORTED_TYPES = Set.of("image/png", "image/apng", "image/jpeg", "image/gif", "image/bmp", "image/svg+xml");

    private final String text;
    private final List<String> texts;
    private final Kind[] kinds;
    /** 層ごとの描ける画像（{@code image-set()} は書いた順の候補、ほかは 1 つ。{@code none}・読めない・描けない層は空）。 */
    private final Option[][] options;
    /** 描いて使える層（URL・勾配・候補のある {@code image-set()}）がある。マスクの有無（{@code SceneLayerProps}）。 */
    private final boolean paints;

    private ImageLayers(String text, List<String> texts, Kind[] kinds, Option[][] options, boolean paints) {
        this.text = text;
        this.texts = texts;
        this.kinds = kinds;
        this.options = options;
        this.paints = paints;
    }

    /** 字句がちょうど {@code none} の値（初期値・一括指定が配る値。要素ごとに解いて作らない）。 */
    private static final ImageLayers NONE = new ImageLayers("none", List.of("none"), new Kind[]{Kind.NONE}, new Option[][]{NOTHING}, false);

    /** 値を読む。null は null。 */
    public static ImageLayers parse(String value) {
        return parse(value, null);
    }

    /** {@link #parse(String)} の、読んだ値 {@code values}（null なら字句から読む）の版。字句を読み直さない。 */
    public static ImageLayers parse(String value, List<ComponentValue> values) {
        if (value == null) return null;
        if ("none".equals(value)) return NONE;
        List<String> texts = new ArrayList<>();
        List<Kind> kinds = new ArrayList<>();
        List<Option[]> options = new ArrayList<>();
        boolean paints = false;
        for (List<ComponentValue> part : CssSyntax.split(CssSyntax.valuesOf(value, values), Type.COMMA)) {
            List<ComponentValue> layer = CssSyntax.trim(part);
            String t = CssSyntax.serialize(layer).trim();
            if (t.isEmpty()) continue;
            List<ComponentValue> image = lightDark(layer);
            boolean clear = image != layer && kindOf(image) == Kind.NONE;
            Kind k = clear ? Kind.COLOR : kindOf(image);
            texts.add(t);
            kinds.add(k);
            Option[] images = NOTHING;
            if (k == Kind.IMAGE_SET) {
                images = setOptions((CssSyntax.Function) image.getFirst());
            } else if (k != Kind.NONE && k != Kind.OTHER) {
                Option only = clear ? new Option(null, CssGradient.solid(CssSyntax.valuesOf("transparent", null)), 1.0) : option(k, image.getFirst(), 1.0);
                if (only != null) images = new Option[]{only};
            }
            options.add(images);
            // 読めない勾配・URL の層も「画像がある」（何も通さないマスクになる）。候補の残らない image-set() は無い画像
            paints |= images.length > 0 || k != Kind.NONE && k != Kind.OTHER && k != Kind.IMAGE_SET;
        }
        return new ImageLayers(value, List.copyOf(texts), kinds.toArray(Kind[]::new), options.toArray(Option[][]::new), paints);
    }

    /**
     * {@code light-dark(<明>, <暗>)} の層なら選ぶ側の引数（CSS Color 5 §7。色と同じく明るい配色の側。{@link ColorFunctions#parseLightDark}。BX-345 ㉓）、
     * それ以外は {@code layer} のまま。引数の {@code none} は画像が無いのではなく透明な画像になる（画像のマーカーは記号に戻らず、見えない画像の分を空ける）。
     */
    private static List<ComponentValue> lightDark(List<ComponentValue> layer) {
        List<ComponentValue> v = layer;
        while (v.size() == 1 && v.getFirst() instanceof CssSyntax.Function f && f.name().equalsIgnoreCase("light-dark")) {
            List<List<ComponentValue>> sides = CssSyntax.split(f.args(), Type.COMMA);
            if (sides.size() != 2) return layer;
            v = CssSyntax.trim(sides.getFirst());
        }
        return v;
    }

    /** 種類 {@code k} の画像 1 つ（URL・勾配・{@code image(<color>)}）。読めなければ null。 */
    private static Option option(Kind k, ComponentValue v, double density) {
        if (k == Kind.URL) {
            String url = urlOf(v);
            return url == null ? null : new Option(url, null, density);
        }
        if (!(v instanceof CssSyntax.Function f)) return null;
        Gradient g = k == Kind.COLOR ? CssGradient.solid(f.args()) : CssGradient.parse(f);
        return g == null ? null : new Option(null, g, density);
    }

    /**
     * {@code image-set()} の候補（CSS Images 4 §2.3。書いた順）: {@code [ <image> | <string> ] [ <resolution> || type(<string>) ]?}。読めない
     * 画像・エンジンの読めない {@code type()}・0 以下の解像度（描く大きさが決まらない。式の負の値は 0 に収まる）の候補は除く。
     */
    private static Option[] setOptions(CssSyntax.Function set) {
        List<Option> out = new ArrayList<>();
        for (List<ComponentValue> part : CssSyntax.split(set.args(), Type.COMMA)) {
            List<ComponentValue> o = CssSyntax.trim(part);
            if (o.isEmpty()) continue;
            double density = 1;
            for (int i = 1; i < o.size(); i++) {
                ComponentValue v = o.get(i);
                if (v instanceof CssSyntax.Function f && f.name().equalsIgnoreCase("type")) {
                    Token type = CssSyntax.soleToken(CssSyntax.trim(f.args()));
                    if (type == null || !SUPPORTED_TYPES.contains(type.value().toLowerCase(Locale.ROOT))) density = 0;
                } else if (density > 0) {
                    density = resolution(v, density);
                }
            }
            if (!(density > 0)) continue;
            Token t = CssSyntax.tokenOf(o.getFirst());
            Kind k = kindOf(o.subList(0, 1));
            Option image = t != null && t.type() == Type.STRING ? new Option(t.value(), null, density)
                    : k == Kind.NONE || k == Kind.OTHER || k == Kind.IMAGE_SET ? null : option(k, o.getFirst(), density);
            if (image != null && (image.url() == null || !image.url().isEmpty())) out.add(image);
        }
        return out.toArray(Option[]::new);
    }

    /** 解像度 {@code v} の dppx（空白など解像度でない値は {@code otherwise}、読めない式は 0）。 */
    private static double resolution(ComponentValue v, double otherwise) {
        if (v instanceof CssSyntax.Function f) {
            LengthResolver.Quantity q = CssMath.evaluate(f, CssMath.Env.PERCENT_AS_IS);
            return q != null && q.dimension() == LengthResolver.Dimension.RESOLUTION ? q.value() : 0;
        }
        Token t = CssSyntax.tokenOf(v);
        if (t == null || t.type() != Type.DIMENSION) return otherwise;
        double dppx = CssUnits.dppx(t.number(), t.unit());
        return Double.isNaN(dppx) ? 0 : dppx;
    }

    /** 層 {@code i} の画像を密度 {@code dppx} で 1 つに決める（{@link ImageSources#nearer}）。描ける画像が無ければ null。 */
    private Option pick(int i, double dppx) {
        Option best = null;
        for (Option o : options[i]) if (best == null || ImageSources.nearer(o.density, best.density, dppx)) best = o;
        return best;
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
     * 層 {@code i} の画像: {@code url()} の URL（密度 1）か、{@code image-set()} の候補から密度 {@code dppx} で選んだもの。勾配（
     * {@link #gradientOf}）・{@code none}・読めない層は null。
     */
    public ImageChoice image(int i, double dppx) {
        Option o = pick(i, dppx);
        return o == null || o.url == null ? null : new ImageChoice(o.url, o.density);
    }

    /** 層が引く全ての画像の URL（{@code url()} と {@code image-set()} の全ての候補）を {@code out} へ足す（箱が固有の大きさを写す。BX-323B）。 */
    public void collectUrls(List<String> out) {
        for (Option[] layer : options) for (Option o : layer) if (o.url != null) out.add(o.url);
    }

    /**
     * 層 {@code i} の勾配（{@code image(<color>)} の単色と、{@code image-set()} が密度 {@code dppx} で選んだ勾配を含む）。読めない・勾配でない層は
     * null（{@code -webkit-} の古い書き方は読まない）。
     */
    public Gradient gradientOf(int i, double dppx) {
        Option o = pick(i, dppx);
        return o == null ? null : o.gradient;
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
                case "image" -> Kind.COLOR;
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

    /** 描いて使える層（URL・勾配・候補のある {@code image-set()}）があるか。 */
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
