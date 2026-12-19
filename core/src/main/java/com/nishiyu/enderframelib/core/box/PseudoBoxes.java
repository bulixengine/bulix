package com.nishiyu.enderframelib.core.box;

import com.nishiyu.enderframelib.core.css.CounterStyles;
import com.nishiyu.enderframelib.core.css.CssSyntax;
import com.nishiyu.enderframelib.core.css.CssSyntax.ComponentValue;
import com.nishiyu.enderframelib.core.css.CssSyntax.Token;
import com.nishiyu.enderframelib.core.css.CssSyntax.Type;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.dom.node.NodeBuild;
import com.nishiyu.enderframelib.core.net.ResourceUrls;
import com.nishiyu.enderframelib.core.raster.svg.SvgImage;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * 疑似要素 {@code ::before} / {@code ::after} の箱（Engine v3 M2b-1。計画書 §3.4.2-5）。DOM に疑似の節は作らず、
 * {@link BoxNode#pseudo} の種類と持ち主の節（{@link BoxNode#node}）の組で表す。中身は {@code content} を評価した文字の節と、
 * {@code url()} の画像の箱（DOM に無い使い捨ての {@code img} の節。M8-16 ⑪。以前は画像を捨てた）の並び。
 *
 * <p>前回の同じ種類の疑似要素の箱があり、スタイル・種類・中身が同じなら前回の参照をそのまま返す（下流のキャッシュが当たる）。
 * {@code content} の評価（文字列・{@code attr()}・{@code counter()}・{@code counters()}・{@code url()}）は旧
 * {@code BoxTreeBuilder.evaluateContent} のアルゴリズムの移植。{@code open-quote} / {@code close-quote} / {@code no-open-quote} /
 * {@code no-close-quote} は {@link Quotes}（旧経路は何も出さない）。</p>
 */
final class PseudoBoxes {
    private PseudoBoxes() { }

    /**
     * {@code content} を評価した中身: 文字の区切り {@code texts} の間に画像の URL {@code images} が入る（{@code texts} は
     * {@code images} より 1 つ多い。画像の無い値は文字 1 つ）。
     */
    record Content(String[] texts, String[] images) {
        /** 文字だけをつないだもの（画像を描かないマーカーの {@code content}）。 */
        String text() {
            return texts.length == 1 ? texts[0] : String.join("", texts);
        }
    }

    /** 疑似要素を作る要素か（置換要素・値を持つフォーム部品・空要素には作らない。CSS 2.2 §12.1）。 */
    static boolean capable(HtmlNode owner) {
        return owner.definition().pseudoElements();
    }

    /**
     * 疑似要素 1 つの箱（作らないなら null）。{@code prev} は前回の同じ種類の箱、{@code counters} はカウンタを使う文書でだけ非 null
     * （疑似要素自身のカウンタの宣言を当ててから {@code content} を評価する）。{@code viewportMoved} はビューポートの大きさが前回から
     * 変わったか（ビューポートの単位を使う疑似要素は前回の箱・レイアウトの入力の箱を使い回さない。{@code BoxTreeCompiler} と同じ）。
     * {@code item} は持ち主の箱が flex・grid のコンテナか（疑似要素は項目になり、外側の表示型がブロックになる。M7-4c）。{@code resolved} は
     * {@link StyleSource#pseudo} で解いた疑似要素のスタイル（箱を作らないなら null。始まりのスタイルは呼び手が補間の記録へ渡す。M9-4 ④）。
     * {@code images} は画像の固有の大きさの読み方（置換要素と同じ。{@link ReplacedInput#of}）。
     */
    static BoxNode build(BoxNode.Pseudo which, HtmlNode owner, StyleSource.Resolved resolved, BoxNode prev, StyleSource styles, Counters counters,
                         CounterStyles counterStyles, boolean viewportMoved, boolean item, ViewImages images) {
        if (resolved == null) return null;
        Style st = resolved.style();
        if (counters != null) counters.apply(owner, st, false);
        int[] qd = Quotes.depth(counters);
        Content content = evaluate(st.rare.content, owner, st, qd, counters, counterStyles);
        Quotes.store(qd, counters); // 文書順の深さを次の生成内容へ
        if (prev != null) st = st.shareEqualGroups(prev.style);
        BoxKind kind = BoxKind.of(owner, st, item);
        if (kind == BoxKind.NONE || kind == BoxKind.TEXT) return null;
        boolean freshLayout = viewportMoved && st.facts.usesViewportUnits;
        BoxChildren pk = prev != null && prev.sameIdentity(owner) ? prev.children : BoxChunk.EMPTY;
        BoxNode[] kids = children(owner, which, st, content, pk, styles, images);
        if (!freshLayout && same(kids, pk) && prev.style == st && prev.kind == kind) return prev;
        return new BoxNode(owner, st, kind, null, new BoxChunk(kids), which, null, null, BoxExtras.NONE,
                prev != null && !freshLayout ? prev.layout : null);
    }

    /**
     * 生成内容 {@code content} の子の箱（文字の節と画像の箱。描く画像の無い値は、空でもつないだ文字の節を 1 つ持つ）。{@code st} は生成内容の箱
     * （疑似要素・マーカー）のスタイル、{@code pk} は前回の子（同じ位置の箱を使い回す）。読めない画像は描かない（大きさを持たない。
     * CSS 2.2 §12.2・WPT CSS2/generated-content/before-after-images-001）。
     */
    static BoxNode[] children(HtmlNode owner, BoxNode.Pseudo which, Style st, Content content, BoxChildren pk, StyleSource styles,
                              ViewImages images) {
        Style ts = styles.text(st);
        if (pk.size() > 0) ts = ts.shareEqualGroups(pk.get(0).style);
        String[] texts = content.texts(), urls = content.images();
        int n = 0;
        for (String u : urls) if (!broken(u, images)) n++;
        if (n == 0) return new BoxNode[]{text(owner, which, ts, content.text(), pk.size() > 0 ? pk.get(0) : null)}; // 描く画像が無い
        for (String t : texts) if (!t.isEmpty()) n++;
        BoxNode[] kids = new BoxNode[n];
        for (int i = 0, k = 0; i < texts.length; i++) {
            if (!texts[i].isEmpty()) {
                kids[k] = text(owner, which, ts, texts[i], k < pk.size() ? pk.get(k) : null);
                k++;
            }
            if (i < urls.length && !broken(urls[i], images)) {
                kids[k] = image(owner, which, ts, urls[i], i, k < pk.size() ? pk.get(k) : null, styles, images);
                k++;
            }
        }
        return kids;
    }

    /** 子の箱が前回の子 {@code pk} と同じ参照の並びか。 */
    static boolean same(BoxNode[] kids, BoxChildren pk) {
        if (kids.length != pk.size()) return false;
        for (int i = 0; i < kids.length; i++) if (kids[i] != pk.get(i)) return false;
        return true;
    }

    /**
     * 画像 {@code url} が読めないと分かっているか（文書の手元の画像で、画素数を引けない）。取得の途中の画像（http(s)・SVG）と、
     * 画像の読み方の無いビューでは読めないと決めない（画像を描く道のまま）。
     */
    static boolean broken(String url, ViewImages images) {
        return images != null && !ResourceUrls.isHttp(url) && !SvgImage.looksLikeSvg(url) && images.pixelSize(url) == null;
    }

    /** 文字の節の箱（前回の同じ位置の文字の箱 {@code p} と文字・スタイルが同じなら {@code p}）。 */
    private static BoxNode text(HtmlNode owner, BoxNode.Pseudo which, Style ts, String raw, BoxNode p) {
        BoxNode prevText = p != null && p.kind == BoxKind.TEXT ? p : null;
        String text = TextContent.of(raw, ts);
        if (prevText != null && prevText.text != null && prevText.text.equals(text)) {
            if (prevText.style == ts) return prevText;
            text = prevText.text;
        }
        return new BoxNode(owner, ts, BoxKind.TEXT, text, BoxChunk.EMPTY, which, null, null, BoxExtras.NONE,
                prevText != null ? prevText.layout : null);
    }

    /**
     * {@code url()} の画像の箱（匿名の置換要素。スタイルは疑似要素から継ぐ匿名の箱のもの〔{@code ts}〕で、大きさは画像の固有の大きさ。
     * CSS Generated Content 3 §1.1）。前回の同じ位置の画像の箱 {@code p} と URL・入力・スタイルが同じなら {@code p}。
     */
    private static BoxNode image(HtmlNode owner, BoxNode.Pseudo which, Style ts, String url, int index, BoxNode p, StyleSource styles,
                                 ViewImages images) {
        BoxNode prevImg = p != null && p.replaced() != null ? p : null;
        HtmlNode img = prevImg != null && url.equals(prevImg.node.getAttribute("src")) ? prevImg.node
                : imageNode(owner, url, "_" + which.keyName + "_img" + index);
        ReplacedInput r = ReplacedInput.of(img, styles.viewportW(), styles.viewportH(), styles.devicePixelRatio(), images);
        if (prevImg != null && prevImg.node == img && Objects.equals(r, prevImg.replaced())) r = prevImg.replaced();
        if (prevImg != null && prevImg.node == img && prevImg.replaced() == r && prevImg.style == ts) return prevImg;
        BoxExtras re = prevImg != null && prevImg.replaced() == r ? prevImg.extras : BoxExtras.replaced(r);
        return new BoxNode(img, ts, BoxKind.INLINE_BLOCK, null, BoxChunk.EMPTY, BoxNode.Pseudo.NONE, null, null, re,
                prevImg != null ? prevImg.layout : null, DomValues.of(img, null, true, images, prevImg != null ? prevImg.values : null));
    }

    /**
     * 生成した画像の DOM に無い使い捨ての {@code img} の節（持ち主の子として親だけを繋ぐ。番号は持ち主の鍵に {@code suffix} を足したもの。
     * 画像のマーカー〔{@link MarkerBoxes}〕と {@code content} の {@code url()} が使う）。
     */
    static HtmlNode imageNode(HtmlNode owner, String url, String suffix) {
        HtmlNode image = new com.nishiyu.enderframelib.core.dom.node.HtmlElement("img");
        NodeBuild.markPseudo(image);
        image.setAttribute("src", url); // 親に繋ぐ前に書く（DOM の観測者には見えない節なので、属性の変更を通知させない）
        NodeBuild.linkParent(image, owner);
        image.setId(owner.key() + suffix);
        return image;
    }

    /**
     * {@code content} の値（文字列・{@code attr()}・{@code counter()}・{@code counters()}・{@code url()}・引用符の語の並び）を評価する。
     * {@code st} は生成内容の箱のスタイル（{@code quotes}）、{@code depth} は引用符の入れ子の深さ（{@link Quotes#depth}。評価で増減する）。
     * 値は字句の読み手（{@link CssSyntax}）のトークンで読む: 文字列のエスケープ（{@code \A}・{@code \627 } の 16 進と行継続。CSS Syntax 3
     * §4.3.5・§4.3.7）は字句の読み手が解く（以前は値を 1 字ずつ手で切り出し、{@code \} の次の 1 字をそのまま出していた）。
     * {@code /} の後ろの代替テキスト（CSS Generated Content 3 §1.1）は描かない。
     */
    static Content evaluate(String content, HtmlNode owner, Style st, int[] depth, Counters counters, CounterStyles cs) {
        if (content == null) return new Content(new String[]{""}, new String[0]);
        StringBuilder out = new StringBuilder();
        List<String> texts = new ArrayList<>(1), images = new ArrayList<>(0);
        for (ComponentValue v : CssSyntax.parseComponentValues(content)) {
            String url = url(v);
            if (url != null) {
                texts.add(out.toString());
                images.add(url);
                out.setLength(0);
                continue;
            }
            if (v instanceof CssSyntax.Function f) {
                out.append(function(f, owner, counters, cs));
                continue;
            }
            Token t = CssSyntax.tokenOf(v);
            if (t == null) continue;
            if (t.type() == Type.STRING) out.append(t.value());
            else if (t.type() == Type.IDENT) out.append(Quotes.keyword(t.value(), st, depth)); // open-quote などの語
            else if (t.isDelim('/')) break;
        }
        texts.add(out.toString());
        return new Content(texts.toArray(new String[0]), images.toArray(new String[0]));
    }

    /** 値の 1 つが画像の URL（{@code url(x)}・{@code url("x")}）ならその中身、それ以外は null（空の URL も null）。 */
    private static String url(ComponentValue v) {
        String u = null;
        if (v instanceof CssSyntax.Function f) {
            if (!f.name().equalsIgnoreCase("url")) return null;
            Token s = CssSyntax.soleToken(f.args());
            u = s != null && s.type() == Type.STRING ? s.value() : null;
        } else {
            Token t = CssSyntax.tokenOf(v);
            if (t != null && t.type() == Type.URL) u = t.value();
        }
        return u == null || u.isBlank() ? null : u.strip();
    }

    private static String function(CssSyntax.Function f, HtmlNode owner, Counters counters, CounterStyles cs) {
        List<List<ComponentValue>> parts = CssSyntax.split(f.args(), Type.COMMA);
        String name = ident(parts.getFirst());
        return switch (f.name().toLowerCase(Locale.ROOT)) {
            case "attr" -> owner != null && name != null ? owner.getAttributeOr(name, "") : "";
            case "counter" -> name == null ? ""
                    : cs.representation(counters != null ? counters.value(name) : 0, parts.size() > 1 ? CssSyntax.serialize(parts.get(1)) : "decimal");
            case "counters" -> {
                Token sep = parts.size() > 1 ? CssSyntax.soleToken(parts.get(1)) : null;
                if (name == null || sep == null || sep.type() != Type.STRING) yield "";
                String style = parts.size() > 2 ? CssSyntax.serialize(parts.get(2)) : "decimal";
                List<String> formatted = new ArrayList<>();
                if (counters != null) for (int v : counters.values(name)) formatted.add(cs.representation(v, style));
                if (formatted.isEmpty()) formatted.add(cs.representation(0, style));
                yield String.join(sep.value(), formatted);
            }
            default -> "";
        };
    }

    /** 引数の頭の識別子（エスケープを解いた名前。{@code attr(foo type(<string>))} の型の部分は読まない）。無ければ null。 */
    private static String ident(List<ComponentValue> part) {
        Token t = part.isEmpty() ? null : CssSyntax.tokenOf(part.getFirst());
        return t != null && t.type() == Type.IDENT ? t.value() : null;
    }
}
