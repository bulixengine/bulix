package com.nishiyu.enderframelib.core.paint.software;

import com.nishiyu.enderframelib.core.paint.AnimatedValues;
import com.nishiyu.enderframelib.core.paint.LayerContext;
import com.nishiyu.enderframelib.core.paint.SceneWalker.Resolved;
import com.nishiyu.enderframelib.core.paint.emit.Clip;
import com.nishiyu.enderframelib.core.paint.emit.ClipPart;
import com.nishiyu.enderframelib.core.paint.emit.SoftShapes;
import com.nishiyu.enderframelib.core.paint.model.ClipChainPart;
import com.nishiyu.enderframelib.core.paint.model.ClipRect;
import com.nishiyu.enderframelib.core.paint.model.DisplayItem;
import com.nishiyu.enderframelib.core.paint.model.RenderMeta;
import com.nishiyu.enderframelib.core.raster.Matrix2D;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;

/**
 * 項目のクリップ（祖先の箱の切り取りの鎖をデバイス画素の部品にしたもの）を組む部品（M3b-4.28 で {@link SceneRasterizer} から切り出した）。
 * 持ち主（クリップを掛ける祖先の箱）の姿勢は、描いている項目・組んでいる中身の文脈（{@link #context}）から引く。
 *
 * <p>記憶は 2 つ: 項目ごとの覚え（項目の実体で引き、入力の列が別の実体になったら捨てる）と、同じフレームの中で同じクリップの元・同じ部品を
 * 持つ項目どうしの分け合い（フレームの頭で空にする）。どちらも持ち主の姿勢（{@link Resolved} の同一実体）が同じ間だけ使う。
 * 保持するスクロール層へ記録している間（{@link #recordOwner}）は、コンテナの切り取りを外して組むので記憶を使わない。
 */
final class ItemClips {
    private final CpuRaster raster;
    private final Matrix2D frame;
    private final boolean share;

    /** 描いている項目・組んでいる中身の文脈（クリップの持ち主はその文脈の祖先から引く。その間だけ）。 */
    private LayerContext context;
    /** 保持する層へ記録している間の、コンテナ（スクロール節の持ち主）の鍵。クリップの部品のうち、これが持ち主のものは外す。 */
    private String recordOwner;

    /** 項目ごとのクリップ（項目の実体で引く）。入力の列が別の実体になった（{@code SceneWalker#generation}）ら捨てる。 */
    private final IdentityHashMap<DisplayItem, ClipEntry> itemClips = new IdentityHashMap<>();
    private long clipGeneration = -1;
    /** クリップを持たない項目のクリップ（描画先の大きさごとに 1 つ。部品が無いので持ち主の前提も無い）。 */
    private Clip noClip;
    private boolean sawUnresolvedOwner;
    /**
     * 同じフレームの中で、同じクリップの元（{@link ClipRect} の同一実体）を持つ項目どうしで組んだクリップを分け合う（B12）。
     * 動く持ち主（アニメーション中の {@code overflow: hidden} の箱など）のクリップは、項目ごとの覚えが毎フレーム外れるので、
     * 以前は持ち主の下の項目の数だけ同じクリップを組み直していた。照合は項目ごとの覚えと同じ（持ち主の姿勢の同一性）。
     */
    private final IdentityHashMap<Object, SharedClip> frameClips = new IdentityHashMap<>();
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

    private record PartMemo(Resolved owner, ClipPart part, int w, int h) { }

    /** 項目のクリップの結果と、それを作ったときの前提（描画先の大きさ・持ち主の姿勢）。前提が同じ間は作り直さない。 */
    private static final class ClipEntry {
        Clip clip;
        String[] owner;
        Resolved[] ownerRes;
        int w, h;
        /** 持ち主の id があるのに見つからなかった（同じフレームの別の項目と分け合わない）。 */
        boolean unresolvedOwner;
    }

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
        if (!frameParts.isEmpty()) frameParts.clear();
    }

    void context(LayerContext ctx) { this.context = ctx; }

    void recordOwner(String owner) { this.recordOwner = owner; }

    /** 保持する層へ記録しているか。 */
    boolean recording() { return recordOwner != null; }

    long sharedClips() { return sharedClips; }

    /** 入力の列が別の実体になった（{@code generation} が変わった）ら項目ごとの覚えを捨てる。 */
    void sync(long generation) {
        if (clipGeneration != generation) {
            itemClips.clear();
            clipGeneration = generation;
        }
    }

    /**
     * 項目 {@code el} のクリップ。同じ列の間は項目ごとに覚え、持ち主の姿勢が同じ実体なら作り直さない。クリップを持たない項目は描画先の
     * 大きさだけで決まる 1 つを共有する。
     */
    Clip build(DisplayItem el, AnimatedValues anim) {
        RenderMeta m0 = el.meta();
        ClipRect cr0 = m0 != null ? m0.clipRect() : null;
        int tw = raster.targetWidth(), th = raster.targetHeight();
        if (cr0 == null && anim.clipData == null) {
            if (noClip == null || noClip.x1() != tw || noClip.y1() != th) noClip = finish(List.of());
            return noClip;
        }
        return build(el, cr0, anim, tw, th);
    }

    private Clip build(DisplayItem el, ClipRect cr, AnimatedValues anim, int tw, int th) {
        // cr が無く anim.clipData がある項目（補間の状態が覚えた項目のクリップの写し。文字・属性が変わるまで同じ）も項目ごとに覚える
        boolean recording = recordOwner != null; // 保持する層へ記録中は、コンテナの切り取りを外すので使い回しの覚えを使わない
        ClipEntry ce = itemClips.get(el);
        if (!recording && ce != null && ce.w == tw && ce.h == th && ownersUnchanged(ce.owner, ce.ownerRes)) return ce.clip;
        boolean sharing = share && !recording && cr != null;
        if (sharing) {
            SharedClip sc = frameClips.get(cr);
            if (sc != null && sc.w() == tw && sc.h() == th && ownersUnchanged(sc.owner(), sc.ownerRes())) {
                if (ce == null) { // 項目の覚えがあれば書き換えて使う（分け合うたびに作らない）
                    ce = new ClipEntry();
                    itemClips.put(el, ce);
                }
                ce.clip = sc.clip();
                ce.owner = sc.owner();
                ce.ownerRes = sc.ownerRes();
                ce.w = tw;
                ce.h = th;
                ce.unresolvedOwner = false;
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
            for (int ci = 0, cn = chain.size(); ci < cn; ci++) {
                ClipChainPart p = chain.get(ci);
                if (recording && recordOwner.equals(p.ownerId())) continue;
                addChainPart(parts, p);
            }
        } else if (cr != null) {
            if (!(recording && recordOwner.equals(cr.ownerId()))) addPart(parts, cr.toArray(), cr.ownerId());
        } else {
            addPart(parts, anim.clipData, null);
        }
        ce = new ClipEntry();
        ce.clip = finish(parts);
        ce.owner = ownerCount == 0 ? NO_OWNERS : java.util.Arrays.copyOf(ownerScratch, ownerCount);
        ce.unresolvedOwner = sawUnresolvedOwner;
        ce.ownerRes = ownerCount == 0 ? NO_OWNER_RES : java.util.Arrays.copyOf(ownerResScratch, ownerCount);
        ce.w = tw;
        ce.h = th;
        if (!recording) itemClips.put(el, ce);
        if (sharing && !ce.unresolvedOwner) {
            if (frameClips.size() >= 4096) frameClips.clear();
            frameClips.put(cr, new SharedClip(ce.clip, ce.owner, ce.ownerRes, ce.w, ce.h));
        }
        return ce.clip;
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

    /** 連鎖の部品 1 つ分（{@link #addPart} と同じ結果。同じフレームの同じ部品・同じ姿勢なら使い回す）。 */
    private void addChainPart(List<ClipPart> parts, ClipChainPart p) {
        if (!share || recordOwner != null) {
            addPart(parts, p.rectView(), p.ownerId(), p.radiiXView(), p.radiiYView());
            return;
        }
        int tw = raster.targetWidth(), th = raster.targetHeight();
        Resolved owner = p.ownerId() == null ? null : context.owner(p.ownerId());
        boolean found = owner != null || p.ownerId() == null;
        PartMemo memo = frameParts.get(p);
        if (memo != null && memo.owner() == owner && memo.w() == tw && memo.h() == th && found) {
            noteOwner(p.ownerId(), owner);
            parts.add(memo.part());
            return;
        }
        int before = parts.size();
        addPart(parts, p.rectView(), p.ownerId(), p.radiiXView(), p.radiiYView());
        // 持ち主の id があるのに見つからない部品は覚えない（後から現れると結果が変わる）
        if (parts.size() == before + 1 && found) {
            if (frameParts.size() >= 4096) frameParts.clear();
            frameParts.put(p, new PartMemo(owner, parts.get(before), tw, th));
        }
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
        Matrix2D pose = frame;
        Resolved owner = null;
        if (ownerId != null) {
            owner = context != null ? context.owner(ownerId) : null;
            if (owner != null) pose = owner.pose();
            else sawUnresolvedOwner = true;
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
        double[] b = deviceBounds(pose, rect[0], rect[1], rect[2], rect[3], scratchBounds4);
        float scale = (float) pose.meanScale();
        float reach = 0.5f / Math.max(scale, 0.01f) + 1e-3f;
        float mrx = SoftShapes.maxOf(rx), mry = SoftShapes.maxOf(ry);
        // 端末空間での「被覆率が 1 と分かっている内側」。軸平行の姿勢のときだけ（そうでなければ空）。
        double dev0 = Double.POSITIVE_INFINITY, dev1 = Double.POSITIVE_INFINITY;
        double dev2 = Double.NEGATIVE_INFINITY, dev3 = Double.NEGATIVE_INFINITY;
        if (pose.b() == 0.0 && pose.c() == 0.0) {
            double ax = pose.applyX(rect[0] + mrx + reach, 0), bx = pose.applyX(rect[2] - mrx - reach, 0);
            double ay = pose.applyY(0, rect[1] + mry + reach), by = pose.applyY(0, rect[3] - mry - reach);
            dev0 = Math.min(ax, bx) + 1e-3;
            dev1 = Math.min(ay, by) + 1e-3;
            dev2 = Math.max(ax, bx) - 1e-3;
            dev3 = Math.max(ay, by) - 1e-3;
        }
        parts.add(new ClipPart(inv, scale, rect[0], rect[1], rect[2], rect[3], rx, ry,
                (int) Math.floor(b[0]), (int) Math.floor(b[1]), (int) Math.ceil(b[2]), (int) Math.ceil(b[3]),
                rect[0] + mrx + reach, rect[1] + mry + reach, rect[2] - mrx - reach, rect[3] - mry - reach,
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
