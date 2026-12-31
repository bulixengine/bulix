package io.github.bulixengine.core.l3_layout;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.constraint_space.ConstraintSpace;

/**
 * 1 ビューのレイアウトの入口（Engine v3 BX-170）。{@code BoxNode 木 → 不変の LayoutFragment 木}。前回の根の断片を
 * 1 つ覚えておくだけで、それが次のフレームのキャッシュ（子の候補の木）になる。
 */
public final class FragmentLayout {
    private final LayoutSession session;
    private LayoutFragment root;

    public FragmentLayout(LayoutSession session) {
        this.session = session;
    }

    public LayoutSession session() { return session; }

    /** 前回の結果（まだ無ければ null）。 */
    public LayoutFragment root() { return root; }

    /**
     * 初期包含ブロック（ビューポートの幅・高さ）で根から整形する。変わっていない部分木は前回の断片をそのまま使う。読むのは
     * レイアウトの入力の木（{@link BoxNode#layout}。BX-176）なので、描画だけの変化では根の断片がそのまま返る。
     */
    public LayoutFragment layout(BoxNode boxRoot, int viewportW, int viewportH) {
        return layout(boxRoot, viewportW, viewportH, true);
    }

    /**
     * {@code fixedRootWidth} が false なら、根の幅を使える幅に固定せず根自身の指定に従わせる（文書の一部の要素を根として組むとき。
     * {@code width} が auto なら使える幅いっぱい）。文書の根はビューポートの幅に固定する。
     */
    LayoutFragment layout(BoxNode boxRoot, int viewportW, int viewportH, boolean fixedRootWidth) {
        session.cache().beginFrame();
        int prevWm = session.enterWritingMode(0); // 初期包含ブロックは横書き（根の要素の書字方向が違えば根が書字方向の根になる）
        try {
            // 文書の根は初期包含ブロックの高さを使えるブロックの寸法として読む（ルート要素の % の基準・流れの外の箱の包含ブロック）。
            // 文書の一部の要素を根として組むときはその根の % の高さの基準・直交フローの根の行の長さ
            ConstraintSpace space = session.space(viewportW, fixedRootWidth ? viewportW : Float.NaN, Float.NaN, viewportH, viewportH,
                    ConstraintSpace.FORMATTING_ROOT);
            root = session.cache().layout(boxRoot.layout, space, root, session);
        } finally {
            session.enterWritingMode(prevWm);
        }
        return root;
    }
}
