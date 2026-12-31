package io.github.bulixengine.core.l3_layout.inline_layout;

import io.github.bulixengine.core.l1_base.text.text_types.LineBreak;
import io.github.bulixengine.core.l1_base.text.text_types.WhiteSpace;
import io.github.bulixengine.core.l1_base.text.text_types.WordBreak;
import io.github.bulixengine.core.l3_layout.inline_layout.inline_items.InlineItems;

/**
 * 前に置いた内容と次の項目の境目が折り返しの機会かを決める、行を組む側（{@link InlineLineBuilder}）と測る側（{@link InlineMeasure}）が共有する
 * 状態（BX-345 ⑰。以前は 2 つが同じ欄と規則を写して持っていた）。最後に置いた字（原子は {@link InlineFlow#ATOM_CHAR}・タブ）とその項目、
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
    /** 最後に置いたのが、折り返しを許さない箱の空白・タブか（機会はその箱の {@code white-space} が決めるので、後ろでは割れない。CSS Text 3 §5.1）。 */
    private boolean afterFixedSpace;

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
        afterWrapSpace = c == ' ' && ws.wraps();
        afterFixedSpace = c == ' ' && !ws.wraps();
    }

    /** 畳まれる空白（折り返せるなら {@code wraps}）か、機会を作る {@code <wbr>} を置いた。 */
    void placedSpace(boolean wraps) {
        afterWrapSpace = wraps;
        afterFixedSpace = !wraps;
    }

    /** 今の文字の項目のタブを置いた。 */
    void placedTab(WhiteSpace ws) {
        lastChar = '\t';
        lastItem = textItem;
        placedSpace(ws.wraps());
    }

    /** 原子の項目 {@code item} を置いた。 */
    void placedAtom(int item) {
        lastChar = InlineFlow.ATOM_CHAR;
        lastItem = item;
        afterWrapSpace = afterFixedSpace = false;
    }

    /** 行の頭（新しい行・強制の改行の後ろ）: 前の内容が無い。 */
    void reset() {
        lastChar = -1;
        lastItem = -1;
        afterWrapSpace = afterFixedSpace = false;
    }

    /** 前の内容と、今の文字の項目の字 {@code c}（その項目の {@code word-break}・{@code line-break}）の境目が機会か（間に畳まれた空白が無いとき）。 */
    boolean breaksBefore(int c, WordBreak wb, LineBreak lb) {
        return afterWrapSpace || !afterFixedSpace && items.commonWhiteSpace(lastItem, textItem).wraps() && InlineFlow.breaksBetween(lastChar, c, wb, lb);
    }
}
