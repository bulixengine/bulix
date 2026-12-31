package io.github.bulixengine.core.l1_base.scene3d.scene_settings;

/**
 * 画素を描画器が引く板の面（{@code Texture3D#panel}）: 文書の要素の節の番号、ワールドの長さ 1 に入る CSS px と、
 * 板の大きさ（CSS px。組む前と箱の無い間は 0）。
 */
public interface PanelFace {
    int number();

    float pixelsPerUnit();

    int width();

    int height();
}
