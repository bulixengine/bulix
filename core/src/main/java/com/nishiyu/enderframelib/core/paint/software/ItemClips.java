package com.nishiyu.enderframelib.core.paint.software;

import com.nishiyu.enderframelib.core.paint.AnimatedValues;
import com.nishiyu.enderframelib.core.paint.LayerContext;
import com.nishiyu.enderframelib.core.paint.SceneWalker.Resolved;
import com.nishiyu.enderframelib.core.paint.emit.Clip;
import com.nishiyu.enderframelib.core.paint.emit.ClipPart;
import com.nishiyu.enderframelib.core.paint.emit.SoftShapes;
import com.nishiyu.enderframelib.core.paint.model.ClipChainPart;
import com.nishiyu.enderframelib.core.paint.model.ClipRect;
import com.nishiyu.enderframelib.core.paint.model.PaintItem;
import com.nishiyu.enderframelib.core.raster.Matrix2D;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;

/**
 * 項目のクリップ（祖先の箱の切り取りの鎖をデバイス画素の部品にしたもの）を組む部品（M3b-4.28 で {@link SceneRasterizer} から切り出した）。
 * 持ち主（クリップを掛ける祖先の箱）の姿勢は、描いている項目・組んでいる中身の文脈（{@link #context}）から引く。
 *
 * <p>記憶は、同じフレームの中で同じクリップの元・同じ部品を持つ項目どうしの分け合いだけ（フレームの頭で空にする。持ち主の姿勢〔{@link Resolved}
 * の同一実体〕が同じ間だけ使う）。項目ごとの覚えは M3b-4.29 で消した（項目は描くたびに組む読み口で、M3b-4.24b から当たっていなかった）。
 * 保持するスクロール層へ記録している間（{@link #recordOwner}）は、コンテナの切り取りを外して組むので記憶を使わない。
 *
 * <p><b>命令が自分で狭めたクリップ</b>（{@link PaintItem#ownClip}。M3b-4.30f）: 走査の読み口は祖先のクリップと別に、命令の基準の座標のまま渡すので、
 * ここで連鎖の 1 つずつを {@code (矩形 + 基準) − 原点} に直して祖先の連鎖の後ろに積む（以前は組み立てが積み直したクリップの値を描くたびに作った）。
 * 分け合いの鍵は自分のクリップの同一実体（命令の値なのでフレームをまたいで同じ）で、祖先のクリップの同一実体と基準・原点が同じときだけ使う。</p>
 */
final class ItemClips {
    private CpuRaster raster;
    private final Matrix2D frame;
    private final boolean share;

    /** 描いている項目・組んでいる中身の文脈（クリップの持ち主はその文脈の祖先から引く。その間だけ）。 */
    private LayerContext context;
    /** 保持する層へ記録している間の、コンテナ（スクロール節の持ち主）の鍵。クリップの部品のうち、これが持ち主のものは外す。 */
    private String recordOwner;
    /**
     * 保つ層（M3g）の画素へ描いている間: 持ち主が層の外（{@link LayerContext#OUTSIDE}）の部品と持ち主の無い部品を外す（祖先の切り抜きは層を
     * 重ねるときに掛ける）。持ち主の姿勢が層の局所なので、同じフレームの分け合いは使わない。
     */
    private boolean local;
    /**
     * 開いている一番内側の、重ねるときに祖先の切り抜きを掛ける効果の層（フィルター・背景のフィルター。M9-1 ①）の錨の連鎖（無ければ null）。項目の
     * 連鎖の頭がこれと同じ実体なら、その部品は層の中では掛けない（層が重ねるときに 1 度だけ掛ける。2 度掛けると縁の覆い率が 2 乗になる）。
     */
    private List<ClipChainPart> skip;

    /** クリップを持たない項目のクリップ（描画先の大きさごとに 1 つ。部品が無いので持ち主の前提も無い）。 */
    private Clip noClip;
    private boolean sawUnresolvedOwner;
    /**
     * 同じフレームの中で、同じクリップの元（{@link ClipRect} の同一実体）を持つ項目どうしで組んだクリップを分け合う（B12）。
     * 以前は持ち主の下の項目の数だけ同じクリップを組み直していた。照合は持ち主の姿勢の同一性。
     */
    private final IdentityHashMap<Object, SharedClip> frameClips = new IdentityHashMap<>();
    /** 同上で、命令が自分で狭めたクリップを持つ項目どうし（鍵は自分のクリップの同一実体。祖先のクリップ・基準・原点も照らす）。 */
    private final IdentityHashMap<ClipRect, OwnClip> ownClips = new IdentityHashMap<>();
    /** 同じフレームの中で、連鎖の部品（同一実体）と持ち主の姿勢が同じなら、組んだ部品（逆行列・デバイスの範囲）を使い回す（B12）。 */
    private final IdentityHashMap<ClipChainPart, PartMemo> frameParts = new IdentityHashMap<>();
    /** 診断: 同じフレームの別の項目が組んだクリップを使い回した回数（この描画器の累計）。 */
    private long sharedClips;

    // buildClip の作業表（持ち主の ID と姿勢。1 つのクリップの部品の数だけ）
    private String[] ownerScratch = new String[4];
    private Resolved[] ownerResScratch = new Resolved[4];
    private int ownerCount;
    /** buildClip が部品を集める作業用の一覧（finishClip が持ち続ける分は写す）。 */
    private final List<ClipPart> partsScratch = new ArrayList<>(4);
    private final double[] scratchBounds4 = new double[4];

    private static final String[] NO_OWNERS = new String[0];
    private static final Resolved[] NO_OWNER_RES = new Resolved[0];

    private record SharedClip(Clip clip, String[] owner, Resolved[] ownerRes, int w, int h) { }

    /** 自分のクリップを積んだクリップの分け合い（祖先のクリップ {@code frame}・基準 {@code (bx, by)}・原点 {@code (rx, ry)} が同じときだけ）。 */
    private record OwnClip(SharedClip shared, ClipRect frame, float bx, float by, int rx, int ry) { }

    /** 組んだ部品（自分のクリップの部品は、直した基準 {@code (bx, by)}・原点 {@code (rx, ry)} も照らす。祖先の連鎖の部品は 0）。 */
    private record PartMemo(Resolved owner, ClipPart part, int w, int h, float bx, float by, int rx, int ry) { }

    /** {@code frame} は CSS px → デバイス画素の姿勢（持ち主の無い部品に使う）、{@code share} は同じフレームでの分け合い（切り分け用）。 */
    ItemClips(CpuRaster raster, Matrix2D frame, boolean share) {
        this.raster = raster;
        this.frame = frame;
        this.share = share;
    }

    /** フレームの頭: 同じフレームの分け合いと記録の印を捨てる。 */
    void beginFrame() {
        recordOwner = null;
        if (!frameClips.isEmpty()) frameClips.clear();
        if (!ownClips.isEmpty()) ownClips.clear();
        if (!frameParts.isEmpty()) frameParts.clear();
    }

    void context(LayerContext ctx) { this.context = ctx; }

    /** 描く先（保つ層の段・層の画素。M3g-3）。クリップの外接と、クリップを持たない項目のクリップはこの大きさ。 */
    void target(CpuRaster raster) { this.raster = raster; }

    void recordOwner(String owner) { this.recordOwner = owner; }

    /** 開いている効果の層が重ねるときに掛ける祖先の連鎖（{@link #skip} の欄。null なら無し）。 */
    void skip(List<ClipChainPart> chain) { this.skip = chain; }

    /** 連鎖 {@code chain} の頭のうち、開いている効果の層が重ねるときに掛ける部品の数（{@link #skip} と同じ実体が続く数）。 */
    private int skipped(List<ClipChainPart> chain) {
        List<ClipChainPart> s = skip;
        if (s == null) return 0;
        int n = Math.min(s.size(), chain.size()), k = 0;
        while (k < n && chain.get(k) == s.get(k)) k++;
        return k;
    }

    /** 保つ層の画素へ描いている間か（クラスの {@link #local} の欄）。 */
    void local(boolean on) { this.local = on; }

    /** 保持する層へ記録しているか。 */
    boolean recording() { return recordOwner != null; }

    long sharedClips() { return sharedClips; }

    /**
     * 項目 {@code el} のクリップ。同じフレームの中で同じクリップの元を持つ項目どうしは、持ち主の姿勢が同じ実体なら分け合う。クリップを持たない
     * 項目は描画先の大きさだけで決まる 1 つを共有する。項目ごとには覚えない（項目は描くたびに組む使い回しの読み口で、実体で引けない。M3b-4.29）。
     */
    Clip build(PaintItem el, AnimatedValues anim) {
        ClipRect cr0 = el.clipRect();
        ClipRect own = el.ownClip();
        if (own != null && own.chain().isEmpty()) own = null; // 連鎖の無い自分のクリップは掛けない（以前の積み直しと同じ規則）
        int tw = raster.targetWidth(), th = raster.targetHeight();
        if (own != null) return buildOwn(cr0, own, el.opBaseX(), el.opBaseY(), el.opOriginX(), el.opOriginY(), tw, th);
        if (cr0 == null && anim.clipData == null) {
            if (noClip == null || noClip.x1() != tw || noClip.y1() != th) noClip = finish(List.of());
            return noClip;
        }
        return build(cr0, anim, tw, th);
    }

    /**
     * 祖先のクリップ {@code frame}（null 可）の連鎖の後ろに、命令が自分で狭めたクリップ {@code own}（命令の基準の座標）の連鎖を
     * {@code (矩形 + 基準) − 原点} に直して積んだクリップ（クラスの説明）。祖先のクリップが連鎖を持たなければ、祖先の合成した矩形は使わない
     * （以前の積み直しは祖先の連鎖に足したので、連鎖の無い祖先の矩形は落ちた）。
     */
    private Clip buildOwn(ClipRect frame, ClipRect own, float bx, float by, int rx, int ry, int tw, int th) {
        boolean recording = recordOwner != null;
        boolean sharing = share && !recording && !local && skip == null;
        if (sharing) {
            OwnClip oc = ownClips.get(own);
            if (oc != null && oc.frame() == frame && oc.bx() == bx && oc.by() == by && oc.rx() == rx && oc.ry() == ry) {
                SharedClip sc = oc.shared();
                if (sc.w() == tw && sc.h() == th && ownersUnchanged(sc.owner(), sc.ownerRes())) {
                    sharedClips++;
                    return sc.clip();
                }
            }
        }
        sawUnresolvedOwner = false;
        ownerCount = 0;
        List<ClipPart> parts = partsScratch;
        parts.clear();
        if (frame != null) {
            List<ClipChainPart> chain = frame.chain();
            for (int ci = skipped(chain), cn = chain.size(); ci < cn; ci++) {
                ClipChainPart p = chain.get(ci);
                if (recording && recordOwner.equals(p.ownerId())) continue;
                addChainPart(parts, p, 0f, 0f, 0, 0);
            }
        }
        List<ClipChainPart> chain = own.chain();
        for (int ci = 0, cn = chain.size(); ci < cn; ci++) {
            ClipChainPart p = chain.get(ci);
            if (recording && recordOwner.equals(p.ownerId())) continue;
            addChainPart(parts, p, bx, by, rx, ry);
        }
        Clip clip = finish(parts);
        if (sharing && !sawUnresolvedOwner) {
            if (ownClips.size() >= 4096) ownClips.clear();
            SharedClip sc = new SharedClip(clip, ownerCount == 0 ? NO_OWNERS : java.util.Arrays.copyOf(ownerScratch, ownerCount),
                    ownerCount == 0 ? NO_OWNER_RES : java.util.Arrays.copyOf(ownerResScratch, ownerCount), tw, th);
            ownClips.put(own, new OwnClip(sc, frame, bx, by, rx, ry));
        }
        return clip;
    }

    private Clip build(ClipRect cr, AnimatedValues anim, int tw, int th) {
        boolean recording = recordOwner != null; // 保持する層へ記録中は、コンテナの切り取りを外すので分け合わない
        boolean sharing = share && !recording && !local && cr != null && skip == null;
        if (sharing) {
            SharedClip sc = frameClips.get(cr);
            if (sc != null && sc.w() == tw && sc.h() == th && ownersUnchanged(sc.owner(), sc.ownerRes())) {
                sharedClips++;
                return sc.clip();
            }
        }
        sawUnresolvedOwner = false;
        ownerCount = 0;
        List<ClipPart> parts = partsScratch;
        parts.clear();
        if (cr != null && !cr.chain().isEmpty()) {
            List<ClipChainPart> chain = cr.chain();
            for (int ci = skipped(chain), cn = chain.size(); ci < cn; ci++) {
                ClipChainPart p = chain.get(ci);
                if (recording && recordOwner.equals(p.ownerId())) continue;
                addChainPart(parts, p, 0f, 0f, 0, 0);
            }
        } else if (cr != null) {
            if (!(recording && recordOwner.equals(cr.ownerId()))) addPart(parts, cr.toArray(), cr.ownerId());
        } else {
            addPart(parts, anim.clipData, null);
        }
        Clip clip = finish(parts);
        if (sharing && !sawUnresolvedOwner) {
            if (frameClips.size() >= 4096) frameClips.clear();
            frameClips.put(cr, new SharedClip(clip, ownerCount == 0 ? NO_OWNERS : java.util.Arrays.copyOf(ownerScratch, ownerCount),
                    ownerCount == 0 ? NO_OWNER_RES : java.util.Arrays.copyOf(ownerResScratch, ownerCount), tw, th));
        }
        return clip;
    }

    /**
     * グループの錨の祖先の切り抜き {@code cr}（{@link com.nishiyu.enderframelib.core.paint.SceneWalker.Group#clip}。null 可）のクリップ。持ち主の
     * 姿勢は層を開く項目の文脈 {@code at}（錨の子孫）から引く。外側の効果の層が掛ける頭の部品（{@link #skip}）は除く。部品が無ければ、または
     * 連鎖を持たない（層の中の項目の連鎖と照らせない）なら null（M9-1 ①）。
     */
    Clip group(ClipRect cr, LayerContext at) {
        if (cr == null || at == null || cr.chain().isEmpty()) return null;
        LayerContext prev = context;
        context = at;
        try {
            Clip c = build(cr, null, raster.targetWidth(), raster.targetHeight());
            return c.parts().isEmpty() ? null : c;
        } finally {
            context = prev;
        }
    }

    /** クリップを組んだときの持ち主の姿勢（{@link Resolved} の同一実体）が、組んでいる文脈の祖先で今も同じか。 */
    private boolean ownersUnchanged(String[] owner, Resolved[] ownerRes) {
        for (int k = 0; k < owner.length; k++) {
            if ((owner[k] == null ? null : context.owner(owner[k])) != ownerRes[k]) return false;
        }
        return true;
    }

    /**
     * {@code base} の部品に、箱 {@code rect}（{@code {x0, y0, x1, y1[, rx×4[, ry×4]]}}。持ち主 {@code ownerId} の姿勢で解く）で切る部品を
     * 足したクリップ（持ち主の記録は使わない）。文字の入力欄が自分の箱の外へ出さないときに使う。
     */
    Clip plusBox(Clip base, float[] rect, String ownerId) {
        List<ClipPart> parts = new ArrayList<>(base.parts());
        ownerCount = 0;
        addPart(parts, rect, ownerId);
        return finish(parts);
    }

    /** 連鎖 {@code cr} のうち持ち主が {@code owner} の部品だけで切るクリップ（スクロールの保持層の切り取り）。部品が無ければ null。 */
    Clip ownedBy(ClipRect cr, String owner) {
        List<ClipPart> parts = new ArrayList<>(1);
        if (cr != null && !cr.chain().isEmpty()) {
            for (ClipChainPart p : cr.chain()) {
                if (owner.equals(p.ownerId())) { ownerCount = 0; addPart(parts, p.rectView(), p.ownerId()); }
            }
        } else if (cr != null && owner.equals(cr.ownerId())) {
            ownerCount = 0; // 持ち主の記録は使わない
            addPart(parts, cr.toArray(), cr.ownerId());
        }
        return parts.isEmpty() ? null : finish(parts);
    }

    /**
     * 同じ空間（同じ逆行列・同じ倍率）で、別の部品の領域をすっかり含む直角のクリップは、重ねても何も変わらないので除く。
     * 入れ子の箱が同じ範囲で切るとき（親が直角・子が丸角など）に、GPU が受け取れる部品数（{@link com.nishiyu.enderframelib.core.paint.port.GpuSink#MAX_CLIPS}）を超えて、
     * 図形が CPU 層へ落ちるのを防ぐ。CPU の被覆率も部品の積なので、同じ縁を二重に掛けていた分（c²）が c になる以外は変わらない。
     */
    static List<ClipPart> dropRedundantSquareParts(List<ClipPart> parts) {
        int n = parts.size();
        if (n < 2) return parts;
        boolean[] drop = null;
        for (int i = 0; i < n; i++) {
            ClipPart a = parts.get(i);
            if (!isSquare(a)) continue;
            for (int j = 0; j < n; j++) {
                if (j == i || (drop != null && drop[j])) continue;
                ClipPart b = parts.get(j);
                if (!a.inv().equals(b.inv()) || Float.compare(a.scale(), b.scale()) != 0) continue;
                boolean contained = b.x0() >= a.x0() && b.y0() >= a.y0() && b.x1() <= a.x1() && b.y1() <= a.y1();
                if (!contained) continue;
                boolean same = b.x0() == a.x0() && b.y0() == a.y0() && b.x1() == a.x1() && b.y1() == a.y1();
                // 同じ矩形どうしの直角は、前にあるほうを残す（両方を落とさない）
                if (same && isSquare(b) && j > i) continue;
                if (drop == null) drop = new boolean[n];
                drop[i] = true;
                break;
            }
        }
        if (drop == null) return parts;
        List<ClipPart> kept = new ArrayList<>(n);
        for (int i = 0; i < n; i++) if (!drop[i]) kept.add(parts.get(i));
        return kept;
    }

    private static boolean isSquare(ClipPart p) {
        for (int k = 0; k < 4; k++) if (p.rx()[k] != 0f || p.ry()[k] != 0f) return false;
        return true;
    }

    private Clip finish(List<ClipPart> parts) {
        parts = dropRedundantSquareParts(parts);
        // 部品が 1 つ・0 個のクリップ（ほとんど）は小さい不変の一覧で持つ（可変の一覧と中の配列を作らない。部品の一覧は読むだけ）
        // 2 つ以上は不変の写しにする（呼び出し側の作業用の一覧を持ち続けない）
        parts = parts.isEmpty() ? List.of() : parts.size() == 1 ? List.of(parts.get(0)) : List.copyOf(parts);
        int x0 = 0, y0 = 0, x1 = raster.targetWidth(), y1 = raster.targetHeight();
        double ix0 = Double.NEGATIVE_INFINITY, iy0 = Double.NEGATIVE_INFINITY, ix1 = Double.POSITIVE_INFINITY, iy1 = Double.POSITIVE_INFINITY;
        for (int i = 0, n = parts.size(); i < n; i++) {
            ClipPart p = parts.get(i);
            x0 = Math.max(x0, p.bx0());
            y0 = Math.max(y0, p.by0());
            x1 = Math.min(x1, p.bx1());
            y1 = Math.min(y1, p.by1());
            ix0 = Math.max(ix0, p.dix0());
            iy0 = Math.max(iy0, p.diy0());
            ix1 = Math.min(ix1, p.dix1());
            iy1 = Math.min(iy1, p.diy1());
        }
        return new Clip(parts, x0, y0, x1, y1, ix0, iy0, ix1, iy1);
    }

    /**
     * 連鎖の部品 1 つ分（{@link #addPart} と同じ結果。同じフレームの同じ部品・同じ姿勢なら使い回す）。命令が自分で狭めたクリップの部品は、矩形を
     * {@code (矩形 + 基準 (bx, by)) − 原点 (rx, ry)} に直す（祖先の連鎖の部品は 0 を渡し、直さない）。
     */
    private void addChainPart(List<ClipPart> parts, ClipChainPart p, float bx, float by, int rx, int ry) {
        if (!share || recordOwner != null || local) {
            addShiftedPart(parts, p, bx, by, rx, ry);
            return;
        }
        int tw = raster.targetWidth(), th = raster.targetHeight();
        Resolved owner = p.ownerId() == null ? null : context.owner(p.ownerId());
        boolean found = owner != null || p.ownerId() == null;
        PartMemo memo = frameParts.get(p);
        if (memo != null && memo.owner() == owner && memo.w() == tw && memo.h() == th && found
                && memo.bx() == bx && memo.by() == by && memo.rx() == rx && memo.ry() == ry) {
            noteOwner(p.ownerId(), owner);
            parts.add(memo.part());
            return;
        }
        int before = parts.size();
        addShiftedPart(parts, p, bx, by, rx, ry);
        // 持ち主の id があるのに見つからない部品は覚えない（後から現れると結果が変わる）
        if (parts.size() == before + 1 && found) {
            if (frameParts.size() >= 4096) frameParts.clear();
            frameParts.put(p, new PartMemo(owner, parts.get(before), tw, th, bx, by, rx, ry));
        }
    }

    /** 部品 {@code p} を、矩形を {@code (矩形 + 基準) − 原点} に直して足す（基準・原点が 0 なら矩形そのまま。半径は直さない）。 */
    private void addShiftedPart(List<ClipPart> parts, ClipChainPart p, float bx, float by, int rx, int ry) {
        float[] r = p.rectView();
        if (bx == 0f && by == 0f && rx == 0 && ry == 0) {
            addPart(parts, r, p.ownerId(), p.radiiXView(), p.radiiYView());
            return;
        }
        if (r.length < 4) return;
        // 以前の組み立ての積み直しと同じ式（絶対座標に直してから原点を引く。浮動小数の丸めも同じ）
        float x0 = (r[0] + bx) - rx, y0 = (r[1] + by) - ry, x1 = (r[2] + bx) - rx, y1 = (r[3] + by) - ry;
        float[] prx = p.radiiXView(), pry = p.radiiYView();
        addPart(parts, x0, y0, x1, y1, p.ownerId(), prx != null ? prx : SceneRasterizer.ZERO4, pry != null ? pry : SceneRasterizer.ZERO4, r);
    }

    private void noteOwner(String id, Resolved owner) {
        if (ownerCount == ownerScratch.length) {
            ownerScratch = java.util.Arrays.copyOf(ownerScratch, ownerCount * 2);
            ownerResScratch = java.util.Arrays.copyOf(ownerResScratch, ownerCount * 2);
        }
        ownerScratch[ownerCount] = id;
        ownerResScratch[ownerCount++] = owner;
    }

    private void addPart(List<ClipPart> parts, float[] rect, String ownerId) {
        addPart(parts, rect, ownerId, null, null);
    }

    /** {@code preRx} / {@code preRy} は、{@code rect} の角の半径を先に分けたもの（読むだけ。null なら {@code rect} から作る）。 */
    private void addPart(List<ClipPart> parts, float[] rect, String ownerId, float[] preRx, float[] preRy) {
        if (rect == null || rect.length < 4) return;
        addPart(parts, rect[0], rect[1], rect[2], rect[3], ownerId, preRx, preRy, rect);
    }

    /**
     * 矩形 {@code (x0, y0, x1, y1)} の部品を足す。角の半径は {@code rect} が 4 値なら 0、{@code preRx}・{@code preRy} があればそれ（読むだけ）、
     * 無ければ {@code rect} の 4〜11 番から作る。
     */
    private void addPart(List<ClipPart> parts, float x0, float y0, float x1, float y1, String ownerId, float[] preRx, float[] preRy,
                         float[] rect) {
        Matrix2D pose = frame;
        Resolved owner = null;
        if (ownerId != null) {
            owner = context != null ? context.owner(ownerId) : null;
            if (owner == LayerContext.OUTSIDE) { // 保つ層の外の持ち主: 層を重ねるときに掛ける
                noteOwner(ownerId, owner);
                return;
            }
            if (owner != null) pose = owner.pose();
            else sawUnresolvedOwner = true;
        } else if (local) {
            return; // 持ち主の無い部品は根の座標（層の外）
        }
        noteOwner(owner != null ? ownerId : null, owner);
        Matrix2D inv = pose.invert();
        if (inv == null) return;
        float[] rx, ry;
        if (rect.length <= 4) {
            rx = SceneRasterizer.ZERO4;
            ry = SceneRasterizer.ZERO4;
        } else if (preRx != null && preRy != null) {
            rx = preRx;
            ry = preRy;
        } else {
            rx = new float[4];
            ry = new float[4];
            for (int i = 0; i < 4; i++) {
                rx[i] = rect.length > 4 + i ? rect[4 + i] : 0f;
                ry[i] = rect.length >= 12 ? rect[8 + i] : rx[i];
            }
        }
        double[] b = deviceBounds(pose, x0, y0, x1, y1, scratchBounds4);
        float scale = (float) pose.meanScale();
        float reach = 0.5f / Math.max(scale, 0.01f) + 1e-3f;
        float mrx = SoftShapes.maxOf(rx), mry = SoftShapes.maxOf(ry);
        // 端末空間での「被覆率が 1 と分かっている内側」。軸平行の姿勢のときだけ（そうでなければ空）。局所の内側が空（半径が半辺を超える
        // 薄い箱）なら空のまま（両端を入れ替えると箱の全体を覆う区間になる。min/max は裏返す姿勢のためだけ）
        double dev0 = Double.POSITIVE_INFINITY, dev1 = Double.POSITIVE_INFINITY;
        double dev2 = Double.NEGATIVE_INFINITY, dev3 = Double.NEGATIVE_INFINITY;
        float lx0 = x0 + mrx + reach, lx1 = x1 - mrx - reach, ly0 = y0 + mry + reach, ly1 = y1 - mry - reach;
        if (pose.b() == 0.0 && pose.c() == 0.0 && lx0 <= lx1 && ly0 <= ly1) {
            double ax = pose.applyX(lx0, 0), bx = pose.applyX(lx1, 0);
            double ay = pose.applyY(0, ly0), by = pose.applyY(0, ly1);
            dev0 = Math.min(ax, bx) + 1e-3;
            dev1 = Math.min(ay, by) + 1e-3;
            dev2 = Math.max(ax, bx) - 1e-3;
            dev3 = Math.max(ay, by) - 1e-3;
        }
        parts.add(new ClipPart(inv, scale, x0, y0, x1, y1, rx, ry,
                (int) Math.floor(b[0]), (int) Math.floor(b[1]), (int) Math.ceil(b[2]), (int) Math.ceil(b[3]),
                x0 + mrx + reach, y0 + mry + reach, x1 - mrx - reach, y1 - mry - reach,
                dev0, dev1, dev2, dev3));
    }

    /** 四隅を写した外接矩形 {@code {minX, minY, maxX, maxY}} を {@code out} に書く（割り当てなし）。 */
    static double[] deviceBounds(Matrix2D m, double x0, double y0, double x1, double y1, double[] out) {
        double ax = m.applyX(x0, y0), ay = m.applyY(x0, y0);
        double bx = m.applyX(x1, y0), by = m.applyY(x1, y0);
        double cx = m.applyX(x1, y1), cy = m.applyY(x1, y1);
        double dx = m.applyX(x0, y1), dy = m.applyY(x0, y1);
        out[0] = Math.min(Math.min(ax, bx), Math.min(cx, dx));
        out[1] = Math.min(Math.min(ay, by), Math.min(cy, dy));
        out[2] = Math.max(Math.max(ax, bx), Math.max(cx, dx));
        out[3] = Math.max(Math.max(ay, by), Math.max(cy, dy));
        return out;
    }
}
