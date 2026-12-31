package io.github.bulixengine.core.l4_paint.scene_building.scene_layer;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.box_tree.box_node.DomValues;
import io.github.bulixengine.core.l2_document.css.keyword_types.AnimationSpec;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementDefinition;
import io.github.bulixengine.core.l3_layout.constraint_space.UsedEdges;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ClipShape;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.AnchorScroll;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.CollapsedBorders;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.LayerEffects;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.MotionFrame;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.StackingKind;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.StickyConstraint;
import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.DrawOps;
import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.SceneRun;

/**
 * 不変の階層的描画シーンの節（Engine v3 BX-196。計画書 §3.4）。
 *
 * <p><b>親相対座標</b>: {@link #x}, {@link #y} は親のチャンク（または親の原点の箱）を基準としたスクロール 0・unstuck の相対位置。
 * 前の兄弟が伸びて動いただけの部分木は、同じ {@link SceneLayer} インスタンス（{@code ==}）のまま使い回される。</p>
 *
 * <p><b>3 つに分けて持つ</b>（BX-399C）: この型は絵（位置・大きさ・描画命令・子の並び・印）だけを持ち、位置を替えた複製（{@link #withPosition}）は
 * これだけを写す。変形・切り抜き・効果・重なりの順は、要る層だけが {@link LayerGroup} に持つ。箱と断片への参照は控え {@link LayerSource} が持ち、
 * シーンの組み立て・当たり判定・入力だけが {@link #source()} で引く（描画は解いた値だけを読む）。</p>
 *
 * <p><b>記憶の鍵</b>: 控えの断片と箱（最新の箱）の参照同一性 {@code (frag ==, box ==)} だけ。描く文脈は持たない。</p>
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
    /** 固定配置の子孫の包含ブロックになる（{@code ClipScope}）。 */
    public static final int FLAG_CONTAINS_FIXED = 1 << 1;
    /** 絶対配置の子孫の包含ブロックになる。 */
    public static final int FLAG_CONTAINS_ABSOLUTE = 1 << 2;
    public static final int FLAG_TEXT = 1 << 3;
    public static final int FLAG_INTERACTIVE = 1 << 4;
    public static final int FLAG_SCROLL_CONTAINER = 1 << 5;
    public static final int FLAG_CLIPS_X = 1 << 6;
    public static final int FLAG_CLIPS_Y = 1 << 7;
    public static final int FLAG_TOP_LAYER = 1 << 8;
    public static final int FLAG_CONTENT_VISIBILITY_AUTO = 1 << 9;
    public static final int FLAG_ANCHORED_BELOW = 1 << 10;
    /** 利用者が横・縦にスクロールできる（{@code overflow} が {@code scroll}・{@code auto}）。 */
    public static final int FLAG_USER_SCROLLS_X = 1 << 11;
    public static final int FLAG_USER_SCROLLS_Y = 1 << 17;
    public static final int FLAG_PROPAGATES_BLEND = 1 << 12;
    public static final int FLAG_WANTS_SCROLLBARS = 1 << 13;
    public static final int FLAG_IS_ORIGIN = 1 << 14;
    public static final int FLAG_ABSOLUTE = 1 << 15;
    public static final int FLAG_FIXED = 1 << 16;
    public static final int FLAG_DISPLAY_NONE = 1 << 18;
    /**
     * 自分を描く: 見えていて、枠の箱に面積があるか、大きさ 0 でも外側の影を描く（BX-313G。{@link #hasSelf}）。部分木の項目の数と、背景のフィルターを
     * 貼るか（{@code backdrop-filter} は見えない箱では効かない）が読む。子孫へ効果を渡すかは {@link #FLAG_HAS_NODE}。
     */
    public static final int FLAG_HAS_SELF = 1 << 19;
    public static final int FLAG_DYNAMIC_BOUNDS = 1 << 20;
    public static final int FLAG_COLLAPSED_TABLE = 1 << 21;
    /** 自身か子孫が {@code backdrop-filter} を持つ（BX-228。{@link DisplayScene#hasBackdropFilter} が根だけを見る）。 */
    public static final int FLAG_BACKDROP_BELOW = 1 << 22;
    /**
     * 自身か子孫が補間（アニメーション・遷移）を宣言している（BX-236）。宣言だけではカリングから外さない: 外すのは、property tree に曲線を
     * 持つ節から根まで（{@code MovingLayers}。BX-283）だけ（補間の始まりはスタイルの解決の段が決めるので、見えない節を組まない。BX-282）。
     */
    public static final int FLAG_DECLARES_MOTION = 1 << 23;
    /** 自身か子孫が {@code will-change} で層にする印（{@code transform}・{@code opacity} の系）を持つ（BX-297。{@code Layerization} が下りる足切り）。 */
    public static final int FLAG_HINTS_LAYER = 1 << 24;
    /** 自身が {@code will-change} で層にする印を持つ（BX-297。補間が無くても層割りの候補）。 */
    public static final int FLAG_OWN_LAYER_HINT = 1 << 25;
    /**
     * 自分の置いた流れの外の断片を、位置の基準（{@code OofBase}）つきで道の上の層へ通した（BX-313C）: たどる側はこの層の子の原点を {@code OofBases} に足す。
     */
    public static final int FLAG_PLACES_OOF_AWAY = 1 << 26;
    /**
     * 自分の節（錨）を出す: 自分を描く（{@link #FLAG_HAS_SELF}）か、大きさ 0 でも子孫へ効果・変形・補間を渡す（BX-313G。{@link #hasNode}）。
     * 走査が錨を組み、層の効果を掛けるかはこれで決める（以前は 1 つの印で兼ね、効果を持つ大きさ 0 の箱だけが影を描き、不透明度の有無で
     * 絵が変わった。効果だけの大きさ 0 の箱は自分を描く項目 2 つと数えて、子が 1 つでもグループの層を開いた）。
     */
    public static final int FLAG_HAS_NODE = 1 << 27;
    /** {@link #clip()} が古い {@code clip} の矩形（層を作らず、自分と子孫の切り抜きの列に足す。BX-323B の 5）。 */
    public static final int FLAG_CUTS_RECT = 1 << 28;
    /** スクロールバーを描かない（{@code scrollbar-width: none}）。 */
    public static final int FLAG_NO_SCROLLBARS = 1 << 29;
    /** 背景を子孫の文字の形で切る（{@code background-clip: text}）。 */
    public static final int FLAG_CLIPS_TEXT = 1 << 30;
    /** 自身が補間（アニメーション・遷移）を宣言している（{@link #FLAG_DECLARES_MOTION} は子孫も含む）。 */
    public static final int FLAG_ANIMATES = 1 << 31;
    /** {@link #motionMs} の、無限に続く補間。 */
    public static final int MOTION_FOREVER = Integer.MAX_VALUE;
    private static final StackingKind[] KINDS = StackingKind.values();

    /** 親（チャンク内はチャンク相対、それ以外は親の原点の箱基準）からの unstuck・スクロール 0 の相対位置と寸法。 */
    public final float x, y, w, h;
    /**
     * この層自身の描画の中身（行の断片と描画命令。BX-190・BX-203）。
     */
    private final DrawOps ops;
    public final SceneChildren children;
    private final LayerGroup group;
    private final LayerSource source;
    public final int flags;
    /** 自身の原点基準での部分木の包含矩形（カリング用）。 */
    public final float boundsMinX, boundsMinY, boundsMaxX, boundsMaxY;
    /** 文字色（ARGB。祖先の文字色の補間が届くか〔途中で色が変わらないか〕を走査が比べる）。 */
    public final int textColor;
    private final byte kind;
    private final byte propagated;
    /**
     * 部分木が描く項目の数の上限（0・1・2 は 2 つ以上。BX-322）: 自分の命令の数・子のチャンクの値の和。命令の外の項目（スクロールバー・重ねた枠線・
     * {@code ::backdrop}・マスク・キャンバスへ背景を譲る {@code html}/{@code body}）と、1 つでも同じ画素を 2 度塗りうる項目（文字・
     * {@code backdrop-filter} が貼る背景）は 2 と数える。不透明度の
     * グループを層にするか（項目が 1 つなら不透明度を項目に掛ける）をこの値で決め、走査が範囲で飛ばした項目の数に依らない（{@link #paintsMany}）。
     */
    final byte items;

    /** 解いた値から作る（{@code LayerMaker}）。{@code b} は部分木の包含矩形。 */
    public SceneLayer(float x, float y, float w, float h, DrawOps ops, SceneChildren children, LayerGroup group, LayerSource source, StackingKind kind,
               int flags, int propagatedLayers, int textColor, float[] b, int items) {
        this.x = x;
        this.y = y;
        this.w = w;
        this.h = h;
        this.ops = ops;
        this.children = children;
        this.group = group;
        this.source = source;
        this.kind = (byte) kind.ordinal();
        this.flags = flags;
        this.propagated = (byte) propagatedLayers;
        this.textColor = textColor;
        this.boundsMinX = b[0];
        this.boundsMinY = b[1];
        this.boundsMaxX = b[2];
        this.boundsMaxY = b[3];
        this.items = (byte) items;
    }

    private SceneLayer(SceneLayer src, float nx, float ny, LayerGroup group, LayerSource source, int flags) {
        this.x = nx;
        this.y = ny;
        this.w = src.w;
        this.h = src.h;
        this.ops = src.ops;
        this.children = src.children;
        this.group = group;
        this.source = source;
        this.kind = src.kind;
        this.flags = flags;
        this.propagated = src.propagated;
        this.textColor = src.textColor;
        this.boundsMinX = src.boundsMinX;
        this.boundsMinY = src.boundsMinY;
        this.boundsMaxX = src.boundsMaxX;
        this.boundsMaxY = src.boundsMaxY;
        this.items = src.items;
    }

    /** 座標だけを替えた浅い複製を返す（同じ位置なら {@code this} を返す。部分木・まとまりの性質・控えは共有）。 */
    public SceneLayer withPosition(float nx, float ny) {
        if (Float.compare(x, nx) == 0
                && Float.compare(y, ny) == 0) {
            return this;
        }
        return new SceneLayer(this, nx, ny, group, source, flags);
    }

    /** 流れの外の置き方（余白を替えた縁・{@code sticky} の動ける範囲・アンカーへの追従）を足した複製（{@code OofHosting}）。 */
    public SceneLayer hosted(UsedEdges edges, StickyConstraint sticky, AnchorScroll follow) {
        int f = flags | (follow != null ? FLAG_ANCHORED_BELOW | FLAG_DYNAMIC_BOUNDS : 0) | (sticky != null ? FLAG_DYNAMIC_BOUNDS : 0);
        LayerGroup g = sticky == null && follow == null && group == LayerGroup.PLAIN ? group : group.placed(sticky, follow);
        return new SceneLayer(this, x, y, g, source.withEdges(edges), f);
    }

    /** 控え（箱・断片・要素への戻り道）。シーンの組み立て・当たり判定・入力・問い合わせだけが引く（描画は引かない。{@link LayerSource}）。 */
    public LayerSource source() { return source; }

    // ---- まとまりの性質（LayerGroup） ----

    public Transform2D transform() { return group.transform; }
    public ClipShape clip() { return group.clip; }
    /**
     * 枠の箱（border-box）の角丸（{@code INSET}。層の左上が原点。半径は箱の寸法で縮めた外側の半径。角丸が無ければ null。BX-322 ⑥）: シーンが 1 度
     * だけ読み、描画（両方向を切る箱が子を切る内側の角丸 {@code InnerCorners}）・当たり判定（角の外は当たらない）・描き直す範囲（写し方の比較）が
     * 同じ値を読む。以前は描画が毎フレームスタイルから解き、当たり判定は矩形だけを見た。
     */
    public ClipShape corners() { return group.corners; }
    public LayerEffects effects() { return group.effects; }
    public StickyConstraint sticky() { return group.sticky; }
    /** スクロールコンテナ（および根）だけ: カリング範囲外でも回収すべき子孫の sticky 節。 */
    public SceneLayer[] stickyDescendants() { return group.stickyDescendants; }
    public AnchorScroll follow() { return group.follow; }
    /**
     * 枠線を重ねる表の描く形（{@link CollapsedBorders}。BX-310 ④）: 格子の辺ごとに勝った枠線の片。表の層だけが持ち（他は null）、子のブロックの段の
     * 後に描く。セルと表は自分の枠線を描かない（{@link LayerSource#collapsesBorders}）。
     */
    public CollapsedBorders tableBorders() { return group.tableBorders; }
    public StackingKind stackingKind() { return KINDS[kind]; }
    /**
     * 重なりの段の中の順の数（{@link #compareStackOrder}）。ふつうの層は {@code z-index} の整数（{@code auto} は 0）、Top Layer の層
     * （{@link #isTopLayer}）は対話状態が振った表示順の番号（{@code BoxNode#topLayer}。Top Layer では {@code z-index} は効かない。BX-313A）。
     */
    public int zIndex() { return group.zIndex; }
    /** {@code mask-image} の描画命令（マスクを持たない層と、描くものの無いマスクは null。後者は箱と子孫を描かない。{@link LayerEffects#masked}）。 */
    public DrawOps maskOps() { return group.maskOps; }
    /** {@code ::backdrop} の色と不透明度（Top Layer の層だけ。無ければ null）。 */
    public LayerGroup.Backdrop backdrop() { return group.backdrop; }
    /** 子孫の文字が継ぐ、自分の文字色のキーフレーム（無ければ null）。 */
    public AnimationSpec textColorAnimation() { return group.textColorAnimation; }
    /** 自分の文字色の遷移を宣言しているか（子孫の文字も一緒に変わる）。 */
    public boolean transitionsTextColor() { return group.transitionsTextColor; }

    /**
     * 節の錨（箱の変形・不透明度を持つ記録）の解決済みのキーフレーム（無ければ null）。動いている層の今の姿勢を解くとき（当たり判定・CSSOM）だけ
     * 読む（BX-282。キーフレームの値は箱の大きさで解いてあり、曲線は開始時刻だけを持つ）。
     */
    public AnimationSpec anchorAnimation() { return group.anchorAnimation; }

    /**
     * 補間を宣言した部分木の層が描き続けさせる長さ（ms。{@code SceneAnimations#until} が根から読む。BX-237B。無限に続くものがあれば
     * {@link #MOTION_FOREVER}）。補間を宣言した層の命令から、層を作るときに 1 度だけ求める。
     */
    public int motionMs() { return Math.max(group.motionMs, children.motionMs()); }

    // ---- 控えが答える解いた値 ----

    /**
     * 層の節の不透明な参照（{@link LayerSource#node}）。スクロール量を引く鍵と、前後の層を対にする鍵にだけ使い、中身は読まない。
     */
    public HtmlNode node() { return source.node(); }
    /** 層の断片を置いた箱の不透明な参照（行に出た箱は null）。前後の層を対にする鍵と、位置の基準の箱かの照合にだけ使う。 */
    public Object layoutBox() { return source.frag != null ? source.frag.box : null; }
    /** 層の補間の鍵（{@link MotionFrame#keyOf}。補間を持てない箱の層は 0）。 */
    public int motionKey() { return MotionFrame.keyOf(source.box); }
    /** 文書内の DOM 要素の数値 ID（{@link LayerSource#nodeId}）。 */
    public int nodeId() { return source.nodeId(); }
    /** 要素の定義（{@link LayerSource#def}）。 */
    public ElementDefinition def() { return source.def(); }
    /** 層の鍵（{@link LayerSource#key}）。 */
    public String key() { return source.key(); }
    /** 描画項目の整数鍵に使う節の番号（{@link LayerSource#paintHandle}）。 */
    public int paintHandle() { return source.paintHandle(); }
    public DomValues values() { return source.values(); }
    /** スクロールできる範囲。 */
    public float scrollWidth() { return source.scrollWidth; }
    public float scrollHeight() { return source.scrollHeight; }
    /** 使った縁（物理の辺）。 */
    public UsedEdges edges() { return source.edges; }

    /**
     * 子孫を全て枠の中に描くか（両方向を切る箱。包含矩形・描き直す範囲の窓・部分木の範囲が子孫へ下りない前提）。top layer の子孫を持つ層
     * （{@code LAYER_HOIST}）と通す列を受けた層（{@link LayerSource#routes}。通した流れの外の層は包含ブロックの切り抜きだけを受ける）は偽。
     */
    public boolean clipsDescendants() {
        return (flags & FLAG_CLIPS_X) != 0 && (flags & FLAG_CLIPS_Y) != 0 && (propagated & LAYER_HOIST) == 0 && source.routes == null;
    }

    /** 自分の置いた流れの外の断片を位置の基準つきで通したか（{@link #FLAG_PLACES_OOF_AWAY}。BX-313C）。 */
    public boolean placesOofAway() { return (flags & FLAG_PLACES_OOF_AWAY) != 0; }

    /**
     * 包含ブロックから通した流れの外の層が、この層の中（子孫）にあるか（{@link LayerSource#routes}。BX-313C）: その層は包含ブロックに従って動くので、この層が
     * スクロールコンテナでも中身を 1 つの節にまとめない。
     */
    public boolean passesOof() { return source.routes != null; }

    /** 部分木が 2 つ以上の項目を描きうるか（{@link #items}）。 */
    public boolean paintsMany() { return items >= 2; }

    /**
     * 自分の変形の前の包含矩形 {@code {minX, minY, maxX, maxY}}（自分からの座標。BX-297）: 枠・断片と命令の塗る範囲・子孫・フィルターの届く幅。
     * {@link #boundsMinX} ほかはこれに静的な変形で写した範囲を足したもの（カリング用）。保つ層の画素の大きさはこちら（変形は重ねるときに掛けるので、
     * 変形だけが変わっても画素の大きさが変わらない）。変形が無ければ包含矩形と同じ。
     */
    public float[] contentBounds() {
        float[] b = {boundsMinX, boundsMinY, boundsMaxX, boundsMaxY};
        if (group.transform != null) LayerMeasures.contentInto(b, null, ops, x, y, w, h, flags, runsFromSelf(), clipsDescendants(), children, group.effects);
        return b;
    }

    /**
     * 部分木（自分を含む）の層が持つ節の番号の範囲の下端（BX-237B。番号の無い層は数えない。無ければ {@code nodeLo() > nodeHi()}）。子の並びが
     * 包含矩形と同じく子から作って持つ値（{@link SceneChildren#nodeLo}）と自分の番号から求め、層ごとの欄は持たない。節から層を引く問い
     * （{@code SceneNodeSearch}）は番号を含まない部分木へ下りない（シーンごとの索引を作らない）。
     */
    public int nodeLo() {
        int lo = children.nodeLo(), nodeId = nodeId();
        return nodeId > 0 ? Math.min(nodeId, lo) : lo;
    }

    /** {@link #nodeLo} の上端。 */
    public int nodeHi() {
        return Math.max(nodeId(), children.nodeHi());
    }

    /** この層自身の描画命令（BX-190。座標は層自身か原点の節から。自分を描かない層は空）。 */
    public DrawOps ops() {
        return ops;
    }

    /** 親のスクロールコンテナ（または根）へ汲み上げる sticky 要素の列。 */
    SceneLayer[] bubbledStickies() {
        StickyConstraint sticky = group.sticky;
        if (stackingKind() == StackingKind.ROOT) return NO_LAYERS;
        if (isScrollContainer()) return sticky != null ? new SceneLayer[]{this} : NO_LAYERS;
        SceneLayer[] kids = children.collectStickies();
        if (sticky == null) return kids;
        if (kids.length == 0) return new SceneLayer[]{this};
        SceneLayer[] out = new SceneLayer[kids.length + 1];
        out[0] = this;
        System.arraycopy(kids, 0, out, 1, kids.length);
        return out;
    }

    /** 補間（アニメーション・遷移）を持つか（描く位置・形が時刻で動き得る。描くフレームのカリングは子孫を飛ばさない。BX-227）。 */
    public boolean animates() { return (flags & FLAG_ANIMATES) != 0; }

    public boolean anonymous() { return (flags & FLAG_ANONYMOUS) != 0; }

    /** 段組の列で切り出した断片の層か（同じ節の層が列ごとにある。BX-185）。 */
    public boolean columnSlice() { return source.columnSlice(); }
    public boolean isText() { return (flags & FLAG_TEXT) != 0; }

    /**
     * 断片（{@link DrawOps} の断片の欄）の座標がこの層自身からか（BX-173B）。断片から作ったブロックの文字の層（flex・grid の子の文字）だけが真で、
     * 層の位置に依らない値になり、鍵 {@code (断片 ==, 最新の箱 ==)} だけで使い回せる。それ以外の層（インラインの文字・インラインの箱）の断片は
     * 層の座標の原点（文字を並べたブロックの中の、塊の原点。{@code ScrollTree#childOriginX}）から数える。
     */
    public boolean runsFromSelf() { return (flags & FLAG_TEXT) != 0 && source.frag != null; }
    public boolean interactive() { return (flags & FLAG_INTERACTIVE) != 0; }
    public boolean isScrollContainer() { return (flags & FLAG_SCROLL_CONTAINER) != 0; }
    public boolean clipsX() { return (flags & FLAG_CLIPS_X) != 0; }
    public boolean clipsY() { return (flags & FLAG_CLIPS_Y) != 0; }
    public boolean cutsRect() { return (flags & FLAG_CUTS_RECT) != 0; }
    public boolean isTopLayer() { return (flags & FLAG_TOP_LAYER) != 0; }

    /**
     * 同じ重なりの段に集めた 2 つの層の順（負なら {@code a} が先に描かれ、当たり判定では後に問われる）。Top Layer の層はどの {@code z-index}
     * の層よりも後で、Top Layer の中は表示順の番号の昇順。ほかは {@code z-index} の昇順。描画（{@code SceneTraversal}）と当たり判定
     * （{@code HitScratch#sortZ}）が同じ規則で並べる（決定 DE）。同じ順の層は呼び手が文書の順を保つ（安定な並べ替え）。
     */
    public static int compareStackOrder(SceneLayer a, SceneLayer b) {
        boolean ta = a.isTopLayer(), tb = b.isTopLayer();
        if (ta != tb) return ta ? 1 : -1;
        return Integer.compare(a.zIndex(), b.zIndex());
    }
    public boolean contentVisibilityAuto() { return (flags & FLAG_CONTENT_VISIBILITY_AUTO) != 0; }
    public boolean anchoredBelow() { return (flags & FLAG_ANCHORED_BELOW) != 0; }
    public boolean backdropBelow() { return (flags & FLAG_BACKDROP_BELOW) != 0; }
    public boolean propagatesBlend() { return (flags & FLAG_PROPAGATES_BLEND) != 0; }
    public boolean wantsScrollbars() { return (flags & FLAG_WANTS_SCROLLBARS) != 0; }
    /** 利用者が横にスクロールできるか（{@code overflow-x} が {@code scroll}・{@code auto}）。バーの描画・当たり・ホイール・キーが読む（BX-345 ㉓）。 */
    public boolean userScrollsX() { return (flags & (FLAG_WANTS_SCROLLBARS | FLAG_USER_SCROLLS_X)) == (FLAG_WANTS_SCROLLBARS | FLAG_USER_SCROLLS_X); }
    /** {@link #userScrollsX} の縦。 */
    public boolean userScrollsY() { return (flags & (FLAG_WANTS_SCROLLBARS | FLAG_USER_SCROLLS_Y)) == (FLAG_WANTS_SCROLLBARS | FLAG_USER_SCROLLS_Y); }
    /** スクロールバーを描かないか（{@link #FLAG_NO_SCROLLBARS}）。 */
    public boolean hidesScrollbars() { return (flags & FLAG_NO_SCROLLBARS) != 0; }
    /** 背景を子孫の文字の形で切るか（{@link #FLAG_CLIPS_TEXT}）。 */
    public boolean clipsBackgroundToText() { return (flags & FLAG_CLIPS_TEXT) != 0; }
    /** 部分木が伝える描画の段（{@code LAYER_*} のビット）。 */
    public int propagatedLayers() { return propagated & 0xFF; }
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

    public boolean isCollapsedTable() { return (flags & FLAG_COLLAPSED_TABLE) != 0; }

    /** 使った縁（{@link #edges}）を持つ層か: 箱の断片を持つか、行に出たインラインの箱。{@code <br>} や、中身がブロックか float だけのインラインは持たない。 */
    public boolean hasUsedEdges() { return source.frag != null || ops().runCount() > 0; }

    public float bT() { return source.edges.bT(); }
    public float bR() { return source.edges.bR(); }
    public float bB() { return source.edges.bB(); }
    public float bL() { return source.edges.bL(); }
    public float pT() { return source.edges.pT(); }
    public float pR() { return source.edges.pR(); }
    public float pB() { return source.edges.pB(); }
    public float pL() { return source.edges.pL(); }
    public float mT() { return source.edges.mT(); }
    public float mR() { return source.edges.mR(); }
    public float mB() { return source.edges.mB(); }
    public float mL() { return source.edges.mL(); }

    /** 要素の属性 {@code name} の写しの値（無ければ null。ホストのツールチップ・音が読む。{@link #values}）。 */
    public String attr(String name) { return values().attr(name); }

    @Override
    public String toString() {
        return "SceneLayer[" + key() + " @" + x + "," + y + " " + w + "x" + h + "]";
    }
}
