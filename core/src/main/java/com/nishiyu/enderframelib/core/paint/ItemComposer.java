package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.css.TransitionStarts;
import com.nishiyu.enderframelib.core.css.model.AnimationSpec;
import com.nishiyu.enderframelib.core.paint.model.ClipRect;
import com.nishiyu.enderframelib.core.paint.model.LayerSpec;
import com.nishiyu.enderframelib.core.paint.scene.DrawOps;
import com.nishiyu.enderframelib.core.paint.scene.MotionFrame;
import com.nishiyu.enderframelib.core.paint.scene.OpItem;

/**
 * 描画命令（{@link DrawOps}。使い回すカーソルで読む）に毎フレームの文脈（基準の位置・原点・祖先のクリップ・親の錨・祖先の文字色）を足して
 * 描く項目にし、走査の受け手（{@link SceneTraversal.Visitor}）へ渡す（M3b-4.24b。以前の一時アダプタの組み立て {@code OpComposer} を
 * 列でなく走査の受け手へ渡す形にした）。
 *
 * <p><b>項目は語から読む</b>（M3b-4.29）: 描く項目は命令の欄とメタの語を写した読み口 {@link OpItem} で、1 つを使い回す（受け手は呼び出しの間だけ
 * 読み、持ち続けるなら自分の読み口へ写す。{@link OpItem#copyFrom}）。項目の持ち主の節の鍵は組んでいる箱の節の鍵で、描画 ID はそれと命令の鍵から
 * 組む（M3b-4.30e。命令は ID の綴りを持たない）。メタ・付帯情報のオブジェクト・描画 ID の文字列・項目の
 * オブジェクトは作らない。節の錨は層の命令の列の錨の記録（描く命令に数えない。M3b-4.30a）から、使い回す錨（{@link WalkAnchor}）へ直接写す
 * （走査の中では錨ごとに別の実体で、走査をまたいで同じ実体を使う）。命令が自分で狭めたクリップは祖先のクリップへ積み直さず、命令の基準の位置と
 * 項目の原点と一緒に項目へ渡す（積むのは描画側のクリップの組み立て。影の形・グラデーションのずれも描画側が足す。M3b-4.30f。以前はここで積み直した
 * クリップを、読み口でずらした影の形・グラデーションを描くたびに作った）。</p>
 *
 * <p>座標を整数に丸めるのはここ 1 箇所だけ。命令の座標は基準（層自身か原点の節）からなので、基準の絶対位置から項目の原点
 * （自分の節・祖先の節・絶対）の整数の位置を引いた差を足してから、左右（上下）の辺を丸める。</p>
 *
 * <p>項目の親の錨（{@link WalkAnchor}）もここで決める: 箱の錨（{@link DrawOps#ANCHOR}）の親は、組んでいる箱の子の親の錨（自分の錨を出す
 * 祖先の箱か、スクロールの中身の節）。それ以外の項目の親は、同じ箱の組み立ての中で先に組んだ同じ ID の節（文字の影の層の錨・つまみの節）か、
 * 組んでいる箱の錨。錨の記録は描かず、錨として受け手へ渡す。</p>
 */
final class ItemComposer {
    private final DrawOps.Cursor cursor = new DrawOps.Cursor();
    /** 描く項目の読み口（使い回す）。 */
    private final OpItem item = new OpItem();

    /** 受け手と、これから組む項目がマスク画像の項目か（走査が決める）。 */
    SceneTraversal.Visitor out;
    boolean mask;
    /** 錨の ID → 組むときに足す移動量（走査が書く。最初の錨にだけ足して消す）。 */
    java.util.Map<String, float[]> moves;

    // ---- 1 つの箱を組み立てる間だけ使う ----
    private float layerX, layerY, originX, originY;
    private int selfX, selfY, nodeX, nodeY;
    private ClipRect frameClip;
    private String anchorParentId;
    private WalkBox textBox;
    private BoxAnimation textAnimator;
    private AnimationSpec textAnim;
    /** {@link #textAnim} を持つ祖先の補間の鍵（開始時刻はその節の曲線が持つ）。 */
    private int textAnimKey;
    private WalkBox self;
    private String selfKey;
    /** 今の層の節の補間の鍵（{@link MotionFrame#keyOf}）。 */
    private int selfMotion;
    private SceneTraversal.AnchorSlot anchorParent;
    /** 組んでいる箱の錨に載せる層の指定（無ければ null）。 */
    private LayerSpec selfSpec;
    /** 錨だけを組む（{@link #composeAnchor}）。 */
    private boolean anchorOnly;
    /** この組み立てで組んだ節の錨（同じ組み立ての中の項目の親を引く。数個。ID は文字列を作らずに錨の読み口と比べる）。 */
    private WalkAnchor[] nodeAnchors = new WalkAnchor[8];
    private int nodeCount;
    /** 使い回す錨（走査の中では錨ごとに別の実体。次の走査で同じ実体を使う。M3b-4.30a）。 */
    private WalkAnchor[] anchors = new WalkAnchor[16];
    private int anchorCount;
    /** 前の値を持っている錨の数（これより後ろの錨は空。{@link #beginWalk}）。 */
    private int anchorsHeld;
    /** 走査をまたいで持つ錨の数の上限（カリングしない走査で増えた分は放す）。 */
    private static final int KEEP_ANCHORS = 512;

    /** 原点からの座標で集めた命令（{@link OpList#beginFinal}）を、そのまま丸めて項目にする。{@code self} は組んでいる箱（無ければ null）。 */
    void composeFinal(OpList ops, WalkBox self) {
        clearNodes();
        setSelf(self, null);
        this.anchorParent = null;
        DrawOps.Cursor c = cursor.reset(ops.ops);
        while (c.nextEntry()) {
            WalkAnchor a = c.isAnchor() ? nextAnchor() : null;
            OpItem it = a != null ? a.own : item;
            c.load(it);
            place(it, c, 0f, 0f, 0, 0, it.metaClip(), null, null, selfKey, selfMotion);
            if (a != null) emitAnchor(a, c.flags());
            else emit(it);
        }
        setSelf(null, null);
    }

    /**
     * シーンの外の重ね描き（{@link OverlayOps}。原点からの整数の座標・親の錨もクリップも無い）を、項目にして {@code v} へ渡す（M3b-4.30b。
     * 以前は値の項目の列を {@code ListFrames} が渡した）。
     */
    void composeOverlay(DrawOps ops, SceneTraversal.Visitor v) {
        if (ops.isEmpty()) return;
        beginWalk();
        clearNodes();
        setSelf(null, null);
        this.anchorParent = null;
        SceneTraversal.Visitor saved = out;
        out = v;
        try {
            DrawOps.Cursor c = cursor.reset(ops);
            while (c.next()) {
                c.load(item);
                place(item, c, 0f, 0f, 0, 0, item.metaClip(), null, null, null, 0);
                out.item(item, null, false);
            }
        } finally {
            out = saved;
        }
    }

    /**
     * 毎フレーム層の局所座標で集めた命令（{@link OpList#beginLocal}）を項目にする。命令は層の整数の原点からなので、基準の位置はどちらも層の整数の原点。
     * {@code textBox} は祖先の文字色のアニメーションを解く文字の箱（無ければ null）。
     */
    void composeLocal(OpList ops, WalkBox node, ClipRect frameClip, String anchorParentId, SceneTraversal.AnchorSlot anchorParent,
                      WalkBox self, LayerSpec spec, WalkBox textBox, BoxAnimation animator) {
        begin(ops.originX, ops.originY, ops.originX, ops.originY, ops.originX, ops.originY, node, frameClip, anchorParentId,
                anchorParent, self, spec, textBox, animator);
        composeAll(cursor.reset(ops.ops));
        end();
    }

    /**
     * 層に記憶した命令（祖先を組み立てまで残したもの）を、箱 {@code box} の今の位置で項目にする。メタは語のまま読む（M3b-4.29）。
     *
     * @param node           {@link DrawOps#ORIGIN_NODE} の命令の原点にする祖先の節（無ければ絶対座標）
     * @param frameClip      箱のクリップ（命令のメタのクリップが null なら、これを継ぐ。null 可）
     * @param anchorParentId 箱の錨に入れる親の錨の ID（無ければ null）
     * @param anchorParent   箱の錨の親（無ければ null）
     * @param spec           箱の錨に載せる層の指定（無ければ null）
     */
    void composeLayer(DrawOps ops, WalkBox box, WalkBox node, ClipRect frameClip, String anchorParentId,
                      SceneTraversal.AnchorSlot anchorParent, LayerSpec spec, BoxAnimation animator) {
        WalkBox op = box.originParent();
        begin(box.x(), box.y(), op != null ? op.x() : 0f, op != null ? op.y() : 0f,
                Math.round(box.x()), Math.round(box.y()), node, frameClip, anchorParentId, anchorParent, box, spec, box, animator);
        composeAll(cursor.reset(ops));
        end();
    }

    /**
     * 記録を描く順に読み、描く命令は項目に、錨の記録は錨にして受け手へ渡す。{@code background-clip: text} の背景の項目
     * （{@link DrawOps#CLIP_TEXT}）が続く並びの直後に、走査が渡したマスクの文字（{@link #clipText}）を同じ親の錨で差し込む（M9-3B ②。走査器は
     * 並びを 1 つの層にまとめ、差し込んだ文字をその層のマスクにする）。マスクの文字が無ければ（文字の無い断片）その背景は描かない。
     */
    private void composeAll(DrawOps.Cursor c) {
        ClipTextMask mask = clipText;
        boolean run = false;
        WalkAnchor runParent = null;
        while (c.nextEntry()) {
            if (c.isAnchor()) {
                if (run) {
                    run = false;
                    mask.emit(runParent);
                }
                emitAnchor(composeInto(c, nextAnchor()), c.flags());
                continue;
            }
            OpItem it = compose(c, item);
            boolean ct = mask != null && (c.flags() & DrawOps.CLIP_TEXT) != 0;
            if (run && !ct) {
                run = false;
                mask.emit(runParent);
            }
            if (ct && mask.isEmpty()) continue;
            WalkAnchor parent = forcedParent != null ? forcedParent : parentOf(it);
            out.item(it, parent, this.mask);
            if (ct) {
                run = true;
                runParent = parent;
            }
        }
        if (run) mask.emit(runParent);
    }

    /** {@code background-clip: text} の箱の背景を切るマスクの文字（走査が箱を組む間だけ渡す。M9-3B ②）。 */
    interface ClipTextMask {
        /** マスクの文字が 1 つも無いか（文字の無い断片。背景を描かない）。 */
        boolean isEmpty();

        /** マスクの文字を、背景の並びと同じ親の錨 {@code parent} の項目にして受け手へ渡す。 */
        void emit(WalkAnchor parent);
    }

    /** 組んでいる箱の {@code background-clip: text} のマスク（無ければ null）。 */
    ClipTextMask clipText;
    /** 全ての項目の親の錨にする錨（{@link #composeMask} の間だけ。無ければ項目ごとに引く）。 */
    private WalkAnchor forcedParent;

    /**
     * {@code background-clip: text} のマスクの文字（{@code ops}。箱 {@code self} の局所座標、原点の節 {@code node}）を、親の錨 {@code parent}
     * のマスクの項目にして受け手 {@code v} へ渡す（M9-3B ②。背景の項目の組み立ての途中から呼ぶので、別の組み立て器で組む）。
     */
    void composeMask(OpList ops, WalkBox node, WalkBox self, WalkAnchor parent, SceneTraversal.Visitor v) {
        out = v;
        mask = true;
        forcedParent = parent;
        try {
            begin(ops.originX, ops.originY, ops.originX, ops.originY, ops.originX, ops.originY, node, null, null, null, self, null, null, null);
            composeAll(cursor.reset(ops.ops));
            end();
        } finally {
            forcedParent = null;
            mask = false;
            out = null;
        }
    }

    /**
     * 箱 {@code box} の錨だけを、描く前に組む（祖先の錨より先に描く {@code ::backdrop} の親。描くときは同じ錨を使う）。命令に錨が無ければ何もしない。
     */
    void composeAnchor(DrawOps ops, WalkBox box, WalkBox node, ClipRect frameClip, String anchorParentId,
                       SceneTraversal.AnchorSlot anchorParent, LayerSpec spec, BoxAnimation animator) {
        anchorOnly = true;
        try {
            WalkBox op = box.originParent();
            begin(box.x(), box.y(), op != null ? op.x() : 0f, op != null ? op.y() : 0f,
                    Math.round(box.x()), Math.round(box.y()), node, frameClip, anchorParentId, anchorParent, box, spec, box, animator);
            DrawOps.Cursor c = cursor.reset(ops);
            while (c.nextEntry()) {
                if (!c.isAnchor() || (c.flags() & DrawOps.ANCHOR) == 0) continue;
                WalkAnchor a = composeInto(c, nextAnchor());
                if (selfSpec != null) a.own.overrideLayer(selfSpec);
                a.parent = anchorParent != null ? anchorParent.anchor() : null;
                applyMove(a);
                box.setAnchor(a, true);
                break;
            }
            end();
        } finally {
            anchorOnly = false;
        }
    }

    private void setSelf(WalkBox box, LayerSpec spec) {
        self = box;
        selfKey = box != null && !box.key().isEmpty() ? box.key() : null;
        selfMotion = box != null ? box.motionKey() : 0;
        selfSpec = spec;
    }

    /** 使い回す錨を 1 つ取る（走査の中では錨ごとに別の実体）。 */
    private WalkAnchor nextAnchor() {
        if (anchorCount == anchors.length) anchors = java.util.Arrays.copyOf(anchors, anchorCount * 2);
        WalkAnchor a = anchors[anchorCount];
        if (a == null) a = anchors[anchorCount] = new WalkAnchor();
        anchorCount++;
        a.reuse();
        return a;
    }

    /** 錨の記録 {@code c} を錨 {@code a} の読み口へ組む。 */
    private WalkAnchor composeInto(DrawOps.Cursor c, WalkAnchor a) {
        compose(c, a.own);
        return a;
    }

    /**
     * 錨を親の錨と一緒に受け手へ渡す（クラスの説明の規則）: 箱の錨（{@link DrawOps#ANCHOR}）は、先に組んだ錨（{@code ::backdrop}）があればそれを、
     * 無ければ {@code fresh} を組んでいる箱の錨にする。ほかの錨（文字の影の層・スクロールの中身とつまみの節）は項目と同じ規則で親を引く。
     */
    private void emitAnchor(WalkAnchor fresh, int flags) {
        OpItem it = fresh.own;
        if ((flags & DrawOps.ANCHOR) != 0) {
            WalkAnchor a = self != null ? self.takeEarlyAnchor() : null;
            if (a == null) {
                if (selfSpec != null) it.overrideLayer(selfSpec);
                a = fresh;
                a.parent = anchorParent != null ? anchorParent.anchor() : null;
                applyMove(a);
            }
            if (self != null) self.setAnchor(a, false);
            addNode(a);
            out.anchor(a);
            return;
        }
        fresh.parent = parentOf(it);
        applyMove(fresh);
        addNode(fresh);
        out.anchor(fresh);
    }

    /** 項目を親の錨と一緒に受け手へ渡す。 */
    private void emit(OpItem it) {
        out.item(it, parentOf(it), mask);
    }

    /** 項目・錨の親の錨: 同じ組み立ての中で先に組んだ同じ ID の節か、組んでいる箱の錨（無ければ null）。 */
    private WalkAnchor parentOf(OpItem it) {
        String pid = it.parentId();
        if (pid == null) return null;
        for (int k = nodeCount - 1; k >= 0; k--) if (nodeAnchors[k].item.idIs(pid)) return nodeAnchors[k];
        return pid.equals(selfKey) ? self.anchor() : null;
    }

    private void applyMove(WalkAnchor a) {
        if (moves == null || moves.isEmpty()) return;
        // 移動は数個（スクロールの中身・つまみ）なので、錨の ID を組まずに比べる
        for (java.util.Iterator<java.util.Map.Entry<String, float[]>> i = moves.entrySet().iterator(); i.hasNext(); ) {
            java.util.Map.Entry<String, float[]> e = i.next();
            if (!a.item.idIs(e.getKey())) continue;
            i.remove();
            a.move(e.getValue()[0], e.getValue()[1]);
            return;
        }
    }

    private void addNode(WalkAnchor a) {
        if (nodeCount == nodeAnchors.length) nodeAnchors = java.util.Arrays.copyOf(nodeAnchors, nodeCount * 2);
        nodeAnchors[nodeCount++] = a;
    }

    /** 直前の組み立てで組んだ、ID が {@code id} の節の錨（無ければ null。組み立ての後、次の組み立てまで有効）。 */
    WalkAnchor lastNode(String id) {
        for (int k = nodeCount - 1; k >= 0; k--) if (nodeAnchors[k].item.idIs(id)) return nodeAnchors[k];
        return null;
    }

    private void clearNodes() {
        for (int i = 0; i < nodeCount; i++) nodeAnchors[i] = null;
        nodeCount = 0;
    }

    /** 次の組み立てまで残した節の錨を手放す（走査の終わり。錨そのものは次の走査の始まりまで有効なので、ここでは放さない）。 */
    void release() { clearNodes(); }

    /**
     * 使い回す錨を初めから使う（走査の始まり）。錨は走査の後も（走査器が層を閉じ終えるまで）親の錨として読まれうるので、
     * 走査の終わりではなく次の走査の始まりで切り替える。直前の走査で使った錨の値は次の走査が上書きする（前のシーンは走査器が比べる相手として
     * 持っているので、保持は増えない）。直前の走査で使わなかった錨（それより前の大きな走査の値）だけを空にする（全部を空にすると、使い回す錨への
     * 書き込みが毎フレーム増え、showcase の hover で交互 A/B +4% だった）。
     */
    void beginWalk() {
        for (int i = anchorCount; i < anchorsHeld; i++) anchors[i].release();
        anchorsHeld = anchorCount;
        anchorCount = 0;
        if (anchors.length > KEEP_ANCHORS) {
            anchors = java.util.Arrays.copyOf(anchors, KEEP_ANCHORS);
            anchorsHeld = Math.min(anchorsHeld, KEEP_ANCHORS);
        }
    }

    private void begin(float layerX, float layerY, float originX, float originY, int selfX, int selfY, WalkBox node,
                       ClipRect frameClip, String anchorParentId, SceneTraversal.AnchorSlot anchorParent, WalkBox self,
                       LayerSpec spec, WalkBox textBox, BoxAnimation textAnimator) {
        clearNodes();
        this.anchorParent = anchorParent;
        setSelf(self, spec);
        this.layerX = layerX;
        this.layerY = layerY;
        this.originX = originX;
        this.originY = originY;
        this.selfX = selfX;
        this.selfY = selfY;
        this.nodeX = node != null ? Math.round(node.x()) : 0;
        this.nodeY = node != null ? Math.round(node.y()) : 0;
        this.frameClip = frameClip;
        this.anchorParentId = anchorParentId;
        this.textBox = textBox;
        this.textAnimator = textAnimator;
        this.textAnim = null;
    }

    private void end() {
        frameClip = null;
        anchorParentId = null;
        textBox = null;
        textAnimator = null;
        textAnim = null;
        setSelf(null, null);
        anchorParent = null;
    }

    private OpItem compose(DrawOps.Cursor op, OpItem it) {
        int flags = op.flags();
        int rx, ry;
        switch (op.origin()) {
            case DrawOps.ORIGIN_SELF -> { rx = selfX; ry = selfY; }
            case DrawOps.ORIGIN_NODE -> { rx = nodeX; ry = nodeY; }
            default -> { rx = 0; ry = 0; }
        }
        boolean fromOrigin = (flags & DrawOps.BASE_ORIGIN_PARENT) != 0;
        float bx = fromOrigin ? originX : layerX, by = fromOrigin ? originY : layerY;
        op.load(it);
        // 命令が自分で狭めたクリップは積み直さず、祖先のクリップと別に渡す（描画側のクリップの組み立てが積む。M3b-4.30f）
        boolean meta = it.hasMeta();
        place(it, op, bx, by, rx, ry, meta ? frameClip : null, meta ? it.metaClip() : null,
                (flags & DrawOps.ANCHOR) != 0 ? anchorParentId : null, selfKey, selfMotion);
        if (!anchorOnly && (flags & DrawOps.INHERIT_TEXT_COLOR_ANIM) != 0 && textBox != null) {
            if (textAnim == null) {
                textAnimKey = 0;
                textAnim = ancestorTextColorAnimation(textBox, textAnimator, k -> textAnimKey = k);
            }
            it.overrideAnimation(textAnim, textAnimKey);
        }
        return it;
    }

    /**
     * 文字の色のアニメーションを祖先から継ぐ。{@code animation}・{@code transition} は継承されないが、祖先の {@code color} を補間すると継承した
     * 文字の色も一緒に変わる（CSS Animations 1 §3・CSS Transitions 1 §3）。文字は自分の箱を持たない（曲線を持たない）ので、色を継いだ祖先
     * （親の要素・疑似要素を含む）のうち文字色のキーフレームか遷移を宣言した最も近い箱の曲線を引く（M9-4 ②。以前はキーフレームだけを見て、
     * 文字色の遷移は要素の自分の文字にも届かず、画素は始めから目標の色だった）。途中の要素が自分の色を持っていれば、そこから先には届かない。
     * 返すのは祖先の文字色のキーフレーム（遷移だけなら空）で、{@code owner} へその祖先の補間の鍵を渡す。
     */
    static AnimationSpec ancestorTextColorAnimation(WalkBox text, BoxAnimation animator) {
        return ancestorTextColorAnimation(text, animator, null);
    }

    /** {@code owner} へ、アニメーションを持つ祖先の補間の鍵を渡す版（開始時刻はその祖先の曲線が持つ）。 */
    static AnimationSpec ancestorTextColorAnimation(WalkBox text, BoxAnimation animator, java.util.function.IntConsumer owner) {
        int inherited = text.style().typed().inheritedPaint.color;
        for (WalkBox a = text.paintParent(); a != null && a.style() != null; a = a.paintParent()) {
            com.nishiyu.enderframelib.core.css.Style as = a.style().typed();
            if (as.inheritedPaint.color != inherited) break;
            AnimationSpec anim = as.visual.animation != null || as.visual.animationName != null
                    ? animator.parseAnimationDef(a.style(), a.w(), a.h(), as.inheritedPaint.color, 0).withChannels(AnimationSpec.CH_COLOR)
                    : AnimationSpec.NONE;
            if (!anim.isEmpty() || transitionsColor(a.style())) {
                if (owner != null) owner.accept(a.motionKey());
                return anim;
            }
            WalkBox p = a.paintParent();
            if (p != null && p.style() != null && a.style().typed().inheritedPaint.color != p.style().typed().inheritedPaint.color) break;
        }
        return AnimationSpec.NONE;
    }

    /** 文字色の遷移の組の照合を、スタイル（不変の群）ごとに 1 度だけする置き場の鍵。 */
    private static final Object COLOR_TRANSITION = new Object();

    /** スタイル {@code style} が {@code color} の変化で遷移を始めるか（{@link TransitionStarts}。描画の側の始動判定と同じ 1 か所）。 */
    private static boolean transitionsColor(com.nishiyu.enderframelib.core.css.ComputedStyle style) {
        if (!TransitionStarts.declares(style.typed().visual)) return false;
        return style.paintMemoSelf(COLOR_TRANSITION, s -> TransitionStarts.startingFor(TransitionStarts.of(s.typed()), AnimationSpec.CH_COLOR, null, s.typed()) != null);
    }

    /**
     * 命令の座標を絶対座標（基準 {@code (bx, by)} を足す）にしてから項目の原点 {@code (rx, ry)} を引き、辺を丸めて項目に書く。祖先のクリップ
     * {@code clip} と命令が自分で狭めたクリップ {@code own}、基準と原点（描画側が自分のクリップ・影の形・グラデーションに足す）と、箱の錨の親の錨の
     * ID（メタを持つ錨だけ。メタの無い項目は付帯情報を持たない）も書く。
     */
    private static void place(OpItem it, DrawOps.Cursor op, float bx, float by, int rx, int ry, ClipRect clip, ClipRect own,
                              String parentId, String owner, int motionKey) {
        float x = op.x(), y = op.y();
        if (bx != 0f) x += bx;
        if (by != 0f) y += by;
        if (rx != 0) x -= rx;
        if (ry != 0) y -= ry;
        int left = Math.round(x);
        int top = Math.round(y);
        int width = Math.round(x + op.w()) - left;
        int height = Math.round(y + op.h()) - top;
        it.place(left, top, width, height, clip, own, bx, by, rx, ry, it.hasMeta() ? parentId : null, owner, motionKey);
        it.subpixelX(x - left);
    }
}
