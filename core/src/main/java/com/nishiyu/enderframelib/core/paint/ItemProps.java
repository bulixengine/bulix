package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.paint.scene.SceneLayer;
import com.nishiyu.enderframelib.core.css.CustomProperties;
import com.nishiyu.enderframelib.core.paint.model.PaintKeys;
import com.nishiyu.enderframelib.core.paint.scene.DrawOpsBuilder;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import com.nishiyu.enderframelib.core.paint.model.ShaderGradient;
import com.nishiyu.enderframelib.core.paint.model.*;
import static com.nishiyu.enderframelib.core.paint.BoxAnimation.applyTransitionEvents;
import com.nishiyu.enderframelib.core.paint.BoxAnimation.TransitionSpec;

/**
 * 項目の生成器が 1 つの要素の部品群に共通して付ける情報。DOM 由来の属性（{@code onclick}・{@code data-*}・書体）と、
 * 型付きの描画の付帯情報（親の錨・影・グラデーション・遷移など）を分けて持つ。部品を出すときに前者は {@code PaintItem#events}、後者は
 * 命令のメタの語へ直接入る（{@link #writeHints}。M3b-4.30d で付帯情報のオブジェクト {@code RenderHints} を消した）。
 */
final class ItemProps {

        private Map<String, String> ownAttrs;
        private String parentId;
        private long parentKey;
        private String title;
        private float shadowBlur;
        private ShadowShape shadowShape;
        private ShaderGradient shaderGradient;
        private boolean shaderGradientLocal;
        private boolean pointerEventsNone;
        private int transitionDelayMs;
        private String transitionEasing;
        private String transitionProperty;
        private float skew;
        private boolean relativeOrigin;
        private String fontFamily;
        private TextProps text;
        private ItemFigure figure;
        private com.nishiyu.enderframelib.core.paint.model.ImageRepeat imageRepeat;
        private com.nishiyu.enderframelib.core.paint.model.ObjectPosition objectPosition;
        /**
         * 前に出した項目の属性（無ければ null）。{@link #put} が前と同じ値を入れる限り、表を作らず「前と同じ」とだけ覚え
         * （{@link #pendingKeys}）、全部一致したら {@link #attrs()} が前の表をそのまま返す（hover のたびに属性の表を作り直さない。B9）。
         */
        private Map<String, String> candidateAttrs;
        private final String[] pendingKeys = new String[4];
        private int pendingCount;

        ItemProps() {
        }

        private ItemProps(Map<String, String> attrs, ItemProps src) {
            this.ownAttrs = attrs;
            this.parentId = src.parentId;
            this.parentKey = src.parentKey;
            this.title = src.title;
            this.shadowBlur = src.shadowBlur;
            this.shadowShape = src.shadowShape;
            this.shaderGradient = src.shaderGradient;
            this.shaderGradientLocal = src.shaderGradientLocal;
            this.pointerEventsNone = src.pointerEventsNone;
            this.transitionDelayMs = src.transitionDelayMs;
            this.transitionEasing = src.transitionEasing;
            this.transitionProperty = src.transitionProperty;
            this.skew = src.skew;
            this.relativeOrigin = src.relativeOrigin;
            this.fontFamily = src.fontFamily;
            this.text = src.text;
            this.figure = src.figure;
            this.imageRepeat = src.imageRepeat;
            this.objectPosition = src.objectPosition;
        }

        ItemProps reset() {
            this.ownAttrs = null;
            this.parentId = null;
            this.parentKey = 0L;
            this.title = null;
            this.shadowBlur = 0f;
            this.shadowShape = null;
            this.shaderGradient = null;
            this.shaderGradientLocal = false;
            this.pointerEventsNone = false;
            this.transitionDelayMs = 0;
            this.transitionEasing = null;
            this.transitionProperty = null;
            this.skew = 0f;
            this.relativeOrigin = false;
            this.fontFamily = null;
            this.text = null;
            this.figure = null;
            this.imageRepeat = null;
            this.objectPosition = null;
            this.candidateAttrs = null;
            this.pendingCount = 0;
            return this;
        }

        static ItemProps parent(String parentId) {
            return new ItemProps().parentId(parentId);
        }

        ItemProps copy() {
            materializePending();
            return new ItemProps(ownAttrs == null || ownAttrs.isEmpty() ? null : new HashMap<>(ownAttrs), this);
        }

        /** {@code src} と同じ属性・ヒントを借り受ける作業用複製（呼び出し元で {@code put} しないこと）。 */
        void copyFrom(ItemProps src) {
            src.materializePending();
            this.candidateAttrs = null;
            this.pendingCount = 0;
            this.ownAttrs = (src.ownAttrs == null || src.ownAttrs.isEmpty()) ? null : src.ownAttrs;
            this.parentId = src.parentId;
            this.parentKey = src.parentKey;
            this.title = src.title;
            this.shadowBlur = src.shadowBlur;
            this.shadowShape = src.shadowShape;
            this.shaderGradient = src.shaderGradient;
            this.shaderGradientLocal = src.shaderGradientLocal;
            this.pointerEventsNone = src.pointerEventsNone;
            this.transitionDelayMs = src.transitionDelayMs;
            this.transitionEasing = src.transitionEasing;
            this.transitionProperty = src.transitionProperty;
            this.skew = src.skew;
            this.relativeOrigin = src.relativeOrigin;
            this.fontFamily = src.fontFamily;
            this.text = src.text;
            this.figure = src.figure;
            this.imageRepeat = src.imageRepeat;
            this.objectPosition = src.objectPosition;
        }

        // --- DOM 由来の属性 ---

        /** 前の項目の属性を使い回す候補にする（この後の {@link #put} が前と同じなら表を作らない）。 */
        void reuseAttrs(Map<String, String> candidate) {
            this.candidateAttrs = candidate != null && !candidate.isEmpty() ? candidate : null;
        }

        /** 「前と同じ」とだけ覚えた {@code put} を、実際の表へ書く（表を持たねばならなくなったとき）。 */
        private void materializePending() {
            if (pendingCount == 0) return;
            int n = pendingCount;
            pendingCount = 0;
            if (ownAttrs == null) ownAttrs = new HashMap<>(8);
            for (int i = 0; i < n; i++) ownAttrs.put(pendingKeys[i], candidateAttrs.get(pendingKeys[i]));
        }

        private Map<String, String> ensureAttrs() {
            materializePending();
            if (ownAttrs == null) {
                ownAttrs = new HashMap<>(4);
            }
            return ownAttrs;
        }

        void put(String key, String value) {
            if (ownAttrs == null && candidateAttrs != null && pendingCount < pendingKeys.length
                    && value != null && value.equals(candidateAttrs.get(key)) && !pendingHas(key)) {
                pendingKeys[pendingCount++] = key;
                return;
            }
            ensureAttrs().put(key, value);
        }

        private boolean pendingHas(String key) {
            for (int i = 0; i < pendingCount; i++) if (pendingKeys[i].equals(key)) return true;
            return false;
        }

        String get(String key) {
            if (pendingCount > 0 && ownAttrs == null && pendingHas(key)) return candidateAttrs.get(key);
            if (ownAttrs != null) return ownAttrs.get(key);
            return null;
        }

        boolean containsKey(String key) {
            if (pendingCount > 0 && ownAttrs == null && pendingHas(key)) return true;
            return ownAttrs != null && ownAttrs.containsKey(key);
        }

        Map<String, String> attrs() {
            if (pendingCount > 0 && ownAttrs == null) {
                // 入れたものが全部前の表の項目で、数も合えば、前の表そのもの（作らない）
                if (pendingCount == candidateAttrs.size()) return candidateAttrs;
                materializePending();
            }
            if (ownAttrs != null && !ownAttrs.isEmpty()) {
                if (candidateAttrs != null && ownAttrs.equals(candidateAttrs)) return candidateAttrs;
                return ownAttrs;
            }
            return Map.of();
        }

        // --- 型付きの描画の付帯情報 ---

        /**
         * 付帯情報を命令の語へ書く組み立て器の欄 {@code h} へ写す（{@code h} の前の値は消す）。鍵を渡さなかった親の錨は ID から鍵を求める
         * （以前の付帯情報のオブジェクトを作るときと同じ規則）。
         */
        void writeHints(DrawOpsBuilder.Hints h) {
            long key = parentKey == 0L && parentId != null && !parentId.isEmpty() ? PaintKeys.keyOf(parentId) : parentKey;
            h.clear().parent(parentId, key).title(title).shadow(shadowBlur, shadowShape).shaderGradient(shaderGradient)
                    .pointerEventsNone(pointerEventsNone).transition(transitionDelayMs, transitionEasing, transitionProperty)
                    .skew(skew).relativeOrigin(relativeOrigin).fontFamily(fontFamily).text(text).figure(figure).imageRepeat(imageRepeat)
                    .objectPosition(objectPosition);
        }

        /** 変形・不透明度を引き継ぐ親の錨の ID（無ければ null）。 */
        String parentId() {
            return parentId;
        }

        ItemProps fontFamily(String family) {
            if (!java.util.Objects.equals(this.fontFamily, family)) {
                this.fontFamily = family;
            }
            return this;
        }

        /** 文字の型付きの指定（無ければ null）。 */
        TextProps text() {
            return text;
        }

        ItemProps text(TextProps props) {
            this.text = props;
            return this;
        }

        /** 部品の図形（項目の箱に相対。M9-3C ②）。 */
        ItemProps figure(ItemFigure f) {
            this.figure = f;
            return this;
        }

        /** 画像を格子に並べた 1 枚として描く（敷き詰めの背景。無ければ null。M9-3B）。 */
        ItemProps imageRepeat(com.nishiyu.enderframelib.core.paint.model.ImageRepeat r) {
            this.imageRepeat = r;
            return this;
        }

        /** 画像・キャンバス・動画の中身の置き場所（{@code object-position}。初期値なら null。M9-3B ②）。 */
        ItemProps objectPosition(com.nishiyu.enderframelib.core.paint.model.ObjectPosition p) {
            this.objectPosition = p == com.nishiyu.enderframelib.core.paint.model.ObjectPosition.CENTER ? null : p;
            return this;
        }

        ItemProps parentId(String id) {
            if (!java.util.Objects.equals(this.parentId, id)) {
                this.parentId = id;
                this.parentKey = 0L;
            }
            return this;
        }

        ItemProps parentId(String id, long key) {
            if (!java.util.Objects.equals(this.parentId, id) || this.parentKey != key) {
                this.parentId = id;
                this.parentKey = key;
            }
            return this;
        }

        ItemProps title(String title) {
            if (!java.util.Objects.equals(this.title, title)) {
                this.title = title;
            }
            return this;
        }

        ItemProps shadowBlur(float blur) {
            if (this.shadowBlur != blur) {
                this.shadowBlur = blur;
            }
            return this;
        }

        ItemProps shadowShape(ShadowShape shape) {
            if (!java.util.Objects.equals(this.shadowShape, shape)) {
                this.shadowShape = shape;
            }
            return this;
        }

        ItemProps shaderGradient(ShaderGradient gradient) {
            return shaderGradient(gradient, false);
        }

        ItemProps shaderGradient(ShaderGradient gradient, boolean local) {
            if (!java.util.Objects.equals(this.shaderGradient, gradient)) {
                this.shaderGradient = gradient;
            }
            this.shaderGradientLocal = local;
            return this;
        }

        boolean isShaderGradientLocal() {
            return shaderGradientLocal;
        }

        ItemProps pointerEventsNone() {
            if (!this.pointerEventsNone) {
                this.pointerEventsNone = true;
            }
            return this;
        }

        ItemProps relativeOrigin() {
            if (!this.relativeOrigin) {
                this.relativeOrigin = true;
            }
            return this;
        }

        ItemProps skew(float degrees) {
            if (this.skew != degrees) {
                this.skew = degrees;
            }
            return this;
        }

        ItemProps transition(int delayMs, String easing, String property) {
            if (this.transitionDelayMs != delayMs
                    || !java.util.Objects.equals(this.transitionEasing, easing)
                    || !java.util.Objects.equals(this.transitionProperty, property)) {
                this.transitionDelayMs = delayMs;
                this.transitionEasing = easing;
                this.transitionProperty = property;
            }
            return this;
        }

    static final String[] PASSTHROUGH_DATA_ATTRS = {
            "data-sound", "data-sound-pitch", "draggable", "data-count",
            "data-ghost-slot", "data-pan-zoom", "for", "tabindex"
    };

    private static final Object STYLE_HANDLERS = new Object();

    private static final String[] NO_HANDLERS = new String[0];

    /** スタイルの {@code on*} の名前（小文字）と値を {@code [名前, 値, 名前, 値, …]} で。 */
    private static String[] styleHandlersOf(SceneLayer box) {
        CustomProperties custom = box.style.typed().custom;
        if (custom == null) return NO_HANDLERS;
        java.util.List<String> out = null;
        for (Map.Entry<String, String> entry : custom.asMap().entrySet()) {
            String key = entry.getKey().toLowerCase(Locale.ROOT);
            if (key.startsWith("on")) {
                if (out == null) out = new java.util.ArrayList<>();
                out.add(key);
                out.add(entry.getValue());
            }
        }
        return out == null ? NO_HANDLERS : out.toArray(new String[0]);
    }

    static ItemProps populateForParts(ItemProps partsEvents, SceneLayer box, String id, TransitionSpec transSpec) {
        return populateForParts(partsEvents, box, id, transSpec, null);
    }

    /** @param prevAttrs 前に出した部品の属性（無ければ null）。同じ値なら属性の表を作り直さず使い回す。 */
    static ItemProps populateForParts(ItemProps partsEvents, SceneLayer box, String id, TransitionSpec transSpec,
                                      Map<String, String> prevAttrs) {
        partsEvents.reset();
        partsEvents.reuseAttrs(prevAttrs);
        long nodeKey = box.node != null ? PaintKeys.nodeKeyOf(box.node.paintHandle()) : 0L; // 生成した箱は節を持たない（鍵は文字列から）
        partsEvents.parentId(id, nodeKey);
        applyTransitionEvents(partsEvents, transSpec);
        String fontFamily = box.style.typed().inherited.fontFamily;
        if (fontFamily != null) partsEvents.fontFamily(fontFamily);
        partsEvents.text(PaintSupport.fontProps(box.style));
        Map<String, String> nodeAttrs = box.values().attrs();
        if (!nodeAttrs.isEmpty()) {
            if (nodeAttrs.containsKey("title")) partsEvents.title(nodeAttrs.get("title"));
            else if (nodeAttrs.containsKey("data-tooltip")) partsEvents.title(nodeAttrs.get("data-tooltip"));

            for (String attr : PASSTHROUGH_DATA_ATTRS) {
                if (nodeAttrs.containsKey(attr)) {
                    partsEvents.put(attr, nodeAttrs.get(attr));
                }
            }
        }

        // スクロールできる範囲は項目に載せない（ホイール・当たり判定・スクロールバーはシーンの層の値を読む。載せると中身が伸びるたびに
        // コンテナの命令が変わり、描き直す範囲が枠ごとになっていた。M3b-4.29）

        if (box.values().hasEventHandlers()) {
            nodeAttrs.forEach((k, v) -> {
                if (k != null && k.regionMatches(true, 0, "on", 0, 2)) {
                    partsEvents.put(k.toLowerCase(Locale.ROOT), v);
                }
            });
        }
        // スタイルの on* は算出スタイルだけで決まる。全プロパティを走査するので、スタイルごとに 1 回だけ集める
        String[] styleHandlers = (String[]) box.style.paintMemo(STYLE_HANDLERS, k -> styleHandlersOf(box));
        for (int i = 0; i < styleHandlers.length; i += 2) partsEvents.put(styleHandlers[i], styleHandlers[i + 1]);

        if (box.def.clickActivated() && !partsEvents.containsKey("onclick")) {
            partsEvents.put("onclick", id);
        }
        if (box.def.forwardsClick() && box.values().attrs().containsKey("for") && !partsEvents.containsKey("onclick")) {
            partsEvents.put("onclick", "label_for:" + box.values().attrs().get("for"));
        }
        return partsEvents;
    }

    static ItemProps forPassiveBorder(String id, TransitionSpec transSpec) {
        return forPassiveBorder(id, 0L, transSpec);
    }

    static ItemProps forPassiveBorder(String id, long parentKey, TransitionSpec transSpec) {
        return populateForPassiveBorder(new ItemProps(), id, parentKey, transSpec);
    }

    static ItemProps populateForPassiveBorder(ItemProps passive, String id, long parentKey, TransitionSpec transSpec) {
        passive.reset();
        passive.parentId(id, parentKey);
        applyTransitionEvents(passive, transSpec);
        return passive;
    }
}
