package io.github.bulixengine.core.l4_paint.paint_item;

/**
 * 描く項目の種類。原始的な命令だけを持つ（BX-323C ②・決定 DM）: 節の錨・矩形（背景・角丸・部品の図形 {@code ItemFigure}）・文字・画像と外の中身
 * （画像・動画・キャンバス・3D の場面）・円の枠・角丸の枠。フォームの部品の種類は持たない（部品の関数が矩形・文字・図形を出し、描画器は部品を知らない）。
 */
public enum ElementType {
    NODE,
    RECT,
    TEXT,
    IMAGE,
    VIDEO,
    CANVAS,
    SCENE,
    CIRCLE_BORDER,
    /** 角丸の枠線（枠の領域だけを塗る。{@link RenderMeta#roundedBorder()}）。 */
    ROUNDED_BORDER;

    /**
     * ソフトウェア描画の振り分け先（{@link #rasterRoute}）。種類ごとの描き方はここへ 1 回だけ書き、描画側は経路で分ける。
     * 種類を足したら {@link #rasterRoute} の switch（default なし）がコンパイルで直し漏れを知らせる。
     */
    public enum RasterRoute {
        /** 3D シーン。 */ SCENE,
        /** 画像・動画・キャンバス。 */ IMAGE,
        /** 文字があれば描く（並べ方は文字の指定 {@link TextProps#block()}）。 */ TEXT_IF_ANY,
        /** 背景・枠だけ（角丸の枠。専用の経路が先に描いて戻る）。 */ BORDER_ONLY
    }

    /** ソフトウェア描画の振り分け先。{@code default} を持たない網羅形。 */
    public RasterRoute rasterRoute() {
        return switch (this) {
            case SCENE -> RasterRoute.SCENE;
            case IMAGE, VIDEO, CANVAS -> RasterRoute.IMAGE;
            case NODE, RECT, TEXT, CIRCLE_BORDER -> RasterRoute.TEXT_IF_ANY; // 円の枠は描けなかったときだけ文字へ落ちる
            case ROUNDED_BORDER -> RasterRoute.BORDER_ONLY;
        };
    }

    /** 時刻や外の事情（画像の読み込み・動画・キャンバス・3D シーン）で、表示リストが変わらなくても絵が変わりうるか。 */
    public boolean isExternallyDriven() {
        return switch (this) {
            case IMAGE, VIDEO, CANVAS, SCENE -> true;
            case NODE, RECT, TEXT, CIRCLE_BORDER, ROUNDED_BORDER -> false;
        };
    }
}
