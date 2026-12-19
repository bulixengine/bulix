package com.nishiyu.enderframelib.core.box;

import com.nishiyu.enderframelib.core.css.ComputedStyle;
import com.nishiyu.enderframelib.core.css.CounterStyles;
import com.nishiyu.enderframelib.core.css.GeneratedContentStyles;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.dom.node.NodeType;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * リスト項目の {@code ::marker} の箱（Engine v3 M2b-1。旧 {@code BoxTreeBuilder.createMarker} の移植）。{@link BoxNode#pseudo} が
 * {@link BoxNode.Pseudo#MARKER} の {@code inline-block}（UA の上書き: 空白を畳まない・{@code text-transform} なし）で、中身は文字の節 1 つ（{@code list-style-image} は
 * 画像と空白、画像を含む {@code content} は文字と画像の並び。M8-16 ⑪）。
 * {@code list-style-position: inside} なら {@link BoxNode#flow} の先頭に入り行の中の原子になる。{@code outside} なら流れに入らず、
 * レイアウトがリスト項目の左外へ最初の行のベースラインに揃えて置く。
 *
 * <p><b>番号は兄弟の順に依る非局所の値</b>なので、{@link BoxNode#ordinal} に組んだ番号を持ち、親の子の並びを組み直したときに
 * {@link #renumber} が文書順に数え直して、違う番号の項目だけマーカーを作り直す（暗黙の {@code list-item} カウンタ。{@code <ol start>}・
 * {@code reversed}・{@code <li value>}）。番号に依らないマーカー（{@code disc} など・{@code content} の指定）は {@link #NO_ORDINAL}。
 * CSS のカウンタを使う文書は全体を作り直し、番号は {@code Counters} が数える。</p>
 */
final class MarkerBoxes {
    /** 番号に依らないマーカー（数え直さない）。 */
    static final int NO_ORDINAL = Integer.MIN_VALUE;

    private MarkerBoxes() { }

    /** {@code display} が {@code list-item} を含むか（マーカーを持つ箱）。 */
    static boolean listItem(Style st) {
        return st.box.display != null && st.box.display.listItem();
    }

    /** マーカーを流れの中（{@code list-style-position: inside}）に置くか。 */
    static boolean inside(Style owner) {
        return GeneratedContentStyles.markerInside(owner);
    }

    /**
     * リスト項目 {@code owner} のマーカーの箱（作らないなら null）。{@code ordinal} は番号（カウンタを使う文書では {@code Counters} の値、
     * それ以外は仮の値で、親が {@link #renumber} で直す）。{@code prev} は前回のマーカー（同じなら前回の参照を返す）。{@code images} は
     * 画像の読み方（{@code list-style-image} が読めない画像かを引く）。
     */
    static BoxNode build(HtmlNode owner, Style ownerStyle, BoxNode prev, StyleSource styles, Counters counters, CounterStyles cs,
                         int ordinal, ViewImages images) {
        ComputedStyle declared = styles.markerDeclared(owner, ownerStyle);
        String content = declared != null ? declared.typed().rare.content : null;
        String c = content == null ? "" : content.trim();
        if (c.equalsIgnoreCase("none")) return null;
        boolean byType = c.isEmpty() || c.equalsIgnoreCase("normal");
        String image = byType ? imageUrl(ownerStyle.inherited.listStyleImage) : null;
        if (image != null && PseudoBoxes.broken(image, images)) image = null; // 読めない画像は list-style-type の記号（CSS Lists 3 §3.2。M8-16 ⑪）
        if (image != null) { // list-style-image: content が無ければ記号の代わりに画像（CSS Lists 3 §3.1）
            Style st = new ComputedStyle(ownerStyle).derivedMarker(declared).typed();
            if (prev != null) st = st.shareEqualGroups(prev.style);
            BoxKind kind = BoxKind.of(owner, st, false);
            return kind == BoxKind.NONE || kind == BoxKind.TEXT ? null : makeImage(owner, st, kind, image, prev, styles);
        }
        if (!byType) return fromContent(owner, ownerStyle, declared, content, prev, styles, counters, cs, images);
        String type = Style.or(ownerStyle.inherited.listStyleType, "disc");
        String raw = cs.marker(type, ordinal);
        if (raw == null || raw.isEmpty()) return null;
        // 番号に依るか（1 と 2 で表現が変わる型）。カウンタを使う文書は全体を作り直すので数え直さない
        int ord = counters == null && !Objects.equals(cs.marker(type, 1), cs.marker(type, 2)) ? ordinal : NO_ORDINAL;
        Style st = new ComputedStyle(ownerStyle).derivedMarker(declared).typed();
        if (prev != null) st = st.shareEqualGroups(prev.style);
        BoxKind kind = BoxKind.of(owner, st, false);
        if (kind == BoxKind.NONE || kind == BoxKind.TEXT) return null;
        return make(owner, st, kind, raw, ord, prev, styles);
    }

    /**
     * 親の子の並び {@code kids} を文書順に数え直し、番号が違うマーカーを持つ項目だけを作り直した並びを返す（変わらなければ同じ参照）。
     * 暗黙の {@code list-item} カウンタ（旧 {@code Counters} と同じ規則）: {@code <ol start>} が最初の値、{@code reversed} は減っていき
     * 既定の最初の値は項目の数、{@code <li value>} はその項目の値を置き換える。{@code display: list-item} でない子・箱を作らない
     * 子は数えない。{@code display: contents} の子は箱を作らないので、その中の項目は親の項目として続けて数える（M7-4c。中の並びは
     * contents の要素ではなくこの親が数える）。{@code rebuilt[0]} に作り直した箱の数を足す。
     */
    static BoxChildren renumber(HtmlNode parent, BoxChildren kids, StyleSource styles, CounterStyles cs, int[] rebuilt) {
        boolean ol = parent.is(com.nishiyu.enderframelib.core.dom.element.ElementRole.ORDERED_LIST);
        boolean reversed = ol && parent.hasAttribute("reversed");
        Integer start = ol && parent.hasAttribute("start") ? parseInt(parent.getAttribute("start")) : null;
        int[] v = {start != null ? start : reversed ? items(kids) : 1};
        return renumber(kids, reversed ? -1 : 1, v, styles, cs, rebuilt);
    }

    /** {@code kids} の項目を {@code v[0]} から {@code step} ずつ数え直す（{@code display: contents} の中へ辿る）。 */
    private static BoxChildren renumber(BoxChildren kids, int step, int[] v, StyleSource styles, CounterStyles cs, int[] rebuilt) {
        List<BoxChunk> out = null;
        for (int k = 0, kc = kids.chunkCount(); k < kc; k++) {
            BoxChunk c = kids.chunk(k);
            BoxNode[] items = null;
            for (int i = 0, n = c.size(); i < n; i++) {
                BoxNode b = c.get(i), nb = b;
                if (b.kind == BoxKind.CONTENTS) {
                    BoxChildren inner = renumber(b.children, step, v, styles, cs, rebuilt);
                    if (inner != b.children) {
                        nb = b.withChildren(inner);
                        rebuilt[0]++;
                    }
                } else if (b.kind != BoxKind.NONE && b.kind != BoxKind.TEXT && listItem(b.style)) {
                    Integer own = b.node.hasAttribute("value") ? parseInt(b.node.getAttribute("value")) : null;
                    if (own != null) v[0] = own;
                    BoxNode m = b.marker();
                    if (m != null && m.ordinal() != NO_ORDINAL && m.ordinal() != v[0]) {
                        String raw = cs.marker(Style.or(b.style.inherited.listStyleType, "disc"), v[0]);
                        nb = b.withMarker(make(m.node, m.style, m.kind, raw == null ? "" : raw, v[0], m, styles));
                        rebuilt[0] += 3;
                    }
                    v[0] += step;
                }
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

    /** 数える項目の数（{@code reversed} の既定の最初の値。{@code display: contents} の中を含む）。 */
    private static int items(BoxChildren kids) {
        int count = 0;
        for (int i = 0, n = kids.size(); i < n; i++) {
            BoxNode b = kids.get(i);
            if (b.kind == BoxKind.CONTENTS) count += items(b.children);
            else if (b.kind != BoxKind.NONE && b.kind != BoxKind.TEXT && listItem(b.style)) count++;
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
     * 画像のマーカー（旧 {@code BoxTreeBuilder.createImageMarker} の移植）: 画像の置換要素と続く空白 1 文字。画像の節は DOM に無い使い捨ての
     * {@code img}（{@code isPseudoNode}。持ち主の子のように親だけを繋ぐ）で、画像が同じなら前回の節と箱を使い回す。
     */
    private static BoxNode makeImage(HtmlNode owner, Style st, BoxKind kind, String url, BoxNode prev, StyleSource styles) {
        // 持ち主の鍵が変わった（id の変更）なら画像の節も作り直す（節の id は持ち主の鍵から作る。M9-3D）
        BoxNode prevImg = prev != null && prev.sameIdentity(owner) && prev.children.size() == 2 && prev.children.get(0).replaced() != null
                ? prev.children.get(0) : null;
        BoxNode prevGap = prevImg != null ? prev.children.get(1) : null;
        HtmlNode img = prevImg != null && url.equals(prevImg.node.getAttribute("src")) ? prevImg.node
                : PseudoBoxes.imageNode(owner, url, "_marker_img");
        ReplacedInput r = ReplacedInput.of(img, styles.viewportW(), styles.viewportH(), styles.devicePixelRatio(), null); // 画像のマーカーは既定の大きさ（固有の大きさは引かない）
        if (prevImg != null && prevImg.node == img && Objects.equals(r, prevImg.replaced())) r = prevImg.replaced();
        Style ts = styles.text(st);
        if (prevGap != null) ts = ts.shareEqualGroups(prevGap.style);
        if (prevImg != null && prev.style == st && prev.kind == kind && prevImg.node == img && prevImg.replaced() == r && prevImg.style == st
                && prevGap.style == ts) {
            return prev;
        }
        BoxExtras re = prevImg != null && prevImg.replaced() == r ? prevImg.extras : BoxExtras.replaced(r);
        BoxNode ib = new BoxNode(img, st, BoxKind.INLINE_BLOCK, null, BoxChunk.EMPTY, BoxNode.Pseudo.NONE, null, null, re,
                prevImg != null ? prevImg.layout : null, DomValues.of(img, null, true, null, prevImg != null ? prevImg.values : null));
        BoxNode gap = new BoxNode(owner, ts, BoxKind.TEXT, TextContent.of(" ", ts), BoxChunk.EMPTY, BoxNode.Pseudo.MARKER, null, null,
                BoxExtras.NONE, prevGap != null ? prevGap.layout : null);
        return new BoxNode(owner, st, kind, null, new BoxChunk(new BoxNode[]{ib, gap}), BoxNode.Pseudo.MARKER, null, null, BoxExtras.NONE,
                prev != null ? prev.layout : null);
    }

    /**
     * {@code ::marker} の {@code content} のマーカー（番号に依らない）。引用符はマーカー自身の {@code quotes} で、深さは文書順に
     * {@code ::before} より前（M8-16 ⑪。以前は持ち主の {@code quotes} を読み、深さを書き戻さなかった）。記号の道（{@link #build}）と
     * 分けるのは、項目ごとに通る記号の道を小さく保つため（大きくするとインライン化が外れ、包みの確保が出た。{@code costGate}）。
     */
    private static BoxNode fromContent(HtmlNode owner, Style ownerStyle, ComputedStyle declared, String content, BoxNode prev, StyleSource styles,
                                       Counters counters, CounterStyles cs, ViewImages images) {
        Style st = new ComputedStyle(ownerStyle).derivedMarker(declared).typed();
        int[] qd = Quotes.depth(counters);
        PseudoBoxes.Content cn = PseudoBoxes.evaluate(content, owner, st, qd, counters, cs);
        Quotes.store(qd, counters);
        if (drawsImage(cn, images)) return makeContent(owner, st, cn, prev, styles, images);
        String raw = cn.text();
        if (raw.isEmpty()) return null;
        if (prev != null) st = st.shareEqualGroups(prev.style);
        BoxKind kind = BoxKind.of(owner, st, false);
        if (kind == BoxKind.NONE || kind == BoxKind.TEXT) return null;
        return make(owner, st, kind, raw, NO_ORDINAL, prev, styles);
    }

    /** {@code content} が描く画像を含むか（読めない画像は描かない）。 */
    private static boolean drawsImage(PseudoBoxes.Content cn, ViewImages images) {
        for (String u : cn.images()) if (!PseudoBoxes.broken(u, images)) return true;
        return false;
    }

    /**
     * 画像を含む {@code content} のマーカー（文字と {@code url()} の画像の箱の並び。疑似要素と同じ部品〔{@link PseudoBoxes#children}〕。
     * M8-16 ⑪。以前は画像を捨て、css-pseudo/marker-content-012 の画像のマーカーが幅を持たなかった）。番号に依らない。
     */
    private static BoxNode makeContent(HtmlNode owner, Style st, PseudoBoxes.Content cn, BoxNode prev, StyleSource styles, ViewImages images) {
        if (prev != null) st = st.shareEqualGroups(prev.style);
        BoxKind kind = BoxKind.of(owner, st, false);
        if (kind == BoxKind.NONE || kind == BoxKind.TEXT) return null;
        BoxChildren pk = prev != null && prev.sameIdentity(owner) ? prev.children : BoxChunk.EMPTY;
        BoxNode[] kids = PseudoBoxes.children(owner, BoxNode.Pseudo.MARKER, st, cn, pk, styles, images);
        boolean sameOrd = prev != null && prev.ordinal() == NO_ORDINAL;
        if (sameOrd && PseudoBoxes.same(kids, pk) && prev.style == st && prev.kind == kind) return prev;
        return new BoxNode(owner, st, kind, null, new BoxChunk(kids), BoxNode.Pseudo.MARKER, null, null,
                sameOrd ? prev.extras : BoxExtras.ordinal(NO_ORDINAL), prev != null ? prev.layout : null);
    }

    /** {@code list-style-image} の {@code url(...)} の中身。{@code none} や url 以外は null。 */
    static String imageUrl(String value) {
        if (value == null) return null;
        String v = value.trim();
        if (v.length() < 6 || !v.regionMatches(true, 0, "url(", 0, 4) || !v.endsWith(")")) return null;
        String inner = v.substring(4, v.length() - 1).trim();
        if (inner.length() >= 2 && (inner.charAt(0) == '"' || inner.charAt(0) == '\'') && inner.charAt(inner.length() - 1) == inner.charAt(0)) {
            inner = inner.substring(1, inner.length() - 1);
        }
        return inner.isEmpty() ? null : inner;
    }

    private static BoxNode make(HtmlNode owner, Style st, BoxKind kind, String raw, int ord, BoxNode prev, StyleSource styles) {
        BoxNode prevText = prev != null && prev.children.size() == 1 ? prev.children.get(0) : null;
        Style ts = styles.text(st);
        if (prevText != null) ts = ts.shareEqualGroups(prevText.style);
        String text = TextContent.of(raw, ts);
        if (prevText != null && prevText.text != null && prevText.text.equals(text)) text = prevText.text;
        if (prev != null && prev.style == st && prev.kind == kind && prev.ordinal() == ord && prevText != null && prevText.style == ts
                && prevText.text == text && prev.sameIdentity(owner)) {
            return prev;
        }
        BoxNode tb = new BoxNode(owner, ts, BoxKind.TEXT, text, BoxChunk.EMPTY, BoxNode.Pseudo.MARKER, null, null, BoxExtras.NONE,
                prevText != null ? prevText.layout : null);
        BoxExtras ex = prev != null && prev.ordinal() == ord ? prev.extras : BoxExtras.ordinal(ord);
        return new BoxNode(owner, st, kind, null, new BoxChunk(new BoxNode[]{tb}), BoxNode.Pseudo.MARKER, null, null, ex,
                prev != null ? prev.layout : null);
    }
}
