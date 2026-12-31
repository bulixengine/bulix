package io.github.bulixengine.core.l2_document.box_tree.box_inputs;

import io.github.bulixengine.core.l2_document.box_tree.box_node.LayerImages;
import io.github.bulixengine.core.l2_document.box_tree.box_types.ViewImages;
import io.github.bulixengine.core.l2_document.css.property_values.shape_and_corner.ClipPath;
import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.ImageLayers;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.dom.dom_types.ChangeKind;
import io.github.bulixengine.core.l2_document.dom.document_context.ChangeLedger;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.svg.SvgReference;
import io.github.bulixengine.core.l2_document.svg.SvgSnapshot;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * 箱の組み立てが文書の中の参照（{@code clip-path: url(#id)}・{@code mask-image: url(#id)}）を解き、参照先が変わったときに参照する要素を
 * 作り直すための表（BX-323B ②。ビュー 1 つの {@code BoxTreeCompiler} が 1 つ持つ）。inline の {@code <svg>} の部分木が外の要素を引く id も同じ表で
 * 覚え、引いた要素が変われば {@code <svg>} を写し直させる。
 *
 * <p>id ごとに、前回解いた参照先の要素とその写し（{@link SvgReference}。同じ id を引く要素が共有する）と、引く要素の集合を覚える。凍結した台帳の
 * 変化が参照先の部分木に入るか、id の指す要素が替わったら（挿入・削除・{@code id} の付け替え）、写しを捨てて引く要素を作り直させる
 * （{@link #stale}）。台帳の節ごとに祖先を辿るので、費用は変化の数 × 深さと参照の id の数に比例し、文書の大きさに依らない。参照の無い文書は
 * 何もしない。</p>
 *
 * <p>写しが参照先の部分木の外から引いた要素（{@link SvgReference#outsideIds}。{@code <mask>} の中の {@code <use href="#icon">} など）も同じく
 * 見て、その部分木の変化・id の付け替えでも作り直させる。写しの中の要素のマスクの層が引く文書の外の画像はビューの画像の読み方から引き
 * （{@link #begin} の {@code images}）、画像が届いたら {@link #imageTargets} の参照先を台帳に載せて写し直させる。</p>
 */
public final class PaintReferences {

    /** id 1 つ: 前回の参照先と写し、引く要素。 */
    private static final class Entry {
        HtmlNode target;
        SvgReference ref;
        /** 写しが部分木の外から引いた id と、解いたときにその id が指していた要素（変化と付け替えを見る）。 */
        String[] outsideIds = NO_IDS;
        HtmlNode[] outside = NO_NODES;
        boolean resolved;
        final Set<HtmlNode> referrers = Collections.newSetFromMap(new IdentityHashMap<>());
    }

    private static final String[] NO_IDS = new String[0];
    private static final HtmlNode[] NO_NODES = new HtmlNode[0];

    private final Map<String, Entry> byId = new HashMap<>();
    private final Map<HtmlNode, String[]> byReferrer = new IdentityHashMap<>();
    private HtmlNode root;
    private StyleSource styles;
    private ViewImages views;
    private Function<String, SvgSnapshot.Image> images;
    /** 引く要素がこの数を超えたら、文書から外れた要素を掃いて次の閾を倍にする（外れた要素を覚え続けない。費用は均して 1 件あたり定数）。 */
    private int sweepAt = 64;

    /**
     * 組み立ての始め: 根とスタイルの解き方とビューの画像の読み方。全体を組む（{@code full}）・シートか画像の読み方が替わったなら写しを全て
     * 引き直す（内容が同じなら写しは前回の参照。{@link SvgReference#of}）。
     */
    public void begin(HtmlNode root, StyleSource styles, ViewImages views, boolean full) {
        this.root = root;
        if (full || this.styles == null || styles.sheet() != this.styles.sheet() || views != this.views) for (Entry e : byId.values()) e.resolved = false;
        this.styles = styles;
        if (views != this.views || images == null) {
            this.views = views;
            this.images = src -> ViewImages.externalImage(views, src);
        }
    }

    /**
     * 要素 {@code n}（スタイル {@code style}）の {@code clip-path} の参照先の写しを返し、{@code n} が引く id を覚え直す（参照を持たなくなった
     * 要素は外す）。{@code outside} は inline の {@code <svg>} の写しが部分木の外から引いた id（{@link io.github.bulixengine.core.l2_document.svg.SvgSnapshot#outsideIds}。
     * 引いた要素が変われば {@code <svg>} を作り直させる。無ければ null か空）。参照でない・{@code <clipPath>} でなければ null。
     */
    public SvgReference track(HtmlNode n, Style style, String[] outside) {
        String[] ids = merge(idsOf(style), outside);
        if (ids == null && byReferrer.isEmpty()) return null; // 参照の無い文書（大半）は表を引かない
        String[] old = ids == null ? byReferrer.remove(n) : byReferrer.put(n, ids);
        if (old != null) for (String id : old) if (ids == null || !contains(ids, id)) drop(id, n);
        if (ids == null) return null;
        for (String id : ids) entry(id).referrers.add(n);
        if (byReferrer.size() > sweepAt) sweep();
        String clip = style.visual.clipPath != null ? style.visual.clipPath.reference() : null;
        SvgReference r = clip != null ? resolve(clip) : null;
        return r != null && r.isClipPath() ? r : null;
    }

    /** id の指す要素の写し（{@code <clipPath>}・{@code <mask>} でなければ null）。同じ組み立ての間と、変わらない間は同じ写しを返す。 */
    public SvgReference resolve(String id) {
        Entry e = entry(id);
        if (!e.resolved) {
            e.target = root != null ? root.getElementById(id) : null;
            e.ref = SvgReference.of(e.target, styles.sheet(), () -> styles.svgContext(e.target), images, e.ref);
            e.outsideIds = e.ref != null ? e.ref.outsideIds() : NO_IDS;
            e.outside = new HtmlNode[e.outsideIds.length];
            for (int i = 0; i < e.outside.length; i++) e.outside[i] = root != null ? root.getElementById(e.outsideIds[i]) : null;
            e.resolved = true;
        }
        return e.ref;
    }

    /**
     * 凍結した台帳 {@code ledger} の変化と、規則かビューポートの変化で解き直す要素 {@code restyled} から、参照先が変わった id の写しを捨て、引く
     * 要素を {@code mark} へ渡す。参照先の部分木（自分を含む）と写しが部分木の外から引いた要素の部分木の変化と、それらの id の指す要素の入れ替わりを
     * 見る。{@code restyled} は参照先の祖先も見る（{@code clip-rule} などを継ぐ）。文書から外れた引く要素は忘れる。
     */
    public void stale(HtmlNode root, ChangeLedger ledger, List<HtmlNode> restyled, Consumer<HtmlNode> mark) {
        int frozen = ledger != null ? ledger.frozenSize() : 0;
        if (byId.isEmpty() || frozen == 0 && restyled.isEmpty()) return;
        Map<HtmlNode, List<Entry>> targets = new IdentityHashMap<>();
        for (Entry e : byId.values()) {
            if (e.target != null) targets.computeIfAbsent(e.target, k -> new ArrayList<>(1)).add(e);
            for (HtmlNode o : e.outside) if (o != null) targets.computeIfAbsent(o, k -> new ArrayList<>(1)).add(e);
        }
        List<Entry> moved = new ArrayList<>();
        if (!restyled.isEmpty()) {
            Set<HtmlNode> above = Collections.newSetFromMap(new IdentityHashMap<>());
            above.addAll(restyled);
            for (HtmlNode target : List.copyOf(targets.keySet())) {
                for (HtmlNode cur = target; cur != null; cur = cur.parent()) {
                    if (!above.contains(cur)) continue;
                    moved(targets, target, moved);
                    break;
                }
            }
            for (HtmlNode r : restyled) for (HtmlNode cur = r; cur != null && !targets.isEmpty(); cur = cur.parent()) moved(targets, cur, moved);
        }
        for (int i = 0; i < frozen; i++) {
            for (HtmlNode cur = ledger.frozenNode(i); cur != null && !targets.isEmpty(); cur = cur.parent()) moved(targets, cur, moved);
            if (!ledger.frozenIs(i, ChangeKind.RETURNED)) continue;
            HtmlNode back = ledger.frozenNode(i); // 外れて戻った部分木は、中のどこでも変わり得た（BX-386）
            for (Map.Entry<HtmlNode, List<Entry>> t : targets.entrySet()) {
                if (back.contains(t.getKey())) for (Entry e : t.getValue()) if (!moved.contains(e)) moved.add(e);
            }
        }
        for (Map.Entry<String, Entry> m : byId.entrySet()) {
            Entry e = m.getValue();
            if (!moved.contains(e) && (root.getElementById(m.getKey()) != e.target || outsideMoved(root, e))) moved.add(e);
        }
        for (Entry e : moved) {
            e.resolved = false;
            markReferrers(root, e, mark);
        }
    }

    /**
     * 文書の値（継ぐ字・ビューポート・コンテナ・カスタムプロパティ）を使う写しを、今の値で写し直し、変わったものを引く要素を {@code mark} へ渡す
     * （BX-399B）。写しの値は参照先の祖先のスタイルで決まり、参照先は箱を作らないので、変化が箱の組み立てから届かない。費用は、そうした参照の数と
     * 深さに比例する（使わない写しは聞かない）。
     */
    public void follow(HtmlNode root, Consumer<HtmlNode> mark) {
        List<Entry> moved = null;
        for (Map.Entry<String, Entry> m : byId.entrySet()) {
            Entry e = m.getValue();
            if (!e.resolved || e.ref == null || !e.ref.usesDocument()) continue;
            SvgReference before = e.ref;
            e.resolved = false;
            if (resolve(m.getKey()) == before) continue;
            if (moved == null) moved = new ArrayList<>();
            moved.add(e);
        }
        if (moved != null) for (Entry e : moved) markReferrers(root, e, mark);
    }

    /** 参照を引く要素を {@code mark} へ渡す（文書から外れた要素は忘れる）。 */
    private void markReferrers(HtmlNode root, Entry e, Consumer<HtmlNode> mark) {
        for (HtmlNode r : List.copyOf(e.referrers)) {
            if (under(r, root)) mark.accept(r);
            else forget(r);
        }
    }

    /** 参照先 {@code target} の id を {@code moved} へ移す。 */
    private static void moved(Map<HtmlNode, List<Entry>> targets, HtmlNode target, List<Entry> moved) {
        List<Entry> hit = targets.remove(target);
        if (hit != null) for (Entry e : hit) if (!moved.contains(e)) moved.add(e);
    }

    /** 写しが部分木の外から引いた id のどれかが、解いたときと別の要素を指すか。 */
    private static boolean outsideMoved(HtmlNode root, Entry e) {
        for (int i = 0; i < e.outsideIds.length; i++) if (root.getElementById(e.outsideIds[i]) != e.outside[i]) return true;
        return false;
    }

    /**
     * 中の要素のマスクの層が文書の外の画像を引く写しの参照先を {@code out} へ渡す（画像が届いたら台帳に載せ、{@link #stale} で写し直させる。
     * {@code V3Frame#imageLayerElements}）。
     */
    public void imageTargets(Consumer<HtmlNode> out) {
        for (Entry e : byId.values()) if (e.target != null && e.ref != null && e.ref.referencesImages()) out.accept(e.target);
    }

    private void sweep() {
        for (HtmlNode r : List.copyOf(byReferrer.keySet())) if (!under(r, root)) forget(r);
        sweepAt = Math.max(64, byReferrer.size() * 2);
    }

    private static boolean under(HtmlNode n, HtmlNode root) {
        for (HtmlNode cur = n; cur != null; cur = cur.parent()) if (cur == root) return true;
        return false;
    }

    private void forget(HtmlNode n) {
        String[] ids = byReferrer.remove(n);
        if (ids != null) for (String id : ids) drop(id, n);
    }

    private void drop(String id, HtmlNode n) {
        Entry e = byId.get(id);
        if (e != null && e.referrers.remove(n) && e.referrers.isEmpty()) byId.remove(id);
    }

    private Entry entry(String id) {
        return byId.computeIfAbsent(id, k -> new Entry());
    }

    /** スタイルが引く文書の中の id（{@code clip-path} と {@code mask-image} の層）。無ければ null。 */
    private static String[] idsOf(Style style) {
        ClipPath clip = style.visual.clipPath;
        ImageLayers mask = style.visual.maskImage;
        if (clip == null && mask == null) return null;
        String c = clip != null ? clip.reference() : null;
        List<String> out = null;
        if (c != null) (out = new ArrayList<>(2)).add(c);
        if (mask != null && LayerImages.hasUrl(mask)) {
            List<String> urls = new ArrayList<>(mask.size());
            mask.collectUrls(urls);
            for (String u : urls) {
                String id = LayerImages.fragment(u);
                if (id == null) continue;
                if (out == null) out = new ArrayList<>(2);
                if (!out.contains(id)) out.add(id);
            }
        }
        return out == null ? null : out.toArray(String[]::new);
    }

    /** 2 つの id の並びの和（重複を除く）。どちらも空なら null。 */
    private static String[] merge(String[] a, String[] b) {
        if (b == null || b.length == 0) return a;
        if (a == null) return b;
        List<String> out = new ArrayList<>(List.of(a));
        for (String id : b) if (!out.contains(id)) out.add(id);
        return out.toArray(String[]::new);
    }

    private static boolean contains(String[] ids, String id) {
        for (String s : ids) if (s.equals(id)) return true;
        return false;
    }
}
