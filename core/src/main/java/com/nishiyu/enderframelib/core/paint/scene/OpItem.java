package com.nishiyu.enderframelib.core.paint.scene;

import com.nishiyu.enderframelib.core.css.model.AnimationSpec;
import com.nishiyu.enderframelib.core.paint.model.CircleBorderSpec;
import com.nishiyu.enderframelib.core.paint.model.ClipRect;
import com.nishiyu.enderframelib.core.paint.model.Corners;
import com.nishiyu.enderframelib.core.paint.model.DisplayItem;
import com.nishiyu.enderframelib.core.paint.model.ElementType;
import com.nishiyu.enderframelib.core.paint.model.ImageFitMode;
import com.nishiyu.enderframelib.core.paint.model.LayerSpec;
import com.nishiyu.enderframelib.core.paint.model.PaintItem;
import com.nishiyu.enderframelib.core.paint.model.RenderHints;
import com.nishiyu.enderframelib.core.paint.model.RenderMeta;
import com.nishiyu.enderframelib.core.paint.model.RoundedBorderSpec;
import com.nishiyu.enderframelib.core.paint.model.ShaderGradient;
import com.nishiyu.enderframelib.core.paint.model.ShadowShape;

import java.util.Map;

/**
 * 層の描画命令 1 つを、詰めた語から直接読む描く項目（M3b-4.29。計画書 §3.4）。組み立て（{@code ItemComposer}）がカーソル
 * （{@link DrawOps.Cursor#load}）で命令の欄とメタの語を写し、毎フレームの文脈（丸めた矩形・祖先のクリップ・基準のずれ・親の錨の ID・
 * 祖先の文字色のアニメーション・層の指定）を足す。メタ（{@link RenderMeta}・{@link RenderHints}）・描画 ID の文字列・項目のオブジェクトを作らない。
 *
 * <p>描く項目は組み立てが 1 つを使い回す（{@link #stable()} が写しを作る）。節の錨は走査の間だけ持つので、錨ごとに 1 つ作る。
 * 欄の意味と既定値は {@link PaintItem}。影の形とグラデーションは基準のずれ（命令の基準の位置と項目の整数の原点の差）を読むときに足す
 * （ずれが 0 でなければそのとき 1 度だけ作る）。</p>
 */
public final class OpItem implements PaintItem {
    // ---- 命令の欄（カーソルが写す） ----
    ElementType type;
    ImageFitMode fitMode;
    int flags;
    String text;
    int color, bgColor, radius, transitionDuration;
    Map<String, String> events;
    float opacity, tx, ty, sx, sy, rot;
    AnimationSpec anim;
    long key;
    /** 描画 ID の綴り（{@link DrawOps#ID_SAME} ほかの印・持ち主の節の ID・接尾辞か ID そのもの・通し番号）。 */
    int idMask;
    String base, suffix;
    int number;

    // ---- メタ（語から写す。無ければ hasMeta が偽） ----
    boolean hasMeta;
    ClipRect metaClip;
    Corners radii;
    CircleBorderSpec circle;
    RoundedBorderSpec rounded;
    float fontHeight, baseline, lineHeight, originX = 0.5f, originY = 0.5f;
    int itemCount;
    boolean interactive;
    /** 付帯情報のオブジェクト（層の参照の表のもの。持ち主の欄だけの付帯情報なら null で、下の欄が持つ）。 */
    RenderHints hints;
    /** 付帯情報を持ち主の ID・鍵・書体・{@code relativeOrigin} に分けて持つ（{@code MetaWords#OWNER}）。 */
    boolean owner;
    String ownerParentId;
    long ownerParentKey;
    String font;
    boolean ownerRelativeOrigin;

    // ---- 毎フレームの文脈（組み立てが書く） ----
    private int x, y, w, h;
    private ClipRect clip;
    private float shiftX, shiftY;
    private String parentOverride;
    private LayerSpec layerOverride;
    private boolean reused;
    /** ずれを足した影の形・グラデーション（読んだときに 1 度だけ作る）。 */
    private ShadowShape shiftedShape;
    private ShaderGradient shiftedGradient;

    /** 組み立てが使い回す読み口（{@code reused} なら {@link #stable()} が写しを作る）。 */
    public OpItem(boolean reused) {
        this.reused = reused;
    }

    private OpItem(OpItem o) {
        type = o.type; fitMode = o.fitMode; flags = o.flags; text = o.text;
        color = o.color; bgColor = o.bgColor; radius = o.radius; transitionDuration = o.transitionDuration; events = o.events;
        opacity = o.opacity; tx = o.tx; ty = o.ty; sx = o.sx; sy = o.sy; rot = o.rot; anim = o.anim; key = o.key;
        idMask = o.idMask; base = o.base; suffix = o.suffix; number = o.number;
        hasMeta = o.hasMeta; metaClip = o.metaClip; radii = o.radii; circle = o.circle; rounded = o.rounded;
        fontHeight = o.fontHeight; baseline = o.baseline; lineHeight = o.lineHeight; originX = o.originX; originY = o.originY;
        itemCount = o.itemCount; interactive = o.interactive; hints = o.hints; owner = o.owner; ownerParentId = o.ownerParentId;
        ownerParentKey = o.ownerParentKey; font = o.font; ownerRelativeOrigin = o.ownerRelativeOrigin;
        x = o.x; y = o.y; w = o.w; h = o.h; clip = o.clip; shiftX = o.shiftX; shiftY = o.shiftY;
        parentOverride = o.parentOverride; layerOverride = o.layerOverride;
        shiftedShape = o.shiftedShape; shiftedGradient = o.shiftedGradient;
    }

    /** 持っている参照を放す（使い回す錨の読み口を走査の終わりに。前のシーンの値を持ち続けない。M3b-4.30a）。 */
    public void release() {
        text = null; events = null; anim = null; base = null; suffix = null;
        clearMeta();
        clip = null; parentOverride = null; layerOverride = null; shiftedShape = null; shiftedGradient = null;
    }

    /** メタが無いことにする（カーソルが写す前に）。 */
    void clearMeta() {
        hasMeta = false;
        metaClip = null; radii = null; circle = null; rounded = null; hints = null;
        fontHeight = 0f; baseline = 0f; lineHeight = 0f; originX = 0.5f; originY = 0.5f; itemCount = 0; interactive = false;
        owner = false; ownerParentId = null; ownerParentKey = 0L; font = null; ownerRelativeOrigin = false;
    }

    /** メタの値から写す（組み立て中の列。メタをオブジェクトで持つ）。 */
    void loadMeta(RenderMeta m) {
        hasMeta = true;
        metaClip = m.clipRect(); radii = m.borderRadii(); circle = m.circleBorder(); rounded = m.roundedBorder();
        fontHeight = m.fontHeight(); baseline = m.baseline(); lineHeight = m.lineHeight();
        originX = m.originX(); originY = m.originY(); itemCount = m.itemCount(); interactive = m.interactiveState();
        hints = m.hints() == RenderHints.NONE ? null : m.hints();
        owner = false; ownerParentId = null; ownerParentKey = 0L; font = null; ownerRelativeOrigin = false;
    }

    /**
     * 毎フレームの文脈を書く（組み立て）: 丸めた矩形 {@code (x, y, w, h)}、祖先と命令のクリップ {@code clip}、基準のずれ {@code (shiftX, shiftY)}
     * （影の形・グラデーションに足す）、親の錨の ID（箱の錨だけ。無ければ null で命令のメタのもの）。層の指定・アニメーションの上書きは消す。
     */
    public void place(int x, int y, int w, int h, ClipRect clip, float shiftX, float shiftY, String parentId) {
        this.x = x; this.y = y; this.w = w; this.h = h;
        this.clip = clip;
        this.shiftX = shiftX;
        this.shiftY = shiftY;
        this.parentOverride = parentId;
        this.layerOverride = null;
        this.shiftedShape = null;
        this.shiftedGradient = null;
    }

    /** 祖先から継いだ文字色のアニメーションで上書きする。 */
    public void overrideAnimation(AnimationSpec a) { this.anim = a; }

    /** 錨の箱の層の指定で上書きする（効果・マスクを持つ箱の錨）。 */
    public void overrideLayer(LayerSpec spec) { this.layerOverride = spec; }

    /** 命令の印（{@link DrawOps#ORIGIN_MASK} ほか）。 */
    public int flags() { return flags; }

    /** 命令のメタのクリップ（部品が狭めたもの。命令の基準の座標。無ければ null）。組み立てが祖先のクリップへ積み直す。 */
    public ClipRect metaClip() { return metaClip; }

    // ---- PaintItem ----

    @Override public ElementType type() { return type; }
    @Override public int x() { return x; }
    @Override public int y() { return y; }
    @Override public int width() { return w; }
    @Override public int height() { return h; }
    @Override public String text() { return text; }
    @Override public int color() { return color; }
    @Override public int bgColor() { return bgColor; }
    @Override public Map<String, String> events() { return events; }
    @Override public int radius() { return radius; }
    @Override public float opacity() { return opacity; }
    @Override public float translateX() { return tx; }
    @Override public float translateY() { return ty; }
    @Override public float scaleX() { return sx; }
    @Override public float scaleY() { return sy; }
    @Override public float rotate() { return rot; }
    @Override public int transitionDuration() { return transitionDuration; }
    @Override public AnimationSpec animDef() { return anim; }
    @Override public ImageFitMode fitMode() { return fitMode; }
    @Override public long key() { return key; }
    @Override public String baseNodeId() { return base; }

    @Override
    public String id() {
        int m = idMask;
        if ((m & DrawOps.ID_SAME) != 0) return base;
        if ((m & DrawOps.ID_FULL) != 0) return suffix;
        if ((m & DrawOps.ID_SUFFIX) == 0) return null;
        return (m & DrawOps.ID_NUMBER) != 0 ? base + suffix + number : base + suffix;
    }

    @Override
    public String baseId() {
        return base != null && !base.isEmpty() ? base : id();
    }

    @Override
    public boolean idIs(String s) {
        if (s == null) return false;
        int m = idMask;
        if ((m & DrawOps.ID_SAME) != 0) return s.equals(base);
        if ((m & DrawOps.ID_FULL) != 0) return s.equals(suffix);
        if ((m & DrawOps.ID_SUFFIX) == 0) return false;
        int bl = base.length(), sl = suffix.length();
        if (!s.startsWith(base) || !s.startsWith(suffix, bl)) return false;
        return (m & DrawOps.ID_NUMBER) != 0 ? digitsAt(s, bl + sl, number) : s.length() == bl + sl;
    }

    @Override
    public boolean isPart(String part) {
        int m = idMask;
        if (base == null || base.isEmpty() || (m & DrawOps.ID_SAME) != 0) return part.isEmpty() && id() != null;
        if ((m & DrawOps.ID_FULL) != 0) {
            String full = suffix;
            return full.length() == base.length() + part.length() && full.startsWith(base) && full.endsWith(part);
        }
        if ((m & DrawOps.ID_SUFFIX) == 0) return false;
        if ((m & DrawOps.ID_NUMBER) == 0) return suffix.equals(part);
        return part.startsWith(suffix) && digitsAt(part, suffix.length(), number);
    }

    /** {@code s} の {@code from} から終わりまでが {@code n} の 10 進の綴り（{@code base + suffix + n} と同じ）か。 */
    private static boolean digitsAt(String s, int from, int n) {
        int len = s.length() - from;
        if (len <= 0) return false;
        long v = n;
        boolean neg = v < 0;
        if (neg) v = -v;
        int digits = 1;
        for (long t = v; t >= 10; t /= 10) digits++;
        if (len != digits + (neg ? 1 : 0)) return false;
        int p = from;
        if (neg && s.charAt(p++) != '-') return false;
        for (int k = digits - 1; k >= 0; k--) {
            long div = 1;
            for (int j = 0; j < k; j++) div *= 10;
            if (s.charAt(p++) != (char) ('0' + (v / div) % 10)) return false;
        }
        return true;
    }

    @Override public boolean hasMeta() { return hasMeta; }
    @Override public ClipRect clipRect() { return clip; }
    @Override public Corners borderRadii() { return radii; }
    @Override public CircleBorderSpec circleBorder() { return circle; }
    @Override public RoundedBorderSpec roundedBorder() { return rounded; }
    @Override public float fontHeight() { return fontHeight; }
    @Override public float baseline() { return baseline; }
    @Override public float lineHeight() { return lineHeight; }
    @Override public float originX() { return originX; }
    @Override public float originY() { return originY; }
    @Override public boolean interactiveState() { return interactive; }

    @Override
    public String parentId() {
        if (parentOverride != null) return parentOverride;
        return hints != null ? hints.parentId() : ownerParentId;
    }

    @Override
    public long parentKey() {
        if (parentOverride != null) return parentOverride.isEmpty() ? 0L : DisplayItem.keyOf(parentOverride);
        return hints != null ? hints.parentKey() : ownerParentKey;
    }

    @Override public float shadowBlur() { return hints != null ? hints.shadowBlur() : 0f; }

    @Override
    public ShadowShape shadowShape() {
        ShadowShape s = hints != null ? hints.shadowShape() : null;
        if (s == null || (shiftX == 0f && shiftY == 0f)) return s;
        if (shiftedShape == null) shiftedShape = s.offset(shiftX, shiftY);
        return shiftedShape;
    }

    @Override
    public ShaderGradient shaderGradient() {
        ShaderGradient g = hints != null ? hints.shaderGradient() : null;
        if (g == null || (shiftX == 0f && shiftY == 0f)) return g;
        if (shiftedGradient == null) shiftedGradient = g.offset(shiftX, shiftY);
        return shiftedGradient;
    }

    @Override public String fontFamily() { return hints != null ? hints.fontFamily() : font; }

    @Override
    public LayerSpec layer() {
        if (layerOverride != null) return layerOverride;
        return hints != null ? hints.layer() : null;
    }

    @Override public float skew() { return hints != null ? hints.skew() : 0f; }
    @Override public boolean relativeOrigin() { return hints != null ? hints.relativeOrigin() : ownerRelativeOrigin; }
    @Override public int transitionDelayMs() { return hints != null ? hints.transitionDelayMs() : 0; }
    @Override public String transitionEasing() { return hints != null ? hints.transitionEasing() : null; }
    @Override public String transitionProperty() { return hints != null ? hints.transitionProperty() : null; }

    @Override
    public PaintItem stable() {
        return reused ? new OpItem(this) : this;
    }

    @Override
    public RenderMeta metaValue() {
        if (!hasMeta) return null;
        RenderHints hv;
        if (hints != null) {
            hv = hints;
            ShadowShape ss = shadowShape();
            if (ss != hv.shadowShape()) hv = hv.withShadowShape(ss);
            ShaderGradient sg = shaderGradient();
            if (sg != hv.shaderGradient()) hv = hv.withShaderGradient(sg);
        } else if (owner) {
            hv = new RenderHints(ownerParentId, ownerParentKey, null, false, 0f, 0f, 0f, null, null, false, 0, null, null, null, 0f,
                    ownerRelativeOrigin, font);
        } else {
            hv = RenderHints.NONE;
        }
        if (parentOverride != null) hv = hv.withParentId(parentOverride);
        if (layerOverride != null) hv = hv.withLayer(layerOverride);
        return new RenderMeta(clip, radii, circle, fontHeight, baseline, lineHeight, originX, originY, itemCount, interactive, rounded, hv);
    }

    /** 値の項目にしたもの（テストの道具・調べ用。呼ぶたびに作る。M3b-4.30 で {@code DisplayItem} とともに消す）。 */
    public DisplayItem toDisplayItem() {
        return new DisplayItem(id(), base, type, x, y, w, h, text, color, bgColor, events, radius, opacity, tx, ty, sx, sy, rot,
                transitionDuration, anim, fitMode, metaValue(), key);
    }

    @Override
    public String toString() {
        return "OpItem[" + type + " " + id() + " " + x + "," + y + " " + w + "x" + h + "]";
    }
}
