package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.css.model.AnimationSpec;
import com.nishiyu.enderframelib.core.paint.model.CircleBorderSpec;
import com.nishiyu.enderframelib.core.paint.model.ClipRect;
import com.nishiyu.enderframelib.core.paint.model.Corners;
import com.nishiyu.enderframelib.core.paint.model.ElementType;
import com.nishiyu.enderframelib.core.paint.model.ImageFitMode;
import com.nishiyu.enderframelib.core.paint.model.PaintKeys;
import com.nishiyu.enderframelib.core.paint.model.LayerSpec;
import com.nishiyu.enderframelib.core.paint.model.PaintItem;
import com.nishiyu.enderframelib.core.paint.model.RoundedBorderSpec;
import com.nishiyu.enderframelib.core.paint.model.ShaderGradient;
import com.nishiyu.enderframelib.core.paint.model.ShadowShape;
import com.nishiyu.enderframelib.core.paint.scene.OpItem;

import java.util.Map;

/**
 * テスト・ベンチの道具の描く項目の値（M3b-4.30c。計画書 §3.4）: 走査が渡す語の読み口（{@code OpItem}）の欄を写した不変の値で、テストが項目を
 * 並べて持ち・比べ・手で作って描画器へ渡すときに使う。本体はこの値を作らず読まない（以前の値の項目 {@code DisplayItem} を置き換えた）。
 *
 * <p>メタと付帯情報はオブジェクト（{@code RenderMeta}・{@code RenderHints}）でなく欄で持つ（{@link PaintItem} と同じ意味と既定値。メタが無ければ
 * {@link #hasMeta()} が偽で、メタと付帯情報の欄は既定値）。手で作るなら {@link #builder}。</p>
 */
public record TestItem(
        String id, String baseNodeId, ElementType type, int x, int y, int width, int height, String text,
        int color, int bgColor, Map<String, String> events, int radius, float opacity,
        float translateX, float translateY, float scaleX, float scaleY, float rotate,
        int transitionDuration, AnimationSpec animDef, ImageFitMode fitMode, long key,
        // メタ
        boolean hasMeta, ClipRect clipRect, Corners borderRadii, CircleBorderSpec circleBorder, RoundedBorderSpec roundedBorder,
        float fontHeight, float baseline, float lineHeight, float originX, float originY, boolean interactiveState,
        // 付帯情報
        String parentId, long parentKey, float shadowBlur, ShadowShape shadowShape, ShaderGradient shaderGradient,
        String fontFamily, LayerSpec layer, float skew, boolean relativeOrigin,
        int transitionDelayMs, String transitionEasing, String transitionProperty, boolean pointerEventsNone
) implements PaintItem {

    /** 鍵が 0（未割り当て）なら ID から、親の鍵が 0 なら親の ID から作る。 */
    public TestItem {
        if (key == 0L) key = PaintKeys.keyOf(id);
        if (parentKey == 0L && parentId != null && !parentId.isEmpty()) parentKey = PaintKeys.keyOf(parentId);
    }

    /**
     * 描く項目 {@code p} の値（走査が渡す読み口は呼び出しの間だけ有効なので、その場で写す）。メタの無い項目はメタと付帯情報の欄を既定値にする
     * （読み口は親の錨の ID をメタと別に持つが、値はメタの無い項目に親を持たせない）。
     */
    public static TestItem of(PaintItem p) {
        if (p instanceof TestItem t) return t;
        Builder b = new Builder(p.id(), p.type())
                .base(p.baseNodeId()).bounds(p.x(), p.y(), p.width(), p.height()).text(p.text())
                .color(p.color()).bg(p.bgColor()).events(p.events()).radius(p.radius()).opacity(p.opacity())
                .transform(p.translateX(), p.translateY(), p.scaleX(), p.scaleY(), p.rotate())
                .transition(p.transitionDuration()).anim(p.animDef()).fit(p.fitMode()).key(p.key());
        if (p.hasMeta()) {
            b.meta().clip(p.clipRect()).radii(p.borderRadii()).circle(p.circleBorder()).rounded(p.roundedBorder())
                    .font(p.fontHeight(), p.baseline(), p.lineHeight()).origin(p.originX(), p.originY())
                    .interactive(p.interactiveState())
                    .parent(p.parentId(), p.parentKey()).shadow(p.shadowBlur(), p.shadowShape()).gradient(p.shaderGradient())
                    .fontFamily(p.fontFamily()).layer(p.layer()).skew(p.skew()).relativeOrigin(p.relativeOrigin())
                    .transitionTiming(p.transitionDelayMs(), p.transitionEasing(), p.transitionProperty())
                    .pointerEventsNone(p instanceof OpItem o && o.pointerEventsNone());
        }
        return b.build();
    }

    /** ID {@code id}・種類 {@code type} の項目を組む（持ち主の節の ID は {@code id}、不透明度と拡大は 1、メタは無し）。 */
    public static Builder builder(String id, ElementType type) {
        return new Builder(id, type);
    }

    /** 同じ欄から組み直す。 */
    public Builder toBuilder() {
        Builder b = new Builder(id, type);
        b.base = baseNodeId; b.x = x; b.y = y; b.w = width; b.h = height; b.text = text; b.color = color; b.bg = bgColor;
        b.events = events; b.radius = radius; b.opacity = opacity; b.tx = translateX; b.ty = translateY; b.sx = scaleX; b.sy = scaleY;
        b.rot = rotate; b.transition = transitionDuration; b.anim = animDef; b.fit = fitMode; b.key = key;
        b.hasMeta = hasMeta; b.clip = clipRect; b.radii = borderRadii; b.circle = circleBorder; b.rounded = roundedBorder;
        b.fontHeight = fontHeight; b.baseline = baseline; b.lineHeight = lineHeight; b.originX = originX; b.originY = originY;
        b.interactive = interactiveState; b.parentId = parentId; b.parentKey = parentKey; b.shadowBlur = shadowBlur;
        b.shadowShape = shadowShape; b.gradient = shaderGradient; b.fontFamily = fontFamily; b.layer = layer; b.skew = skew;
        b.relativeOrigin = relativeOrigin; b.delayMs = transitionDelayMs; b.easing = transitionEasing; b.property = transitionProperty;
        b.pointerEventsNone = pointerEventsNone;
        return b;
    }

    /** 位置だけ違う写し。 */
    public TestItem withPosition(int newX, int newY) {
        return newX == x && newY == y ? this : toBuilder().bounds(newX, newY, width, height).build();
    }

    /** 文字だけ違う写し。 */
    public TestItem withText(String newText) {
        return toBuilder().text(newText).build();
    }

    /** 描画 ID のうち持ち主の節の ID を除いた部分（背景なら {@code _bg}、節自身なら空）。 */
    public String partSuffix() {
        String base = baseId();
        return id != null && id.startsWith(base) ? id.substring(base.length()) : "";
    }

    /** メタと付帯情報の欄の要約（項目の要約・比べる署名に使う。メタが無ければ {@code null}）。 */
    public String metaString() {
        if (!hasMeta) return "null";
        return "clip=" + clipRect + " radii=" + borderRadii + " circle=" + circleBorder + " rounded=" + roundedBorder
                + " font=" + fontHeight + "/" + baseline + "/" + lineHeight + " origin=" + originX + "," + originY
                + " interactive=" + interactiveState + " parent=" + parentId + "#" + parentKey + " shadow=" + shadowBlur + "/" + shadowShape
                + " gradient=" + shaderGradient + " family=" + fontFamily + " layer=" + layer + " skew=" + skew
                + " relative=" + relativeOrigin + " transition=" + transitionDelayMs + "/" + transitionEasing + "/" + transitionProperty
                + " pe-none=" + pointerEventsNone;
    }

    @Override
    public boolean isPart(String suffix) {
        String base = baseId();
        return id != null && base != null && id.length() == base.length() + suffix.length() && id.startsWith(base) && id.endsWith(suffix);
    }

    @Override
    public PaintItem stable() {
        return this;
    }

    /** 項目を組む（欄の既定値は {@link #builder}）。 */
    public static final class Builder {
        private final String id;
        private final ElementType type;
        private String base, text, parentId, fontFamily, easing, property;
        private int x, y, w, h, color, bg, radius, transition, delayMs;
        private Map<String, String> events = Map.of();
        private float opacity = 1f, tx, ty, sx = 1f, sy = 1f, rot;
        private AnimationSpec anim = AnimationSpec.NONE;
        private ImageFitMode fit = ImageFitMode.FILL;
        private long key, parentKey;
        private boolean hasMeta, interactive, relativeOrigin, pointerEventsNone;
        private ClipRect clip;
        private Corners radii;
        private CircleBorderSpec circle;
        private RoundedBorderSpec rounded;
        private float fontHeight, baseline, lineHeight, originX = 0.5f, originY = 0.5f, shadowBlur, skew;
        private ShadowShape shadowShape;
        private ShaderGradient gradient;
        private LayerSpec layer;

        private Builder(String id, ElementType type) {
            this.id = id;
            this.type = type;
            this.base = id;
        }

        public Builder base(String v) { base = v; return this; }
        public Builder bounds(int x, int y, int w, int h) { this.x = x; this.y = y; this.w = w; this.h = h; return this; }
        public Builder text(String v) { text = v; return this; }
        public Builder color(int v) { color = v; return this; }
        public Builder bg(int v) { bg = v; return this; }
        public Builder events(Map<String, String> v) { events = v; return this; }
        public Builder radius(int v) { radius = v; return this; }
        public Builder opacity(float v) { opacity = v; return this; }

        public Builder transform(float tx, float ty, float sx, float sy, float rot) {
            this.tx = tx; this.ty = ty; this.sx = sx; this.sy = sy; this.rot = rot;
            return this;
        }

        public Builder transition(int ms) { transition = ms; return this; }
        public Builder anim(AnimationSpec v) { anim = v; return this; }
        public Builder fit(ImageFitMode v) { fit = v; return this; }
        public Builder key(long v) { key = v; return this; }

        /** メタを持つ（書体の高さ 16・変形の原点 0.5。以前の {@code RenderMeta.EMPTY}）。 */
        public Builder meta() {
            if (!hasMeta) { hasMeta = true; fontHeight = 16f; }
            return this;
        }

        public Builder clip(ClipRect v) { meta(); clip = v; return this; }
        public Builder radii(Corners v) { meta(); radii = v; return this; }
        public Builder circle(CircleBorderSpec v) { meta(); circle = v; return this; }
        public Builder rounded(RoundedBorderSpec v) { meta(); rounded = v; return this; }

        public Builder font(float height, float baseline, float lineHeight) {
            meta();
            this.fontHeight = height; this.baseline = baseline; this.lineHeight = lineHeight;
            return this;
        }

        public Builder origin(float ox, float oy) { meta(); originX = ox; originY = oy; return this; }
        public Builder interactive(boolean v) { meta(); interactive = v; return this; }
        public Builder parent(String id, long key) { meta(); parentId = id; parentKey = key; return this; }
        public Builder shadow(float blur, ShadowShape shape) { meta(); shadowBlur = blur; shadowShape = shape; return this; }
        public Builder gradient(ShaderGradient v) { meta(); gradient = v; return this; }
        public Builder fontFamily(String v) { meta(); fontFamily = v; return this; }
        public Builder layer(LayerSpec v) { meta(); layer = v; return this; }
        public Builder skew(float v) { meta(); skew = v; return this; }
        public Builder relativeOrigin(boolean v) { meta(); relativeOrigin = v; return this; }

        public Builder transitionTiming(int delayMs, String easing, String property) {
            meta();
            this.delayMs = delayMs; this.easing = easing; this.property = property;
            return this;
        }

        public Builder pointerEventsNone(boolean v) { meta(); pointerEventsNone = v; return this; }

        public TestItem build() {
            return new TestItem(id, base, type, x, y, w, h, text, color, bg, events, radius, opacity, tx, ty, sx, sy, rot,
                    transition, anim, fit, key,
                    hasMeta, clip, radii, circle, rounded, fontHeight, baseline, lineHeight, originX, originY, interactive,
                    parentId, parentKey, shadowBlur, shadowShape, gradient, fontFamily, layer, skew, relativeOrigin,
                    delayMs, easing, property, pointerEventsNone);
        }
    }
}
