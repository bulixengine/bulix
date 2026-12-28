package io.github.bulixengine.core.paint.scene;

import io.github.bulixengine.core.dom.element.ElementDefinition;
import io.github.bulixengine.core.dom.element.ElementRole;
import io.github.bulixengine.core.box.BoxNode;
import io.github.bulixengine.core.box.Display;
import io.github.bulixengine.core.box.DomValues;
import io.github.bulixengine.core.css.ComputedStyle;
import io.github.bulixengine.core.css.Style;
import io.github.bulixengine.core.css.model.AnimationSpec;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.layout.fragment.LayoutFragment;
import io.github.bulixengine.core.layout.fragment.TableBorders;
import io.github.bulixengine.core.layout.fragment.UsedEdges;
import io.github.bulixengine.core.paint.model.ClipShape;

/**
 * 不変の階層的描画シーンの節（Engine v3 M3b-2。計画書 §3.4）。
 *
 * <p><b>親相対座標</b>: {@link #x}, {@link #y} は親のチャンク（または親の原点の箱）を基準としたスクロール 0・unstuck の相対位置。
 * 前の兄弟が伸びて動いただけの部分木は、同じ {@link SceneLayer} インスタンス（{@code ==}）のまま使い回される。</p>
 *
 * <p><b>記憶の鍵</b>: {@link #frag} と {@link #box}（最新の箱）の参照同一性 {@code (frag ==, box ==)} だけ。描く文脈は持たない。</p>
 */
public final class SceneLayer {
    public static final SceneLayer[] NO_LAYERS = new SceneLayer[0];
    public static final SceneRun[] NO_RUNS = new SceneRun[0];

    // 伝播する描画層ビットマスク（propagatedLayers）
    public static final int LAYER_BLOCK = 1;
    public static final int LAYER_FLOAT = 1 << 1;
    public static final int LAYER_INLINE = 1 << 2;
    public static final int LAYER_NEG = 1 << 3;
    public static final int LAYER_POS0 = 1 << 4;
    public static final int LAYER_POSZ = 1 << 5;
    public static final int LAYER_AFTER = 1 << 6;
    public static final int LAYER_HOIST = 1 << 7;

    // 素性ビットフラグ（flags）
    public static final int FLAG_ANONYMOUS = 1;
    public static final int FLAG_TEXT = 1 << 3;
    public static final int FLAG_INTERACTIVE = 1 << 4;
    public static final int FLAG_SCROLL_CONTAINER = 1 << 5;
    public static final int FLAG_CLIPS_X = 1 << 6;
    public static final int FLAG_CLIPS_Y = 1 << 7;
    public static final int FLAG_TOP_LAYER = 1 << 8;
    public static final int FLAG_CONTENT_VISIBILITY_AUTO = 1 << 9;
    public static final int FLAG_ANCHORED_BELOW = 1 << 10;
    public static final int FLAG_BLEND_DESCENDANT = 1 << 11;
    public static final int FLAG_PROPAGATES_BLEND = 1 << 12;
    public static final int FLAG_WANTS_SCROLLBARS = 1 << 13;
    public static final int FLAG_IS_ORIGIN = 1 << 14;
    public static final int FLAG_ABSOLUTE = 1 << 15;
    public static final int FLAG_FIXED = 1 << 16;
    public static final int FLAG_Z_AUTO = 1 << 17;
    public static final int FLAG_DISPLAY_NONE = 1 << 18;
    /**
     * 自分を描く: 枠の箱に面積があるか、大きさ 0 でも外側の影を描く（M9-2G。{@link #hasSelf}）。描画命令の有無・描き直す範囲・部分木の項目の数が
     * 読む。子孫へ効果を渡すかは {@link #FLAG_HAS_NODE}。
     */
    public static final int FLAG_HAS_SELF = 1 << 19;
    public static final int FLAG_DYNAMIC_BOUNDS = 1 << 20;
    public static final int FLAG_COLLAPSED_TABLE = 1 << 21;
    /** 自身か子孫が {@code backdrop-filter} を持つ（M3b-4c-2b-3a。{@link DisplayScene#hasBackdropFilter} が根だけを見る）。 */
    public static final int FLAG_BACKDROP_BELOW = 1 << 22;
    /**
     * 自身か子孫が補間（アニメーション・遷移）を宣言している（M3b-4.26）。宣言だけではカリングから外さない: 外すのは、property tree に曲線を
     * 持つ節から根まで（{@link MovingLayers}。M3d-7）だけ（補間の始まりはスタイルの解決の段が決めるので、見えない節を組まない。M3d-6）。
     */
    public static final int FLAG_DECLARES_MOTION = 1 << 23;
    /** 自身か子孫が {@code will-change} で層にする印（{@code transform}・{@code opacity} の系）を持つ（M3g-11。{@link Layerization} が下りる足切り）。 */
    public static final int FLAG_HINTS_LAYER = 1 << 24;
    /** 自身が {@code will-change} で層にする印を持つ（M3g-11。補間が無くても層割りの候補）。 */
    public static final int FLAG_OWN_LAYER_HINT = 1 << 25;
    /**
     * 自分の置いた流れの外の断片を、位置の基準（{@link OofBase}）つきで道の上の層へ通した（M9-2C）: たどる側はこの層の子の原点を {@link OofBases} に足す。
     */
    public static final int FLAG_PLACES_OOF_AWAY = 1 << 26;
    /**
     * 自分の節（錨）を出す: 自分を描く（{@link #FLAG_HAS_SELF}）か、大きさ 0 でも子孫へ効果・変形・補間を渡す（M9-2G。{@link #hasNode}）。
     * 走査が錨を組み、層の効果を掛けるかはこれで決める（以前は 1 つの印で兼ね、効果を持つ大きさ 0 の箱だけが影を描き、不透明度の有無で
     * 絵が変わった。効果だけの大きさ 0 の箱は自分を描く項目 2 つと数えて、子が 1 つでもグループの層を開いた）。
     */
    public static final int FLAG_HAS_NODE = 1 << 27;
    /** {@link #clip} が古い {@code clip} の矩形（層を作らず、自分と子孫の切り抜きの列に足す。M9-3B の 5）。 */
    public static final int FLAG_CUTS_RECT = 1 << 28;

    // ---- 計画書 §3.4 データモデル ----
    /**
     * 文書内の DOM 要素の数値 ID（生成節・疑似要素は 0）。箱を作るときに写した番号（{@code BoxNode#number}。M9-3D・決定 DN）で、フレームを
     * 確定した後に節を外しても番号を振り直しても変わらない。
     */
    public final int nodeId;
    /** 親（チャンク内はチャンク相対、それ以外は親の原点の箱基準）からの unstuck・スクロール 0 の相対位置と寸法。 */
    public final float x, y, w, h;
    public final Transform2D transform;
    public final ClipShape clip;
    /**
     * 枠の箱（border-box）の角丸（{@code INSET}。層の左上が原点。半径は箱の寸法で縮めた外側の半径。角丸が無ければ null。M9-1 ⑥）: シーンが 1 度
     * だけ読み、描画（両方向を切る箱が子を切る内側の角丸 {@link InnerCorners}）・当たり判定（角の外は当たらない）・描き直す範囲（写し方の比較）が
     * 同じ値を読む。以前は描画が毎フレームスタイルから解き、当たり判定は矩形だけを見た。
     */
    public final ClipShape corners;
    public final LayerEffects effects;
    public final StickyConstraint sticky;
    /** スクロールコンテナ（および根）だけ: カリング範囲外でも回収すべき子孫の sticky 節。 */
    public final SceneLayer[] stickyDescendants;
    /**
     * この層自身の描画の中身（行の断片と描画命令。M3b-4a・4c-1b）。命令はコンストラクタの最後に {@link SceneEmitter#opsFor} が作る
     * （生成器は作っている層の断片を {@code OpList#runsOf} から読み、この欄を読まない。M3b-4c-1c で final にした）。
     */
    private final DrawOps ops;
    public final SceneChildren children;

    // ---- 入力・幾何・補助（問い合わせ・一時アダプタ・増分照合用） ----
    public final BoxNode box;
    public final LayoutFragment frag;
    /**
     * 層の DOM の節。生成した箱（疑似要素・マーカー・その中の文字・表の匿名の箱）の層は null（持ち主の要素は {@link #element()}、鍵は
     * {@link #key()}。M8-8 ②: 以前はシーンが持ち主の下に仮の節を作って繋いだ）。描画・当たり判定は中身を読まない不透明な参照で（M9-3D・
     * 決定 DN。番号・鍵は箱が写した値）、要素として使うのは入力を受け取る論理の側だけ。番号でなく参照を渡すので、番号を再利用した新しい
     * 要素と取り違えない。
     */
    public final HtmlNode node;
    /**
     * 層の要素の定義（箱が作るときに引いた {@code BoxNode#def}。M9-3C・決定 DM）。描画・当たり判定は要素の名前を読まず、これの欄を読む。
     * 生成した箱は文字なら {@code StandardElements#TEXT}、ほかは {@code StandardElements#GENERIC}。箱も節も無い層は {@code GENERIC}。
     */
    public final ElementDefinition def;
    /** 生成した箱の層の鍵（{@link SceneNodes#keyOf}。節のある層は null で、{@link #key()} が箱の写した鍵を読む）。 */
    private final String generatedKey;
    public final ComputedStyle style;
    public final Display display;
    /** 使った縁（物理の辺）。断片か行の箱の分が持つ値を写すだけで、縁の無い層は {@link UsedEdges#NONE}（M9-9A 手順 3）。 */
    public final UsedEdges edges;
    /**
     * 枠線を重ねる表の描く形（{@link CollapsedBorders}。M8-9 ④）: 格子の辺ごとに勝った枠線の片。表の層だけが持ち（他は null）、子のブロックの段の
     * 後に描く。セルと表は自分の枠線を描かない（{@link #collapsesBorders}）。
     */
    public final CollapsedBorders tableBorders;
    public final float scrollWidth, scrollHeight;
    /**
     * 断片の到達範囲（{@link io.github.bulixengine.core.layout.fragment.ScrollableOverflow#of} の値。断片の軸。求めなかった層は null）。
     * 層を使い回すとき、親が到達範囲を求め直しても使い回した子の中へ下りない（段組の列のように親の断片だけが毎フレーム新しくなる流れ）。
     */
    final float[] reach;
    public final AnchorScroll follow;
    public final StackingKind stackingKind;
    /**
     * 重なりの段の中の順の数（{@link #compareStackOrder}）。ふつうの層は {@code z-index} の整数（{@code auto} は 0）、Top Layer の層
     * （{@link #isTopLayer}）は対話状態が振った表示順の番号（{@code BoxNode#topLayer}。Top Layer では {@code z-index} は効かない。M9-2A）。
     */
    public final int zIndex;
    public final int flags;
    public final int propagatedLayers;
    /**
     * 通す列（M9-2 ①。{@link OofRoute}）: 包含ブロックとの間の重ねの文脈の層の子に置く流れの外の層へ、この層が受け渡した項（道の層と、置いた主の層
     * だけが持つ。無ければ null）。層の記憶の鍵の一部（§2.3）で、この層の {@code overflow} は通した層を切らない（{@link #clipsDescendants}）。
     */
    final OofRoute[] routes;
    /** 自身の原点基準での部分木の包含矩形（カリング用）。 */
    public final float boundsMinX, boundsMinY, boundsMaxX, boundsMaxY;
    /**
     * 補間を宣言した部分木の層が描き続けさせる長さ（ms。{@link SceneAnimations#until} が根から読む。M3b-4.27b。無限に続くものがあれば
     * {@link #MOTION_FOREVER}）。補間を宣言した層の命令から、層を作るときに 1 度だけ求める。
     */
    public final int motionMs;
    /**
     * 部分木が描く項目の数の上限（0・1・2 は 2 つ以上。M9-1）: 自分の命令の数・子のチャンクの値の和。毎フレーム作る項目（スクロールバー・重ねた枠線・
     * {@code ::backdrop}・マスク・命令を持たず毎フレーム描く箱・キャンバスへ背景を譲る {@code html}/{@code body}）は 2 と数える。不透明度の
     * グループを層にするか（項目が 1 つなら不透明度を項目に掛ける）をこの値で決め、走査が範囲で飛ばした項目の数に依らない（{@link #paintsMany}）。
     */
    final byte items;
    /** 節の錨（箱の変形・不透明度を持つ記録）の解決済みのキーフレーム（{@link #anchorAnimation}。層を作るときに 1 度だけ読む）。 */
    private final AnimationSpec anchorAnim;
    /** {@link #motionMs} の、無限に続く補間。 */
    public static final int MOTION_FOREVER = Integer.MAX_VALUE;

    SceneLayer(float x, float y, float w, float h,
               Transform2D transform, ClipShape clip, ClipShape corners, LayerEffects effects, StickyConstraint sticky,
               DrawOps ops, SceneChildren children, BoxNode box, LayoutFragment frag, HtmlNode node,
               ComputedStyle style, Display display,
               UsedEdges edges, CollapsedBorders tableBorders, float scrollWidth, float scrollHeight, float[] reach,
               SceneRun[] runs, AnchorScroll follow,
               StackingKind stackingKind, int zIndex, int flags, int propagatedLayers, OofRoute[] routes, SceneEmitter opsFrom) {
        this.nodeId = node != null && box != null ? box.number : 0;
        this.x = x;
        this.y = y;
        this.w = w;
        this.h = h;
        this.transform = transform;
        this.clip = clip;
        this.corners = corners;
        this.effects = effects;
        this.sticky = sticky;
        // 行に置かれた断片は描画の中身の列の先頭に詰める（M3b-4c-1b）。断片を渡すのは新しく作る層だけ（命令はまだ無い）
        DrawOps own = runs != null && runs.length > 0 ? DrawOps.ofRuns(runs) : ops != null ? ops : DrawOps.EMPTY;
        this.children = children != null ? children : SceneChildren.EMPTY;
        this.box = box;
        this.frag = frag;
        this.node = node;
        this.def = SceneNodes.defOf(box);
        this.generatedKey = node == null && box != null && box.generated() ? SceneNodes.keyOf(box) : null;
        this.style = style;
        this.display = display;
        this.edges = edges;
        this.tableBorders = tableBorders;
        this.scrollWidth = scrollWidth;
        this.scrollHeight = scrollHeight;
        this.reach = reach;
        this.follow = follow;
        this.stackingKind = stackingKind;
        this.zIndex = zIndex;
        boolean anchored = follow != null || this.children.anchoredBelow;
        boolean dynamic = follow != null || sticky != null || this.children.hasDynamicBounds;
        int given = flags & ~FLAG_HINTS_LAYER; // 子孫の印は今の子から決め直す（子を替えて作り直した層が古い印を持たない）
        int resolvedFlags = (anchored ? (given | FLAG_ANCHORED_BELOW) : given)
                | (dynamic ? FLAG_DYNAMIC_BOUNDS : 0)
                | (this.children.declaresMotion ? FLAG_DECLARES_MOTION : 0)
                | ((given & FLAG_OWN_LAYER_HINT) != 0 || this.children.hintsLayer ? FLAG_HINTS_LAYER : 0)
                | (box != null && TableBorders.collapses(box) ? FLAG_COLLAPSED_TABLE : 0)
                | ((effects != null && effects.hasBackdrop()) || this.children.backdropBelow ? FLAG_BACKDROP_BELOW : 0);
        this.flags = resolvedFlags;
        this.propagatedLayers = propagatedLayers;
        this.routes = routes;
        this.stickyDescendants = ((flags & FLAG_SCROLL_CONTAINER) != 0 || stackingKind == StackingKind.ROOT)
                ? this.children.collectStickies() : NO_LAYERS;

        // 命令は他の欄が全て決まった層から作る（作る間 ops() は null。生成器は断片を OpList から読む。包含矩形は読まない）
        this.ops = opsFrom != null ? opsFrom.opsFor(this, own) : own;
        // 包含矩形は塗る範囲（M3b-4c-2b-2c。描くフレームのカリングと当たり判定の足切り）: 枠・断片と命令の塗る範囲（影・字形の余白）・子孫。
        // 原点でない層の子は原点の節からの位置に並ぶので、自分の位置を引いて自分からの座標にする（断片と同じ）
        float[] b = opsFrom != null ? opsFrom.inkBounds() : new float[4];
        contentInto(b, opsFrom != null ? opsFrom.inkCursor() : null);
        // 静的な変形は、変形の前と後の範囲の和を包含矩形にする（M3b-4.26。以前は変形を持つ層をカリングから外していた。変形を描かない箱でも外さない）
        if (transform != null) unionTransformed(b, transform, w, h);
        this.boundsMinX = b[0];
        this.boundsMinY = b[1];
        this.boundsMaxX = b[2];
        this.boundsMaxY = b[3];
        int ownMotion = (resolvedFlags & FLAG_DECLARES_MOTION) != 0 ? ownMotionMs(this.ops, opsFrom != null ? opsFrom.inkCursor() : null) : 0;
        this.motionMs = Math.max(ownMotion, this.children.motionMs());
        this.anchorAnim = ownMotion != 0 ? firstAnchorAnimation(this.ops, opsFrom != null ? opsFrom.inkCursor() : null) : null;
        this.items = itemsOf(this);
    }

    /**
     * 子孫を全て枠の中に描くか（両方向を切る箱。包含矩形・描き直す範囲の窓・部分木の範囲が子孫へ下りない前提）。top layer の子孫を持つ層
     * （{@code LAYER_HOIST}）と通す列を受けた層（{@link #routes}。通した流れの外の層は包含ブロックの切り抜きだけを受ける）は偽。
     */
    public boolean clipsDescendants() {
        return (flags & FLAG_CLIPS_X) != 0 && (flags & FLAG_CLIPS_Y) != 0 && (propagatedLayers & LAYER_HOIST) == 0 && routes == null;
    }

    /** 自分の置いた流れの外の断片を位置の基準つきで通したか（{@link #FLAG_PLACES_OOF_AWAY}。M9-2C）。 */
    public boolean placesOofAway() { return (flags & FLAG_PLACES_OOF_AWAY) != 0; }

    /**
     * 包含ブロックから通した流れの外の層が、この層の中（子孫）にあるか（{@link #routes}。M9-2C）: その層は包含ブロックに従って動くので、この層が
     * スクロールコンテナでも中身を 1 つの節にまとめない。
     */
    public boolean passesOof() { return routes != null; }

    /** 部分木が 2 つ以上の項目を描きうるか（{@link #items}）。 */
    public boolean paintsMany() { return items >= 2; }

    private static byte itemsOf(SceneLayer l) {
        int n = 0;
        // 自分を描く箱だけが自分の項目を数える（節を出すだけの箱は錨の命令しか持たない。M9-2G）
        if (l.hasSelf()) n += l.ops.isEmpty() || l.def.role() == ElementRole.HTML || l.def.role() == ElementRole.BODY ? 2 : l.ops.count();
        if (l.wantsScrollbars() || l.tableBorders != null || (l.effects != null && l.effects.masked()) || l.backdrop() != null
                || (l.style != null && io.github.bulixengine.core.css.LayerBoxes.anyText(l.style.typed().visual.backgroundClip))) {
            n += 2; // background-clip: text の背景はマスクの文字と 2 つ以上の項目（M9-3B ②）
        }
        for (int k = 0; k < l.children.chunks.length && n < 2; k++) n += l.children.chunks[k].items;
        return (byte) Math.min(2, n);
    }

    /**
     * 自分の変形の前の包含矩形 {@code {minX, minY, maxX, maxY}}（自分からの座標。M3g-11）: 枠・断片と命令の塗る範囲・子孫・フィルターの届く幅。
     * {@link #boundsMinX} ほかはこれに静的な変形で写した範囲を足したもの（カリング用）。保つ層の画素の大きさはこちら（変形は重ねるときに掛けるので、
     * 変形だけが変わっても画素の大きさが変わらない）。変形が無ければ包含矩形と同じ。
     */
    public float[] contentBounds() {
        if (transform == null) return new float[]{boundsMinX, boundsMinY, boundsMaxX, boundsMaxY};
        float[] b = new float[4];
        contentInto(b, null);
        return b;
    }

    private void contentInto(float[] b, DrawOps.Cursor cursor) {
        b[0] = 0f; b[1] = 0f; b[2] = Math.max(0f, w); b[3] = Math.max(0f, h);
        this.ops.inkInto(cursor, b, runsFromSelf() ? 0f : -x, runsFromSelf() ? 0f : -y);
        if (!clipsDescendants() && this.children.chunks.length > 0) {
            float fx = (flags & FLAG_IS_ORIGIN) != 0 ? 0f : -x, fy = (flags & FLAG_IS_ORIGIN) != 0 ? 0f : -y;
            for (int k = 0; k < this.children.chunks.length; k++) {
                SceneChunk c = this.children.chunks[k];
                if (c.layers.length == 0) continue;
                float cx = this.children.chunkX[k] + fx, cy = this.children.chunkY[k] + fy;
                if (cx + c.minX < b[0]) b[0] = cx + c.minX;
                if (cy + c.minY < b[1]) b[1] = cy + c.minY;
                if (cx + c.maxX > b[2]) b[2] = cx + c.maxX;
                if (cy + c.maxY > b[3]) b[3] = cy + c.maxY;
            }
        }
        float reach = effects != null ? effects.filterReach() : 0f;
        b[0] -= reach;
        b[1] -= reach;
        b[2] += reach;
        b[3] += reach;
    }

    /**
     * 命令 {@code ops} の補間が描き続けさせる長さ（{@link #motionMs}。キーフレームは遅れ＋長さ×回数、遷移は長さに、それぞれ 50 ms を足す。
     * 無限に続けば {@link #MOTION_FOREVER}）。
     */
    static int ownMotionMs(DrawOps ops, DrawOps.Cursor c) {
        if (ops == null || ops.isEmpty()) return 0;
        if (c == null) c = new DrawOps.Cursor();
        long ext = 0;
        for (c.reset(ops); c.nextEntry(); ) { // 箱の変形・不透明度の補間は錨の記録が持つ
            AnimationSpec spec = c.animDef();
            if (spec != null && spec.durationMs() > 0 && !spec.frames().isEmpty()) {
                if (spec.infinite()) return MOTION_FOREVER;
                ext = Math.max(ext, spec.delayMs() + (long) Math.ceil(spec.durationMs() * spec.iterationCount()) + 50);
            }
            if (c.transitionDuration() > 0) ext = Math.max(ext, c.transitionDuration() + 50L);
        }
        return (int) Math.min(ext, MOTION_FOREVER - 1L);
    }

    /**
     * 範囲 {@code b}（自分からの座標）に、変形 {@code t} で写した範囲を足す。写し方は描画の姿勢と同じ {@code T(原点 + 移動) · R · skewX · S · T(-原点)}
     * （原点は枠の大きさに対する割合）で、4 隅の外接矩形を取る。
     */
    static void unionTransformed(float[] b, Transform2D t, float w, float h) {
        double ox = w * t.originX(), oy = h * t.originY();
        double rad = Math.toRadians(t.rotate()), cos = Math.cos(rad), sin = Math.sin(rad);
        double k = t.skew() != 0f ? Math.tan(Math.toRadians(t.skew())) : 0d;
        // 行列 R · skewX · S = [[cos, cos·k − sin], [sin, sin·k + cos]] · diag(sx, sy)
        double a = cos * t.sx(), bb = sin * t.sx(), c = (cos * k - sin) * t.sy(), d = (sin * k + cos) * t.sy();
        double ex = ox + t.tx(), ey = oy + t.ty();
        float x0 = b[0], y0 = b[1], x1 = b[2], y1 = b[3];
        for (int i = 0; i < 4; i++) {
            double px = ((i & 1) == 0 ? x0 : x1) - ox, py = ((i & 2) == 0 ? y0 : y1) - oy;
            float qx = (float) (ex + a * px + c * py), qy = (float) (ey + bb * px + d * py);
            if (!Float.isFinite(qx) || !Float.isFinite(qy)) continue;
            if (qx < b[0]) b[0] = qx;
            if (qy < b[1]) b[1] = qy;
            if (qx > b[2]) b[2] = qx;
            if (qy > b[3]) b[3] = qy;
        }
    }

    private SceneLayer(SceneLayer src, float nx, float ny, DrawOps ops) {
        this.nodeId = src.nodeId;
        this.x = nx;
        this.y = ny;
        this.w = src.w;
        this.h = src.h;
        this.transform = src.transform;
        this.clip = src.clip;
        this.corners = src.corners;
        this.effects = src.effects;
        this.sticky = src.sticky;
        this.stickyDescendants = src.stickyDescendants;
        this.ops = ops;
        this.children = src.children;
        this.box = src.box;
        this.frag = src.frag;
        this.node = src.node;
        this.def = src.def;
        this.generatedKey = src.generatedKey;
        this.style = src.style;
        this.display = src.display;
        this.edges = src.edges;
        this.tableBorders = src.tableBorders;
        this.scrollWidth = src.scrollWidth;
        this.scrollHeight = src.scrollHeight;
        this.reach = src.reach;
        this.follow = src.follow;
        this.stackingKind = src.stackingKind;
        this.zIndex = src.zIndex;
        this.flags = src.flags;
        this.propagatedLayers = src.propagatedLayers;
        this.routes = src.routes;
        this.boundsMinX = src.boundsMinX;
        this.boundsMinY = src.boundsMinY;
        this.boundsMaxX = src.boundsMaxX;
        this.boundsMaxY = src.boundsMaxY;
        this.motionMs = src.motionMs;
        this.anchorAnim = src.anchorAnim;
        this.items = src.items;
    }

    /** 座標だけを替えた浅い複製を返す（同じ位置なら {@code this} を返す。部分木は共有）。 */
    public SceneLayer withPosition(float nx, float ny) {
        if (Float.floatToRawIntBits(x) == Float.floatToRawIntBits(nx)
                && Float.floatToRawIntBits(y) == Float.floatToRawIntBits(ny)) {
            return this;
        }
        return new SceneLayer(this, nx, ny, ops);
    }

    /**
     * 部分木（自分を含む）の層が持つ節の番号の範囲の下端（M3b-4.27b。番号の無い層は数えない。無ければ {@code nodeLo() > nodeHi()}）。子の並びが
     * 包含矩形と同じく子から作って持つ値（{@link SceneChildren#nodeLo}）と自分の番号から求め、層ごとの欄は持たない。節から層を引く問い
     * （{@link SceneNodeSearch}）は番号を含まない部分木へ下りない（シーンごとの索引を作らない）。
     */
    public int nodeLo() {
        int lo = children.nodeLo();
        return nodeId > 0 ? Math.min(nodeId, lo) : lo;
    }

    /** {@link #nodeLo} の上端。 */
    public int nodeHi() {
        return Math.max(nodeId, children.nodeHi());
    }

    /** この層自身の描画命令（M3b-4a。座標は層自身か原点の節から。自分を描かない層は空）。 */
    public DrawOps ops() {
        return ops;
    }

    /** 親のスクロールコンテナ（または根）へ汲み上げる sticky 要素の列。 */
    SceneLayer[] bubbledStickies() {
        if (stackingKind == StackingKind.ROOT) return NO_LAYERS;
        if (isScrollContainer()) return sticky != null ? new SceneLayer[]{this} : NO_LAYERS;
        SceneLayer[] kids = children.collectStickies();
        if (sticky == null) return kids;
        if (kids.length == 0) return new SceneLayer[]{this};
        SceneLayer[] out = new SceneLayer[kids.length + 1];
        out[0] = this;
        System.arraycopy(kids, 0, out, 1, kids.length);
        return out;
    }

    /** 補間（アニメーション・遷移）を持つか（描く位置・形が時刻で動き得る。描くフレームのカリングは子孫を飛ばさない。M3b-4c-2b-2c）。 */
    public boolean animates() {
        return style != null && SceneLayerProps.hasAnimationOrTransition(style.typed().visual);
    }

    public boolean anonymous() { return (flags & FLAG_ANONYMOUS) != 0; }

    /** 段組の列の間の線（矩形 {x, y, w, h} を border-box 基準で 4 つずつ。無ければ null。M3c）。 */
    public float[] columnRules() { return frag != null ? frag.columnRules() : null; }

    /**
     * 段組の列で切り出した断片 {@code f} の、物理の辺 {上, 右, 下, 左} ごとの「残す」印（1 は残す、0 は切り口。{@code box-decoration-break: slice}）。
     * 前の断片から続く（{@code resumed}）なら論理の上の辺、次の断片へ続く（{@code continues}）なら論理の下の辺が切り口で、描画の出口が書字方向に
     * 従って物理の辺へ写す（M8-8 ⑤: 以前は断片が写した）。切り出した断片でなければ null。切り口の角丸を落とすのに読む（縁は断片が落としてある。{@link UsedEdges}）。
     */
    public static float[] sliceKeep(LayoutFragment f) {
        io.github.bulixengine.core.layout.fragment.BreakToken k = f == null || f.space == null ? null : f.space.breakToken();
        if (k == null || !k.isSlice()) return null;
        return io.github.bulixengine.core.layout.fragment.WritingModeConverter.physicalEdges(f.space.writingMode,
                k.resumed() ? 0 : 1, 1, k.continues() ? 0 : 1, 1);
    }

    /**
     * フォームの部品（input・select）の文字のベースライン（border-box の上端から）。レイアウトが断片に記録した最初のベースライン
     * （{@code Baselines#controlText}）で、描画と編集の重ね描きが書体の指標から縦の位置を決め直さずに読む（M8-8 ⑤）。縦書きの流れの断片は
     * 論理のブロックの軸の値なので持たない（NaN）。
     */
    public float textBaseline() {
        return frag == null || frag.space == null || io.github.bulixengine.core.css.WritingModes.isVertical(frag.space.writingMode)
                ? Float.NaN : frag.firstBaseline;
    }

    /** 段組の列で切り出した断片の層か（同じ節の層が列ごとにある。M3c）。 */
    public boolean columnSlice() { return frag != null && frag.space != null && frag.columnSlice(); }
    public boolean isText() { return (flags & FLAG_TEXT) != 0; }

    /**
     * 断片（{@link DrawOps} の断片の欄）の座標がこの層自身からか（M3b-5b）。断片から作ったブロックの文字の層（flex・grid の子の文字）だけが真で、
     * 層の位置に依らない値になり、鍵 {@code (断片 ==, 最新の箱 ==)} だけで使い回せる。それ以外の層（インラインの文字・インラインの箱）の断片は
     * 層の座標の原点（文字を並べたブロックの中の、塊の原点。{@link ScrollTree#childOriginX}）から数える。
     */
    public boolean runsFromSelf() { return (flags & FLAG_TEXT) != 0 && frag != null; }
    public boolean interactive() { return (flags & FLAG_INTERACTIVE) != 0; }
    public boolean isScrollContainer() { return (flags & FLAG_SCROLL_CONTAINER) != 0; }
    public boolean clipsX() { return (flags & FLAG_CLIPS_X) != 0; }
    public boolean clipsY() { return (flags & FLAG_CLIPS_Y) != 0; }
    public boolean cutsRect() { return (flags & FLAG_CUTS_RECT) != 0; }
    public boolean isTopLayer() { return (flags & FLAG_TOP_LAYER) != 0; }

    /**
     * 同じ重なりの段に集めた 2 つの層の順（負なら {@code a} が先に描かれ、当たり判定では後に問われる）。Top Layer の層はどの {@code z-index}
     * の層よりも後で、Top Layer の中は表示順の番号の昇順。ほかは {@code z-index} の昇順。描画（{@code SceneTraversal}）と当たり判定
     * （{@link HitScratch#sortZ}）が同じ規則で並べる（決定 DE）。同じ順の層は呼び手が文書の順を保つ（安定な並べ替え）。
     */
    public static int compareStackOrder(SceneLayer a, SceneLayer b) {
        boolean ta = a.isTopLayer(), tb = b.isTopLayer();
        if (ta != tb) return ta ? 1 : -1;
        return Integer.compare(a.zIndex, b.zIndex);
    }
    public boolean contentVisibilityAuto() { return (flags & FLAG_CONTENT_VISIBILITY_AUTO) != 0; }
    public boolean anchoredBelow() { return (flags & FLAG_ANCHORED_BELOW) != 0; }
    public boolean backdropBelow() { return (flags & FLAG_BACKDROP_BELOW) != 0; }
    public boolean propagatesBlend() { return (flags & FLAG_PROPAGATES_BLEND) != 0; }
    public boolean wantsScrollbars() { return (flags & FLAG_WANTS_SCROLLBARS) != 0; }
    /** 利用者が横にスクロールできるか（{@code overflow-x} が {@code scroll}・{@code auto}）。バーの描画・当たり・ホイール・キーが読む（M8-16 ㉓）。 */
    public boolean userScrollsX() { return wantsScrollbars() && style.facts().overflowX.userScrolls(); }
    /** {@link #userScrollsX} の縦。 */
    public boolean userScrollsY() { return wantsScrollbars() && style.facts().overflowY.userScrolls(); }
    public boolean isOrigin() { return (flags & FLAG_IS_ORIGIN) != 0; }
    public boolean isAbsolute() { return (flags & FLAG_ABSOLUTE) != 0; }
    public boolean isFixed() { return (flags & FLAG_FIXED) != 0; }
    public boolean displayNone() { return (flags & FLAG_DISPLAY_NONE) != 0; }
    /** 自分を描く（{@link #FLAG_HAS_SELF}）。 */
    public boolean hasSelf() { return (flags & FLAG_HAS_SELF) != 0; }
    /** 自分の節（錨）を出す（{@link #FLAG_HAS_NODE}）。 */
    public boolean hasNode() { return (flags & FLAG_HAS_NODE) != 0; }
    public boolean hasDynamicBounds() { return (flags & FLAG_DYNAMIC_BOUNDS) != 0; }
    public boolean declaresMotion() { return (flags & FLAG_DECLARES_MOTION) != 0; }

    /** 自身か子孫が {@code will-change} で層にする印を持つ（{@link #FLAG_HINTS_LAYER}）。 */
    public boolean hintsLayer() { return (flags & FLAG_HINTS_LAYER) != 0; }

    /** 自身が {@code will-change} で層にする印を持つ（{@link #FLAG_OWN_LAYER_HINT}）。 */
    public boolean ownLayerHint() { return (flags & FLAG_OWN_LAYER_HINT) != 0; }

    /**
     * 節の錨（箱の変形・不透明度を持つ記録）の解決済みのキーフレーム（無ければ null）。動いている層の今の姿勢を解くとき（当たり判定・CSSOM）だけ
     * 読む（M3d-6。キーフレームの値は箱の大きさで解いてあり、曲線は開始時刻だけを持つ）。
     */
    public AnimationSpec anchorAnimation() {
        return anchorAnim;
    }

    private static AnimationSpec firstAnchorAnimation(DrawOps ops, DrawOps.Cursor c) {
        if (ops == null || ops.isEmpty()) return null;
        if (c == null) c = new DrawOps.Cursor();
        for (c.reset(ops); c.nextEntry(); ) {
            if (c.isAnchor()) return c.animDef(); // 節の錨は層の命令の最初の錨
        }
        return null;
    }
    public boolean isCollapsedTable() { return (flags & FLAG_COLLAPSED_TABLE) != 0; }

    /** 枠線を重ねる表か、そのセルか（枠線は表の層の {@link #tableBorders} が描く）。 */
    public boolean collapsesBorders() { return isCollapsedTable() || frag != null && frag.space.usedBorders() != null; }

    /** 使った縁（{@link #edges}）を持つ層か: 箱の断片を持つか、行に出たインラインの箱。{@code <br>} や、中身がブロックか float だけのインラインは持たない。 */
    public boolean hasUsedEdges() { return frag != null || ops().runCount() > 0; }

    public float bT() { return edges.bT(); }
    public float bR() { return edges.bR(); }
    public float bB() { return edges.bB(); }
    public float bL() { return edges.bL(); }
    public float pT() { return edges.pT(); }
    public float pR() { return edges.pR(); }
    public float pB() { return edges.pB(); }
    public float pL() { return edges.pL(); }
    public float mT() { return edges.mT(); }
    public float mR() { return edges.mR(); }
    public float mB() { return edges.mB(); }
    public float mL() { return edges.mL(); }

    public DomValues values() {
        return box != null ? box.values : DomValues.NONE;
    }

    /** 置換要素の入力の写し（固有の大きさ・画像の候補。置換要素でなければ null。M9-3B ②）。 */
    public io.github.bulixengine.core.box.ReplacedInput replaced() { return box != null ? box.replaced() : null; }

    /** 要素の属性 {@code name} の写しの値（無ければ null。ホストのツールチップ・音が読む。{@link #values}）。 */
    public String attr(String name) { return values().attr(name); }

    public Style backdrop() {
        return box != null ? box.backdrop() : null;
    }

    /**
     * {@code empty-cells: hide} により背景・枠線・当たり判定を隠す、分離した枠線の表の空のセルか（CSS 2.2 §17.6.1.1。空かは整形の断片が
     * 決める: {@link LayoutFragment#hasNoContent}）。行・行グループの背景もこのセルの中には描かない（{@code TablePartBackground}）。
     */
    public boolean isEmptyCellHidden() {
        if (display == null || display.inner() != Display.Inner.TABLE_CELL || frag == null || collapsesBorders()) return false;
        if (style == null || style.typed().inheritedPaint.emptyCells != io.github.bulixengine.core.css.model.PropertyKeywords.EmptyCells.HIDE) return false;
        return frag.hasNoContent();
    }

    /**
     * 層の鍵（箱を作るときに写した節の鍵 {@code BoxNode#key()}。M9-3D: 以前は描くたびに生きた節の {@code key()} を読み、フレームを確定した後の
     * {@code id} の変更が古いフレームに現れた。生成した箱は持ち主の鍵と種類から決めた ID。どちらも無ければ空）。
     */
    public String key() {
        return node != null && box != null ? box.key() : generatedKey != null ? generatedKey : "";
    }

    /** 作者の {@code id}（箱を作るときに写した値。節の無い層・id の無い要素は空。拡張の描き手へ渡す。M6f-7F）。 */
    public String authorId() {
        return node != null && box != null ? box.authorId() : "";
    }

    /** 層の節が DOM に無い使い捨ての節（画像のマーカーの {@code img}）か（{@code BoxNode#virtualNode}。M9-3D）。 */
    public boolean virtualNode() {
        return node != null && box != null && box.virtualNode();
    }

    /**
     * 描画項目の整数鍵に使う節の番号（{@code BoxNode#paintHandle}。M9-3D。文書に繋がっていなかった節・生成した箱の層・節の無い層は 0 で、
     * 鍵は {@link #key()} の文字列から導く）。
     */
    public int paintHandle() {
        return node != null && box != null ? box.paintHandle() : 0;
    }

    /** 層が描く DOM の要素（節。生成した箱の層は持ち主の要素。当たり判定の対象・不活性の判定に使う）。 */
    public HtmlNode element() {
        return node != null ? node : box != null ? box.node : null;
    }

    @Override
    public String toString() {
        return "SceneLayer[" + key() + " @" + x + "," + y + " " + w + "x" + h + "]";
    }
}
