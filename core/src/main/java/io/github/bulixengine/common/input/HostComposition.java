package io.github.bulixengine.common.input;

import io.github.bulixengine.common.input.DomSelectionNav.DomPoint;
import io.github.bulixengine.common.input.EditText.Cut;
import io.github.bulixengine.common.input.TargetEditor.Selected;
import io.github.bulixengine.core.dom.node.HtmlDocument;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.HtmlRange;
import org.jetbrains.annotations.Nullable;

/**
 * 編集の根の変換 1 回（{@link HostEditor}。始まりの知らせから終わりまで。M6a-17）: 入れた未確定の文字がどこにあるかと、変更を溜める操作。
 *
 * <p>未確定の文字は文書の中にあり、頁はいつでもそれを替えられる。変換が触れてよいのは、自分の入れた文字だけ。それを覚えるのは DOM の生きた範囲で、位置の番号ではないので、
 * 頁が前や後ろを替えても付いて動き、同じ位置に同じ文字を書いた別の文章とは取り違えない。頁が節ごと組み直したら範囲は潰れるので、平文の全体が入れた直後と同じとき
 * （中身の変わらない再描画）だけ、同じ所で続ける。どちらでもなければ、自分の文字はもう無い（{@link #find} が負）。</p>
 */
final class HostComposition {
    final HtmlNode host;
    private final HtmlRange range;
    /** 変更を溜める操作（まだ文字を入れていなければ null）と、始めに選択を置き換えたか。 */
    @Nullable
    private EditHistory.Unit unit;
    private boolean replaced;
    /** 変換を始めた位置から、入れた文字の始めまで（1 行を占める物の隣で始めた文字は、その隣の新しい行に入る）。 */
    private int lead;
    private String text = "";
    private int cursor;
    /** 入れた直後の平文（描かれていなければ null）と、その中の始め。 */
    @Nullable
    private EditText written;
    private int from;

    HostComposition(HtmlNode host, HtmlDocument document) {
        this.host = host;
        this.range = new HtmlRange(document);
    }

    // ---- どこにあるか ----

    /** 平文 {@code now} の中の、未確定の文字の始め（まだ入れていないか、もう無ければ -1）。 */
    int find(EditText now) {
        if (unit == null || written == null) return -1;
        DomPoint start = new DomPoint((HtmlNode) range.getStartContainer(), range.getStartOffset()), end = new DomPoint((HtmlNode) range.getEndContainer(), range.getEndOffset());
        if (DomSelectionNav.isInside(host, start.node()) && DomSelectionNav.isInside(host, end.node())) {
            int at = now.offsetOf(end) - text.length(); // すぐ前へ足した文字は範囲に入るので、終わりから数える
            if (at >= now.offsetOf(start) && plain(now.text(at, at + text.length())).equals(plain(text))) return at;
        }
        return now.length() == written.length() && plain(now.text()).equals(plain(written.text())) ? from : -1;
    }

    /** 改行しない空白は普通の空白と同じに見る（頁が書き直すと入れ替わる）。 */
    private static String plain(String s) {
        return s.replace('\u00A0', ' ');
    }

    boolean isEmpty() {
        return text.isEmpty();
    }

    int length() {
        return text.length();
    }

    /** 平文 {@code now} に残っている未確定の文字（頁が書き替えてもう無ければ空。描かれていなくて確かめられなければ、入れたもの）。 */
    String left(@Nullable EditText now) {
        return isEmpty() || now != null && find(now) < 0 ? "" : text;
    }

    /** 未確定の文字の中のキャレットの位置。 */
    int cursor() {
        return cursor;
    }

    // ---- 入れる ----

    /** 変更を溜める操作。 */
    EditHistory.Unit unit() {
        return unit;
    }

    /** 溜めた操作を手放す（呼び手が履歴に積む。無ければ null）。次の文字からは、新しい操作になる。 */
    @Nullable
    EditHistory.Unit release() {
        EditHistory.Unit u = unit;
        unit = null;
        text = "";
        return u;
    }

    /** これから {@code at} に文字を入れる。溜めた操作が無ければ、選択 {@code before} から始める。 */
    void open(Selected before, Cut at) {
        if (unit == null) {
            unit = new EditHistory.Unit(before);
            replaced = false;
            lead = 0;
        }
        replaced |= isEmpty() && at.from() < at.to();
    }

    /** 空にしたら、溜めた変更ごと戻してよいか（何も置き換えずに始めた変換）。 */
    boolean undoable() {
        return !replaced;
    }

    /** 戻した後の、変換を始めた位置（{@code at} は、入れていた文字の始め）。 */
    int origin(int at) {
        return at - lead;
    }

    /** 選んでいた {@code aimed} からの範囲に替えて、平文 {@code now}（描かれていなければ null）の {@code at} に {@code s} が入った。 */
    void wrote(@Nullable EditText now, int aimed, int at, String s, int cursor) {
        if (isEmpty()) lead = at - aimed;
        text = s;
        this.cursor = cursor;
        written = now;
        from = at;
        if (now == null) return;
        DomPoint start = now.pointAt(at, false), end = now.caretAt(at + s.length());
        if (s.isEmpty()) start = end;
        range.setStart(start.node(), start.offset());
        range.setEnd(end.node(), end.offset());
    }
}
