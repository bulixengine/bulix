package io.github.bulixengine.common.input;

import io.github.bulixengine.common.view.PanelSpace;
import io.github.bulixengine.common.view.EngineView;
import io.github.bulixengine.core.dom.node.EditableDom;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.HtmlRange;
import io.github.bulixengine.core.dom.node.HtmlSelection;
import io.github.bulixengine.core.dom.node.NodeType;
import io.github.bulixengine.core.paint.OverlayOps;
import io.github.bulixengine.core.paint.scene.DrawOps;
import io.github.bulixengine.core.paint.scene.SceneLocation;
import io.github.bulixengine.core.paint.scene.SceneQuery;
import io.github.bulixengine.core.text.font.OutlineFontFace;
import io.github.bulixengine.core.text.model.FontResolver;
import io.github.bulixengine.core.text.model.FontStyle;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * {@code contenteditable} の編集の根の中のキャレット位置・点から DOM への当たり・上下移動・行頭／行末・重ね描き（M6f-3E）。
 *
 * <p>レイアウト済みの {@link SceneLocation} と {@link DrawOps} の行の断片だけを読む。文字の書体と寸法は
 * {@link TextFieldOverlay} と同じ {@link FontResolver} で測る。</p>
 */
final class DomCaretGeometry {
    private static final int SELECTION_COLOR = 0x663B82F6;
    private static final int IME_BG = 0x333B82F6;
    private static final int IME_UL = 0xFF3B82F6;

    private DomCaretGeometry() {}

    /** 描かれた文字の断片 1 つ（文書の座標。{@code rawStart..rawEnd} は {@code node.text} の UTF-16 の範囲）。 */
    record RunBox(HtmlNode node, String visualText, int[] charToRaw, float x, float y, float w, float h,
                  OutlineFontFace face, FontStyle style, int fgColor) {
        int rawOffsetAt(double px) {
            float[] pos = face.positions(visualText, style);
            int idx = OutlineFontFace.nearestBoundary(visualText, pos, px - x);
            return charToRaw[Math.max(0, Math.min(idx, charToRaw.length - 1))];
        }

        float xForRaw(int rawOffset) {
            float[] pos = face.positions(visualText, style);
            int lastRaw = charToRaw[charToRaw.length - 1];
            if (rawOffset <= charToRaw[0]) return x + pos[0];
            if (rawOffset >= lastRaw) return x + pos[pos.length - 1];
            for (int i = 0; i < charToRaw.length - 1; i++) {
                if (rawOffset >= charToRaw[i] && rawOffset <= charToRaw[i + 1]) {
                    return x + pos[rawOffset == charToRaw[i + 1] ? i + 1 : i];
                }
            }
            return x + pos[pos.length - 1];
        }

        boolean coversRaw(int rawOffset) {
            return rawOffset >= charToRaw[0] && rawOffset <= charToRaw[charToRaw.length - 1];
        }

        float midY() {
            return y + h * 0.5f;
        }
    }

    /** 編集の根の中の全ての文字の断片を集める（文書順）。 */
    private static List<RunBox> collectRuns(EngineView view, HtmlNode host) {
        SceneLocation hostLoc = view.locate(host);
        if (hostLoc == null) return List.of();
        List<RunBox> out = new ArrayList<>();
        Map<HtmlNode, Integer> cursors = new HashMap<>();
        collectLayer(host, hostLoc, view, out, cursors);
        return out;
    }

    private static void collectLayer(HtmlNode host, SceneLocation loc, EngineView view,
                                     List<RunBox> out, Map<HtmlNode, Integer> cursors) {
        HtmlNode node = loc.layer().node;
        if (node != null && node != host && node.nodeType == NodeType.ELEMENT && !EditableDom.isContentEditable(node)) {
            return;
        }
        if (loc.layer().displayNone()) return;
        if (loc.layer().isText() && node != null && node.nodeType == NodeType.TEXT && EditableDom.isContentEditable(node)) {
            DrawOps ops = loc.layer().ops();
            OutlineFontFace face = TextFieldOverlay.face(view.host().fontResolver(), loc);
            if (face != null && ops.runCount() > 0) {
                FontStyle st = TextFieldOverlay.style(loc);
                int fg = loc.style() != null ? loc.style().typed().inheritedPaint.color : 0xFF000000;
                float baseX = loc.layer().runsFromSelf() ? loc.x() : loc.originX();
                float baseY = loc.layer().runsFromSelf() ? loc.y() : loc.originY();
                String raw = ((io.github.bulixengine.core.dom.node.HtmlText) node).getData();
                int cursor = cursors.getOrDefault(node, 0);
                for (int i = 0; i < ops.runCount(); i++) {
                    if (!ops.runIsText(i)) continue;
                    String text = ops.runText(i);
                    if (text == null || text.isEmpty()) continue;
                    int[] map = mapRunToRaw(raw, text, cursor);
                    cursor = map[map.length - 1];
                    out.add(new RunBox(node, text, map, baseX + ops.runX(i), baseY + ops.runY(i),
                            ops.runW(i), Math.max(1f, ops.runH(i)), face, st, fg));
                }
                cursors.put(node, cursor);
            }
        }
        for (SceneLocation child : SceneQuery.children(loc, view.propertyTrees())) {
            collectLayer(host, child, view, out, cursors);
        }
    }

    /** 描かれた文字列 {@code runText} の各文字位置を {@code raw} の UTF-16 の位置へ対応づける。 */
    private static int[] mapRunToRaw(String raw, String runText, int from) {
        int n = runText.length();
        int[] map = new int[n + 1];
        int ri = Math.max(0, Math.min(from, raw.length()));
        // 先頭の畳まれた空白を飛ばす
        if (n > 0 && runText.charAt(0) != ' ') {
            while (ri < raw.length() && isCollapsibleWs(raw.charAt(ri))) ri++;
        }
        int exact = raw.indexOf(runText, ri);
        if (exact >= 0) {
            for (int i = 0; i <= n; i++) map[i] = exact + i;
            return map;
        }
        for (int i = 0; i < n; i++) {
            char c = runText.charAt(i);
            if (c == ' ') {
                while (ri < raw.length() && !isCollapsibleWs(raw.charAt(ri))) ri++;
                map[i] = ri;
                while (ri < raw.length() && isCollapsibleWs(raw.charAt(ri))) ri++;
            } else {
                while (ri < raw.length() && raw.charAt(ri) != c) ri++;
                map[i] = Math.min(ri, raw.length());
                if (ri < raw.length()) ri++;
            }
        }
        map[n] = Math.min(ri, raw.length());
        return map;
    }

    private static boolean isCollapsibleWs(char c) {
        return c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\f';
    }

    /** 画面の点（CSS px）から最も近い編集できる DOM の境界点を返す。 */
    @Nullable
    static DomSelectionNav.DomPoint pointToDom(EngineView view, HtmlNode host, double px, double py) {
        SceneLocation hostLoc = view.locate(host);
        if (hostLoc == null) return null;
        double[] at = PanelSpace.toLayout(view, host, px, py);
        if (at == null) return null;
        LineBox best = nearest(collectLines(view, host), at[0], at[1]);
        return best == null ? DomSelectionNav.initialPoint(host) : best.pointAt(at[0]);
    }

    /** 行の中のキャレットを置ける箱 1 つ: 文字の断片か、空の行の置き場（{@code run} が null。M6f-11）。 */
    private record LineBox(@Nullable RunBox run, @Nullable DomSelectionNav.DomPoint empty, float x, float y, float w, float h) {
        DomSelectionNav.DomPoint pointAt(double px) {
            return run != null ? new DomSelectionNav.DomPoint(run.node(), run.rawOffsetAt(px)) : empty;
        }

        float midY() {
            return y + h * 0.5f;
        }
    }

    /** 文字の断片と空の行（上下の移動とクリックは、文字の無い行にも止まる）。 */
    private static List<LineBox> collectLines(EngineView view, HtmlNode host) {
        List<RunBox> runs = collectRuns(view, host);
        List<LineBox> out = new ArrayList<>();
        for (RunBox r : runs) out.add(new LineBox(r, null, r.x(), r.y(), r.w(), r.h()));
        EditText flat = EditText.of(host);
        for (int line : flat.emptyLines()) {
            float[] c = emptyLineCaret(view, host, flat, line, runs);
            if (c != null) out.add(new LineBox(null, flat.caretAt(line), c[0], c[1], 0f, c[3]));
        }
        return out;
    }

    /** 行（縦方向）が最も近い箱を選び、その行の中で横方向が最も近い箱を返す。 */
    @Nullable
    private static LineBox nearest(List<LineBox> lines, double px, double py) {
        LineBox best = null;
        double bestScore = Double.POSITIVE_INFINITY;
        for (LineBox r : lines) {
            double dy = py < r.y() ? r.y() - py : py > r.y() + r.h() ? py - (r.y() + r.h()) : 0.0;
            double dx = px < r.x() ? r.x() - px : px > r.x() + r.w() ? px - (r.x() + r.w()) : 0.0;
            double score = dy * 1000.0 + dx;
            if (score < bestScore) {
                bestScore = score;
                best = r;
            }
        }
        return best;
    }

    /** 境界点 {@code (node, offset)} のキャレットの矩形 {@code {x, y, w, h}}（文書の座標）。無ければ null。 */
    @Nullable
    static float[] caretRect(EngineView view, HtmlNode host, @Nullable HtmlNode node, int offset) {
        SceneLocation hostLoc = view.locate(host);
        if (hostLoc == null) return null;
        List<RunBox> runs = collectRuns(view, host);
        if (node != null) {
            EditText flat = EditText.of(host);
            int at = flat.offsetOf(new DomSelectionNav.DomPoint(node, offset));
            float[] empty = flat.isEmptyLine(at) ? emptyLineCaret(view, host, flat, at, runs) : null;
            if (empty != null) return empty;
            DomSelectionNav.DomPoint shown = flat.caretAt(at);
            if (node.nodeType == NodeType.ELEMENT && shown.node().nodeType == NodeType.TEXT) { // 要素の境目は、同じ位置の文字で測る
                node = shown.node();
                offset = shown.offset();
            }
        }
        if (node != null && node.nodeType == NodeType.TEXT) {
            RunBox match = null;
            for (RunBox r : runs) {
                if (r.node() == node) {
                    if (r.coversRaw(offset)) return caretOnRun(r, offset);
                    match = r;
                }
            }
            if (match != null) {
                return offset < match.charToRaw()[0] ? caretOnRun(match, match.charToRaw()[0])
                        : caretOnRun(match, match.charToRaw()[match.charToRaw().length - 1]);
            }
        }
        // 要素境界（空の div や <br> の後ろ）
        if (node != null && node.nodeType == NodeType.ELEMENT) {
            float[] elemCaret = elementBoundaryCaret(view, host, node, offset, runs);
            if (elemCaret != null) return elemCaret;
        }
        OutlineFontFace face = TextFieldOverlay.face(view.host().fontResolver(), hostLoc);
        FontStyle st = TextFieldOverlay.style(hostLoc);
        float h = face != null ? Math.max(1f, face.ascent(st) + face.descent(st)) : Math.max(1f, st.fontSizePx() * 1.2f);
        float cx = hostLoc.x() + hostLoc.bL() + hostLoc.pL();
        float cy = hostLoc.y() + hostLoc.bT() + hostLoc.pT();
        return new float[]{cx, cy, 1f, h};
    }

    /**
     * 文字の無い行（平文の位置 {@code at}）のキャレットの矩形。{@code <br>} と空の行は描く物も自分の箱も持たないので、同じブロックの前の文字の行
     * から（無ければ、前のブロックの下端かブロックの中身の上端から）行の高さで数える。
     */
    @Nullable
    private static float[] emptyLineCaret(EngineView view, HtmlNode host, EditText flat, int at, List<RunBox> runs) {
        DomSelectionNav.DomPoint pt = flat.caretAt(at);
        HtmlNode block = DomSelectionNav.nearestBlock(host, pt.node());
        SceneLocation loc = view.locate(block);
        if (loc == null || loc.layer().displayNone()) return null;
        FontStyle st = TextFieldOverlay.style(loc);
        OutlineFontFace face = TextFieldOverlay.face(view.host().fontResolver(), loc);
        float h = Math.max(1f, face != null ? face.ascent(st) + face.descent(st) : st.fontSizePx() * 1.2f);
        float lineH = loc.lineHeightPx() > 0 ? loc.lineHeightPx() : h;
        float x = loc.x() + loc.bL() + loc.pL();
        int from = flat.runStart(at);
        RunBox before = null;
        int end = from;
        for (RunBox r : runs) {
            int e = flat.offsetOf(new DomSelectionNav.DomPoint(r.node(), r.charToRaw()[r.charToRaw().length - 1]));
            if (e < from || e >= at) continue;
            before = r;
            end = e;
        }
        int lines = (int) flat.text().substring(end, at).chars().filter(ch -> ch == '\n').count();
        if (before != null) return new float[]{x, before.y() + lines * lineH, 1f, h};
        float top = loc.y() + loc.bT() + loc.pT();
        List<HtmlNode> siblings = block.children();
        HtmlNode child = pt.node();
        while (child != block && child.parent() != block) child = child.parent();
        int index = child == block ? pt.offset() : siblings.indexOf(child);
        for (int i = 0; i < index && i < siblings.size(); i++) {
            SceneLocation above = DomSelectionNav.isBlock(siblings.get(i)) ? view.locate(siblings.get(i)) : null;
            if (above != null) top = above.y() + above.h();
        }
        return new float[]{x, top + lines * lineH + (lineH - h) * 0.5f, 1f, h};
    }

    @Nullable
    private static float[] elementBoundaryCaret(EngineView view, HtmlNode host, HtmlNode container, int offset, List<RunBox> runs) {
        // 子の手前・後ろのテキストか要素を探す
        if (offset < container.children().size()) {
            HtmlNode child = container.children().get(offset);
            if (child.nodeType == NodeType.TEXT) {
                for (RunBox r : runs) if (r.node() == child) return caretOnRun(r, 0);
            }
            SceneLocation cloc = view.locate(child);
            if (cloc != null && !cloc.layer().displayNone()) {
                FontStyle st = TextFieldOverlay.style(cloc);
                OutlineFontFace face = TextFieldOverlay.face(view.host().fontResolver(), cloc);
                float h = face != null ? Math.max(1f, face.ascent(st) + face.descent(st)) : Math.max(1f, cloc.h() > 0 ? cloc.h() : st.fontSizePx() * 1.2f);
                return new float[]{cloc.x() + cloc.bL() + cloc.pL(), cloc.y() + cloc.bT() + cloc.pT(), 1f, h};
            }
        }
        if (offset > 0 && offset - 1 < container.children().size()) {
            HtmlNode prev = container.children().get(offset - 1);
            if (DomSelectionNav.isBr(prev)) {
                SceneLocation ploc = view.locate(prev);
                SceneLocation parentLoc = view.locate(container);
                if (ploc != null && parentLoc != null) {
                    FontStyle st = TextFieldOverlay.style(parentLoc);
                    OutlineFontFace face = TextFieldOverlay.face(view.host().fontResolver(), parentLoc);
                    float lineH = parentLoc.lineHeightPx() > 0 ? parentLoc.lineHeightPx() : st.fontSizePx() * 1.2f;
                    float h = face != null ? Math.max(1f, face.ascent(st) + face.descent(st)) : lineH;
                    float x = parentLoc.x() + parentLoc.bL() + parentLoc.pL();
                    float y = ploc.y() + lineH;
                    return new float[]{x, y, 1f, h};
                }
            }
            if (prev.nodeType == NodeType.TEXT) {
                RunBox last = null;
                for (RunBox r : runs) if (r.node() == prev) last = r;
                if (last != null) return caretOnRun(last, last.charToRaw()[last.charToRaw().length - 1]);
            }
        }
        SceneLocation cloc = view.locate(container);
        if (cloc != null && !cloc.layer().displayNone()) {
            FontStyle st = TextFieldOverlay.style(cloc);
            OutlineFontFace face = TextFieldOverlay.face(view.host().fontResolver(), cloc);
            float h = face != null ? Math.max(1f, face.ascent(st) + face.descent(st)) : Math.max(1f, st.fontSizePx() * 1.2f);
            return new float[]{cloc.x() + cloc.bL() + cloc.pL(), cloc.y() + cloc.bT() + cloc.pT(), 1f, h};
        }
        return null;
    }

    private static float[] caretOnRun(RunBox r, int rawOffset) {
        float glyphH = r.face().ascent(r.style()) + r.face().descent(r.style());
        float h = Math.max(1f, glyphH > 0 ? glyphH : r.h());
        return new float[]{r.xForRaw(rawOffset), r.y(), 1f, h};
    }

    /** 視覚的な行の上下移動（{@code ArrowUp} / {@code ArrowDown}）。 */
    static DomSelectionNav.DomPoint verticalMove(EngineView view, HtmlNode host, DomSelectionNav.DomPoint from, float desiredX, int dir) {
        List<LineBox> lines = collectLines(view, host);
        float[] cur = caretRect(view, host, from.node(), from.offset());
        if (cur == null || lines.isEmpty()) return from;
        float targetX = Float.isNaN(desiredX) ? cur[0] : desiredX;

        List<LineBox> candidateLine = new ArrayList<>();
        float bestBandY = Float.NaN;
        for (LineBox r : lines) {
            float ry = r.midY();
            if (dir < 0 && ry >= cur[1] - 1f) continue;
            if (dir > 0 && ry <= cur[1] + cur[3] + 1f) continue;
            if (Float.isNaN(bestBandY) || (dir < 0 ? ry > bestBandY : ry < bestBandY)) {
                bestBandY = ry;
                candidateLine.clear();
                candidateLine.add(r);
            } else if (Math.abs(ry - bestBandY) <= Math.max(r.h() * 0.6f, 4f)) {
                candidateLine.add(r);
            }
        }
        if (candidateLine.isEmpty()) {
            return EditText.of(host).edge(dir > 0);
        }
        LineBox best = nearest(candidateLine, targetX, bestBandY);
        return best == null ? from : best.pointAt(targetX);
    }

    /** 視覚的な行頭／行末（{@code Home} / {@code End}）。 */
    static DomSelectionNav.DomPoint visualLineEdge(EngineView view, HtmlNode host, DomSelectionNav.DomPoint from, boolean toEnd) {
        List<RunBox> runs = collectRuns(view, host);
        float[] cur = caretRect(view, host, from.node(), from.offset());
        if (cur == null || runs.isEmpty()) return from;
        float curMidY = cur[1] + cur[3] * 0.5f;
        RunBox edge = null;
        for (RunBox r : runs) {
            if (Math.abs(r.midY() - curMidY) > Math.max(r.h() * 0.6f, 4f)) continue;
            if (edge == null || (toEnd ? r.x() + r.w() > edge.x() + edge.w() : r.x() < edge.x())) {
                edge = r;
            }
        }
        if (edge == null) return from;
        int raw = toEnd ? edge.charToRaw()[edge.charToRaw().length - 1] : edge.charToRaw()[0];
        return new DomSelectionNav.DomPoint(edge.node(), raw);
    }

    /**
     * 選択範囲の矩形・IME 未確定文字列の下線と背景・キャレットを {@code out} へ足す。
     * IME の未確定文字列そのものは DOM テキスト節にあるのでここでは描かず、下線と薄い背景だけを重ねる。
     */
    static void buildOverlay(OverlayOps out, EngineView view, HtmlNode host, @Nullable HtmlSelection sel,
                             @Nullable HtmlNode compNode, int compStart, int compEnd, boolean showCaret) {
        if (sel == null || sel.getRangeCount() == 0) return;
        String key = host.key();
        List<RunBox> runs = collectRuns(view, host);
        if (!sel.isCollapsed()) {
            HtmlRange range = (HtmlRange) sel.getRangeAt(0);
            int idx = 0;
            for (RunBox r : runs) {
                float[] span = overlapX(r, (HtmlNode) range.getStartContainer(), range.getStartOffset(),
                        (HtmlNode) range.getEndContainer(), range.getEndOffset());
                if (span != null && span[1] > span[0]) {
                    rect(out, key, "_sel" + idx++, span[0], r.y(), span[1] - span[0], r.h(), SELECTION_COLOR);
                }
            }
        }
        if (compNode != null && compEnd > compStart) {
            int idx = 0;
            for (RunBox r : runs) {
                if (r.node() != compNode) continue;
                int lo = Math.max(compStart, r.charToRaw()[0]);
                int hi = Math.min(compEnd, r.charToRaw()[r.charToRaw().length - 1]);
                if (hi <= lo) continue;
                float x0 = r.xForRaw(lo), x1 = r.xForRaw(hi);
                if (x1 > x0) {
                    rect(out, key, "_ime_bg" + idx, x0, r.y(), x1 - x0, r.h(), IME_BG);
                    rect(out, key, "_ime_ul" + idx, x0, r.y() + r.h() - 1f, x1 - x0, 2f, IME_UL);
                    idx++;
                }
            }
        }
        if (showCaret) {
            DomSelectionNav.DomPoint focus = DomSelectionNav.focusPoint(sel);
            float[] c = caretRect(view, host, focus.node(), focus.offset());
            if (c != null) {
                int fg = hostCaretColor(view, host);
                rect(out, key, "_caret", c[0], c[1], 1f, c[3], fg);
            }
        }
    }

    private static int hostCaretColor(EngineView view, HtmlNode host) {
        SceneLocation loc = view.locate(host);
        int fg = loc != null && loc.style() != null ? loc.style().typed().inheritedPaint.color : 0xFF000000;
        return (fg >>> 24) == 0 ? 0xFF000000 : (fg | 0xFF000000);
    }

    @Nullable
    private static float[] overlapX(RunBox r, HtmlNode startNode, int startOff, HtmlNode endNode, int endOff) {
        int raw0 = r.charToRaw()[0];
        int raw1 = r.charToRaw()[r.charToRaw().length - 1];
        DomSelectionNav.DomPoint runStart = new DomSelectionNav.DomPoint(r.node(), raw0);
        DomSelectionNav.DomPoint runEnd = new DomSelectionNav.DomPoint(r.node(), raw1);
        DomSelectionNav.DomPoint selStart = new DomSelectionNav.DomPoint(startNode, startOff);
        DomSelectionNav.DomPoint selEnd = new DomSelectionNav.DomPoint(endNode, endOff);
        if (DomSelectionNav.compare(runEnd, selStart) <= 0 || DomSelectionNav.compare(runStart, selEnd) >= 0) return null;
        int lo = r.node() == startNode ? Math.max(raw0, startOff) : raw0;
        int hi = r.node() == endNode ? Math.min(raw1, endOff) : raw1;
        if (hi <= lo) return null;
        return new float[]{r.xForRaw(lo), r.xForRaw(hi)};
    }

    private static void rect(OverlayOps out, String key, String part, float x, float y, float w, float h, int argb) {
        int left = Math.round(x), top = Math.round(y);
        out.rect(key + part, left, top, Math.max(1, Math.round(x + w) - left), Math.max(1, Math.round(y + h) - top), argb);
    }
}
