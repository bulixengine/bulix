package io.github.bulixengine.whole_page.incremental_vs_full;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.live_view.loop_and_timers.LogicLoop;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.core.l2_document.dom.node_tree.NodeBuild;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.test_support.page_samples.TestBoxes.Box;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import java.util.ArrayList;
import java.util.List;

/**
 * フレームのオラクル（計画書 BX-150 ③・旧設計書 {@code docs/plan/archive/06_incremental_kernel_design_2026-11-24.md} §3.5・K3）: 増分で作った今の面を、<b>最初から作った独立の面</b>と全体で比べる。
 *
 * <p>今の面の DOM を構造のまま複製し（クラス・style 属性・文字・要素の増減はすべて載る）、記憶・箱の木・表示リストが何も無い新しい
 * {@link StandaloneHost} へ入れて、同じ大きさ・同じ時刻に描き、箱の木（種類・位置・大きさ・子の数。任意でスクロール範囲）を行きがけ順に比べる。
 * 部分木だけを置き直す検証（{@code PlacementVerifier} など）と違い、<b>無効化の漏れ</b>〔レイアウトが走るべきなのに走らなかった〕も、
 * 保持の誤りも、同じ形（今の面と最初から作った面の違い）で見つかる。画面全体を別に作るので、断片の管理の人工物による偽陽性も出ない。</p>
 *
 * <p><b>使える場面</b>: 結果が時間と対話の履歴に依らない場面。新しい面は次を持たない — ホバー／押下／フォーカス・スクロール量・
 * 走っているトランジション／アニメーション（ホバー／押下／フォーカスの節は BX-324 から複製の同じ位置の節へ移す）〔{@code transition: width} は途中の幅をレイアウトに使うので、履歴のある面とは比べられない〕。
 * 呼ぶ側はそれらが結果に効かない場面（または落ち着いた後）で使う。表示項目は比べない（途中の色・半径などが時間で動くため）。
 * 箱の幾何は表示項目の元なので、箱が合えば項目の位置・大きさも合う。{@code display:none} の部分木は観測できないので、種類だけ比べて降りない。</p>
 *
 * <p>BX-324（決定 DC）: 既定の範囲 {@link Scope#FULL} は、幾何とスクロール範囲に加えて、枠線・パディング・余白の幅、切り抜き
 * （{@code clip-path}・{@code overflow} の切り抜きの軸）と<b>算出値</b>（箱の算出スタイルの差分。背景・枠の色と種類・{@code clip} などの
 * 描画だけのプロパティも入る）を比べる。以前は幾何だけを比べ、描画だけの変化の無効化の漏れ（色が古いまま）を見逃した。</p>
 *
 * <p>HTML に書き出して読み直す方式にしない: パーサは {@code table > div} などの不正な入れ子を直し、DOM の API で作った木と別の木になる
 * （実測で、書き出し方式は半数の手で偽陽性になった）。</p>
 */
public final class FrameOracle {
    private FrameOracle() { }

    /** 今の面と最初から作った面の違い。 */
    public record Difference(String where, String live, String fresh) {
        @Override public String toString() { return where + "（今の面 " + live + " ≠ 最初から作った面 " + fresh + "）"; }
    }

    /** 比べる範囲: 位置・大きさ・子の数は常に比べる。{@link #FULL}（既定）はスクロール範囲・辺の幅・切り抜き・算出値も比べる。 */
    public enum Scope { GEOMETRY, GEOMETRY_AND_SCROLL_EXTENTS, FULL }

    /** {@link Scope#FULL} で比べる。 */
    public static Difference firstDifference(StandaloneHost live) {
        return firstDifference(live, Scope.FULL);
    }

    /** {@code live} を最初から作った独立の面と比べ、最初に見つかった違い（無ければ null）を返す。{@code live} は触らない。 */
    public static Difference firstDifference(StandaloneHost live, Scope scope) {
        boolean scroll = scope != Scope.GEOMETRY, full = scope == Scope.FULL;
        try (StandaloneHost fresh = freshCopy(live); var be = new MutationScenario.NoDraw()) {
            fresh.frame(nowOf(live), be, true);
            List<Box> la = new ArrayList<>(), lb = new ArrayList<>();
            List<String> a = boxes(TestBoxes.root(live.ui()), scroll, full, la);
            List<String> b = boxes(TestBoxes.root(fresh.ui()), scroll, full, lb);
            for (int i = 0; i < Math.min(a.size(), b.size()); i++) {
                if (!a.get(i).equals(b.get(i))) return new Difference("箱 " + i, a.get(i), b.get(i));
                if (full) {
                    String d = styleDifference(la.get(i), lb.get(i));
                    if (d != null) return new Difference("箱 " + i + " " + a.get(i) + " の算出値", d, "（最初から作った面の値）");
                }
            }
            if (a.size() != b.size()) return new Difference("箱の数", String.valueOf(a.size()), String.valueOf(b.size()));
            return null;
        }
    }

    /** {@code live} の DOM を構造のまま複製した、記憶の無い新しい面（同じ DPR で組む。{@code srcset} の候補と {@code @media (resolution)}）。 */
    public static StandaloneHost freshCopy(StandaloneHost live) {
        StandaloneHost fresh = new StandaloneHost("", live.width(), live.height(), live.devicePixelRatio(), FontResolver.FALLBACK,
                new LogicLoop(LogicLoop.CALLER));
        fresh.clock(new Clock.Manual());
        if (!(live.root().cloneNode(true) instanceof HtmlDocument copy)) throw new IllegalStateException("root が文書でない");
        adopt(copy, copy);
        Document doc = new Document(copy);
        doc.sheets = live.ui().document().sheets; // 木に無い分（CSSOM で書き替えた・無効にした・Java から採用した CSS）も同じにする
        fresh.ui().installDocument(doc, live.width(), live.height());
        // BX-324: 算出値を比べるので、要素ごとのホバー・押下のビットと、フォーカスの節（:hover ほかの一致を決める対話の状態）を複製の
        // 同じ位置の要素へ移す（ポインタの下の節は文字の置き換えで木から外れても、要素のビットは次のポインタの移動まで残る）
        var from = live.ui().interactionState();
        var to = fresh.ui().interactionState();
        copyPointerBits(live.root(), copy, from, to);
        HtmlNode f = same(from.focusedNode(), live.root(), copy);
        if (f != null) {
            var flags = from.get(from.focusedNode());
            to.setFocusedNode(f, flags != null && flags.isFocusVisible());
        }
        return fresh;
    }

    private static void copyPointerBits(HtmlNode a, HtmlNode b, io.github.bulixengine.core.l2_document.dom.InteractionState from,
            io.github.bulixengine.core.l2_document.dom.InteractionState to) {
        var flags = from.get(a);
        if (flags != null) {
            if (flags.isHovered()) to.setHovered(b, true);
            if (flags.isActive()) to.setActive(b, true);
        }
        int n = Math.min(a.children().size(), b.children().size());
        for (int i = 0; i < n; i++) copyPointerBits(a.children().get(i), b.children().get(i), from, to);
    }

    /** {@code live} の木の節 {@code n} と同じ位置（親からの子の番号の列）にある、複製 {@code copy} の節（無ければ null）。 */
    private static HtmlNode same(HtmlNode n, HtmlNode liveRoot, HtmlNode copy) {
        if (n == null) return null;
        java.util.ArrayDeque<Integer> path = new java.util.ArrayDeque<>();
        HtmlNode x = n;
        while (x != null && x != liveRoot) {
            if (x.parent() == null) return null;
            path.push(x.parent().children().indexOf(x));
            x = x.parent();
        }
        if (x == null) return null;
        HtmlNode y = copy;
        for (int i : path) {
            if (i < 0 || i >= y.children().size()) return null;
            y = y.children().get(i);
        }
        return y;
    }

    private static void adopt(HtmlNode n, HtmlDocument doc) {
        NodeBuild.bindDocument(n, doc);
        for (HtmlNode c : n.children()) adopt(c, doc);
    }

    private static double nowOf(StandaloneHost v) {
        try {
            var f = StandaloneHost.class.getDeclaredField("lastNow");
            f.setAccessible(true);
            return f.getDouble(v);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 箱の木を行きがけ順に 1 行ずつ（種類・位置・大きさ・子の数。任意でスクロール範囲）。 */
    static List<String> boxes(Box root, boolean scrollExtents) {
        return boxes(root, scrollExtents, false, new ArrayList<>());
    }

    /** {@code full} なら辺の幅と切り抜きも行に書き、行と同じ順に箱を {@code visited} へ集める（算出値の比べ用）。 */
    static List<String> boxes(Box root, boolean scrollExtents, boolean full, List<Box> visited) {
        List<String> out = new ArrayList<>();
        walk(root, scrollExtents, full, out, visited);
        return out;
    }

    private static void walk(Box b, boolean scrollExtents, boolean full, List<String> out, List<Box> visited) {
        visited.add(b);
        // display:none の部分木は描かれず、位置・大きさは観測できない（今の面は隠す前の古い値を持ち、最初から作った面は置かない）。種類だけ比べて降りない
        if (b.style() != null && b.style().typed().box.display != null && b.style().typed().box.display.isNone()) {
            out.add((b.node == null ? "(anon)" : b.node.tag) + " display:none");
            return;
        }
        int kids = 0;
        for (Box c : b.paintChildren()) if (!invisibleText(c)) kids++;
        out.add((b.node == null ? "(anon)" : b.node.tag) + "@" + b.x() + "," + b.y() + " " + b.w() + "x" + b.h()
                + (scrollExtents ? " scroll " + b.scrollWidth() + "x" + b.scrollHeight() : "") + " kids " + kids + (full ? edges(b) : ""));
        for (Box c : b.paintChildren()) if (!invisibleText(c)) walk(c, scrollExtents, full, out, visited);
    }

    /** 枠線・パディング・余白の幅と、切り抜き（{@code clip-path} の形・{@code overflow} の切る軸）。 */
    private static String edges(Box b) {
        var clip = b.layer.clip();
        return " border " + b.bT() + "," + b.bR() + "," + b.bB() + "," + b.bL() + " padding " + b.pT() + "," + b.pR() + "," + b.pB() + "," + b.pL()
                + " margin " + b.mT() + "," + b.mR() + "," + b.mB() + "," + b.mL()
                + " clips " + (b.layer.clipsX() ? "x" : "") + (b.layer.clipsY() ? "y" : "")
                + (clip == null ? "" : " clip-path " + clip.kind() + java.util.Arrays.toString(clip.data()) + (clip.evenOdd() ? " evenodd" : ""));
    }

    /** 2 つの箱の算出スタイルの差分（差分が知らせたプロパティの名前と今の面の値。無ければ null）。 */
    private static String styleDifference(Box live, Box fresh) {
        var a = live.style();
        var b = fresh.style();
        if (a == null || b == null) return a == b ? null : "算出値の有無 " + (a != null) + " / " + (b != null);
        List<String> names = new ArrayList<>();
        io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle.diff(a, b, (n, paintOnly, inherited) -> names.add(n));
        if (names.isEmpty()) return a.typed().equals(b.typed()) ? null : "equals だけが違う（差分は空）";
        StringBuilder sb = new StringBuilder();
        for (String n : names.subList(0, Math.min(4, names.size()))) {
            sb.append(n).append(": ").append(a.typed().cssomProperty(n)).append(" ≠ ").append(b.typed().cssomProperty(n)).append("; ");
        }
        return sb.toString().trim();
    }

    /**
     * 畳まれた空白だけの文字の箱（断片なし・幅 0）。何も描かず、スクロール範囲にも入らない。最初から作った面は子が空白だけの
     * ブロックにこの箱を残し、増分で最後のブロックを消した面は残さない（箱の木の作り方の差で、観測できる差ではない）ので数えない。
     */
    private static boolean invisibleText(Box c) {
        return "#text".equals(c.tag) && c.runs().isEmpty() && c.w() == 0 && (c.text() == null || c.text().isBlank());
    }
}
