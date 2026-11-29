package com.nishiyu.enderframelib.core.paint.model;

import com.nishiyu.enderframelib.core.css.model.AnimationSpec;

import java.util.Map;

/**
 * 描画側が読む描く項目（M3b-4.29。計画書 §3.4）: 走査器が描画器・補間の状態・ホストの中身へ渡す項目の値の読み口。
 *
 * <p>シーンの項目・重ね描きは層の詰めた命令（{@code DrawOps}）を語から直接読む使い回しの読み口（{@code OpItem}）で、メタ・付帯情報の
 * オブジェクト・描画 ID の文字列・項目のオブジェクトをフレームごとに作らない（付帯情報のオブジェクト {@code RenderHints} は M3b-4.30d で消した）。値の項目（旧 {@code DisplayItem}）は M3b-4.30c で消し、
 * テストは道具の値（{@code TestItem}）で読む。</p>
 *
 * <p><b>寿命</b>: 走査器が渡す項目は呼び出しの間だけ有効（次の項目で中身が替わる）。持ち続けるなら {@link #stable()} の値を持つ。
 * 項目の実体の同一性で覚えない（同じ実体が別の項目を指す）。ID を比べるなら {@link #idIs}・{@link #isPart} で（文字列を作らない）。</p>
 *
 * <p>メタの欄は生成器の入力 {@link RenderMeta} と同じ意味と既定値、付帯情報の欄は生成器の付帯情報（{@code DrawOpsBuilder.Hints}）と同じ意味と既定値（メタが無ければ {@link #hasMeta()} が偽で、書体の高さ・ベースライン・
 * 行の高さは 0、変形の原点は 0.5）。</p>
 */
public interface PaintItem {
    // ---- 項目 ----

    ElementType type();

    /** 項目の矩形（項目の原点からの整数の CSS px）。 */
    int x();

    int y();

    int width();

    int height();

    String text();

    int color();

    int bgColor();

    Map<String, String> events();

    int radius();

    float opacity();

    float translateX();

    float translateY();

    float scaleX();

    float scaleY();

    float rotate();

    int transitionDuration();

    AnimationSpec animDef();

    ImageFitMode fitMode();

    /**
     * 項目の鍵（節の番号と部品の番号、か ID を綴った文字列から作った鍵）。項目の同一性で、部品の番号から綴りが 1 つに決まる（M3b-4.30e。
     * {@link PaintParts}。領域を超えて折り返した通し番号の部品だけは同じ鍵が 2 つ出る）。
     */
    long key();

    // ---- 描画 ID（持ち主の節の ID と部品の番号の綴り） ----

    /**
     * 描画 ID。シーンの項目は持ち主の節の鍵と鍵の部品の番号から、接尾辞のある ID を呼ぶたびに組み立てる（命令は ID の綴りを持たない。
     * M3b-4.30e。比べるだけなら {@link #idIs}）。
     */
    String id();

    /** 持ち主の節の ID（無ければ null）。 */
    String baseNodeId();

    /** 持ち主の節の ID（無ければ描画 ID）。 */
    default String baseId() {
        String b = baseNodeId();
        return b != null && !b.isEmpty() ? b : id();
    }

    /** 描画 ID が {@code id} か（文字列を作らずに比べる）。 */
    default boolean idIs(String id) {
        return id != null && id.equals(id());
    }

    /** 持ち主の節の部品 {@code suffix}（{@code _ph} など）か。 */
    boolean isPart(String suffix);

    // ---- メタ（RenderMeta） ----

    /** メタを持つか（無ければ下の欄は既定値）。 */
    boolean hasMeta();

    /** 祖先と自分のクリップ（項目の原点の座標。無ければ null）。 */
    ClipRect clipRect();

    Corners borderRadii();

    CircleBorderSpec circleBorder();

    RoundedBorderSpec roundedBorder();

    float fontHeight();

    float baseline();

    float lineHeight();

    float originX();

    float originY();

    boolean interactiveState();

    // ---- 付帯情報（生成器の DrawOpsBuilder.Hints の欄） ----

    /** 変形・不透明度を引き継ぐ親の錨の ID（無ければ null）。 */
    String parentId();

    /** 親の錨の鍵（無ければ 0）。 */
    long parentKey();

    float shadowBlur();

    /** 影の部品の形（項目の原点の座標。影の部品でなければ null）。 */
    ShadowShape shadowShape();

    /** シェーダーで描くグラデーション（項目の原点の座標。無ければ null）。 */
    ShaderGradient shaderGradient();

    String fontFamily();

    /** 錨の箱を層に描いて合成する指定（無ければ null）。 */
    LayerSpec layer();

    float skew();

    boolean relativeOrigin();

    int transitionDelayMs();

    String transitionEasing();

    String transitionProperty();

    // ---- 寿命と値 ----

    /** 呼び出しの後も中身の変わらない項目（使い回す読み口なら写しを作る。値の項目は自分）。 */
    PaintItem stable();
}
