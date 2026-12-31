package io.github.bulixengine.core.l2_document.box_tree.generated_content;

import io.github.bulixengine.core.l2_document.box_tree.box_inputs.StyleSource;
import io.github.bulixengine.core.l2_document.box_tree.box_inputs.WritingRoots;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChildren;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChunk;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxExtras;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.box_tree.box_node.DomValues;
import io.github.bulixengine.core.l2_document.box_tree.box_node.LayerImages;
import io.github.bulixengine.core.l2_document.box_tree.box_node.ReplacedInput;
import io.github.bulixengine.core.l2_document.box_tree.box_node.TextContent;
import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.box_tree.box_types.ControlNumbers;
import io.github.bulixengine.core.l2_document.box_tree.box_types.CounterReads;
import io.github.bulixengine.core.l2_document.box_tree.box_types.MarkerRules;
import io.github.bulixengine.core.l2_document.box_tree.box_types.ViewImages;
import io.github.bulixengine.core.l2_document.css.stylesheet.named_definitions.CounterStyles;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.ComponentValue;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Token;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Type;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.NodeBuild;
import io.github.bulixengine.core.l2_document.dom.form_controls.TextControls;
import io.github.bulixengine.core.l1_base.media.image_request.ImageChoice;
import io.github.bulixengine.core.l1_base.resource_access.ResourceUrls;
import io.github.bulixengine.core.l2_document.svg.SvgImage;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * 疑似要素 {@code ::before} / {@code ::after} の箱（Engine v3 BX-181。計画書 §3.4.2-5）。DOM に疑似の節は作らず、
 * {@link BoxNode#pseudo} の種類と持ち主の節（{@link BoxNode#node}）の組で表す。中身は {@code content} を評価した文字の節と、
 * {@code url()} の画像の箱（DOM に無い使い捨ての {@code img} の節。BX-345 ⑪。以前は画像を捨てた）の並び。
 *
 * <p>前回の同じ種類の疑似要素の箱があり、スタイル・種類・中身が同じなら前回の参照をそのまま返す（下流のキャッシュが当たる）。
 * {@code content} の評価（文字列・{@code attr()}・{@code counter()}・{@code counters()}・{@code url()}）は旧
 * {@code BoxTreeBuilder.evaluateContent} のアルゴリズムの移植。{@code open-quote} / {@code close-quote} / {@code no-open-quote} /
 * {@code no-close-quote} は {@link Quotes}（旧経路は何も出さない）。</p>
 */
public final class PseudoBoxes {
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
    public static boolean capable(HtmlNode owner) {
        return owner.definition().pseudoElements();
    }

    /**
     * 疑似要素 1 つの箱（作らないなら null）。{@code prev} は前回の同じ種類の箱、{@code counters} は文書順の番号と引用符の深さ
     * （疑似要素自身のカウンタの宣言を当ててから {@code content} を評価する）。{@code flow} は箱を置く流れの書字方向と縦書きの祖先の印（{@link BoxNode#context}）、
     * {@code item} は持ち主の箱が flex・grid のコンテナか（疑似要素は項目になり、外側の表示型がブロックになる。BX-312C）。{@code resolved} は
     * {@link StyleSource#pseudo} で解いた疑似要素のスタイル（箱を作らないなら null。始まりのスタイルは呼び手が補間の記録へ渡す。BX-329 ④）。
     * {@code images} は画像の固有の大きさの読み方（置換要素と同じ。{@link ReplacedInput#of}）。
     */
    public static BoxNode build(BoxNode.Pseudo which, HtmlNode owner, StyleSource.Resolved resolved, BoxNode prev, StyleSource styles, Counters counters,
                         CounterStyles counterStyles, int flow, boolean item, ViewImages images) {
        if (resolved == null) return null;
        Style st = resolved.style();
        counters.apply(null, st, MarkerRules.listItem(st));
        BoxKind kind = BoxKind.of(owner, st, item);
        int orth = WritingRoots.writingRoot(st, kind, flow), inside = WritingRoots.childFlow(orth, flow); // 書字方向の根（要素と同じ規則）
        BoxNode marker = MarkerRules.listItem(st) ? MarkerBoxes.build(owner, which.markerOf(), st, prev != null ? prev.marker() : null, styles, counters,
                counterStyles, counters.ask().item(prev != null ? prev.marker() : null), inside, images) : null; // 引用符の深さも、中身より先に数える
        Content content = evaluate(owner, which, st.rare.content, st, prev, styles, counters, counterStyles);
        CounterReads reads = counters.leave();
        if (prev != null) st = st.shareEqualGroups(prev.style);
        if (kind == BoxKind.NONE || kind == BoxKind.TEXT) return null;
        BoxChildren pk = prev != null && prev.sameIdentity(owner) ? prev.children : BoxChunk.EMPTY;
        BoxNode[] kids = children(owner, which, st, content, pk, inside, styles, images);
        LayerImages layers = LayerImages.of(st, null, null, images, null, prev != null ? prev.extras.images() : null); // 背景の画像の大きさ（要素と同じ）
        BoxExtras extras = BoxExtras.of(null, marker, MarkerRules.NO_ORDINAL, 0, null, null, null, null, 0, null, layers, null,
                WritingRoots.lineBasis(orth, styles), reads, prev != null ? prev.extras : null);
        if (same(kids, pk) && prev.style == st && prev.kind == kind && prev.context == flow && prev.orthogonal == orth && prev.extras == extras) return prev;
        return new BoxNode(owner, st, kind, null, new BoxChunk(kids), which, null, null, extras, null, flow, orth, DomValues.NONE, false,
                prev != null ? prev.layout : null);
    }

    /**
     * 番号か引用符の深さの替わった生成内容の箱 {@code p}（疑似要素か、{@code content} のあるマーカー）を、同じスタイルのまま今の値で作り直す
     * （{@code CounterPass}。BX-412）。中身の空になったマーカーは箱を作らないので null。
     */
    public static BoxNode regenerate(BoxNode p, StyleSource styles, Counters counters, CounterStyles cs, ViewImages images) {
        Content content = evaluate(p.node, p.pseudo, p.extras.reads().content(), p.style, p, styles, counters, cs);
        CounterReads reads = counters.leave();
        if (p.markerBox() && content.images().length == 0 && content.text().isEmpty()) return null;
        BoxNode[] kids = children(p.node, p.pseudo, p.style, content, p.children, p.flowInside(), styles, images);
        return new BoxNode(p.node, p.style, p.kind, null, same(kids, p.children) ? p.children : new BoxChunk(kids), p.pseudo, null, null,
                p.extras.withReads(reads), null, p.context, p.orthogonal, DomValues.NONE, p.motionStacking, p.layout);
    }

    /**
     * 生成内容 {@code content} の子の箱（文字の節と画像の箱。描く画像の無い値は、空でもつないだ文字の節を 1 つ持つ）。{@code st} は生成内容の箱
     * （疑似要素・マーカー）のスタイル、{@code pk} は前回の子（同じ位置の箱を使い回す）、{@code flow} は置かれた流れの書字方向。読めない画像は描かない（大きさを持たない。
     * CSS 2.2 §12.2・WPT CSS2/generated-content/before-after-images-001）。
     */
    static BoxNode[] children(HtmlNode owner, BoxNode.Pseudo which, Style st, Content content, BoxChildren pk, int flow, StyleSource styles,
                              ViewImages images) {
        Style ts = styles.text(st);
        if (pk.size() > 0) ts = ts.shareEqualGroups(pk.get(0).style);
        String[] texts = content.texts(), urls = content.images();
        int n = 0;
        for (String u : urls) if (!broken(u, images)) n++;
        if (n == 0) return new BoxNode[]{text(owner, which, ts, content.text(), flow, pk.size() > 0 ? pk.get(0) : null)}; // 描く画像が無い
        for (String t : texts) if (!t.isEmpty()) n++;
        BoxNode[] kids = new BoxNode[n];
        for (int i = 0, k = 0; i < texts.length; i++) {
            if (!texts[i].isEmpty()) {
                kids[k] = text(owner, which, ts, texts[i], flow, k < pk.size() ? pk.get(k) : null);
                k++;
            }
            if (i < urls.length && !broken(urls[i], images)) {
                kids[k] = image(owner, which, ts, new ImageChoice(urls[i], 1), i, 0, flow, k < pk.size() ? pk.get(k) : null, styles, images);
                k++;
            }
        }
        return kids;
    }

    /**
     * {@code <textarea>} の子の箱: 見えている値（{@link TextControls#shown}）の文字 1 つ（BX-345 ⑳）。文書の文字と同じ流れに組むので、折り返し・タブ・揃え・
     * 右から左の字・スクロールの範囲が {@code white-space} ほかの規則のとおりに決まる（以前は描画が改行だけで行を分け、行に組まなかった）。空の値と改行で
     * 終わる値には、キャレットの立つ最後の行が要るので、改行を 1 つ足す（Chrome の {@code TextControlElement::AddPlaceholderBreakElementIfNecessary}）。
     * {@code prev} は前回の子（変わらなければそのまま返す）、{@code flow} は置かれた流れの書字方向。
     */
    public static BoxChildren value(HtmlNode field, Style st, BoxChildren prev, int flow) {
        BoxNode p = prev.size() == 1 && prev.get(0).pseudo == BoxNode.Pseudo.VALUE ? prev.get(0) : null;
        Style ts = io.github.bulixengine.core.l2_document.css.GeneratedContentStyles.valueText(st, p != null ? p.style : null);
        if (p != null) ts = ts.shareEqualGroups(p.style);
        String raw = TextControls.shown(field).text();
        if (raw.isEmpty() || raw.endsWith("\n") || raw.endsWith("\r")) raw += raw.endsWith("\r") ? "\n\n" : "\n";
        String text = TextContent.of(raw, ts);
        boolean same = p != null && raw.equals(p.values.text()), sameText = p != null && text.equals(p.text);
        if (same && sameText && ts == p.style && p.context == flow && p.sameIdentity(field)) return prev;
        DomValues values = same ? p.values : new DomValues(Map.of(), raw, false, null, ControlNumbers.NONE, 0, null);
        return new BoxChunk(new BoxNode[]{new BoxNode(field, ts, BoxKind.TEXT, sameText ? p.text : text, BoxChunk.EMPTY, BoxNode.Pseudo.VALUE, null, null,
                BoxExtras.NONE, flow, p != null ? p.layout : null, values)});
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
    private static BoxNode text(HtmlNode owner, BoxNode.Pseudo which, Style ts, String raw, int flow, BoxNode p) {
        BoxNode prevText = p != null && p.kind == BoxKind.TEXT ? p : null;
        String text = TextContent.of(raw, ts);
        if (prevText != null && prevText.text != null && prevText.text.equals(text)) {
            if (prevText.style == ts && prevText.context == flow) return prevText;
            text = prevText.text;
        }
        return new BoxNode(owner, ts, BoxKind.TEXT, text, BoxChunk.EMPTY, which, null, null, BoxExtras.NONE,
                flow, prevText != null ? prevText.layout : null);
    }

    /**
     * 画像 {@code image} の箱（匿名の置換要素。スタイルは疑似要素から継ぐ匿名の箱のもの〔{@code ts}〕で、大きさは画像の固有の大きさ。
     * CSS Generated Content 3 §1.1）。{@code size} が正なら、固有の大きさの欠けた分をその大きさの正方形で補い、候補の解像度で割る（画像のマーカー。
     * 0 は置換要素の既定）。前回の同じ位置の画像の箱 {@code p} と URL・入力・スタイルが同じなら {@code p}。
     */
    static BoxNode image(HtmlNode owner, BoxNode.Pseudo which, Style ts, ImageChoice image, int index, float size, int flow, BoxNode p, StyleSource styles,
                         ViewImages images) {
        String url = image.url();
        BoxNode prevImg = p != null && p.replaced() != null ? p : null;
        HtmlNode img = prevImg != null && url.equals(prevImg.node.getAttribute("src")) ? prevImg.node
                : imageNode(owner, "img", url, "_" + which.keyName + "_img" + index);
        ReplacedInput r = ReplacedInput.of(img, styles.viewportW(), styles.viewportH(), styles.devicePixelRatio(), images, null);
        if (size > 0) r = r.within(size, image.density());
        if (prevImg != null && prevImg.node == img && Objects.equals(r, prevImg.replaced())) r = prevImg.replaced();
        if (prevImg != null && prevImg.node == img && prevImg.replaced() == r && prevImg.style == ts && prevImg.context == flow) return prevImg;
        BoxExtras re = prevImg != null && prevImg.replaced() == r ? prevImg.extras : BoxExtras.replaced(r);
        return new BoxNode(img, ts, BoxKind.INLINE_BLOCK, null, BoxChunk.EMPTY, BoxNode.Pseudo.NONE, null, null, re,
                flow, prevImg != null ? prevImg.layout : null, DomValues.of(img, null, true, images, null, prevImg != null ? prevImg.values : null));
    }

    /** 背景だけを描く中身の無い箱（グラデーションのマーカー。スタイル {@code st} が大きさと背景を持つ）。前回の箱 {@code p} とスタイルが同じなら {@code p}。 */
    static BoxNode painted(HtmlNode owner, BoxNode.Pseudo which, Style st, int flow, BoxNode p) {
        BoxNode same = p != null && p.replaced() == null && p.kind == BoxKind.INLINE_BLOCK ? p : null;
        if (same != null && same.style == st && same.context == flow) return same;
        HtmlNode box = same != null ? same.node : imageNode(owner, "span", null, "_" + which.keyName + "_box");
        return new BoxNode(box, st, BoxKind.INLINE_BLOCK, null, BoxChunk.EMPTY, BoxNode.Pseudo.NONE, null, null, BoxExtras.NONE,
                flow, same != null ? same.layout : null, DomValues.of(box, null, true, null, null, same != null ? same.values : null));
    }

    /**
     * 生成した画像の DOM に無い使い捨ての節（持ち主の子として親だけを繋ぐ。番号は持ち主の鍵に {@code suffix} を足したもの）: {@code url} の画像の
     * {@code img}（画像のマーカー〔{@link MarkerBoxes}〕と {@code content} の {@code url()}）か、画像を背景に描く {@code span}（{@code url} は null）。
     */
    private static HtmlNode imageNode(HtmlNode owner, String tag, String url, String suffix) {
        HtmlNode image = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create(tag);
        NodeBuild.markPseudo(image);
        if (url != null) image.setAttribute("src", url); // 親に繋ぐ前に書く（DOM の観測者には見えない節なので、属性の変更を通知させない）
        NodeBuild.linkParent(image, owner);
        image.setId(owner.key() + suffix);
        return image;
    }

    /**
     * 生成内容 {@code which}（持ち主 {@code owner}、箱のスタイル {@code st}、前回の箱 {@code prev}〔無ければ null〕）の {@code content} を評価する。
     * 読んだ番号と引用符の深さは、続けて呼び手が {@link Counters#leave} で受け取る。
     */
    static Content evaluate(HtmlNode owner, BoxNode.Pseudo which, String content, Style st, BoxNode prev, StyleSource styles, Counters counters, CounterStyles cs) {
        counters.enter(content, prev != null ? prev.extras.reads() : null);
        Quotes quotes = new Quotes(owner, which, st, counters, styles.scope());
        Content out = evaluate(content, owner, st, quotes, counters, cs);
        quotes.store();
        return out;
    }

    /**
     * {@code content} の値（文字列・{@code attr()}・{@code counter()}・{@code counters()}・{@code url()}・引用符の語の並び）を評価する。
     * {@code st} は生成内容の箱のスタイル（{@code quotes}）、{@code quotes} は引用符の入れ子の深さと言語（評価で深さが増減する）。
     * 値は字句の読み手（{@link CssSyntax}）のトークンで読む: 文字列のエスケープ（{@code \A}・{@code \627 } の 16 進と行継続。CSS Syntax 3
     * §4.3.5・§4.3.7）は字句の読み手が解く（以前は値を 1 字ずつ手で切り出し、{@code \} の次の 1 字をそのまま出していた）。
     * {@code /} の後ろの代替テキスト（CSS Generated Content 3 §1.1）は描かない。
     */
    private static Content evaluate(String content, HtmlNode owner, Style st, Quotes quotes, Counters counters, CounterStyles cs) {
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
            else if (t.type() == Type.IDENT) out.append(quotes.keyword(t.value(), st)); // open-quote などの語
            else if (t.isDelim('/')) break;
        }
        texts.add(out.toString());
        return new Content(texts.toArray(new String[0]), images.toArray(new String[0]));
    }

    /** {@code content} の値（無ければ null）が描く画像の名前を {@code out} へ渡す（{@code /} の後ろの代替テキストは描かない）。 */
    public static void imageNames(String content, java.util.function.Consumer<String> out) {
        if (content == null || !content.toLowerCase(Locale.ROOT).contains("url(")) return;
        for (ComponentValue v : CssSyntax.parseComponentValues(content)) {
            String url = url(v);
            if (url != null) out.accept(url);
            else if (CssSyntax.tokenOf(v) instanceof Token t && t.isDelim('/')) return;
        }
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
                    : cs.representation(counters.read(name, false)[0], parts.size() > 1 ? CssSyntax.serialize(parts.get(1)) : "decimal");
            case "counters" -> {
                Token sep = parts.size() > 1 ? CssSyntax.soleToken(parts.get(1)) : null;
                if (name == null || sep == null || sep.type() != Type.STRING) yield "";
                String style = parts.size() > 2 ? CssSyntax.serialize(parts.get(2)) : "decimal";
                List<String> formatted = new ArrayList<>();
                for (int v : counters.read(name, true)) formatted.add(cs.representation(v, style));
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
