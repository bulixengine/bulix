package io.github.bulixengine.core.l1_base.text.text_types;

/**
 * 書体が 1 つも無いときの書体（ヘッドレスの試験と、システムの書体を見つけられない環境）。幅は 1 字ごとの粗い見積もり。
 *
 * <p>{@link FontFace} の欄には置かない: 置くと {@code FontFace} と {@link BitmapFontFace} の初期化が互いを待ち、2 つのスレッドが両側から同時に
 * 始めると固まる（窓とエンジンを同時に用意する BX-407B で外した）。</p>
 */
public final class FallbackFontFace extends BitmapFontFace {
    public static final FontFace INSTANCE = new FallbackFontFace();

    private FallbackFontFace() {
    }

    @Override
    protected float naturalAdvance(String text, boolean bold) {
        if (text == null || text.isEmpty()) return 0;
        int width = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (ZeroWidth.is(c)) continue; // &shy;・ZWSP・書式文字は幅 0（描画と同じ判定。BX-308 ②）
            if (c == 'l' || c == 'i' || c == '!' || c == '.' || c == ':' || c == '|') width += 3;
            else if (c == ' ') width += 4;
            else if (c <= 0x00FF) width += 7;
            else width += 12;
        }
        if (bold) width += text.length(); // 太字は少し広く
        return width;
    }
}
