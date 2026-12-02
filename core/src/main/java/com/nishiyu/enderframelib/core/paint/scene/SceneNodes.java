package com.nishiyu.enderframelib.core.paint.scene;

import com.nishiyu.enderframelib.core.dom.node.NodeBuild;
import com.nishiyu.enderframelib.core.box.BoxKind;
import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.css.WritingModes;
import com.nishiyu.enderframelib.core.css.model.Position;
import com.nishiyu.enderframelib.core.dom.node.ElementTraits;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.dom.node.HtmlText;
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

    /** 箱 {@code b} の層が持つ節（生成した箱は持ち主の下の仮想の節。直交フローの包み箱・表の匿名の箱・疑似要素・文字）。 */
    static HtmlNode nodeOf(BoxNode b) {
        if (!b.generated()) return b.node;
        if (b.orthogonalWrapper()) {
            HtmlNode n = new HtmlNode("div");
            NodeBuild.markPseudo(n);
            NodeBuild.linkParent(n, b.node);
            n.setId(b.node.key() + (b.style.inherited.writingMode != null
                    && WritingModes.flowOf(b.style.inherited.writingMode) == WritingModes.HORIZONTAL ? "_hw" : "_vw"));
            return n;
        }
        if (b.anonymousTableBox()) {
            HtmlNode n = new HtmlNode("div");
            NodeBuild.linkParent(n, b.node);
            n.setId(anonymousKey(b));
            return n;
        }
        HtmlNode n = b.kind == BoxKind.TEXT ? new HtmlText(b.text) : new HtmlNode("span");
        NodeBuild.markPseudo(n);
        NodeBuild.linkParent(n, b.node);
        n.setId(b.node.key() + "_" + b.pseudo.name().toLowerCase(Locale.ROOT) + (b.kind == BoxKind.TEXT ? "_txt" : ""));
        return n;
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

    /** {@code candidate} が文書の順で {@code node} より後ろにあり、{@code node} の子孫でないか。 */
    static boolean followsInDocument(HtmlNode node, HtmlNode candidate) {
        if (candidate == null || candidate == node || candidate.isPseudoNode()) return false;
        int pos = node.compareDocumentPosition(candidate);
        if ((pos & com.nishiyu.enderframelib.api.dom.Node.DOCUMENT_POSITION_DISCONNECTED) != 0) return false;
        return (pos & com.nishiyu.enderframelib.api.dom.Node.DOCUMENT_POSITION_FOLLOWING) != 0
                && (pos & com.nishiyu.enderframelib.api.dom.Node.DOCUMENT_POSITION_CONTAINED_BY) == 0;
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

    /** 流れの外の層の節 {@code node} を、子の並び {@code children} の文書の順の位置へ差し込む添字。 */
    static int documentOrderIndex(List<SceneInlineBuilder.Child> children, HtmlNode node) {
        if (node == null || node.isPseudoNode()) return children.size();
        for (int i = 0, n = children.size(); i < n; i++) {
            Object c = children.get(i).item();
            HtmlNode cn = c instanceof SceneInlineBuilder.Draft cd ? cd.node : c instanceof SceneLayer sl ? sl.node : null;
            if (followsInDocument(node, cn)) return i;
        }
        return children.size();
    }

    /**
     * 流れの直接の子の最新の箱 {@code lb} のチャンクを、スクロールの窓の外でも組むか（M3d-1）: sticky（包含ブロックの中ならどこへでも貼り付く）・
     * {@code <legend>}（スクロールする fieldset でも枠に描く）か、
     * 部分木に補間（{@code transition}・{@code animation}）の宣言がある（補間は層の値から目標の変わったフレームに始める。見えないまま後で
     * 組んで始めると遅れる）。読むのは前回と違うチャンクの箱だけ（同じ {@code FlowChunk} の組んでいないチャンクは使い回す）。
     */
    static boolean buildsOffWindow(BoxNode lb) {
        return lb.style.box.position == Position.STICKY || (lb.node != null && "legend".equals(lb.node.tag)) || declaresMotion(lb);
    }

    private static boolean declaresMotion(BoxNode b) {
        if (b.style != null && SceneLayerProps.hasAnimationOrTransition(b.style.visual)) return true;
        for (int i = 0, n = b.children.size(); i < n; i++) if (declaresMotion(b.children.get(i))) return true;
        return false;
    }
}
