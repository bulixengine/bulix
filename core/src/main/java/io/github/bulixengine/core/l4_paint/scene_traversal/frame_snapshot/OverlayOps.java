package io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot;

import io.github.bulixengine.core.l2_document.css.keyword_types.AnimationSpec;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.box_painting.ItemProps;
import io.github.bulixengine.core.l4_paint.box_painting.OpList;
import io.github.bulixengine.core.l4_paint.box_painting.PaintSupport;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.core.l4_paint.paint_item.item_content.ItemContent;
import io.github.bulixengine.core.l4_paint.paint_item.PaintKeys;
import io.github.bulixengine.core.l4_paint.paint_item.PaintParts;
import io.github.bulixengine.core.l4_paint.paint_item.item_content.RasterImage;
import io.github.bulixengine.core.l4_paint.paint_item.RenderMeta;
import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.DrawOps;


/**
 * シーンの外の重ね描き（テキスト欄の選択・キャレット・IME の未確定文字、選択の一覧、インスペクタ、MOD の面の編集）を、層の命令と同じ詰めた列
 * {@link DrawOps} に組む（BX-209B。計画書 §3.4）。以前は値の項目 {@code DisplayItem} の列で渡していた。
 *
 * <p>座標はビューポートの左上からの整数の CSS px（作る側が丸める）で、親の錨・クリップを持たない（走査器はシーンの後ろに、変形なしで描く）。
 * 項目は節を持たないので、描画 ID {@code id} を綴った文字列の鍵だけを持つ（BX-209E。ID は鍵の原子の名前。持ち主の節の ID は無い）。
 * 使い回さない（{@link #build} の後は捨てる）。</p>
 */
public final class OverlayOps {
    /** 最初に項目を足すときに作る（重ね描きの無いフレームは確保しない。ビューは毎フレーム組むので）。 */
    private OpList ops;
    /** 項目の座標の原点（{@link #inPanel} の重ね描きは板の左上）。 */
    private final int left, top;
    /** 3D の板の中の重ね描き（{@link #inPanel}。無ければ null）と、その板の番号。 */
    private OverlayOps panel;
    private int panelNumber;
    /** 編集の欄に付いて動く分（{@link #carriedBy}。無ければ null）。 */
    private OverlayCarrier carrier;

    public OverlayOps() { this(0, 0); }

    private OverlayOps(int left, int top) {
        this.left = left;
        this.top = top;
    }

    /**
     * 番号 {@code number} の 3D の板（BX-213J）の絵の上に描く重ね描き。項目は文書の座標で足し、板の左上 {@code (x, y)} からの位置に
     * 直す。1 フレームに 1 枚の板だけ（フォーカスは 1 つ）。
     */
    public OverlayOps inPanel(int number, float x, float y) {
        panelNumber = number;
        return panel = new OverlayOps(Math.round(x), Math.round(y));
    }

    /** {@link #inPanel} に足した重ね描き（無ければ null）。 */
    public RenderFrame.PanelOverlays panel() {
        return panel == null || panel.size() == 0 ? null : new RenderFrame.PanelOverlays(panelNumber, panel.build());
    }

    /** {@code from} 番目から後に足した項目は、編集の欄 {@code field}（節の番号 {@code number}）の中身に付いて動く（描画の側がスクロールを進めたとき。BX-371 ①）。 */
    public void carriedBy(HtmlNode field, int number, int from) {
        if (size() > from) carrier = new OverlayCarrier(number, field, from, size(), false);
    }

    /** {@link #carriedBy} の分（3D の板の中の分を含む。1 フレームに 1 つ: フォーカスは 1 つ）。 */
    OverlayCarrier carrier() {
        OverlayCarrier in = panel != null ? panel.carrier : null;
        return in != null ? new OverlayCarrier(in.number(), in.node(), in.from(), in.to(), true) : carrier;
    }

    private OpList ops() {
        if (ops == null) {
            ops = new OpList();
            ops.beginFinal();
        }
        return ops;
    }

    /** 塗りつぶした矩形。 */
    public OverlayOps rect(String id, int x, int y, int w, int h, int argb) {
        PaintSupport.addElement(ops(), ElementType.RECT, x - left, y - top, w, h, "", 0, argb, new ItemProps(), 0, 1f,
                0f, 0f, 1f, 1f, 0f, 0, AnimationSpec.NONE, null, PaintKeys.keyOf(id));
        return this;
    }

    /** 1 行の文字（書体の大きさ {@code fontHeight}。ベースラインの記録は無く、描画器は字の上端を矩形の上端に置く。BX-330 ⑤）。 */
    public OverlayOps text(String id, int x, int y, int w, int h, String text, int color, float fontHeight) {
        return text(id, x, y, w, h, text, color, fontHeight, null, null);
    }

    /** 1 行の文字（書体のファミリと {@link io.github.bulixengine.core.l4_paint.paint_item.TextProps}〔言語を含む〕を指定する版。BX-361H）。 */
    public OverlayOps text(String id, int x, int y, int w, int h, String text, int color, float fontHeight,
                           String fontFamily, io.github.bulixengine.core.l4_paint.paint_item.TextProps textProps) {
        RenderMeta meta = new RenderMeta(null, null, null, fontHeight, 0f, 0f);
        ItemProps props = new ItemProps();
        if (fontFamily != null) props.fontFamily(fontFamily);
        if (textProps != null) props.text(textProps);
        PaintSupport.addElement(ops(), ElementType.TEXT, x - left, y - top, w, h, text, color, 0, props, 0, 1f,
                0f, 0f, 1f, 1f, 0f, 0, AnimationSpec.NONE, meta, PaintKeys.keyOf(id));
        return this;
    }

    /** 種類と置換の中身の指定 {@code content}（無ければ null）を指定した項目（画像など）。 */
    public OverlayOps item(ElementType type, String id, int x, int y, int w, int h, String text, int color, int bgColor,
                           ItemContent content) {
        if (type == ElementType.NODE) throw new IllegalArgumentException("重ね描きは錨を持たない");
        ItemProps props = new ItemProps().content(content);
        PaintSupport.addElement(ops(), type, x - left, y - top, w, h, text, color, bgColor, props, 0, 1f,
                0f, 0f, 1f, 1f, 0f, 0, AnimationSpec.NONE, null, PaintKeys.keyOf(id));
        return this;
    }

    /**
     * 画像 {@code src}（ホストの画像の読み手が引く URL。{@code item:…} のようなホストの参照を含む）を矩形いっぱいに不透明度 {@code opacity}
     * で描く項目（BX-323B ②。MOD のゴーストの品物が使う）。
     */
    public OverlayOps image(String id, int x, int y, int w, int h, String src, float opacity) {
        PaintSupport.addElement(ops(), ElementType.IMAGE, x - left, y - top, w, h, src, 0, 0, new ItemProps(), 0, opacity,
                0f, 0f, 1f, 1f, 0f, 0, AnimationSpec.NONE, null, PaintKeys.keyOf(id));
        return this;
    }

    /** エンジンが描いた画素（{@link RasterImage}）を矩形いっぱいに不透明度 {@code opacity} で描く項目（BX-361F のドラッグ像）。 */
    public OverlayOps raster(String id, int x, int y, int w, int h, RasterImage content, float opacity) {
        ItemProps props = new ItemProps().content(content);
        PaintSupport.addElement(ops(), ElementType.IMAGE, x - left, y - top, w, h, "", 0, 0, props, 0, opacity,
                0f, 0f, 1f, 1f, 0f, 0, AnimationSpec.NONE, null, PaintKeys.keyOf(id));
        return this;
    }

    /** 足した項目の数。 */
    public int size() {
        return ops != null ? ops.size() : 0;
    }

    /**
     * 重ね描き {@code ops} の、描画 ID が {@code id} の最初の項目の矩形（x・y・幅・高さ。無ければ null）。ホストがキャレットの位置を引く
     * （IME の候補窓）。鍵の原子の名前と比べ、原子を足さない。
     */
    public static float[] boundsOf(DrawOps ops, String id) {
        for (DrawOps.Cursor c = new DrawOps.Cursor().reset(ops); c.next(); ) {
            if (PaintParts.idIs(null, c.key(), id)) return new float[]{c.x(), c.y(), c.w(), c.h()};
        }
        return null;
    }

    /** 詰めた列（何も足していなければ {@link DrawOps#EMPTY}）。 */
    public DrawOps build() {
        return ops != null ? ops.freeze() : DrawOps.EMPTY;
    }
}
