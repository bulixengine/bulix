package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.css.model.AnimationSpec;
import com.nishiyu.enderframelib.core.paint.model.ElementType;
import com.nishiyu.enderframelib.core.paint.model.RenderMeta;
import com.nishiyu.enderframelib.core.paint.scene.DrawOps;

import java.util.Map;

/**
 * シーンの外の重ね描き（テキスト欄の選択・キャレット・IME の未確定文字、選択の一覧、インスペクタ、MOD の面の編集）を、層の命令と同じ詰めた列
 * {@link DrawOps} に組む（M3b-4.30b。計画書 §3.4）。以前は値の項目 {@code DisplayItem} の列で渡していた。
 *
 * <p>座標はビューポートの左上からの整数の CSS px（作る側が丸める）で、親の錨・クリップを持たない（走査器はシーンの後ろに、変形なしで描く）。
 * 描画 ID は {@code id}、持ち主の節の ID は {@code base}。使い回さない（{@link #build} の後は捨てる）。</p>
 */
public final class OverlayOps {
    /** 最初に項目を足すときに作る（重ね描きの無いフレームは確保しない。ビューは毎フレーム組むので）。 */
    private OpList ops;

    private OpList ops() {
        if (ops == null) {
            ops = new OpList();
            ops.beginFinal();
        }
        return ops;
    }

    /** 塗りつぶした矩形。 */
    public OverlayOps rect(String base, String id, int x, int y, int w, int h, int argb) {
        PaintSupport.addElement(ops(), base, id, ElementType.RECT, x, y, w, h, "", 0, argb, new ItemProps(), 0, 1f,
                0f, 0f, 1f, 1f, 0f, 0, AnimationSpec.NONE, null, 0L);
        return this;
    }

    /** 1 行の文字（書体の大きさ {@code fontHeight}・行の高さ {@code lineHeight}。ベースラインは描画器が矩形から決める）。 */
    public OverlayOps text(String base, String id, int x, int y, int w, int h, String text, int color, float fontHeight, float lineHeight) {
        RenderMeta meta = new RenderMeta(null, null, null, fontHeight, 0f, lineHeight, 0f, 0f, 1, false);
        PaintSupport.addElement(ops(), base, id, ElementType.TEXT, x, y, w, h, text, color, 0, new ItemProps(), 0, 1f,
                0f, 0f, 1f, 1f, 0f, 0, AnimationSpec.NONE, meta, 0L);
        return this;
    }

    /** 種類と属性を指定した項目（画像など。{@code events} は項目の属性の写し）。 */
    public OverlayOps item(ElementType type, String base, String id, int x, int y, int w, int h, String text, int color, int bgColor,
                           Map<String, String> events) {
        if (type == ElementType.NODE) throw new IllegalArgumentException("重ね描きは錨を持たない");
        ItemProps props = new ItemProps();
        if (events != null) events.forEach(props::put);
        PaintSupport.addElement(ops(), base, id, type, x, y, w, h, text, color, bgColor, props, 0, 1f,
                0f, 0f, 1f, 1f, 0f, 0, AnimationSpec.NONE, null, 0L);
        return this;
    }

    /** 足した項目の数。 */
    public int size() {
        return ops != null ? ops.size() : 0;
    }

    /**
     * 重ね描き {@code ops} の、持ち主の節の ID が {@code base} で描画 ID が {@code idSuffix} で終わる最初の項目の矩形（x・y・幅・高さ。無ければ null）。
     * ホストがキャレットの位置を引く（IME の候補窓）。
     */
    public static float[] boundsOf(DrawOps ops, String base, String idSuffix) {
        for (DrawOps.Cursor c = new DrawOps.Cursor().reset(ops); c.next(); ) {
            String id = c.id();
            if (base.equals(c.baseNodeId()) && id != null && id.endsWith(idSuffix)) return new float[]{c.x(), c.y(), c.w(), c.h()};
        }
        return null;
    }

    /** 詰めた列（何も足していなければ {@link DrawOps#EMPTY}）。 */
    public DrawOps build() {
        return ops != null ? ops.freeze() : DrawOps.EMPTY;
    }
}
