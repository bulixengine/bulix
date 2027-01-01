package io.github.bulixengine.core.l5_host.live_view.node_geometry;

import org.jetbrains.annotations.Nullable;

/**
 * 入力の部品がビューへ答える口（ビューの側は、入力の型を知らない）。入力の部品が、作られるときに 1 度だけ置く。入力の無いビューでは空のまま。
 */
public final class InputAnswers {
    @Nullable
    private TextRects textRects;

    /** 範囲の文字の矩形を求める部品を置く。 */
    public void textRectsBy(TextRects by) { textRects = by; }

    @Nullable
    TextRects textRects() { return textRects; }
}
