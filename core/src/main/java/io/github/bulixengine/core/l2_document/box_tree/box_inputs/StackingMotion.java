package io.github.bulixengine.core.l2_document.box_tree.box_inputs;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.css.animation.MotionTable;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;

import java.util.Arrays;

/**
 * 走っている補間の重ねの文脈（BX-306。計画書 §3.5d）: {@code transform}・{@code opacity} を動かす補間（遷移・キーフレーム）が今 current か
 * in effect（遅延の間・走っている間・{@code animation-fill-mode: forwards} で止まった値）の節の集合。値が none（不透明度 1）でも重ねの文脈を
 * 作る（Chrome の {@code HasCurrentTransformAnimation}・{@code HasCurrentOpacityAnimation}。Web Animations 1 の補間の副作用の節は、
 * current か in effect の補間の対象のプロパティを {@code will-change} に足したように振る舞えと定める）。
 *
 * <p>補間の表（{@link MotionTable} の描画の側のチャネルの曲線。BX-329 ⑦）から時刻ごとに作る不変の値で、箱の木（{@code BoxTreeCompiler}）は箱を作る節にだけ写す
 * （{@link BoxNode#motionStacking}）。集合が変わった節はビューが台帳（{@code ChangeKind.MOTION}。スタイルは解き直さず箱だけを作り直す）で
 * 届けるので、シーンの記憶の鍵（{@code (LayoutFragment ==, 最新の BoxNode ==)}）は変わらない。描画だけが読む印で、レイアウトの入力の照合に
 * 入れない（Chrome は変形の補間で {@code position: fixed} の包含ブロックも変えるが、ここでは変えない）。</p>
 *
 * <p><b>鍵</b>（{@link #keyOf}。{@link MotionTable#keyOf} と同じ）: 要素は節の番号、疑似要素は持ち主の番号に印（{@link #BEFORE}・
 * {@link #AFTER}）を足した数（補間の値 {@code MotionFrame} と同じ鍵）。</p>
 */
public final class StackingMotion {
    /** 疑似要素の鍵の印（持ち主の節の番号に足す）。 */
    public static final int BEFORE = MotionTable.KEY_BEFORE, AFTER = MotionTable.KEY_AFTER;

    /** 走っている補間の無い値。 */
    public static final StackingMotion NONE = new StackingMotion(new int[0], new HtmlNode[0]);

    private final int[] keys;
    /** 鍵の（疑似要素なら持ち主の）節（台帳へ届ける）。 */
    private final HtmlNode[] nodes;

    private StackingMotion(int[] keys, HtmlNode[] nodes) {
        this.keys = keys;
        this.nodes = nodes;
    }

    /** 要素 {@code handle}（節の番号）の疑似要素の鍵（{@link MotionTable#keyOf}。{@code pseudo} は {@link MotionTable#ELEMENT} ほかの種類）。 */
    public static int keyOf(int handle, int pseudo) {
        return MotionTable.keyOf(handle, pseudo);
    }

    /**
     * 箱 {@code b} の層の鍵（無ければ 0）。{@code ::before}・{@code ::after} の箱は持ち主の要素の番号（{@link BoxNode#paintHandle}）と種類で引く。
     * 中の文字・マーカー・表の匿名の箱は自分の補間を持たないので 0。
     */
    public static int keyOf(BoxNode b) {
        if (b == null || b.node == null) return 0;
        // 箱を作るときに写した番号（BX-323D。確定したフレームの鍵は後の DOM の変更で変わらない）
        if (!b.generated()) return keyOf(b.paintHandle(), MotionTable.ELEMENT);
        if (b.kind == BoxKind.TEXT) return 0;
        return b.pseudo == BoxNode.Pseudo.BEFORE ? keyOf(b.paintHandle(), MotionTable.BEFORE)
                : b.pseudo == BoxNode.Pseudo.AFTER ? keyOf(b.paintHandle(), MotionTable.AFTER) : 0;
    }

    /** 鍵 {@code key} の（疑似要素なら持ち主の）節の番号。 */
    public static int handleOf(int key) {
        return MotionTable.handleOf(key);
    }

    /**
     * 鍵の昇順で重なりの無い列の先頭 {@code n} 個（{@code nodes} は鍵の節）から作る（配列は写す）。{@code prev} と同じ鍵の列なら {@code prev}
     * （毎フレーム同じ集合を作り直しても実体は変わらない）。
     */
    public static StackingMotion of(int[] keys, HtmlNode[] nodes, int n, StackingMotion prev) {
        if (n == 0) return NONE;
        if (prev != null && prev.keys.length == n && Arrays.equals(prev.keys, 0, n, keys, 0, n)) return prev;
        return new StackingMotion(Arrays.copyOf(keys, n), Arrays.copyOf(nodes, n));
    }

    /** 節 {@code node}（{@code pseudo} は疑似要素の種類）に走っている補間があるか。 */
    public boolean has(HtmlNode node, int pseudo) {
        if (keys.length == 0 || node == null) return false;
        int key = keyOf(node.paintHandle(), pseudo);
        return key != 0 && Arrays.binarySearch(keys, key) >= 0;
    }

    /** 集合が空か。 */
    public boolean isEmpty() {
        return keys.length == 0;
    }

    /** 節の数。 */
    public int size() {
        return keys.length;
    }

    /** {@code other} とどちらか一方にだけある鍵の（疑似要素なら持ち主の）節を {@code out} へ渡す（鍵の昇順の併合。同じ節を続けて渡しうる）。 */
    public void forEachDifference(StackingMotion other, java.util.function.Consumer<HtmlNode> out) {
        int i = 0, j = 0;
        int[] a = keys, b = other.keys;
        while (i < a.length || j < b.length) {
            if (j == b.length || (i < a.length && a[i] < b[j])) out.accept(nodes[i++]);
            else if (i == a.length || b[j] < a[i]) out.accept(other.nodes[j++]);
            else { i++; j++; }
        }
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof StackingMotion s && Arrays.equals(keys, s.keys);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(keys);
    }

    @Override
    public String toString() {
        return "StackingMotion" + Arrays.toString(keys);
    }
}
