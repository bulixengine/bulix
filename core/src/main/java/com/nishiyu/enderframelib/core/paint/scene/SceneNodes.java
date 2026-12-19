package com.nishiyu.enderframelib.core.paint.scene;

import com.nishiyu.enderframelib.core.dom.element.ElementRole;
import com.nishiyu.enderframelib.core.dom.element.StandardElements;
import com.nishiyu.enderframelib.core.dom.element.ElementDefinition;
import com.nishiyu.enderframelib.core.box.BoxKind;
import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.box.Display;
import com.nishiyu.enderframelib.core.css.ComputedStyle;
import com.nishiyu.enderframelib.core.css.WritingModes;
import com.nishiyu.enderframelib.core.css.model.Position;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.layout.fragment.FlowChunk;
import com.nishiyu.enderframelib.core.layout.fragment.LayoutFragment;
import com.nishiyu.enderframelib.core.layout.fragment.PlacedFragment;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * シーンを組む静的な道具（M3d-1 で {@link SceneEmitter} から分けた）: 箱の層が持つ節（生成した箱の仮想の節）、流れの外の層を子の並びへ
 * 差し込む位置を決める文書の順、前回のチャンクの表と流れの形の判定。
 */
final class SceneNodes {
    private SceneNodes() { }

    /** 箱 {@code b} の層の DOM の節（生成した箱〔表の匿名の箱・疑似要素・マーカー・その中の文字〕は null。持ち主は {@code b.node}）。 */
    static HtmlNode nodeOf(BoxNode b) {
        return b.generated() ? null : b.node;
    }

    /** 生成した箱 {@code b} の層の鍵（持ち主の鍵と種類。表の匿名の箱は {@link #anonymousKey}）。 */
    static String keyOf(BoxNode b) {
        if (b.anonymousTableBox()) return anonymousKey(b);
        return b.key() + "_" + b.pseudo.keyName + (b.kind == BoxKind.TEXT ? "_txt" : "");
    }

    /** 層の要素の定義（箱が作るときに引いた {@code BoxNode#def}。箱の無い層は性質を持たない定義）。 */
    static ElementDefinition defOf(BoxNode b) {
        return b != null ? b.def : StandardElements.GENERIC;
    }

    /** 箱 {@code b}（節 {@code node}。生成した箱は null）の表示型。生成した箱は文字ならインライン、値が無ければ表の匿名の箱はブロック・ほかはインライン。 */
    static Display displayOf(BoxNode b, HtmlNode node, ComputedStyle style) {
        if (node != null) return Display.of(node, style);
        if (b.kind == BoxKind.TEXT) return Display.INLINE;
        Display parsed = Display.from(style.typed().box.display);
        return parsed != null ? parsed : b.anonymousTableBox() ? Display.BLOCK : Display.INLINE;
    }

    /**
     * 表の匿名の箱の ID（M3b-5b）: 持ち主の節・箱の種類・包んだ最初の子（匿名の箱なら、その中の最初の子をたどる）から決まる箱の値。
     * 持ち主の下の匿名の箱は互いに重ならない子の並びを包み、入れ子（匿名の表の中の匿名の行）は種類で分かれるので、1 つの文書の中で重ならない。
     * 前の兄弟の匿名の箱の有無に依らないので、使い回した層の ID は組み直した層の ID と同じ（以前は走査の順の通し番号で、番号が同じときだけ使い回した）。
     */
    static String anonymousKey(BoxNode b) {
        BoxNode first = b;
        while (first.anonymousTableBox() && first.children.size() > 0) first = first.children.get(0);
        String child = first.anonymousTableBox() ? "" : first.generated()
                ? first.key() + "_" + first.pseudo.keyName : first.key();
        return b.key() + "_anon_" + b.kind.keyName + "_" + child;
    }

    /** 前回の層 {@code l} の子のチャンクを、使い回しの鍵 {@link SceneChunk#source} で引く口（鍵のあるチャンクが無ければ null）。 */
    static ChunkIndex chunkIndex(SceneLayer l) {
        if (l == null || l.children.chunks.length == 0) return null;
        for (SceneChunk c : l.children.chunks) if (c.source != null) return new ChunkIndex(l.children.chunks);
        return null;
    }

    /**
     * 前回のチャンクを鍵（{@code FlowChunk ==}）で引く口。今の流れのチャンクを前から順に 1 度ずつ引く前提で、前回の並びを数個先まで読んで当て
     * （差し込み・取り除き・置き換えはそれで追える）、続けて外れて並びを追えなくなったときだけ表を作る（M8-22。小さな flex・表の層を組み直す
     * たびに表を作らない。外れは組み直すだけで、正しさは鍵の {@code ==} が持つ）。
     */
    static final class ChunkIndex {
        private static final int LOOKAHEAD = 4;
        private final SceneChunk[] chunks;
        private Map<FlowChunk, SceneChunk> table;
        private int next, misses;

        ChunkIndex(SceneChunk[] chunks) {
            this.chunks = chunks;
        }

        /** 今の流れのチャンクを始めから引き直す（作った表はそのまま使う）。 */
        void restart() {
            next = 0;
            misses = 0;
        }

        SceneChunk get(FlowChunk fc) {
            if (table != null) return table.get(fc);
            for (int i = next, end = Math.min(chunks.length, next + LOOKAHEAD + 1); i < end; i++) {
                if (chunks[i].source == fc) {
                    next = i + 1;
                    misses = 0;
                    return chunks[i];
                }
            }
            if (++misses > LOOKAHEAD) {
                table = new IdentityHashMap<>();
                for (SceneChunk c : chunks) if (c.source != null) table.put(c.source, c);
                return table.get(fc);
            }
            return null;
        }
    }

    /** 断片 {@code f} の子が全て箱の、ブロックだけの流れか（チャンクで組む。インラインの中のブロック・匿名の行の塊が無い）。 */
    static boolean isPureFlow(BoxNode b, LayoutFragment f) {
        if (f.flow == null) return true;
        if (b.flow.hasBlockInInline()) return false;
        for (FlowChunk fc : f.flow.chunks) {
            for (LayoutFragment cf : fc.frags) {
                if (cf.box == null) return false;
            }
        }
        return true;
    }

    /** {@code owner} の流れの外に置いた {@code p} が fieldset の描画される {@code <legend>} か（レイアウトが流れの外に置く。親の値）。 */
    static boolean renderedLegend(BoxNode owner, PlacedFragment p) {
        BoxNode cb = p.frag().box;
        return cb != null && cb.style.box.position != Position.ABSOLUTE && cb.style.box.position != Position.FIXED
                && owner.def.role() == ElementRole.FIELDSET && cb.def.role() == ElementRole.LEGEND;
    }

    /**
     * 箱 {@code b}（レイアウトの箱）と同じ箱の最新の箱 {@code lb} の流れの子（{@code display: contents} を開いた並び）の文書の順の通し番号
     * （レイアウトの箱と最新の箱の両方を鍵にする。流れの外の層を差し込む {@link OofOrder} の表。M8-8 ②: 以前は節の
     * {@code compareDocumentPosition} で DOM の順を引いた）。
     */
    /**
     * 外側のマーカーの層の番号: 子の並びの先頭（項目の中身のどれより前に描く。マーカーは最初の行の頭のインラインの中身。CSS 2.1 付録 E。
     * M8-16 ⑯。以前は生成した箱として番号を持たず末尾に置き、中身の inline-block の上に描いた。WPT css-lists の list-marker-paint-order）。
     * 流れの子の番号はこの次から振る。
     */
    static final int FRONT = 0;

    static Map<Object, Integer> flowOrder(BoxNode b, BoxNode lb) {
        Map<Object, Integer> out = new IdentityHashMap<>();
        flowOrder(b, lb, out, new int[]{FRONT + 1}); // FRONT は外側のマーカーの番号（どの子より前）
        return out;
    }

    private static void flowOrder(BoxNode b, BoxNode lb, Map<Object, Integer> out, int[] n) {
        for (int i = 0, k = b.flow.size(); i < k; i++) {
            BoxNode c = b.flow.get(i), lc = lb != null && i < lb.flow.size() ? lb.flow.get(i) : null;
            if (c.kind == BoxKind.CONTENTS) {
                flowOrder(c, lc, out, n);
                continue;
            }
            int at = n[0]++;
            out.put(c, at);
            if (lc != null) out.putIfAbsent(lc, at);
        }
    }

    /**
     * 流れの外の層 {@code placed} の、子の並びの文書の順の番号（流れの子のうち箱を含むもの {@code via} の番号。包含ブロックでは
     * {@link PlacedFragment#via}、通した主では道の段 {@link OofRoute#next}。生成した箱の層・番号の無い子は -1）。差し込みは {@link OofOrder}。
     */
    static int orderOf(BoxNode via, SceneLayer placed, Map<Object, Integer> order) {
        if (placed.box != null && placed.box.markerBox()) return FRONT;
        if (placed.box == null || placed.box.generated()) return -1;
        Integer at = order.get(via);
        return at == null ? -1 : at;
    }

    /** 子の並びの項目 {@code item}（下書き・層）の文書の順の番号（生成した箱・番号の無い項目は -1）。 */
    static int rankOf(Object item, Map<Object, Integer> order) {
        BoxNode box = item instanceof SceneInlineBuilder.Draft d ? d.box : item instanceof SceneLayer l ? l.box : null;
        if (box == null || box.generated()) return -1;
        Integer at = order.get(box);
        if (at == null && item instanceof SceneLayer l && l.frag != null) at = order.get(l.frag.box);
        return at == null ? -1 : at;
    }

    /**
     * 流れの直接の子の最新の箱 {@code lb} のチャンクを、スクロールの窓の外でも組むか（M3d-1）: sticky（包含ブロックの中ならどこへでも貼り付く）・
     * {@code <legend>}（スクロールする fieldset でも枠に描く）か、
     * 部分木に補間（{@code transition}・{@code animation}）の宣言がある（補間は層の値から目標の変わったフレームに始める。見えないまま後で
     * 組んで始めると遅れる）。部分木の事実は箱の木のチャンクが持つ（{@code BoxChunk#declaresMotion}。M3d-2。部分木をたどらない）。
     */
    static boolean buildsOffWindow(BoxNode lb) {
        return lb.style.box.position == Position.STICKY || lb.def.role() == ElementRole.LEGEND
                || lb.style.facts.declaresMotion || lb.flow.declaresMotion();
    }
}
