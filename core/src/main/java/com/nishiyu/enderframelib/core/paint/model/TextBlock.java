package com.nishiyu.enderframelib.core.paint.model;

/**
 * 文字の命令の並べ方（M9-3C ②。以前は描く項目の種類 {@code INPUT}・{@code SELECT}・{@code TEXTAREA} が描き方を決めていた）。
 * 描画器は部品を知らず、この並べ方だけで文字を置く。
 */
public enum TextBlock {
    /** 文書の文字（レイアウトが並べた片。測った位置から横に置き、飾りの線を描く）。 */
    FLOW,
    /** 1 行の欄（箱の左から 4px の内側に置き、幅 − 8px に収まる字までを描く。飾りの線は描かない。入力欄・選択欄）。 */
    FIELD,
    /** 改行で分けた複数の行（箱の左から 4px の内側に置き、箱の外は描かない。複数行の入力欄）。 */
    LINES
}
