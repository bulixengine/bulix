package io.github.bulixengine.core.l1_base.text.font.font_file.font_tables;

/**
 * 書体のバイト列が壊れている（範囲の外を指す・数が表の大きさと合わない・入れ子が深すぎる）。
 * 読み手の中だけで投げ、書体の口（{@code LoadedFace}）が受け止めて「字形が無い」として扱う。
 */
public final class MalformedFontException extends RuntimeException {
    public MalformedFontException(String message) {
        super(message, null, false, false);
    }
}
