package io.github.bulixengine.spi.gpu.description;

import org.jetbrains.annotations.ApiStatus;

/** 描く色 {@code s}（事前乗算）と、描画先に既にある色 {@code d} の合わせ方。 */
@ApiStatus.AvailableSince("2.0")
public enum BlendOp {
    /** 置き換える。 */
    NONE,
    /** 事前乗算アルファの重ね合わせ: {@code s + d × (1 − s.a)}。 */
    PREMULTIPLIED,
    /** 足し算: 色は {@code s + d}、不透明さは {@code s.a + d.a × (1 − s.a)}。 */
    ADDITIVE,
    /** 掛け算: 色は {@code s × d + d × (1 − s.a)}、不透明さは {@code d.a} のまま。 */
    MULTIPLY
}
