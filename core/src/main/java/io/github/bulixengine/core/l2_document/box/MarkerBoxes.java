package io.github.bulixengine.core.l2_document.box;

import io.github.bulixengine.core.l2_document.box.value.BoxKind;
import io.github.bulixengine.core.l2_document.box.value.CounterReads;
import io.github.bulixengine.core.l2_document.box.value.ViewImages;
import io.github.bulixengine.core.l2_document.css.style.ComputedStyle;
import io.github.bulixengine.core.l2_document.css.sheet.CounterStyles;
import io.github.bulixengine.core.l2_document.css.GeneratedContentStyles;
import io.github.bulixengine.core.l2_document.css.value.ImageLayers;
import io.github.bulixengine.core.l2_document.css.style.Style;
import io.github.bulixengine.core.l2_document.dom.node.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node.NodeType;
import io.github.bulixengine.core.l1_base.media.ImageChoice;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * リスト項目の {@code ::marker} の箱（Engine v3 BX-181。旧 {@code BoxTreeBuilder.createMarker} の移植）。{@link BoxNode#pseudo} が
 * {@link BoxNode.Pseudo#MARKER} の {@code inline-block}（UA の上書き: 空白を畳まない・{@code text-transform} なし）で、中身は文字の節 1 つ（{@code list-style-image} は
 * 画像 1 つ、画像を含む {@code content} は文字と画像の並び。BX-345 ⑪・㉓）。
 * {@code list-style-position: inside} なら {@link BoxNode#flow} の先頭に入り行の中の原子になる。{@code outside} なら流れに入らず、
 * レイアウトがリスト項目の左外へ最初の行のベースラインに揃えて置く。
 *
 * <p><b>番号は兄弟の順に依る非局所の値</b>なので、{@link BoxNode#ordinal} に組んだ番号を持ち、親の子の並びを組み直したときに
 * {@link #renumber} が文書順に数え直して、違う番号の項目だけマーカーを作り直す（暗黙の {@code list-item} カウンタ。{@code <ol start>}・
 * {@code reversed}・{@code <li value>}）。番号に依らないマーカー（{@code disc} など・{@code content} の指定）は {@link #NO_ORDINAL}。
 * CSS のカウンタを使う文書の番号は、{@code Counters} が文書順に数え、{@link CounterPass} が直す。</p>
 */
final class MarkerBoxes {
    /** 番号に依らないマーカー（数え直さない）。 */
    static final int NO_ORDINAL = Integer.MIN_VALUE;

    private MarkerBoxes() { }

    /** {@code display} が {@code list-item} を含むか（マーカーを持つ箱）。 */
    static boolean listItem(Style st) {
        return st.box.display != null && st.box.display.listItem();
    }

    /**
     * 種類 {@code kind}・スタイル {@code owner} の項目のマーカーを流れの中に置くか: {@code list-style-position: inside} か、行の中のインラインの項目
     * （{@code display: inline list-item}。外側に置く箱の端が無い。CSS Lists 3 §3.4。BX-345 ㉓）。
     */
    static boolean inside(BoxKind kind, Style owner) {
        return kind == BoxKind.INLINE || GeneratedContentStyles.markerInside(owner);
    }

    /**
     * リスト項目（{@code which} が {@link BoxNode.Pseudo#MARKER} なら要素 {@code owner}、それ以外は {@code owner} の {@code ::before} / {@code ::after}。BX-345 ㉑）の
     * マーカーの箱（作らないなら null）。{@code ownerStyle} は項目の箱のスタイル。{@code ordinal} は番号（{@link Counters#item}。積み上げた
     * 値でなければ仮の値で、親の {@link #renumber} か {@link CounterPass} が直す）。{@code prev} は前回のマーカー（同じなら前回の参照を返す）。{@code images} は
     * 画像の読み方（{@code list-style-image} が読めない画像かを引く）、{@code flow} は箱を置く流れの書字方向（{@link BoxNode#context}）。
     */
    static BoxNode build(HtmlNode owner, BoxNode.Pseudo which, Style ownerStyle, BoxNode prev, StyleSource styles, Counters counters, CounterStyles cs,
                         int ordinal, int flow, ViewImages images) {
        ComputedStyle declared = styles.markerDeclared(owner, which, ownerStyle);
        String content = declared != null ? declared.typed().rare.content : null;
        String c = content == null ? "" : content.trim();
        if (c.equalsIgnoreCase("none")) return null;
        boolean byType = c.isEmpty() || c.equalsIgnoreCase("normal");
        ImageLayers image = byType ? image(ownerStyle.inherited.listStyleImage, styles, images) : null;
        if (image != null) { // list-style-image: content が無ければ記号の代わりに画像（CSS Lists 3 §3.1）
            Style st = new ComputedStyle(ownerStyle).derivedMarker(declared).typed();
            if (prev != null) st = st.shareEqualGroups(prev.style);
            BoxKind kind = BoxKind.of(owner, st, false);
            return kind == BoxKind.NONE || kind == BoxKind.TEXT ? null : makeImage(owner, which, st, kind, image, prev, flow, styles, images);
        }
        if (!byType) return fromContent(owner, which, ownerStyle, declared, content, prev, flow, styles, counters, cs, images);
        String type = Style.or(ownerStyle.inherited.listStyleType, "disc");
        String raw = cs.marker(type, ordinal);
        if (raw == null || raw.isEmpty()) return null;
        // 番号に依るか（1 と 2 で表現が変わる型）
        int ord = !Objects.equals(cs.marker(type, 1), cs.marker(type, 2)) ? ordinal : NO_ORDINAL;
        Style st = new ComputedStyle(ownerStyle).derivedMarker(declared).typed();
        if (prev != null) st = st.shareEqualGroups(prev.style);
        BoxKind kind = BoxKind.of(owner, st, false);
        if (kind == BoxKind.NONE || kind == BoxKind.TEXT) return null;
        return make(owner, which, st, kind, raw, ord, null, prev, flow, styles);
    }

    /** 番号に依るマーカー {@code m}（項目のスタイルは {@code owner}）を、番号 {@code ordinal} で作り直した箱。 */
    static BoxNode numbered(BoxNode m, Style owner, int ordinal, StyleSource styles, CounterStyles cs) {
        String raw = cs.marker(Style.or(owner.inherited.listStyleType, "disc"), ordinal);
        return make(m.node, m.pseudo, m.style, m.kind, raw == null ? "" : raw, ordinal, null, m, m.context, styles);
    }

    /**
     * 親の子の並び {@code kids} を文書順に数え直し、番号が違うマーカーを持つ項目だけを作り直した並びを返す（変わらなければ同じ参照）。
     * 暗黙の {@code list-item} カウンタ（{@link Counters} と同じ規則。ここへ来るのは規則がカウンタを使わない文書で、書けるのは要素の {@code style} だけ）:
     * {@code <ol start>} が最初の値、{@code reversed} は減っていき既定の最初の値は項目の数、{@code <li value>} はその項目の値を置き換える。
     * {@code display: list-item} でない子・箱を作らない子は数えない。{@code display: contents} の子は箱を作らないので、その中の項目は親の項目として
     * 続けて数える（BX-312C。中の並びは contents の要素ではなくこの親が数える）。項目と後ろの兄弟の部分木の中の項目も、間に自分の一覧
     * （{@link #ownsNumbers}）が無ければ同じ番号の続き（CSS Lists 3 §4.4。BX-345 ㉑。以前は親ごとに 1 から数えた）。
     * {@code rebuilt[0]} に作り直した箱の数を足す。
     */
    static BoxChildren renumber(HtmlNode parent, Style style, BoxChildren kids, StyleSource styles, CounterStyles cs, int[] rebuilt) {
        Integer reset = Counters.listItem(style.rare.counterReset, 0, false);
        boolean ol = reset != null && parent.is(io.github.bulixengine.core.l2_document.dom.element.ElementRole.ORDERED_LIST);
        boolean reversed = ol && parent.hasAttribute("reversed");
        Integer start = ol && parent.hasAttribute("start") ? parseInt(parent.getAttribute("start")) : null;
        Numbering n = new Numbering(reversed ? -1 : 1, reset != null, styles, cs, rebuilt);
        n.last = start != null ? start - n.step : reversed ? items(kids) + 1 : reset != null ? reset : 0;
        return n.over(kids);
    }

    /**
     * 箱のスタイル {@code st} の中の項目を、外の {@code list-item} カウンタと分けて数えるか: 実体を作る（{@code ol}・{@code ul}・{@code menu} は
     * UA の規則が作る）か、{@code contain: style}（{@link Counters#mark}）。
     */
    static boolean ownsNumbers(Style st) {
        return st != null && (Counters.listItem(st.rare.counterReset, 0, false) != null || (st.facts.containment & ComputedStyle.CONTAIN_STYLE) != 0);
    }

    /** 1 つの {@code list-item} カウンタで数える 1 回分。 */
    private static final class Numbering {
        final int step;
        final StyleSource styles;
        final CounterStyles cs;
        final int[] rebuilt;
        /** カウンタの実体があるか（一覧の中か、最初の項目を過ぎた）。無い間の子の部分木は、その中の並びが自分で数えた。 */
        boolean open;
        /** カウンタの今の値。 */
        int last;

        Numbering(int step, boolean open, StyleSource styles, CounterStyles cs, int[] rebuilt) {
            this.step = step;
            this.open = open;
            this.styles = styles;
            this.cs = cs;
            this.rebuilt = rebuilt;
        }

        BoxChildren over(BoxChildren kids) {
            List<BoxChunk> out = null;
            for (int k = 0, kc = kids.chunkCount(); k < kc; k++) {
                BoxChunk c = kids.chunk(k);
                BoxNode[] items = null;
                for (int i = 0, n = c.size(); i < n; i++) {
                    BoxNode b = c.get(i), nb = numbered(b);
                    if (nb != b && items == null) {
                        items = new BoxNode[n];
                        for (int j = 0; j < n; j++) items[j] = c.get(j);
                    }
                    if (items != null) items[i] = nb;
                }
                if (items != null && out == null) {
                    out = new ArrayList<>(kc);
                    for (int j = 0; j < k; j++) out.add(kids.chunk(j));
                }
                if (out != null) out.add(items != null ? new BoxChunk(items) : c);
            }
            return out == null ? kids : BoxChildren.ofChunks(out);
        }

        /** 項目 {@code b} を数え、中の項目も数えた箱（変わらなければ {@code b}）。 */
        private BoxNode numbered(BoxNode b) {
            if (b.kind == BoxKind.NONE || b.kind == BoxKind.TEXT) return b;
            BoxNode nb = b;
            boolean contents = b.kind == BoxKind.CONTENTS;
            if (!contents && listItem(b.style)) {
                last = count(b);
                open = true;
                BoxNode m = b.marker();
                if (m != null && m.ordinal() != NO_ORDINAL && m.ordinal() != last) {
                    nb = b.withMarker(MarkerBoxes.numbered(m, b.style, last, styles, cs));
                    rebuilt[0] += 3;
                }
            }
            if (!contents && !(open && (b.children.hasOrdinalMarkers() || b.children.hasNestedOrdinals()) && !ownsNumbers(b.style))) return nb;
            BoxChildren inner = over(b.children);
            if (inner == b.children) return nb;
            rebuilt[0]++;
            return nb.withChildren(inner);
        }

        private int count(BoxNode b) {
            var rare = b.style.rare;
            Integer by = Counters.listItem(rare.counterIncrement, 1, true), set = Counters.listItem(rare.counterSet, 0, false);
            if (set != null) return set;
            Integer own = b.node.hasAttribute("value") ? parseInt(b.node.getAttribute("value")) : null;
            return own != null ? own : last + (by != null ? by : step);
        }
    }

    /** 数える項目の数（{@code reversed} の既定の最初の値: 減らす量の和。{@link Numbering} と同じ範囲）。 */
    private static int items(BoxChildren kids) {
        int count = 0;
        for (int i = 0, n = kids.size(); i < n; i++) {
            BoxNode b = kids.get(i);
            if (b.kind == BoxKind.NONE || b.kind == BoxKind.TEXT) continue;
            boolean contents = b.kind == BoxKind.CONTENTS;
            if (!contents && listItem(b.style)) {
                Integer by = Counters.listItem(b.style.rare.counterIncrement, 1, true);
                count += by != null ? -by : 1;
            }
            if (contents || (b.children.hasOrdinalMarkers() || b.children.hasNestedOrdinals()) && !ownsNumbers(b.style)) count += items(b.children);
        }
        return count;
    }

    private static Integer parseInt(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * {@code list-style-image} のマーカー: 画像の箱 1 つで、終わりの側に余白を持つ（{@link GeneratedContentStyles#markerImage}。記号のマーカーの空白の字の代わり。
     * BX-345 ㉓。以前は画像の後ろに空白を 1 字置き、離れる幅が書体で変わった）。{@code url()}（{@code image-set()} が選んだものを含む）は画像の固有の
     * 大きさの置換要素で、欠けた分は既定の大きさ {@code size}（{@link StyleSource#markerImageSize}）で補う。グラデーションと単色は固有の大きさを
     * 持たないので、既定の大きさの箱の背景として描く。
     */
    private static BoxNode makeImage(HtmlNode owner, BoxNode.Pseudo which, Style st, BoxKind kind, ImageLayers image, BoxNode prev, int flow, StyleSource styles, ViewImages images) {
        ImageChoice url = image.image(0, styles.devicePixelRatio());
        float size = styles.markerImageSize(st);
        BoxNode p = prev != null && prev.sameIdentity(owner) && prev.children.size() == 1 ? prev.children.get(0) : null;
        Style is = GeneratedContentStyles.markerImage(st, url == null ? image : null, size);
        if (p != null) is = is.shareEqualGroups(p.style);
        BoxNode ib = url != null ? PseudoBoxes.image(owner, which, is, url, 0, size, flow, p, styles, images)
                : PseudoBoxes.painted(owner, which, is, flow, p);
        if (ib == p && prev.style == st && prev.kind == kind && prev.context == flow) return prev;
        return new BoxNode(owner, st, kind, null, new BoxChunk(new BoxNode[]{ib}), which, null, null, BoxExtras.NONE, flow,
                prev != null ? prev.layout : null);
    }

    /**
     * {@code ::marker} の {@code content} のマーカー（番号に依らない）。引用符はマーカー自身の {@code quotes} で、深さは文書順に
     * {@code ::before} より前（BX-345 ⑪。以前は持ち主の {@code quotes} を読み、深さを書き戻さなかった）。記号の道（{@link #build}）と
     * 分けるのは、項目ごとに通る記号の道を小さく保つため（大きくするとインライン化が外れ、包みの確保が出た。{@code costGate}）。
     */
    private static BoxNode fromContent(HtmlNode owner, BoxNode.Pseudo which, Style ownerStyle, ComputedStyle declared, String content, BoxNode prev, int flow, StyleSource styles,
                                       Counters counters, CounterStyles cs, ViewImages images) {
        Style st = new ComputedStyle(ownerStyle).derivedMarker(declared).typed();
        PseudoBoxes.Content cn = PseudoBoxes.evaluate(owner, which, content, st, prev, styles, counters, cs);
        CounterReads reads = counters.leave();
        if (drawsImage(cn, images)) return makeContent(owner, which, st, cn, reads, prev, flow, styles, images);
        String raw = cn.text();
        if (raw.isEmpty()) {
            if (reads != null) counters.hide();
            return null;
        }
        if (prev != null) st = st.shareEqualGroups(prev.style);
        BoxKind kind = BoxKind.of(owner, st, false);
        if (kind == BoxKind.NONE || kind == BoxKind.TEXT) return null;
        return make(owner, which, st, kind, raw, NO_ORDINAL, reads, prev, flow, styles);
    }

    /** {@code content} が描く画像を含むか（読めない画像は描かない）。 */
    private static boolean drawsImage(PseudoBoxes.Content cn, ViewImages images) {
        for (String u : cn.images()) if (!PseudoBoxes.broken(u, images)) return true;
        return false;
    }

    /**
     * 画像を含む {@code content} のマーカー（文字と {@code url()} の画像の箱の並び。疑似要素と同じ部品〔{@link PseudoBoxes#children}〕。
     * BX-345 ⑪。以前は画像を捨て、css-pseudo/marker-content-012 の画像のマーカーが幅を持たなかった）。番号に依らない。
     */
    private static BoxNode makeContent(HtmlNode owner, BoxNode.Pseudo which, Style st, PseudoBoxes.Content cn, CounterReads reads, BoxNode prev, int flow, StyleSource styles, ViewImages images) {
        if (prev != null) st = st.shareEqualGroups(prev.style);
        BoxKind kind = BoxKind.of(owner, st, false);
        if (kind == BoxKind.NONE || kind == BoxKind.TEXT) return null;
        BoxChildren pk = prev != null && prev.sameIdentity(owner) ? prev.children : BoxChunk.EMPTY;
        BoxNode[] kids = PseudoBoxes.children(owner, which, st, cn, pk, flow, styles, images);
        BoxExtras ex = BoxExtras.marker(NO_ORDINAL, reads, prev != null ? prev.extras : null);
        if (prev != null && ex == prev.extras && PseudoBoxes.same(kids, pk) && prev.style == st && prev.kind == kind && prev.context == flow) return prev;
        return new BoxNode(owner, st, kind, null, new BoxChunk(kids), which, null, null,
                ex, flow, prev != null ? prev.layout : null);
    }

    /**
     * {@code list-style-image} の値が描く画像（{@code url()}・グラデーション・それらを選ぶ {@code image-set()} と {@code light-dark()}）ならその値、
     * {@code none}・読めない画像なら null（{@code list-style-type} の記号になる。CSS Lists 3 §3.1・§3.2。BX-345 ⑪・㉓）。
     */
    private static ImageLayers image(ImageLayers value, StyleSource styles, ViewImages images) {
        if (value == null || !value.paints()) return null;
        ImageChoice url = value.image(0, styles.devicePixelRatio());
        if (url != null) return url.url().isEmpty() || PseudoBoxes.broken(url.url(), images) ? null : value;
        return value.gradientOf(0, styles.devicePixelRatio()) != null ? value : null;
    }

    private static BoxNode make(HtmlNode owner, BoxNode.Pseudo which, Style st, BoxKind kind, String raw, int ord, CounterReads reads, BoxNode prev, int flow,
                                StyleSource styles) {
        BoxNode prevText = prev != null && prev.children.size() == 1 ? prev.children.get(0) : null;
        Style ts = styles.text(st);
        if (prevText != null) ts = ts.shareEqualGroups(prevText.style);
        String text = TextContent.of(raw, ts);
        if (prevText != null && prevText.text != null && prevText.text.equals(text)) text = prevText.text;
        BoxExtras ex = BoxExtras.marker(ord, reads, prev != null ? prev.extras : null);
        if (prev != null && prev.style == st && prev.kind == kind && prev.extras == ex && prevText != null && prevText.style == ts
                && prevText.text == text && prev.context == flow && prev.sameIdentity(owner)) {
            return prev;
        }
        BoxNode tb = new BoxNode(owner, ts, BoxKind.TEXT, text, BoxChunk.EMPTY, which, null, null, BoxExtras.NONE,
                flow, prevText != null ? prevText.layout : null);
        return new BoxNode(owner, st, kind, null, new BoxChunk(new BoxNode[]{tb}), which, null, null, ex,
                flow, prev != null ? prev.layout : null);
    }
}
