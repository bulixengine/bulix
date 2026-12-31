package io.github.bulixengine.core.l4_paint.paint_item;

import io.github.bulixengine.core.l2_document.css.keyword_types.AnimationSpec;
import io.github.bulixengine.core.l4_paint.paint_item.item_content.ImageFitMode;
import io.github.bulixengine.core.l4_paint.paint_item.item_content.ItemContent;
import io.github.bulixengine.core.l4_paint.paint_item.item_content.ObjectPosition;
import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.LayerSpec;
import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.ShaderGradient;
import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.Tiling;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.CircleBorderSpec;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ClipRect;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.Corners;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ItemFigure;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.RoundedBorderSpec;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ShadowShape;

/**
 * 描画側が読む描く項目（BX-208。計画書 §3.4）: 走査器が描画器・補間の状態・ホストの中身へ渡す項目の値の読み口。
 *
 * <p>シーンの項目・重ね描きは層の詰めた命令（{@code DrawOps}）を語から直接読む使い回しの読み口（{@code OpItem}）で、メタ・付帯情報の
 * オブジェクト・描画 ID の文字列・項目のオブジェクトをフレームごとに作らない（付帯情報のオブジェクト {@code RenderHints} は BX-209D で消した）。値の項目（旧 {@code DisplayItem}）は BX-209C で消し、
 * テストは道具の値（{@code TestItem}）で読む。</p>
 *
 * <p><b>寿命</b>: 走査器が渡す項目は呼び出しの間だけ有効（次の項目で中身が替わる）。持ち続けない（BX-209F で写しのオブジェクトを作る口
 * {@code stable()} を、BX-322 で走査器が項目を待たせる置き場を消した）。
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

    /** 置換の中身の指定（動画・キャンバス・3D の世界・ホストの場面。無ければ null。BX-323B ②）。 */
    ItemContent content();

    int radius();

    float opacity();

    float translateX();

    float translateY();

    float scaleX();

    float scaleY();

    float rotate();

    /**
     * 箱の遷移のうち最も遅く終わる組の長さ（ms。遷移が無ければ 0）。部品が遷移を受けるか（曲線を引くか）と描き続ける長さを決める。遷移の時間・緩急・
     * 対象のプロパティは曲線がスタイルの組（{@code TransitionStarts}）から持つ（BX-329 ③。項目は運ばない）。
     */
    int transitionDuration();

    AnimationSpec animDef();

    ImageFitMode fitMode();

    /**
     * 項目の鍵（節の番号と部品の番号、か ID を綴った文字列から作った鍵）。項目の同一性で、部品の番号から綴りが 1 つに決まる（BX-209E。
     * {@link PaintParts}。領域を超えて折り返した通し番号の部品だけは同じ鍵が 2 つ出る）。
     */
    long key();

    // ---- 描画 ID（持ち主の節の ID と部品の番号の綴り） ----

    /**
     * 描画 ID。シーンの項目は持ち主の節の鍵と鍵の部品の番号から、接尾辞のある ID を呼ぶたびに組み立てる（命令は ID の綴りを持たない。
     * BX-209E。比べるだけなら {@link #idIs}）。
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

    /**
     * 祖先のクリップ（項目の原点の座標。無ければ null）。シーンの項目では命令が自分のクリップを持っても積み直さず、それは {@link #ownClip} で別に渡す
     * （BX-209F。以前は組み立てが項目ごとに積み直したクリップを作った）。
     */
    ClipRect clipRect();

    /**
     * 命令が自分で狭めたクリップ（命令の基準の座標。無ければ null）。描画側は連鎖の 1 つずつを {@code (矩形 + 基準) − 原点}（{@link #opBaseX}・
     * {@link #opOriginX}）で項目の原点の座標に直し、{@link #clipRect} の連鎖の後ろに積む（連鎖の無い自分のクリップは掛けない。祖先のクリップが連鎖を
     * 持たなければ祖先の合成した矩形は使わない。以前の組み立ての積み直しと同じ規則）。値の項目（{@code TestItem}）は積み直したものを {@link #clipRect} に
     * 持ち、これは null。
     */
    default ClipRect ownClip() { return null; }

    /** 命令の基準（層自身か原点の節）の絶対位置（自分のクリップ・影の形・グラデーションの座標の原点。値の項目は 0）。 */
    default float opBaseX() { return 0f; }

    default float opBaseY() { return 0f; }

    /** 項目の原点の整数の絶対位置（{@link #x()}・{@link #y()} はここから。値の項目は 0）。 */
    default int opOriginX() { return 0; }

    default int opOriginY() { return 0; }

    /**
     * 影の形・グラデーションの座標に足すずれ（基準 − 原点）。{@link #shadowShape}・{@link #shaderGradient} は命令の基準の座標のまま返し、描画側が
     * 読むときに足す（BX-209F。以前は読み口が足した形・グラデーションを作った）。
     */
    default float shapeShiftX() { return opBaseX() - opOriginX(); }

    /**
     * 丸める前の命令の左端から {@link #x()} までのずれ（-0.5〜0.5 px）。文字は画素に丸めた原点でなく測った位置から字を横に置く（片に分けた文字の
     * 並びが 1 つの並びと同じ字の位置になる。Chrome と同じく横だけ。縦は字を画素の行に置く。BX-308 ③）。値の項目は 0。
     */
    default float subpixelX() { return 0f; }

    default float shapeShiftY() { return opBaseY() - opOriginY(); }

    Corners borderRadii();

    CircleBorderSpec circleBorder();

    RoundedBorderSpec roundedBorder();

    float fontHeight();

    float baseline();

    float originX();

    float originY();

    // ---- 付帯情報（生成器の DrawOpsBuilder.Hints の欄） ----

    /** 変形・不透明度を引き継ぐ親の錨の ID（無ければ null）。 */
    String parentId();

    /** 親の錨の鍵（無ければ 0）。 */
    long parentKey();

    float shadowBlur();

    /** 影の部品の形（命令の基準の座標。描くときに {@link #shapeShiftX} を足す。影の部品でなければ null）。 */
    ShadowShape shadowShape();

    /** シェーダーで描くグラデーション（命令の基準の座標。描くときに {@link #shapeShiftX} を足す。無ければ null）。 */
    ShaderGradient shaderGradient();

    String fontFamily();

    /** 文字の型付きの指定（太さ・斜体・字間・飾り・影・縁取り。全て既定値なら null。読む側は {@link TextProps#DEFAULT} として扱う）。 */
    TextProps textProps();

    /** 項目の箱に相対の部品の図形（背景の後・文字の前に描く。無ければ null。BX-323C ②）。 */
    ItemFigure figure();

    /**
     * 画像を敷き詰める格子（背景・マスクの層と枠画像の辺。最初のタイルに画像を貼り、描画器が画素の位置を最初のタイルへ畳む。無ければ null。BX-323B ②）。
     * 命令の基準の座標で、描くときに {@link #shapeShiftX} を足す（{@link #shaderGradient} と同じ）。
     */
    Tiling imageTiling();

    /** 画像・キャンバス・動画の中身の置き場所（{@code object-position}。初期値の中央なら null。BX-323B ②）。 */
    ObjectPosition objectPosition();

    /** 画像・キャンバス・動画の画素を、混ぜずに最も近い画素で描くか（{@code image-rendering: pixelated}・{@code crisp-edges}。BX-397）。 */
    boolean pixelated();

    /** 錨の箱を層に描いて合成する指定（無ければ null）。 */
    LayerSpec layer();

    float skew();

    boolean relativeOrigin();
}
