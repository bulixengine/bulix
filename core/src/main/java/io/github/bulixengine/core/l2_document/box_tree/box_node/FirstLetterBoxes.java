package io.github.bulixengine.core.l2_document.box_tree.box_node;

import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code ::first-letter} の箱（BX-345。CSS Pseudo 4 §3.2・CSS 2.2 §5.12.2）。DOM に疑似の節は作らず、ブロックコンテナの最初の行の最初の文字を、
 * 持ち主の {@link BoxNode#flow} の中で「文字の箱（{@link BoxNode.Pseudo#FIRST_LETTER}）＋残りの文字」に分けて表す。
 *
 * <p>最初の文字を持つ文字の箱は、流れを文書順に辿って探す（{@link #walk}）: マーカー・float・流れの外の箱・空白だけの文字は飛ばし、インライン
 * 要素・{@code display: contents}・流れの中のブロックの中へ下り、原子（{@code inline-block}・置換要素）・flex・grid・表・自分の
 * {@code ::first-letter} を持つ子孫のブロックに当たったら止める（持ち主には最初の文字が無い）。文字の長さは先頭の空白と句読点（Unicode の
 * Ps・Pe・Pi・Pf・Po）・最初の 1 字（と続く結合文字）・後ろに続く句読点（{@link #letterLength}）。</p>
 *
 * <p>分けた箱は持ち主を作るたびに作るが、前回の流れ {@code prev} の同じ位置の箱が同じ元の箱（{@link BoxNode#original}）・同じスタイル・
 * 同じ文字なら前回の参照を使い、チャンクも中身が同じなら前回の参照を使う（下流のレイアウト・シーンの {@code ==} の照合が当たる）。
 * 道の途中の箱（最初の文字を中に持つインライン要素・ブロック）は流れだけを替えた写しで、元の箱の {@link BoxNode#children} はそのまま
 * （箱の木の組み立てが DOM の子と照合する並びは変えない）。</p>
 */
public final class FirstLetterBoxes {
    private FirstLetterBoxes() { }

    private static final int NOT_FOUND = 0, FOUND = 1, STOP = 2;

    /**
     * 持ち主の {@code ::before}・子・{@code ::after} の中で最初の文字を持つ文字の箱の、親の箱のスタイル（{@code ::first-letter} の継承元。
     * 親が持ち主なら {@code ownerStyle}）。最初の文字が無ければ null。
     */
    public static Style carrierParent(BoxNode before, BoxChildren kids, BoxNode after, Style ownerStyle) {
        List<BoxNode> path = new ArrayList<>(4);
        int r = before != null ? visit(before, path) : NOT_FOUND;
        if (r == NOT_FOUND) r = walk(kids, path);
        if (r == NOT_FOUND && after != null) r = visit(after, path);
        if (r != FOUND) return null;
        return path.size() >= 2 ? path.get(path.size() - 2).style : ownerStyle;
    }

    /**
     * 流れ {@code flow} の最初の文字を、スタイル {@code letter}（背景の画像の写しは {@code images}）の文字の箱に分けた流れ（最初の文字が無ければ
     * {@code flow}）。{@code owner} は持ち主の節、{@code prev} は持ち主の前回の流れ（無ければ null）。
     */
    static BoxChildren split(BoxChildren flow, Style letter, LayerImages images, HtmlNode owner, BoxChildren prev) {
        List<BoxNode> path = new ArrayList<>(4);
        if (walk(flow, path) != FOUND) return flow;
        return rewrite(flow, path, 0, letter, images, owner, prev);
    }

    /** 並び {@code kids} を文書順に辿る（見つけたら {@code path} に道を積んで {@link #FOUND}）。 */
    private static int walk(BoxChildren kids, List<BoxNode> path) {
        for (int c = 0, n = kids.chunkCount(); c < n; c++) {
            BoxChunk ch = kids.chunk(c);
            for (int i = 0, m = ch.size(); i < m; i++) {
                int r = visit(ch.get(i), path);
                if (r != NOT_FOUND) return r;
            }
        }
        return NOT_FOUND;
    }

    private static int visit(BoxNode b, List<BoxNode> path) {
        if (b.markerBox() || b.kind == BoxKind.NONE) return NOT_FOUND;
        if (b.kind == BoxKind.TEXT) {
            if (letterLength(b.text) == 0) return NOT_FOUND; // 空白・句読点だけの文字は飛ばす（Chrome と同じ）
            path.add(b);
            return FOUND;
        }
        if (b.outOfFlowPositioned() || b.style.facts.floating) return NOT_FOUND;
        if (b.kind.atomicInline() || b.replaced() != null || b.def.atomic() || b.kind.flexContainer() || b.kind.gridContainer()
                || b.kind.tableContainer() || b.kind.tableInternal() || b.extras.firstLetter() != null) return STOP;
        if (b.def.role() == io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole.BR) return STOP; // 最初の文字は 2 行目にある
        path.add(b);
        int r = walk(b.flow, path);
        if (r != FOUND) path.removeLast();
        // 流れの中のブロックは最初の行を持つか、行の無いブロックとして最初の行を後ろへ押す（どちらでも後ろの文字は最初の行に無い）
        return r == NOT_FOUND && b.kind.blockLevel() ? STOP : r;
    }

    /** 道の {@code depth} 段目の箱を並び {@code kids} の中で替えた並び。{@code prev} は同じ段の前回の並び（無ければ null）。 */
    private static BoxChildren rewrite(BoxChildren kids, List<BoxNode> path, int depth, Style letter, LayerImages images, HtmlNode owner, BoxChildren prev) {
        BoxNode b = path.get(depth);
        int chunk = -1, local = -1, flat = 0;
        for (int c = 0, n = kids.chunkCount(); c < n && chunk < 0; c++) {
            BoxChunk ch = kids.chunk(c);
            for (int i = 0, m = ch.size(); i < m; i++) {
                if (ch.get(i) == b) {
                    chunk = c;
                    local = i;
                    break;
                }
            }
            if (chunk < 0) flat += ch.size();
        }
        if (chunk < 0) return kids; // display: contents の中（道の箱は並びの直接の子）には無い
        flat += local;
        BoxNode prevAt = prev != null && flat < prev.size() ? prev.get(flat) : null;
        BoxNode[] put;
        if (depth == path.size() - 1) {
            int len = letterLength(b.text);
            BoxNode head = letterBox(b, b.text.substring(0, len), letter, images, owner, prevAt);
            BoxNode prevRest = prev != null && flat + 1 < prev.size() ? prev.get(flat + 1) : null;
            put = len == b.text.length() ? new BoxNode[]{head} : new BoxNode[]{head, rest(b, b.text.substring(len), prevRest)};
        } else {
            BoxNode prevCopy = prevAt != null && prevAt.original() == b ? prevAt : null;
            BoxChildren inner = rewrite(b.flow, path, depth + 1, letter, images, owner, prevCopy != null ? prevCopy.flow : null);
            put = new BoxNode[]{prevCopy != null && prevCopy.flow == inner ? prevCopy : new BoxNode(b, b.style, b.pseudo, b.text, inner)};
        }
        BoxChunk ch = kids.chunk(chunk);
        BoxNode[] items = new BoxNode[ch.size() - 1 + put.length];
        for (int i = 0; i < local; i++) items[i] = ch.get(i);
        System.arraycopy(put, 0, items, local, put.length);
        for (int i = local + 1; i < ch.size(); i++) items[i - 1 + put.length] = ch.get(i);
        BoxChunk prevChunk = prev != null && prev.chunkCount() == kids.chunkCount() ? prev.chunk(chunk) : null;
        BoxChunk made = prevChunk != null && prevChunk.sameItems(items, 0, items.length) ? prevChunk : new BoxChunk(items);
        int n = kids.chunkCount();
        if (n == 1) return made;
        if (made == prevChunk) {
            boolean same = true;
            for (int c = 0; c < n && same; c++) same = c == chunk || prev.chunk(c) == kids.chunk(c);
            if (same) return prev;
        }
        BoxChunk[] out = new BoxChunk[n];
        for (int c = 0; c < n; c++) out[c] = c == chunk ? made : kids.chunk(c);
        return new BoxChildren.Chunked(out, kids.size() - 1 + put.length);
    }

    /** 文字の箱（スタイル {@code letter}・背景の画像 {@code images}）と中の文字 {@code text}。{@code prevAt} が同じ中身の前回の文字の箱なら、それを使う。 */
    private static BoxNode letterBox(BoxNode source, String text, Style letter, LayerImages images, HtmlNode owner, BoxNode prevAt) {
        BoxNode prevText = prevAt != null && prevAt.pseudo == BoxNode.Pseudo.FIRST_LETTER && prevAt.children.size() == 1
                ? prevAt.children.get(0) : null;
        Style ts = Style.forTextChild(letter, prevText != null ? prevText.style : null);
        String shown = TextContent.of(text, ts);
        if (prevText != null && prevAt.style == letter && prevAt.extras.images() == images && prevText.style == ts && prevText.original() == source
                && prevText.text.equals(shown)) {
            return prevAt;
        }
        BoxNode tb = new BoxNode(source, ts, BoxNode.Pseudo.FIRST_LETTER, shown, BoxChunk.EMPTY);
        BoxKind kind = letter.facts.floating ? BoxKind.BLOCK : BoxKind.INLINE;
        return new BoxNode(owner, letter, kind, null, new BoxChunk(new BoxNode[]{tb}), BoxNode.Pseudo.FIRST_LETTER, null, null,
                BoxExtras.images(images), source.context & 0x0F, null);
    }

    /** 最初の文字の後ろの残り {@code text}（元の文字の箱 {@code source} の写し）。 */
    private static BoxNode rest(BoxNode source, String text, BoxNode prevRest) {
        if (prevRest != null && prevRest.original() == source && text.equals(prevRest.text)) return prevRest;
        return new BoxNode(source, source.style, source.pseudo, text, source.flow);
    }

    /**
     * 文字列 {@code t} の {@code ::first-letter} の長さ（無ければ 0。CSS Pseudo 4 §3.2.1）: 先頭の空白・句読点（Unicode の P*）・空白（Zs）の並び、
     * 最初の 1 字（と続く結合文字）、後ろに続く句読点（行の次の語に付く Ps・Pd を除く。語の区切りでない空白を挟んでよいが、句読点で終わる）。
     * 先頭が句読点だけの文字は、その句読点が最初の文字（別の箱の文字へは続けない。Chrome と同じ）。空白だけなら 0。
     */
    static int letterLength(String t) {
        int n = t.length(), i = 0;
        boolean punct = false;
        while (i < n) {
            int cp = t.codePointAt(i);
            if (punctuation(cp)) punct = true;
            else if (!space(cp) && Character.getType(cp) != Character.SPACE_SEPARATOR) break;
            i = cluster(t, i);
        }
        if (i == n) return punct ? n : 0;
        i = letterUnit(t, i);
        for (int j = i; j < n; ) { // 後ろの句読点（間の空白は句読点で終わるときだけ含める）
            int cp = t.codePointAt(j);
            if (typographicSpace(cp)) {
                j += Character.charCount(cp);
                continue;
            }
            int type = Character.getType(cp);
            if (!punctuation(cp) || type == Character.START_PUNCTUATION || type == Character.DASH_PUNCTUATION) break;
            i = j = cluster(t, j);
        }
        return i;
    }

    /**
     * {@code at} から始まる文字の単位（typographic letter unit）の後ろの位置: 拡張書記素クラスタ（国旗の 2 字・絵文字の結合の並び）で、インド系
     * 文字は virama で結ぶ子音も 1 つの単位にする（Unicode 15.1 の GB9c。JDK 21 の書記素の規則はまだ持たない）。
     */
    private static int letterUnit(String t, int at) {
        java.text.BreakIterator it = java.text.BreakIterator.getCharacterInstance(java.util.Locale.ROOT);
        it.setText(t);
        int end = it.following(at);
        while (end != java.text.BreakIterator.DONE && end < t.length() && virama(t.charAt(end - 1))
                && Character.isLetter(t.codePointAt(end))) {
            end = it.following(end);
        }
        return end == java.text.BreakIterator.DONE ? t.length() : end;
    }

    /** 子音を結ぶインド系文字の virama（Unicode 15.1 の InCB=Linker）。 */
    private static boolean virama(char c) {
        return c == 0x094D || c == 0x09CD || c == 0x0ACD || c == 0x0B4D || c == 0x0C4D || c == 0x0D4D;
    }

    /** {@code at} の字と続く結合文字の後ろの位置。 */
    private static int cluster(String t, int at) {
        int i = at + Character.charCount(t.codePointAt(at));
        while (i < t.length() && combining(t.codePointAt(i))) i += Character.charCount(t.codePointAt(i));
        return i;
    }

    /** 畳まれる空白（行の先頭で消える）。 */
    private static boolean space(int c) {
        return c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\f';
    }

    /** 文字の間の空白（Zs のうち語の区切り〔CSS Text 3 §8.1〕と和文の全角の空白を除く）。 */
    private static boolean typographicSpace(int cp) {
        return Character.getType(cp) == Character.SPACE_SEPARATOR && cp != ' ' && cp != 0xA0 && cp != 0x1361 && cp != 0x3000;
    }

    private static boolean punctuation(int cp) {
        int t = Character.getType(cp);
        return t == Character.START_PUNCTUATION || t == Character.END_PUNCTUATION || t == Character.INITIAL_QUOTE_PUNCTUATION
                || t == Character.FINAL_QUOTE_PUNCTUATION || t == Character.OTHER_PUNCTUATION || t == Character.DASH_PUNCTUATION
                || t == Character.CONNECTOR_PUNCTUATION;
    }

    private static boolean combining(int cp) {
        int t = Character.getType(cp);
        return t == Character.NON_SPACING_MARK || t == Character.ENCLOSING_MARK || t == Character.COMBINING_SPACING_MARK;
    }
}
