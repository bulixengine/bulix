package io.github.bulixengine.core.l2_document.dom.html_elements;

import io.github.bulixengine.api.canvas.CanvasRenderingContext2D;
import io.github.bulixengine.api.canvas.HTMLCanvasElement;
import io.github.bulixengine.core.l2_document.dom.document_context.DocumentContext;
import io.github.bulixengine.core.l2_document.dom.dom_types.ChangeKind;
import org.jetbrains.annotations.Nullable;

/**
 * {@code <canvas>}（HTML §4.12.5。BX-366B）。描く文脈と画素は {@link CanvasBacking} が持ち、初めて {@code getContext("2d")} を呼んだときに作る
 * （呼ばない canvas は画素を持たず、透明）。描いたら変更台帳に {@link ChangeKind#REPLACED} を 1 度だけ書き、箱の組み立てが確定した画素を写す
 * （写したら次の描画でまた書く）。
 */
public final class CanvasElement extends HtmlElement implements HTMLCanvasElement {
    /** 既定の大きさ（HTML §4.12.5）。 */
    public static final int DEFAULT_WIDTH = 300, DEFAULT_HEIGHT = 150;

    private CanvasBacking backing;
    /** 描いたことを台帳に書いたが、まだ写していない。 */
    private boolean announced;

    CanvasElement(String tag) {
        super(tag);
    }

    @Override public int getWidth() { return side("width", DEFAULT_WIDTH); }

    @Override public void setWidth(int width) { resize("width", width); }

    @Override public int getHeight() { return side("height", DEFAULT_HEIGHT); }

    @Override public void setHeight(int height) { resize("height", height); }

    @Nullable
    @Override
    public CanvasRenderingContext2D getContext(String contextId) {
        if (!"2d".equals(contextId)) return null;
        if (backing == null) backing = CanvasBacking.Factory.get().create(this);
        return backing.context();
    }

    /** 描く文脈と画素（まだ {@code getContext("2d")} を呼んでいなければ null）。箱の組み立てが読む。 */
    public @Nullable CanvasBacking backing() {
        return backing;
    }

    /** 描く文脈が画素を変えた: 次のフレームで箱を作り直して画素を写すよう、台帳に 1 度だけ書く。 */
    public void contentChanged() {
        if (announced) return;
        if (getOwnerDocument() instanceof DocumentContext doc && isConnected()) {
            announced = true;
            doc.interactionState().changeLedger().append(this, ChangeKind.REPLACED);
        }
    }

    /** 箱の組み立てが画素を写した（次に描いたらまた台帳に書く）。 */
    public void contentTaken() {
        announced = false;
    }

    /** HTML の「負でない整数の解析」の値（読めない・範囲の外は既定）。箱の固有の大きさと同じ規則。 */
    private int side(String name, int def) {
        String v = getAttribute(name);
        if (v == null) return def;
        try {
            int i = Integer.parseInt(v.trim());
            return i >= 0 && i <= 32767 ? i : def;
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private void resize(String name, int value) {
        setAttribute(name, Integer.toString(Math.max(0, value)));
        if (backing != null) backing.sizeAttributeSet();
    }
}
