package io.github.bulixengine.core.l5_host.live_view;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChildren;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChunk;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.box_tree.ImageNames;
import io.github.bulixengine.core.l2_document.dom.resource_loading.ResourceLoads;
import io.github.bulixengine.core.l4_paint.image_resources.AskedImages;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import org.jetbrains.annotations.Nullable;

/**
 * ビューが今使っている画像を、名前ごとに数える（BX-404）。使うのは、箱（{@link ImageNames}。画面の外の箱も）と、文書の中の {@code <img>}（箱が無くても）・
 * 結果を待っている {@code <img>}（文書の外でも）。フレームごとに、前に数えた箱の木と違う所だけを数え直し、使う所の無くなった名前をホストへ知らせる。
 *
 * <p>数えるのは、ホストが知らせを受けるビューだけ。文書が替わっても続け、次の文書も使う画像は知らせない。論理の側の物。</p>
 */
final class ImageUses {
    private final Map<String, Integer> counts = new HashMap<>();
    /** 使う所が 1 度でも無くなった名前（次に知らせるときに、数を見直す）。 */
    private final Set<String> gone = new java.util.LinkedHashSet<>();
    private final Consumer<String> more = src -> counts.merge(src, 1, Integer::sum);
    private final Consumer<String> fewer = src -> {
        if (counts.computeIfPresent(src, (s, n) -> n == 1 ? null : n - 1) == null) gone.add(src);
    };
    /** 数えた箱の木。 */
    @Nullable private BoxNode counted;

    /** 今の箱の木 {@code root} と {@code <img>} の要求 {@code loads}（どちらも無ければ null）を数え、使い終えた画像を {@code asked} から知らせる。 */
    void settle(@Nullable BoxNode root, @Nullable ResourceLoads loads, AskedImages asked) {
        moved(counted, root);
        counted = root;
        if (loads != null) loads.countUses(more, fewer);
        if (gone.isEmpty() && !asked.hasFresh()) return;
        List<String> was = List.copyOf(gone); // 知らせを受けたホストが、次のフレームを待たずにビューを閉じても崩れない
        gone.clear();
        asked.settle(was, counts::containsKey);
    }

    /** 文書を手放した: どの画像も使っていない（次の文書も使うものは、次に数えるときに残る）。 */
    void documentGone() {
        gone.addAll(counts.keySet());
        counts.clear();
        counted = null;
    }

    /** 箱 {@code was} が {@code now} に替わった（足した・消したなら片方が null）。同じ参照の部分木は、使う画像も同じ。 */
    private void moved(@Nullable BoxNode was, @Nullable BoxNode now) {
        if (was == now) return;
        if (now != null) ImageNames.of(now, more);
        if (was != null) ImageNames.of(was, fewer);
        moved(was == null ? null : was.outsideMarker(), now == null ? null : now.outsideMarker());
        moved(was == null ? BoxChunk.EMPTY : was.flow, now == null ? BoxChunk.EMPTY : now.flow);
    }

    private void moved(BoxChildren was, BoxChildren now) {
        if (was == now) return;
        List<BoxNode> olds = others(was, now), news = others(now, was);
        int from = 0, a = olds.size(), b = news.size();
        while (from < a && from < b && olds.get(from) == news.get(from)) from++;
        while (a > from && b > from && olds.get(a - 1) == news.get(b - 1)) {
            a--;
            b--;
        }
        if (a - from == 1 && b - from == 1) {
            moved(olds.get(from), news.get(from));
            return;
        }
        // 同じ節の箱どうしを照らす（どう組にしても数は同じ。替わらなかった子孫をたどらずに済む）
        Map<Object, BoxNode> rest = new HashMap<>();
        for (BoxNode n : olds.subList(from, a)) if (rest.putIfAbsent(ImageNames.place(n), n) != null) moved(n, null);
        for (BoxNode n : news.subList(from, b)) moved(rest.remove(ImageNames.place(n)), n);
        for (BoxNode n : rest.values()) moved(n, null);
    }

    /** {@code of} の箱のうち、{@code than} と分け合わない塊のもの。 */
    private static List<BoxNode> others(BoxChildren of, BoxChildren than) {
        Set<BoxChunk> shared = Set.of();
        if (of.chunkCount() > 1 && than.chunkCount() > 1) {
            shared = Collections.newSetFromMap(new IdentityHashMap<>());
            for (int i = 0, n = than.chunkCount(); i < n; i++) shared.add(than.chunk(i));
        }
        List<BoxNode> out = new ArrayList<>();
        for (int i = 0, n = of.chunkCount(); i < n; i++) {
            BoxChunk c = of.chunk(i);
            if (shared.contains(c)) continue;
            for (int k = 0, m = c.size(); k < m; k++) out.add(c.get(k));
        }
        return out;
    }
}
