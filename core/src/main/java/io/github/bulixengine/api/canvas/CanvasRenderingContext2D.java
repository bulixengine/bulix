package io.github.bulixengine.api.canvas;

import java.util.List;
import org.jetbrains.annotations.ApiStatus;

/**
 * 2D の描く文脈（HTML §4.12.5.1 CanvasRenderingContext2D）。{@link HTMLCanvasElement#getContext getContext("2d")} が返す。座標は画素
 * （CSS px ではない）。状態・変換・合成・塗りと線の様式・影・矩形・パス・文字・線と文字の様式の各 mixin を持つ。画像の描き込み
 * （{@code drawImage}）・画素の読み書き（{@code getImageData}・{@code putImageData}）・{@code Path2D}・{@code filter} はまだ持たない。
 *
 * <p>文字の書体は要素のビューの書体（システム・{@code @font-face}・拡張の書体）から引く。輪郭を持たない書体（ホストが字を描く書体）は
 * 寸法だけを測り、描かない。</p>
 *
 * <p>描いた結果はフレームを確定するときに写される。論理の側のスレッドだけで使う。</p>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface CanvasRenderingContext2D {

    /** この文脈の要素（{@code canvas}）。 */
    HTMLCanvasElement getCanvas();

    // ---- CanvasState

    /** 描く状態（変換・切り抜き・様式）を積む（{@code save()}）。 */
    void save();

    /** 積んだ状態へ戻す（{@code restore()}）。積んでいなければ何もしない。 */
    void restore();

    /** 画素を透明にし、状態・積んだ状態・パスを初めに戻す（{@code reset()}）。 */
    void reset();

    // ---- CanvasTransform

    void scale(double x, double y);

    /** {@code angle} ラジアン（時計回り）回す。 */
    void rotate(double angle);

    void translate(double x, double y);

    /** 今の変換に行列 {@code [a c e; b d f]} を掛ける。 */
    void transform(double a, double b, double c, double d, double e, double f);

    /** 変換を行列 {@code [a c e; b d f]} にする。有限でない値を含めば何もしない。 */
    void setTransform(double a, double b, double c, double d, double e, double f);

    void resetTransform();

    // ---- CanvasCompositing・CanvasImageSmoothing

    /** 不透明度（{@code globalAlpha}。既定 1）。 */
    double getGlobalAlpha();

    /** 不透明度を決める。0〜1 の外と有限でない値は無視する。 */
    void setGlobalAlpha(double alpha);

    /** 重ね方（{@code globalCompositeOperation}。既定 {@code source-over}）。 */
    String getGlobalCompositeOperation();

    /** 重ね方を決める（Compositing and Blending の名前）。知らない名前は無視する。 */
    void setGlobalCompositeOperation(String operation);

    boolean isImageSmoothingEnabled();

    void setImageSmoothingEnabled(boolean enabled);

    // ---- CanvasFillStrokeStyles

    /** 塗りの様式（{@code fillStyle}）: 色なら直列化した文字（不透明は {@code #rrggbb}、ほかは {@code rgba(r, g, b, a)}）、ほかは {@link CanvasGradient}。 */
    Object getFillStyle();

    /** 塗りを CSS の色にする。色として読めない文字と {@code currentcolor} は無視する。 */
    void setFillStyle(String color);

    void setFillStyle(CanvasGradient gradient);

    /** 線の様式（{@code strokeStyle}。形は {@link #getFillStyle} と同じ）。 */
    Object getStrokeStyle();

    void setStrokeStyle(String color);

    void setStrokeStyle(CanvasGradient gradient);

    CanvasGradient createLinearGradient(double x0, double y0, double x1, double y1);

    CanvasGradient createRadialGradient(double x0, double y0, double r0, double x1, double y1, double r1);

    /** 角度 {@code startAngle}（ラジアン）から中心 {@code (x, y)} の周りに色を回すグラデーション。 */
    CanvasGradient createConicGradient(double startAngle, double x, double y);

    // ---- CanvasShadowStyles

    double getShadowOffsetX();

    void setShadowOffsetX(double offset);

    double getShadowOffsetY();

    void setShadowOffsetY(double offset);

    double getShadowBlur();

    /** ぼかしを決める。負と有限でない値は無視する。 */
    void setShadowBlur(double blur);

    /** 影の色（直列化した文字。既定は透明の {@code rgba(0, 0, 0, 0)}）。 */
    String getShadowColor();

    void setShadowColor(String color);

    // ---- CanvasRect

    void clearRect(double x, double y, double w, double h);

    void fillRect(double x, double y, double w, double h);

    /** 矩形の線を引く（今のパスは変えない）。 */
    void strokeRect(double x, double y, double w, double h);

    // ---- CanvasDrawPath

    /** 今のパスを空にする（{@code beginPath()}）。 */
    void beginPath();

    /** 今のパスを塗る（規則 {@code nonzero}）。 */
    void fill();

    /** 今のパスを規則 {@code fillRule}（{@code nonzero}・{@code evenodd}）で塗る。 */
    void fill(String fillRule);

    void stroke();

    /** 今のパスで切り抜きを狭める（規則 {@code nonzero}）。 */
    void clip();

    void clip(String fillRule);

    /** 点 {@code (x, y)}（画素。変換の前）が今のパスの中か（規則 {@code nonzero}）。 */
    boolean isPointInPath(double x, double y);

    boolean isPointInPath(double x, double y, String fillRule);

    /** 点が今のパスの線の上か（今の線の太さ・端・結合で）。 */
    boolean isPointInStroke(double x, double y);

    // ---- CanvasText

    void fillText(String text, double x, double y);

    /** 幅が {@code maxWidth} を超えれば横に縮めて塗る。 */
    void fillText(String text, double x, double y, double maxWidth);

    void strokeText(String text, double x, double y);

    void strokeText(String text, double x, double y, double maxWidth);

    /** 今の {@code font}・{@code textAlign}・{@code textBaseline} で文字を測る。 */
    TextMetrics measureText(String text);

    // ---- CanvasPathDrawingStyles

    double getLineWidth();

    /** 線の太さを決める。正でない値と有限でない値は無視する。 */
    void setLineWidth(double width);

    String getLineCap();

    /** 線の端（{@code butt}・{@code round}・{@code square}）。ほかは無視する。 */
    void setLineCap(String cap);

    String getLineJoin();

    /** 線の結合（{@code round}・{@code bevel}・{@code miter}）。ほかは無視する。 */
    void setLineJoin(String join);

    double getMiterLimit();

    void setMiterLimit(double limit);

    /** 破線の長さの並び。負・有限でない値を含めば無視し、奇数個なら 2 回繰り返す。 */
    void setLineDash(List<Double> segments);

    /** 破線の長さの並び（偶数個。写し）。 */
    List<Double> getLineDash();

    double getLineDashOffset();

    void setLineDashOffset(double offset);

    // ---- CanvasTextDrawingStyles

    /** 書体（CSS の {@code font} の一括指定。既定 {@code 10px sans-serif}）。 */
    String getFont();

    /** 書体を決める。読めない指定は無視する。 */
    void setFont(String font);

    String getTextAlign();

    /** 揃え（{@code start}・{@code end}・{@code left}・{@code right}・{@code center}）。ほかは無視する。 */
    void setTextAlign(String align);

    String getTextBaseline();

    /** 基準の線（{@code top}・{@code hanging}・{@code middle}・{@code alphabetic}・{@code ideographic}・{@code bottom}）。 */
    void setTextBaseline(String baseline);

    String getDirection();

    /** 向き（{@code ltr}・{@code rtl}・{@code inherit}）。 */
    void setDirection(String direction);

    // ---- CanvasPath

    void closePath();

    void moveTo(double x, double y);

    void lineTo(double x, double y);

    void quadraticCurveTo(double cpx, double cpy, double x, double y);

    void bezierCurveTo(double cp1x, double cp1y, double cp2x, double cp2y, double x, double y);

    /** 半径 {@code radius} の角の丸み。負の半径は {@code IndexSizeError} の {@link io.github.bulixengine.api.dom.DOMException DOMException}。 */
    void arcTo(double x1, double y1, double x2, double y2, double radius);

    void rect(double x, double y, double w, double h);

    /** 角を丸めた矩形（半径 0）。 */
    void roundRect(double x, double y, double w, double h);

    /** 4 つの角を半径 {@code radii} で丸めた矩形。負の半径は {@code RangeError} にあたる {@link IllegalArgumentException}。 */
    void roundRect(double x, double y, double w, double h, double radii);

    /** 円弧（時計回り）。負の半径は {@code IndexSizeError} の {@link io.github.bulixengine.api.dom.DOMException DOMException}。 */
    void arc(double x, double y, double radius, double startAngle, double endAngle);

    void arc(double x, double y, double radius, double startAngle, double endAngle, boolean counterclockwise);

    void ellipse(double x, double y, double radiusX, double radiusY, double rotation, double startAngle, double endAngle);

    void ellipse(double x, double y, double radiusX, double radiusY, double rotation, double startAngle, double endAngle,
                 boolean counterclockwise);
}
