package io.github.bulixengine.core.l4_paint.scene_building;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;

import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChunk;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 前回の層の子を引く口（{@link SceneEmitter}。BX-237B）: 鍵 {@code 断片 ==} で使い回す層を、外れたら {@code 箱 ==}・{@code 節 ==} で
 * 前回の同じ子（子を引き継ぐ相手）を引く。鍵は §2.3 の L4a のままで、引き方だけを選ぶ。
 *
 * <p>子を前回と同じ順に問う流れ（使い回すチャンクの無い流れ。1 つの塊で並ぶ flex・grid・表はチャンクを使い回せない）は、前回の同じ位置の子を
 * 先に見て、外れたとき（子の出入り・並べ替え・流れの外の子）にだけ表を作る（以前は組み直すたびに全部の子の表を作っていた。3,000 枚の
 * カードの格子ではシーンを組み直すフレームの費用の過半が表だった）。順に問わない口（行の中の子・使い回すチャンクの残り）は最初から表。</p>
 */
final class PrevLayers {
    private final SceneLayer parent;
    private final Set<SceneChunk> skip;
    /** 根の層だけを引く口（{@link #ofRoot}）の、その層（表を作らずに直接比べる）。他の口では null。 */
    private final SceneLayer single;
    private Map<Object, SceneLayer> map;
    /** 前回の同じ位置の子（チャンクの番号と中の位置）。順に問う口だけが進め、表を作ったら使わない。 */
    private int chunk, at;
    private boolean ordered;

    private PrevLayers(SceneLayer parent, Set<SceneChunk> skip, Map<Object, SceneLayer> map, boolean ordered) {
        this(parent, skip, map, ordered, null);
    }

    private PrevLayers(SceneLayer parent, Set<SceneChunk> skip, Map<Object, SceneLayer> map, boolean ordered, SceneLayer single) {
        this.parent = parent;
        this.skip = skip;
        this.map = map;
        this.ordered = ordered;
        this.single = single;
    }

    /** 前回の層 {@code parent} の子を引く口（{@code skip} のチャンクの子は引かない。子が無ければ null）。{@code ordered} は子を前回と同じ順に問うか。 */
    static PrevLayers of(SceneLayer parent, Set<SceneChunk> skip, boolean ordered) {
        if (parent == null || parent.children.size == 0) return null;
        return new PrevLayers(parent, skip, null, ordered && skip == null);
    }

    /** 根の層 {@code root} だけを引く口（{@link SceneEmitter#emit}）。 */
    static PrevLayers ofRoot(SceneLayer root) {
        // 断片を持つ根は 1 つの層なので、表を作らずに直接比べる（BX-353。組み直すフレームごとに表を作っていた）
        if (root.source().frag != null) return new PrevLayers(null, null, null, false, root);
        Map<Object, SceneLayer> m = new IdentityHashMap<>();
        index(root, m);
        return new PrevLayers(null, null, m, false);
    }

    /**
     * 断片 {@code f} の前回の層（鍵 {@code 断片 ==}。無ければ null）。順に問う口は、前回の同じ位置の子が同じ断片なら進めてそれを返し、同じ箱・節の
     * 別の断片なら（レイアウトし直した子）進めずに null を返して {@link #byBox} に渡し、どちらでもなければ表へ移る。
     */
    SceneLayer byFrag(LayoutFragment f) {
        if (single != null) return single.source().frag == f ? single : null;
        if (ordered) {
            SceneLayer c = current();
            if (c != null) {
                if (c.source().frag == f) {
                    advance();
                    return c;
                }
                if (f.box != null && sameChild(c, f.box)) return null;
            }
        }
        return table().get(f);
    }

    private static boolean sameChild(SceneLayer c, BoxNode b) {
        BoxNode cb = c.source().frag.box;
        return cb == b || (cb != null && !b.generated() && !cb.generated() && cb.node == b.node);
    }

    /**
     * 断片が当たらなかった箱 {@code b} の前回の層（同じ箱、生成節でなければ同じ節。無ければ null）。順に問う口は、前回の同じ位置の子が
     * 同じ箱・節なら進めてそれを返し（レイアウトし直した子）、違えば表へ移る。
     */
    SceneLayer byBox(BoxNode b) {
        if (single != null) {
            // 表の引き方（箱 ==、生成節でなければ節 ==）を 1 つの層で行う
            BoxNode sb = single.source().frag.box;
            return sb == null ? null : sb == b || (!b.generated() && !sb.generated() && sb.node == b.node) ? single : null;
        }
        if (ordered) {
            SceneLayer c = current();
            if (c != null && sameChild(c, b)) {
                advance();
                return c;
            }
            ordered = false;
        }
        Map<Object, SceneLayer> m = table();
        SceneLayer l = m.get(b);
        return l != null ? l : !b.generated() ? m.get(b.node) : null;
    }

    /** 前回の同じ位置の子（断片を持たない子・末尾の先なら表へ移って null）。 */
    private SceneLayer current() {
        SceneChunk[] cs = parent.children.chunks;
        while (chunk < cs.length && at >= cs[chunk].layers.length) {
            chunk++;
            at = 0;
        }
        SceneLayer c = chunk < cs.length ? cs[chunk].layers[at] : null;
        if (c == null || c.source().frag == null) {
            ordered = false;
            return null;
        }
        return c;
    }

    private void advance() {
        at++;
    }

    private Map<Object, SceneLayer> table() {
        ordered = false;
        if (map == null) {
            map = new IdentityHashMap<>();
            for (SceneChunk c : parent.children.chunks) {
                if (skip != null && skip.contains(c)) continue;
                for (SceneLayer k : c.layers) index(k, map);
            }
        }
        return map;
    }

    private static void index(SceneLayer l, Map<Object, SceneLayer> out) {
        if (l.source().frag != null) {
            out.put(l.source().frag, l);
            BoxNode b = l.source().frag.box;
            if (b != null) {
                out.putIfAbsent(b, l);
                if (!b.generated()) out.putIfAbsent(b.node, l);
            }
        } else {
            for (SceneChunk c : l.children.chunks) {
                for (SceneLayer k : c.layers) index(k, out);
            }
        }
    }
}
