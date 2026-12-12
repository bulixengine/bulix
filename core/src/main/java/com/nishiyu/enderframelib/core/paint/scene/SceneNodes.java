package com.nishiyu.enderframelib.core.paint.scene;

import com.nishiyu.enderframelib.core.box.BoxKind;
import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.box.Display;
import com.nishiyu.enderframelib.core.css.ComputedStyle;
import com.nishiyu.enderframelib.core.css.WritingModes;
import com.nishiyu.enderframelib.core.css.model.Position;
import com.nishiyu.enderframelib.core.dom.node.ElementTraits;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.layout.fragment.FlowChunk;
import com.nishiyu.enderframelib.core.layout.fragment.LayoutFragment;
import com.nishiyu.enderframelib.core.layout.fragment.PlacedFragment;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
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
        return b.node.key() + "_" + b.pseudo.name().toLowerCase(Locale.ROOT) + (b.kind == BoxKind.TEXT ? "_txt" : "");
    }

    /** 層の要素の名前（節 {@code node} の {@code tag}。生成した箱は文字なら {@code #text}、表の匿名の箱は {@code div}、ほかは {@code span}）。 */
    static String tagOf(BoxNode b, HtmlNode node) {
        if (node != null) return node.tag;
        if (b == null) return "";
        return b.kind == BoxKind.TEXT ? "#text" : b.anonymousTableBox() ? "div" : "span";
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
                ? first.node.key() + "_" + first.pseudo.name().toLowerCase(Locale.ROOT) : first.node.key();
        return b.node.key() + "_anon_" + b.kind.name().toLowerCase(Locale.ROOT) + "_" + child;
    }

    /** 前回の層 {@code l} の子のチャンクを、使い回しの鍵 {@link SceneChunk#source} で引く表（鍵のあるチャンクが無ければ null）。 */
    static Map<FlowChunk, SceneChunk> chunkIndex(SceneLayer l) {
        if (l == null || l.children.chunks.length == 0) return null;
        Map<FlowChunk, SceneChunk> out = null;
        for (SceneChunk c : l.children.chunks) {
            if (c.source != null) {
                if (out == null) out = new IdentityHashMap<>();
                out.put(c.source, c);
            }
        }
        return out;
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
                && ElementTraits.isFieldset(owner.node.tag) && ElementTraits.isLegend(cb.node.tag);
    }

    /**
     * 箱 {@code b}（レイアウトの箱）と同じ箱の最新の箱 {@code lb} の流れの子（{@code display: contents} を開いた並び）の文書の順の通し番号
     * （レイアウトの箱と最新の箱の両方を鍵にする。流れの外の層を差し込む {@link #orderIndex} の表。M8-8 ②: 以前は節の
     * {@code compareDocumentPosition} で DOM の順を引いた）。
     */
    static Map<Object, Integer> flowOrder(BoxNode b, BoxNode lb) {
        Map<Object, Integer> out = new IdentityHashMap<>();
        flowOrder(b, lb, out, new int[1]);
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
     * {@link PlacedFragment#via}、通した主では道の段 {@link OofRoute#next}。生成した箱の層・番号の無い子は -1）。番号のある層は {@code order} に足し、
     * 後の層との順に使う。
     */
    static int orderOf(BoxNode via, SceneLayer placed, Map<Object, Integer> order) {
        if (placed.box == null || placed.box.generated()) return -1;
        Integer at = order.get(via);
        if (at == null) return -1;
        order.put(placed, at);
        return at;
    }

    /** 子の並びの項目 {@code item}（下書き・層）の文書の順の番号（生成した箱・番号の無い項目は -1）。 */
    static int rankOf(Object item, Map<Object, Integer> order) {
        if (order.get(item) instanceof Integer at) return at; // 先に差し込んだ流れの外の層
        BoxNode box = item instanceof SceneInlineBuilder.Draft d ? d.box : item instanceof SceneLayer l ? l.box : null;
        if (box == null || box.generated()) return -1;
        Integer at = order.get(box);
        if (at == null && item instanceof SceneLayer l && l.frag != null) at = order.get(l.frag.box);
        return at == null ? -1 : at;
    }

    /** 番号 {@code at} の流れの外の層を、子の並び {@code children} の文書の順の位置へ差し込む添字（番号の大きい最初の子の前。-1 なら末尾）。 */
    static int orderIndex(List<SceneInlineBuilder.Child> children, int at, Map<Object, Integer> order) {
        if (at < 0) return children.size();
        for (int i = 0, n = children.size(); i < n; i++) {
            if (rankOf(children.get(i).item(), order) > at) return i;
        }
        return children.size();
    }

    /**
     * 流れの直接の子の最新の箱 {@code lb} のチャンクを、スクロールの窓の外でも組むか（M3d-1）: sticky（包含ブロックの中ならどこへでも貼り付く）・
     * {@code <legend>}（スクロールする fieldset でも枠に描く）か、
     * 部分木に補間（{@code transition}・{@code animation}）の宣言がある（補間は層の値から目標の変わったフレームに始める。見えないまま後で
     * 組んで始めると遅れる）。部分木の事実は箱の木のチャンクが持つ（{@code BoxChunk#declaresMotion}。M3d-2。部分木をたどらない）。
     */
    static boolean buildsOffWindow(BoxNode lb) {
        return lb.style.box.position == Position.STICKY || (lb.node != null && "legend".equals(lb.node.tag))
                || lb.style.facts.declaresMotion || lb.flow.declaresMotion();
    }
}
