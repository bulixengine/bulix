package io.github.bulixengine.core.l2_document.box_tree.box_node;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntSupplier;

/**
 * 箱の木の子の塊（{@link BoxChunk}）の分け方だけを替えた写しを作る（テスト用）。塊の切れ目は編集の履歴で決まり、最初から作った木とは違うので、
 * 同じ箱をどこで切っても同じ結果になることを確かめるのに使う。
 */
public final class BoxDivision {
    private BoxDivision() { }

    /** {@code root} と同じ箱の木で、子の塊の長さを {@code sizes} から順に取った写し（前回のレイアウトの入力は持たない）。 */
    public static BoxNode divide(BoxNode root, IntSupplier sizes) {
        BoxNode marker = root.extras.marker();
        return new BoxNode(root.node, root.style, root.kind, root.text, divide(root.children, sizes), root.pseudo,
                divided(root.pseudoChild(BoxNode.Pseudo.BEFORE), sizes), divided(root.pseudoChild(BoxNode.Pseudo.AFTER), sizes),
                root.extras.withMarker(divided(marker, sizes)), null, root.context, root.orthogonal, root.values, root.motionStacking, null);
    }

    private static BoxNode divided(BoxNode box, IntSupplier sizes) {
        return box == null ? null : divide(box, sizes);
    }

    private static BoxChildren divide(BoxChildren kids, IntSupplier sizes) {
        List<BoxChunk> chunks = new ArrayList<>();
        List<BoxNode> open = new ArrayList<>();
        int left = sizes.getAsInt();
        for (int c = 0; c < kids.chunkCount(); c++) {
            BoxChunk chunk = kids.chunk(c);
            for (int i = 0; i < chunk.size(); i++) {
                open.add(divide(chunk.get(i), sizes));
                if (--left > 0) continue;
                chunks.add(new BoxChunk(open.toArray(new BoxNode[0])));
                open.clear();
                left = sizes.getAsInt();
            }
        }
        if (!open.isEmpty()) chunks.add(new BoxChunk(open.toArray(new BoxNode[0])));
        return BoxChildren.ofChunks(chunks);
    }
}
