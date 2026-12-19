package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.text.model.WhiteSpace;

/**
 * 文字の項目の最後の語が、後ろの項目へ折り返しの機会なしに続く分の幅（M8-16）。行を組む側は項目ごとに語を置くので、
 * {@code サンプル文<span>ぁ</span>} の「文」と「ぁ」の間で割れないとき（{@code line-break: strict} の小書きの仮名・{@code abc<b>def</b>}）、
 * 前の項目の「文」を置いてから「ぁ」が入らないと分かっても「文」を次の行へ戻せず、「ぁ」が行からはみ出した。続く分の幅を最後の語の幅に足して
 * 入るかを決めれば（閉じる箱の終了端 {@code trail} と同じ）、割れない並びは要素の境目をまたいでも一緒に次の行へ移る（CSS Text 3 §5.1）。
 *
 * <p>続く分は、後ろの文字の項目の最初の折り返しの機会までの幅と、間で開く・閉じる箱の開始端・終了端（margin・border・padding。
 * 項目の直後に続けて閉じる箱の終了端は {@code trail} が数える）の和（流れの外の箱は飛ばす）。原子・{@code <br>}・{@code <wbr>}・区間の境目・空白の前後・保った改行とタブ・折り返しの機会のある境目で止まる。境目が割れるかは
 * 行を組む側と同じく共通の祖先の {@code white-space}（{@link InlineItems#commonWhiteSpace}）と後ろの項目の {@code word-break}・{@code line-break}
 * で決める（{@link InlineFlow#breaksBetween}）。</p>
 */
final class LineContinuation {
    private LineContinuation() { }

    /**
     * 項目 {@code i}（文字）の後ろに続く分の幅。{@code to} は区間の終わり、{@code container}・{@code firstLine} は 1 行目の書式
     * （{@link FirstLine#of}。無ければ null）、{@code availW} は箱の端の % の基準。
     */
    static float width(InlineItems items, int i, int to, Style container, Style firstLine, float availW, InlineBidi bidi, LayoutSession s) {
        String t = items.box(i).text;
        if (t.isEmpty() || space(t.charAt(t.length() - 1)) || !items.whiteSpace(i).wraps()) return 0;
        int last = t.codePointBefore(t.length()), lastItem = i;
        float w = 0, hang = 0; // hang: 続く分の末の、行末にぶら下がる空白の幅（入るかの判定に数えない。行を組む側の語と同じ）
        int counted = i + items.closingAfter(i); // ここまでの閉じる箱の終了端は trail が数える
        for (int j = i + 1; j < to; j++) {
            byte k = items.kind(j);
            if (k == InlineItems.OOF || k == InlineItems.CLOSE && j <= counted) continue;
            if (k == InlineItems.OPEN || k == InlineItems.CLOSE) {
                BoxGeometry g = new BoxGeometry(items.box(j).style, availW, s);
                w += k == InlineItems.OPEN ? g.mL + g.bL + g.pL : g.pR + g.bR + g.mR;
                continue;
            }
            if (k != InlineItems.TEXT) return w - hang;
            BoxNode box = items.box(j);
            String u = box.text;
            if (u.isEmpty()) continue;
            Style st = firstLine != null ? FirstLine.of(box.style, container, firstLine) : box.style;
            WhiteSpace ws = items.whiteSpace(j);
            if (space(u.charAt(0))) return w - hang;
            if (items.commonWhiteSpace(lastItem, j).wraps() && InlineFlow.breaksBetween(last, u.codePointAt(0), st.facts.wordBreak, st.facts.lineBreak)) {
                return w - hang;
            }
            int end = ws.wraps() ? InlineFlow.nextBreak(u, 0, u.length(), st.facts.wordBreak, st.facts.lineBreak) : u.length();
            int stop = firstStop(u, end); // 保った改行（強制の改行）とタブで止まる
            boolean stops = stop < end;
            end = stop;
            int core = end;
            while (core > 0 && space(u.charAt(core - 1))) core--;
            hang = 0;
            if (core > 0) {
                TextRun.Metrics m = TextRun.Metrics.of(box, st, bidi, bidi == null ? -1 : bidi.offset(j), s);
                float ww = m.advance(0, core);
                w += ww;
                hang = ws.breaksSpaces() ? 0 : trailingHang(m, u, core, ww);
            }
            if (stops || core < u.length()) return w - hang; // 項目の中に機会（空白か割れる所・改行・タブ）がある
            last = u.codePointBefore(u.length());
            lastItem = j;
        }
        return w - hang;
    }

    /**
     * {@code [0, core)}（幅 {@code ww}）の末の、行末にぶら下がる空白の幅: 空白と、改行しない空白を除く他の空白区切り（U+3000 ほか。
     * CSS Text 3 §4.1.3 の段階 II。{@code pre-wrap} でも段階 II でぶら下がる）。
     */
    private static float trailingHang(TextRun.Metrics m, String u, int core, float ww) {
        int k = core;
        while (k > 0 && hangs(u.charAt(k - 1))) k--;
        return k == core ? 0 : k == 0 ? ww : ww - m.advance(0, k);
    }

    private static boolean hangs(char c) {
        return c == ' ' || c != '\u00A0' && c != '\u2007' && c != '\u202F' && Character.getType(c) == Character.SPACE_SEPARATOR;
    }

    private static int firstStop(String u, int end) {
        for (int k = 0; k < end; k++) {
            char c = u.charAt(k);
            if (c == '\n' || c == '\t' || c == '\r') return k;
        }
        return end;
    }

    private static boolean space(char c) {
        return c == ' ' || c == '\n' || c == '\t' || c == '\r';
    }
}
