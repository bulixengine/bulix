package io.github.bulixengine.core.l2_document.dom.resource_loading;

import io.github.bulixengine.core.l2_document.dom.document_context.DocumentContext;
import io.github.bulixengine.core.l2_document.dom.document_context.DocumentOwner;
import io.github.bulixengine.core.l2_document.dom.event_objects.CoreEvent;
import io.github.bulixengine.core.l2_document.dom.node_tree.DocumentLink;
import io.github.bulixengine.core.l2_document.dom.node_tree.EventScope;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.NodeSlot;
import io.github.bulixengine.core.l2_document.dom.node_tree.TreeOps;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import org.jetbrains.annotations.Nullable;

/**
 * 文書の {@code <img>} と {@code <video>}・{@code <audio>} の成否の知らせ（BX-397。HTML §4.8.4.3・§4.8.11.5）。結果を決めるのは画像を読む側と再生を
 * 開く側で、ここは文書の側の順番だけを持つ: 選び直す {@code <img>} はマイクロタスクで 1 度にまとめ、結果を待つものは要求の順に並べ、届いた分のイベントを
 * {@link #deliver} が送る（ホストのフレームの初めか、画像が届いた知らせ）。
 *
 * <p>替わった {@code src} の結果は、要素の今の要求と比べて捨てる。文書が終われば {@link #end} で全て手放し、終わった文書には何も届かない。
 * 論理の側だけが触る（{@link #isWaiting} だけは描画の側も読む）。</p>
 */
public final class ResourceLoads {

    /** 結果を待つもの 1 つ。 */
    abstract static class Load {
        final HtmlNode target;

        Load(HtmlNode target) {
            this.target = target;
        }

        /** まだ要素の今の要求か（替わった・取りやめた要求の結果は、誰にも知らせない）。 */
        abstract boolean current();

        /** 結果が分かったか。 */
        abstract boolean ready();

        /** 結果を要素のものにして、送るイベントの名前を返す。 */
        abstract String settle();

        /** 待つのをやめた（替わった・文書が終わった）。読み口を手放す。 */
        abstract void release();
    }

    private static final NodeSlot<ResourceLoads> OF_DOCUMENT = NodeSlot.lasting();

    private final DocumentContext document;
    /** 候補を選び直す {@code <img>}（マイクロタスクが空にする）。 */
    private Set<ImageLoad> changed = new LinkedHashSet<>(0);
    private boolean queued;
    /** 結果を待つもの（要求の順）。 */
    private final List<Load> waiting = new ArrayList<>(0);
    private volatile boolean isWaiting;
    /** 雛形（{@code <template>} の中身・一覧の行の雛形）の中にあって、まだ要求しない {@code <img>}。 */
    private final Set<ImageLoad> dormant = Collections.newSetFromMap(new WeakHashMap<>(0));
    /** 候補を画面の大きさと DPR で選んだ {@code <img>}（{@code srcset}）。 */
    private final Set<ImageLoad> responsive = Collections.newSetFromMap(new WeakHashMap<>(0));

    /** 使う画像が変わったかもしれない {@code <img>}（数えないビューでは null）と、前に数えた名前。 */
    @Nullable private Set<ImageLoad> moved;
    private final Map<ImageLoad, String> using = new HashMap<>(0);

    private ResourceLoads(DocumentContext document) {
        this.document = document;
    }

    /** 文書 {@code document} の知らせ（初めて使うときに作る）。 */
    public static ResourceLoads of(DocumentContext document) {
        return OF_DOCUMENT.getOrCreate(document.asNode(), () -> new ResourceLoads(document));
    }

    /** 使ったことがあればそれ（無ければ null）。 */
    @Nullable
    public static ResourceLoads ifUsed(DocumentContext document) { return OF_DOCUMENT.get(document.asNode()); }

    // ---- <img>

    /** {@code img} の候補（{@code src}・{@code srcset}・{@code sizes}・文書）が変わった。 */
    void changed(ImageLoad img) {
        if (document.ended()) return;
        changed.add(img);
        queue();
    }

    /** 選び直すマイクロタスクを 1 つ入れる（まだビューに入っていない文書では、入ったときに入れる）。 */
    public void queue() {
        if (queued || changed.isEmpty() || document.owner() == DocumentOwner.NONE) return;
        queued = true;
        document.microtasks().queue(this::select);
    }

    private void select() {
        queued = false;
        Set<ImageLoad> now = changed;
        changed = new LinkedHashSet<>(0);
        if (document.ended()) return;
        for (ImageLoad img : now) {
            if (DocumentLink.find(img.image) != document) continue;
            if (TreeOps.inTemplate(img.image)) dormant.add(img);
            else img.select(this);
        }
    }

    /** 雛形から節が出た: 眠っている {@code <img>} を選び直す（まだ雛形の中のものは、また眠る）。 */
    public void leftTemplate() {
        if (dormant.isEmpty()) return;
        changed.addAll(dormant);
        dormant.clear();
        queue();
    }

    /** {@code img} の候補は、画面の大きさと DPR で替わる（{@code on} が偽なら替わらない）。 */
    void responsive(ImageLoad img, boolean on) {
        if (on) responsive.add(img);
        else if (!responsive.isEmpty()) responsive.remove(img);
    }

    /** 画面の大きさか DPR が変わった: 候補をそれで選ぶ {@code <img>} だけを選び直す。 */
    public void environmentChanged() {
        changed.addAll(responsive);
        queue();
    }

    /** ホストの画像の中身が替わった: 待っていた・前に失敗した {@code <img>} を聞き直す（後から届いた画像は、ここで {@code load} になる）。 */
    public void hostImagesChanged() {
        Set<ImageLoad> all = new LinkedHashSet<>();
        for (Load l : waiting) if (l instanceof ImageLoad.Request r && l.current()) all.add(r.load); // 木の外の画像も
        ArrayDeque<HtmlNode> stack = new ArrayDeque<>();
        stack.push(document.asNode());
        while (!stack.isEmpty()) {
            HtmlNode n = stack.pop();
            if (n instanceof ImageLoad.Holder h) all.add(h.imageLoad());
            for (int i = n.children().size() - 1; i >= 0; i--) stack.push(n.children().get(i));
        }
        for (ImageLoad img : all) img.hostChanged(this);
    }

    // ---- 使っている画像（BX-404）

    /** {@code img} の要求か居場所が変わった: 次に数えるときに見直す（数えないビューでは何もしない）。 */
    void moved(ImageLoad img) {
        if (document.ended() || !document.owner().countsImages()) return;
        if (moved == null) moved = new LinkedHashSet<>();
        moved.add(img);
    }

    /** 前に呼ばれてから、{@code <img>} の要求が使い始めた画像の名前を {@code more} へ、使わなくなった名前を {@code fewer} へ渡す（1 つの要素で 1 つ）。 */
    public void countUses(Consumer<String> more, Consumer<String> fewer) {
        if (moved == null || moved.isEmpty()) return;
        for (ImageLoad img : moved) {
            String now = img.used(document), was = now == null ? using.remove(img) : using.put(img, now);
            if (now != null) more.accept(now);
            if (was != null) fewer.accept(was);
        }
        moved.clear();
    }

    // ---- 待つ・知らせる

    void await(Load load) {
        waiting.add(load);
        isWaiting = true;
    }

    /** 結果を待つものがあるか（どのスレッドからでも読める）。 */
    public boolean isWaiting() {
        return isWaiting;
    }

    /** 知らせられる結果があるか（ホストの起床の条件）。 */
    public boolean landed() {
        for (Load l : waiting) if (l.ready() && l.current()) return true;
        return false;
    }

    /** 届いた結果のイベントを、要求の順に送る。送ったか。 */
    public boolean deliver() {
        if (waiting.isEmpty()) return false;
        List<Load> ready = new ArrayList<>(0);
        for (Iterator<Load> it = waiting.iterator(); it.hasNext(); ) {
            Load l = it.next();
            if (l.current() && !l.ready()) continue;
            it.remove();
            if (l.current()) ready.add(l);
            else l.release();
        }
        isWaiting = !waiting.isEmpty();
        EventScope scope = document.events();
        boolean told = false;
        for (Load l : ready) {
            if (l instanceof ImageLoad.Request r) moved(r.load);
            if (!l.current() || !scope.owns(l.target)) { // 前のイベントの受け手が、src を替えた・別の文書へ移した・文書を終わらせた
                l.release();
                continue;
            }
            String type = l.settle();
            document.owner().resourceSettled(l.target);
            scope.tell(l.target, CoreEvent.trusted(type, false, false));
            told = true;
        }
        return told;
    }

    /** 文書の寿命が終わった。 */
    public void end() {
        changed.clear();
        for (Load l : waiting) l.release(); // 要素を持ち続ける利用者から、ビューの画像の読み手へ届かないように
        waiting.clear();
        dormant.clear();
        responsive.clear();
        moved = null;
        using.clear();
        isWaiting = false;
    }
}
