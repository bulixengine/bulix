package io.github.bulixengine.core.l1_base.text.text_types;


/**
 * {@code font-family} から書体を引く。
 */
public interface FontResolver {

    /** {@code null} や未知のファミリ名には既定の書体を返す（例外にしない）。 */
    FontFace resolve(String fontFamily);

    /**
     * {@code fontFamily} と要素の言語 {@code language}（BCP 47。未指定は null、不明の明示は {@code ""}）から書体を引く（BX-361H）。
     * 言語に応じた総称ファミリ・代替書体・OpenType の {@code locl} を変えない実装は {@link #resolve(String)} に委譲する。
     */
    default FontFace resolve(String fontFamily, String language) {
        return resolve(fontFamily);
    }

    /** ヘッドレステスト用。常に {@link FallbackFontFace#INSTANCE}。 */
    FontResolver FALLBACK = fontFamily -> FallbackFontFace.INSTANCE;
}
