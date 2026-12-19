package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.text.model.LineBreak;
import com.nishiyu.enderframelib.core.text.model.WhiteSpace;
import com.nishiyu.enderframelib.core.text.model.WordBreak;

/**
 * 前に置いた内容と次の項目の境目が折り返しの機会かを決める、行を組む側（{@link InlineLineBuilder}）と測る側（{@link InlineMeasure}）が共有する
 * 状態（M8-16 ⑰。以前は 2 つが同じ欄と規則を写して持っていた）。最後に置いた字（原子は {@link InlineFlow#ATOM_CHAR}・タブ）とその項目、
 * 後ろが折り返せる空白・{@code <wbr>} の後ろか、を持つ。
 *
 * <p>境目の機会（CSS Text 3 §5.1）: 折り返せる空白・{@code <wbr>} の後ろなら機会。それ以外は 2 字の最も近い共通の祖先の {@code white-space}
 * （{@link InlineItems#commonWhiteSpace}）が折り返しを許し、かつ 2 字の間が UAX #14 の機会（{@link InlineFlow#breaksBetween}）のとき。
 * 呼び出しの局所の値で、組む・測るごとに作る。</p>
 */
final class LineBoundary {
    private final InlineItems items;
    /** 最後に置いた字（無ければ -1）。 */
    private int lastChar = -1;
    /** {@link #lastChar} を置いた項目と、今の文字の項目の添字（無ければ -1）。 */
    private int lastItem = -1, textItem = -1;
    /** 最後に置いたのが折り返せる空白・タブか、その後ろに {@code <wbr>} があるか。 */
    boolean afterWrapSpace;

    LineBoundary(InlineItems items) {
        this.items = items;
    }

    /** 文字の項目 {@code item} を走査し始める。 */
    void enterText(int item) {
        textItem = item;
    }

    /** 今の文字の項目の字 {@code c} で終わる語を置いた（{@code ws} はその項目の {@code white-space}）。 */
    void placedText(int c, WhiteSpace ws) {
        lastChar = c;
        lastItem = textItem;
        afterWrapSpace = ws.wraps() && c == ' ';
    }

    /** 今の文字の項目のタブを置いた。 */
    void placedTab(WhiteSpace ws) {
        lastChar = '\t';
        lastItem = textItem;
        afterWrapSpace = ws.wraps();
    }

    /** 原子の項目 {@code item} を置いた。 */
    void placedAtom(int item) {
        lastChar = InlineFlow.ATOM_CHAR;
        lastItem = item;
        afterWrapSpace = false;
    }

    /** 行の頭（新しい行・強制の改行の後ろ）: 前の内容が無い。 */
    void reset() {
        lastChar = -1;
        lastItem = -1;
        afterWrapSpace = false;
    }

    /** 前の内容と、今の文字の項目の字 {@code c}（その項目の {@code word-break}・{@code line-break}）の境目が機会か（間に畳まれた空白が無いとき）。 */
    boolean breaksBefore(int c, WordBreak wb, LineBreak lb) {
        return afterWrapSpace || items.commonWhiteSpace(lastItem, textItem).wraps() && InlineFlow.breaksBetween(lastChar, c, wb, lb);
    }
}
