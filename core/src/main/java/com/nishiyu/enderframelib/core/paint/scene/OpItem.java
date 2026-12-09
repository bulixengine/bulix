package com.nishiyu.enderframelib.core.paint.scene;

import com.nishiyu.enderframelib.core.css.model.AnimationSpec;
import com.nishiyu.enderframelib.core.paint.model.CircleBorderSpec;
import com.nishiyu.enderframelib.core.paint.model.ClipRect;
import com.nishiyu.enderframelib.core.paint.model.Corners;
import com.nishiyu.enderframelib.core.paint.model.PaintKeys;
import com.nishiyu.enderframelib.core.paint.model.ElementType;
import com.nishiyu.enderframelib.core.paint.model.ImageFitMode;
import com.nishiyu.enderframelib.core.paint.model.LayerSpec;
import com.nishiyu.enderframelib.core.paint.model.PaintItem;
import com.nishiyu.enderframelib.core.paint.model.PaintParts;
import com.nishiyu.enderframelib.core.paint.model.RoundedBorderSpec;
import com.nishiyu.enderframelib.core.paint.model.ShaderGradient;
import com.nishiyu.enderframelib.core.paint.model.ShadowShape;
import com.nishiyu.enderframelib.core.paint.model.TextProps;

import java.util.Map;

/**
 * 層の描画命令 1 つを、詰めた語から直接読む描く項目（M3b-4.29。計画書 §3.4）。組み立て（{@code ItemComposer}）がカーソル
 * （{@link DrawOps.Cursor#load}）で命令の欄とメタの語を写し、毎フレームの文脈（丸めた矩形・祖先のクリップ・基準のずれ・親の錨の ID・
 * 祖先の文字色のアニメーション・層の指定）を足す。メタ・付帯情報のオブジェクト（M3b-4.30d から生成器の側にも付帯情報のオブジェクトは無い）・
 * 描画 ID の文字列（ID は持ち主の節の鍵と鍵から組む）・項目のオブジェクトを作らない。
 *
 * <p>描く項目は組み立てが 1 つを使い回す。持ち続ける側（走査器が待たせる項目）は自分の読み口へ写す（{@link #copyFrom}）。節の錨は使い回す錨
 * （{@code WalkAnchor}）ごとに 1 つ持つ。欄の意味と既定値は {@link PaintItem}。命令が自分で狭めたクリップ・影の形・グラデーションは命令の基準の座標の
 * まま渡し、基準の位置と項目の整数の原点（{@link #opBaseX}・{@link #opOriginX}）を足すのは描画側（M3b-4.30f。読み口は描くたびのオブジェクトを
 * 作らない）。</p>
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
    /** 持ち主の節の鍵（組み立てが組んでいる箱の節から書く。無ければ null）。描画 ID はこれと鍵の部品の番号から組む（M3b-4.30e）。 */
    private String owner;
    /** 補間の曲線を引く鍵（{@link MotionFrame#keyOf}。層の節。0 は無し）と、キーフレームだけを別の節の曲線で引くときの鍵（0 は自分）。 */
    private int motionKey, animKey;

    // ---- メタと付帯情報（語から写す。無ければ hasMeta が偽で、欄は既定値） ----
    boolean hasMeta;
    /**
     * メタの印の語（{@code MetaWords} の欄のビット。メタが無ければ 0）。語を持つ欄は印が立っているときだけ写し、読む口は印で既定値と
     * 分ける（描く項目ごとに無い欄を書き直さない。M3b-4.30d）。
     */
    int mf;
    ClipRect metaClip;
    Corners radii;
    CircleBorderSpec circle;
    RoundedBorderSpec rounded;
    float fontHeight, baseline, lineHeight, originX = 0.5f, originY = 0.5f;
    int itemCount;
    String parentId;
    long parentKey;
    float shadowBlur, skew;
    ShadowShape shape;
    ShaderGradient gradient;
    String font, easing, property;
    TextProps textProps;
    LayerSpec layerSpec;
    int delayMs;

    // ---- 毎フレームの文脈（組み立てが書く） ----
    private int x, y, w, h;
    /** 祖先のクリップと、命令が自分で狭めたクリップ（命令の基準の座標。描画側が積む）。 */
    private ClipRect clip, ownClip;
    /** 命令の基準の絶対位置と、項目の原点の整数の絶対位置。 */
    private float baseX, baseY;
    /** 丸める前の左端と {@link #x} の差（{@link PaintItem#subpixelX}）。 */
    private float subX;
    private int originPx, originPy;
    private String parentOverride;
    private LayerSpec layerOverride;

    /** 空の読み口（組み立て・錨・待たせる項目の置き場がそれぞれ 1 つ持って使い回す）。 */
    public OpItem() {
    }

    /** {@code o} の中身を写す（走査器が待たせる項目を自分の読み口に持つ。M3b-4.30f。以前は写しのオブジェクトを作った）。 */
    public void copyFrom(OpItem o) {
        type = o.type; fitMode = o.fitMode; flags = o.flags; text = o.text;
        color = o.color; bgColor = o.bgColor; radius = o.radius; transitionDuration = o.transitionDuration; events = o.events;
        opacity = o.opacity; tx = o.tx; ty = o.ty; sx = o.sx; sy = o.sy; rot = o.rot; anim = o.anim; key = o.key;
        owner = o.owner; motionKey = o.motionKey; animKey = o.animKey;
        hasMeta = o.hasMeta; mf = o.mf; metaClip = o.metaClip; radii = o.radii; circle = o.circle; rounded = o.rounded;
        fontHeight = o.fontHeight; baseline = o.baseline; lineHeight = o.lineHeight; originX = o.originX; originY = o.originY;
        itemCount = o.itemCount; parentId = o.parentId; parentKey = o.parentKey;
        shadowBlur = o.shadowBlur; skew = o.skew; shape = o.shape; gradient = o.gradient; font = o.font; textProps = o.textProps; easing = o.easing;
        property = o.property; layerSpec = o.layerSpec; delayMs = o.delayMs;
        x = o.x; y = o.y; w = o.w; h = o.h; clip = o.clip; ownClip = o.ownClip;
        baseX = o.baseX; baseY = o.baseY; originPx = o.originPx; originPy = o.originPy;
        subX = o.subX;
        parentOverride = o.parentOverride; layerOverride = o.layerOverride;
    }

    /** 持っている参照を放す（使い回す錨・待たせる項目の読み口を。前のシーンの値を持ち続けない。M3b-4.30a）。 */
    public void release() {
        text = null; events = null; anim = null; owner = null;
        clearMeta();
        metaClip = null; radii = null; circle = null; rounded = null; parentId = null; shape = null; gradient = null;
        font = null; textProps = null; easing = null; property = null; layerSpec = null;
        clip = null; ownClip = null; parentOverride = null; layerOverride = null;
    }

    /** メタが無いことにする（カーソルが写す前に）。 */
    void clearMeta() {
        hasMeta = false;
        mf = 0;
        fontHeight = 0f; baseline = 0f; lineHeight = 0f; originX = 0.5f; originY = 0.5f; itemCount = 0;
    }

    /**
     * 毎フレームの文脈を書く（組み立て）: 丸めた矩形 {@code (x, y, w, h)}、祖先のクリップ {@code clip}、命令が自分で狭めたクリップ {@code ownClip}
     * （命令の基準の座標。積み直さない）、命令の基準の絶対位置 {@code (baseX, baseY)} と項目の原点の整数の絶対位置 {@code (originX, originY)}
     * （自分のクリップ・影の形・グラデーションに描画側が足す）、親の錨の ID（箱の錨だけ。無ければ null で命令のメタのもの）、持ち主の節の鍵
     * {@code owner}（無ければ null。描画 ID はこれと鍵から組む）。層の指定・アニメーションの上書きは消す。
     */
    public void place(int x, int y, int w, int h, ClipRect clip, ClipRect ownClip, float baseX, float baseY, int originX, int originY,
                      String parentId, String owner, int motionKey) {
        this.x = x; this.y = y; this.w = w; this.h = h;
        this.subX = 0f;
        this.owner = owner;
        this.motionKey = motionKey;
        this.animKey = 0;
        this.clip = clip;
        this.ownClip = ownClip;
        this.baseX = baseX;
        this.baseY = baseY;
        this.originPx = originX;
        this.originPy = originY;
        this.parentOverride = parentId;
        this.layerOverride = null;
    }

    /** 祖先から継いだ文字色のアニメーションで上書きする（{@code key} は開始時刻を持つ祖先の曲線の鍵）。 */
    public void overrideAnimation(AnimationSpec a, int key) { this.anim = a; this.animKey = key; }

    /** 層の節そのものの錨か（ID が層の節の鍵。スクロールの中身・つまみの錨は同じ節でも別の ID）。 */
    public boolean isNodeAnchor() { return owner != null && PaintParts.idIs(owner, key, owner); }

    /** 補間の曲線を引く鍵（層の節。0 は無し）。 */
    public int motionKey() { return motionKey; }

    /** キーフレームだけを別の節（祖先）の曲線で引くときの鍵（0 は自分の節）。 */
    public int animKey() { return animKey; }

    /** 錨の箱の層の指定で上書きする（効果・マスクを持つ箱の錨）。 */
    public void overrideLayer(LayerSpec spec) { this.layerOverride = spec; }

    /** 命令の印（{@link DrawOps#ORIGIN_MASK} ほか）。 */
    public int flags() { return flags; }

    /** 命令のメタのクリップ（部品が狭めたもの。命令の基準の座標。無ければ null）。描画側が祖先のクリップの後ろに積む（{@link #ownClip}）。 */
    public ClipRect metaClip() { return (mf & MetaWords.CLIP) != 0 ? metaClip : null; }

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
    @Override public String baseNodeId() { return owner; }

    /** 描画 ID（持ち主の節の鍵と鍵の部品の番号から組む。部品の綴りのある ID は呼ぶたびに文字列を作る。M3b-4.30e）。 */
    @Override
    public String id() {
        return PaintParts.idOf(owner, key);
    }

    @Override
    public String baseId() {
        return owner != null && !owner.isEmpty() ? owner : id();
    }

    @Override
    public boolean idIs(String s) {
        return PaintParts.idIs(owner, key, s);
    }

    @Override
    public boolean isPart(String part) {
        return PaintParts.isPart(owner, key, part);
    }

    @Override public boolean hasMeta() { return hasMeta; }
    @Override public ClipRect clipRect() { return clip; }
    @Override public ClipRect ownClip() { return ownClip; }
    @Override public float opBaseX() { return baseX; }
    @Override public float subpixelX() { return subX; }

    /** 丸める前の左端と丸めた原点の差を書く（{@link #place} の後）。 */
    public void subpixelX(float dx) {
        this.subX = dx;
    }
    @Override public float opBaseY() { return baseY; }
    @Override public int opOriginX() { return originPx; }
    @Override public int opOriginY() { return originPy; }
    @Override public Corners borderRadii() { return (mf & MetaWords.RADII) != 0 ? radii : null; }
    @Override public CircleBorderSpec circleBorder() { return (mf & MetaWords.CIRCLE) != 0 ? circle : null; }
    @Override public RoundedBorderSpec roundedBorder() { return (mf & MetaWords.ROUNDED) != 0 ? rounded : null; }
    @Override public float fontHeight() { return fontHeight; }
    @Override public float baseline() { return baseline; }
    @Override public float lineHeight() { return lineHeight; }
    @Override public float originX() { return originX; }
    @Override public float originY() { return originY; }
    @Override public boolean interactiveState() { return (mf & MetaWords.INTERACTIVE) != 0; }

    @Override
    public String parentId() {
        if (parentOverride != null) return parentOverride;
        return (mf & MetaWords.PARENT) != 0 ? parentId : null;
    }

    @Override
    public long parentKey() {
        if (parentOverride != null) return parentOverride.isEmpty() ? 0L : PaintKeys.keyOf(parentOverride);
        return (mf & MetaWords.PARENT) != 0 ? parentKey : 0L;
    }

    @Override public float shadowBlur() { return (mf & MetaWords.BLUR) != 0 ? shadowBlur : 0f; }

    @Override public ShadowShape shadowShape() { return (mf & MetaWords.SHAPE) != 0 ? shape : null; }

    @Override public ShaderGradient shaderGradient() { return (mf & MetaWords.GRADIENT) != 0 ? gradient : null; }

    @Override public String fontFamily() { return (mf & MetaWords.FONT) != 0 ? font : null; }

    @Override public TextProps textProps() { return (mf & MetaWords.TEXT) != 0 ? textProps : null; }

    @Override
    public LayerSpec layer() {
        if (layerOverride != null) return layerOverride;
        return (mf & MetaWords.LAYER) != 0 ? layerSpec : null;
    }

    @Override public float skew() { return (mf & MetaWords.SKEW) != 0 ? skew : 0f; }
    @Override public boolean relativeOrigin() { return (mf & MetaWords.RELATIVE_ORIGIN) != 0; }
    @Override public int transitionDelayMs() { return (mf & MetaWords.DELAY) != 0 ? delayMs : 0; }
    @Override public String transitionEasing() { return (mf & MetaWords.EASING) != 0 ? easing : null; }
    @Override public String transitionProperty() { return (mf & MetaWords.PROPERTY) != 0 ? property : null; }

    /**
     * 算出値の {@code pointer-events: none} を付帯情報に持つか（描画は読まない。当たり判定はシーンから答える。テストの道具が部品に載ったことを
     * 確かめるためだけに読む）。
     */
    public boolean pointerEventsNone() {
        return (mf & MetaWords.POINTER_NONE) != 0;
    }

    @Override
    public String toString() {
        return "OpItem[" + type + " " + id() + " " + x + "," + y + " " + w + "x" + h + "]";
    }
}
