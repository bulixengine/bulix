package io.github.bulixengine.core.l2_document.dom.tree_observers;

import io.github.bulixengine.core.l2_document.dom.document_context.DocumentContext;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.NodeSlot;
import org.jetbrains.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

/**
 * {@code ResizeObserver} か {@code IntersectionObserver} 1 つの観測の並び（始めた順。BX-386）。観測は対象の節が持ち（{@link #ON}）、
 * 観測者は対象を弱く、対象は観測者を強く指す: 観測をやめずに捨てた要素は残らず、利用者が観測者を持ち続けなくても、対象がある間は知らせが届く
 * （Resize Observer §3.5・Intersection Observer §3.2.1 の寿命）。文書がビューから離れたら、その文書の節の観測は終わる（{@link LayoutObservers#end}）。
 */
public final class Observations {
    /** 1 つの対象の観測と、前に知らせた値（まだなら NaN。何を書くかは観測者が決める）。 */
    static final class Observation {
        final LayoutObserver observer;
        private final WeakReference<HtmlNode> target;
        private boolean ended;
        double seenA = Double.NaN, seenB = Double.NaN;

        private Observation(LayoutObserver observer, HtmlNode target) {
            this.observer = observer;
            this.target = new WeakReference<>(target);
        }

        /** 対象（観測をやめたか、もう無ければ null）。 */
        @Nullable
        HtmlNode target() { return ended ? null : target.get(); }
    }

    /** 節に付いた観測（付いていなければ無い）。 */
    private static final NodeSlot<List<Observation>> ON = NodeSlot.lasting();

    private final LayoutObserver observer;
    private final ArrayList<Observation> all = new ArrayList<>();
    /** この数になったら、終わった観測を除く。 */
    private int crowded = 16;

    Observations(LayoutObserver observer) {
        this.observer = observer;
    }

    /** {@code el} の観測を始める（もう観測していれば何もしない）。 */
    void add(HtmlNode el) {
        if (of(el) != null) return;
        if (all.size() >= crowded) {
            all.removeIf(o -> o.target() == null);
            crowded = Math.max(16, 2 * all.size());
        }
        Observation o = new Observation(observer, el);
        all.add(o);
        ON.getOrCreate(el, () -> new ArrayList<>(1)).add(o);
        if (el.nodeDocument() instanceof DocumentContext doc) LayoutObservers.of(doc).add(observer);
    }

    /** {@code el} の観測をやめる。 */
    void remove(HtmlNode el) {
        Observation o = of(el);
        if (o != null) end(o, el);
    }

    /** 全ての観測をやめる。 */
    void clear() {
        endAll(all);
        all.clear();
    }

    /** 観測 {@code some} をやめる。 */
    static void endAll(List<Observation> some) {
        for (Observation o : some) {
            HtmlNode el = o.target();
            if (el != null) end(o, el);
        }
    }

    /** 文書 {@code doc} の節の観測（始めた順の写し。外してあって、まだどの文書にも移っていない節も含む）。 */
    List<Observation> in(DocumentContext doc) {
        List<Observation> out = new ArrayList<>(all.size());
        for (Observation o : all) {
            HtmlNode el = o.target();
            if (el != null && el.nodeDocument() == doc) out.add(o);
        }
        return out;
    }

    private static void end(Observation o, HtmlNode el) {
        o.ended = true;
        List<Observation> on = ON.get(el);
        on.remove(o);
        if (on.isEmpty()) ON.remove(el);
    }

    @Nullable
    private Observation of(HtmlNode el) {
        List<Observation> on = ON.get(el);
        if (on != null) for (Observation o : on) if (o.observer == observer) return o;
        return null;
    }

    /** 観測か記録の付いた節 {@code node} の文書が {@code doc} になった: 付いている観測者を、その文書が知らせる相手に加える。 */
    public static void entered(DocumentContext doc, HtmlNode node) {
        if (MutationRecorder.watches(node)) doc.watchMutations();
        List<Observation> on = ON.get(node);
        if (on != null) for (Observation o : on) LayoutObservers.of(doc).add(o.observer);
    }
}
