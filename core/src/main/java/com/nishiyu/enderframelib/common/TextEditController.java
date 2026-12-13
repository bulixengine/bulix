package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.dom.node.CoreEvent;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.paint.OverlayOps;
import com.nishiyu.enderframelib.core.paint.scene.SceneLocation;
import com.nishiyu.enderframelib.core.text.font.OutlineFontFace;
import com.nishiyu.enderframelib.core.text.model.FontResolver;

import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.LongSupplier;

/**
 * 1 つのビューのテキスト欄（{@code <input>} の文字の欄・{@code <textarea>}）の編集（M4-3a。計画書 §3.6 の {@code InputController} の
 * テキスト編集と IME の部品）。欄ごとのキャレット・選択・IME の未確定文字列（{@link TextEditing.State}）を持ち、キー・文字・IME・押下と
 * ドラッグを {@link TextEditing} の規則で値の変更にして、{@link UiInput} の {@code beforeinput} / {@code input} を通して DOM へ書く。
 *
 * <p>スタンドアロンのビュー（{@link StandaloneHost}）と MOD の画面・世界の面は、どちらもこの部品だけで編集する（以前は MOD が Minecraft の
 * 隠した入力欄と textarea 用の別の編集器を持っていた）。ホストに残るのは、どのキーを編集に渡すか（Enter で送信・Esc で抜けるなど）と
 * クリップボードの接続だけ。</p>
 *
 * <p>状態は節をキーに弱参照で持つ（消えた欄の状態は残らない）。スレッドセーフではない（ビューの論理のスレッドだけが呼ぶ）。</p>
 */
public final class TextEditController {
    private static final int MULTI_CLICK_MS = 500;
    private static final double MULTI_CLICK_PX = 4;

    private final EngineView view;
    private final UiInput input;
    private final Map<HtmlNode, TextEditing.State> states = new WeakHashMap<>();
    private TextEditing.Clipboard clipboard = TextEditing.Clipboard.inMemory();
    /** キャレット・選択・未確定文字列・値のどれかが変わるたびに増える（ホストが描き直すかを決める）。 */
    private int version;

    // 押下の数え（ダブル・トリプルクリック）とドラッグの選択
    private LongSupplier clickClock;
    private HtmlNode dragField;
    private HtmlNode lastClickField;
    private long lastClickAt;
    private double lastClickX, lastClickY;
    private int clickCount;

    TextEditController(EngineView view, UiInput input) {
        this.view = view;
        this.input = input;
        this.clickClock = () -> view.clock().millis();
    }

    /** この欄が文字の編集の対象か（{@code <input>} の文字の種類・{@code <textarea>}）。 */
    public static boolean isTextField(HtmlNode node) {
        return node != null && (node != null && node.definition().textEntry());
    }

    /** 欄の値（{@code value} 属性。無ければ空）。 */
    public static String valueOf(HtmlNode field) {
        return field.getAttributeOr("value", "");
    }

    /** 欄の編集の状態（無ければ値の末尾にキャレットを置いて作る）。 */
    public TextEditing.State state(HtmlNode field) {
        TextEditing.State st = states.computeIfAbsent(field, f -> new TextEditing.State(valueOf(f).length()));
        st.clampTo(valueOf(field)); // 値はスクリプト・サーバーからも変わる
        return st;
    }

    /** 編集の状態が変わった回数（描き直しの合図）。 */
    public int version() {
        return version;
    }

    /** クリップボード（ホストの接続。null なら部品の中だけのクリップボード）。 */
    public void clipboard(TextEditing.Clipboard clipboard) {
        this.clipboard = clipboard != null ? clipboard : TextEditing.Clipboard.inMemory();
    }

    /** 連続した押下を数える時計（テストは手で進める時計を渡す）。 */
    public void clickClock(LongSupplier clock) {
        this.clickClock = clock != null ? clock : () -> view.clock().millis();
    }

    /** 全ての欄の状態を捨てる（文書を入れ替えたとき）。 */
    public void clear() {
        states.clear();
        dragField = lastClickField = null;
        clickCount = 0;
        version++;
    }

    // ------------------------------------------------------------------
    // 値の変更
    // ------------------------------------------------------------------

    /** 文字列 {@code s} を打つ（文字の入力・IME の確定・ホストの挿入）。入ったか。 */
    public boolean type(HtmlNode field, String s) {
        if (!isTextField(field) || s == null || s.isEmpty()) return false;
        return apply(field, TextEditing.type(state(field), valueOf(field), s));
    }

    /** 文字の入力（Unicode のコードポイント）。制御文字は入れない。入ったか。 */
    public boolean typeCodePoint(HtmlNode field, int codePoint) {
        if (codePoint < 0x20 || codePoint == 0x7F) return false;
        return type(field, new String(Character.toChars(codePoint)));
    }

    /**
     * 編集のキー（矢印・Home / End・Backspace / Delete・Ctrl+A / C / X / V・単語の移動・複数行の上下。GLFW のキーコードと修飾キー）。
     * 使ったか。Enter の送信・Esc・Tab はホストが先に決める（textarea の Enter は改行として渡してよい）。
     */
    public boolean key(HtmlNode field, int key, int mods) {
        if (!isTextField(field)) return false;
        return apply(field, TextEditing.key(state(field), valueOf(field), key, mods, field.is(com.nishiyu.enderframelib.core.dom.element.ElementRole.TEXTAREA), clipboard));
    }

    /** キャレットを {@code index} へ置く（{@code extend} なら選択を広げる）。 */
    public void placeCaret(HtmlNode field, int index, boolean extend) {
        if (!isTextField(field)) return;
        TextEditing.State st = state(field);
        st.set(Math.max(0, Math.min(index, valueOf(field).length())), extend);
        version++;
    }

    /** 編集の結果を反映する。値が変わるなら {@code beforeinput} が通ってからキャレットを動かす。 */
    private boolean apply(HtmlNode field, TextEditing.Result r) {
        if (!r.handled()) return false;
        TextEditing.State st = state(field);
        if (r.changed()) {
            if (!replaceValue(field, r.text(), r.data(), r.inputType())) return false;
            int len = valueOf(field).length();
            st.caret = Math.min(r.caret(), len);
            st.anchor = Math.min(r.anchor(), len);
        } else {
            st.caret = r.caret();
            st.anchor = r.anchor();
        }
        version++;
        return true;
    }

    private boolean replaceValue(HtmlNode field, String next, String data, String inputType) {
        if (field.hasAttribute("readonly") || field.hasAttribute("disabled")) return false;
        String id = field.key();
        if (!input.beginTextEdit(id, data, inputType)) return false; // beforeinput が止めた
        input.commitTextEdit(id, next, data, inputType);
        input.updateInputLocally(id, next);
        return true;
    }

    // ------------------------------------------------------------------
    // IME
    // ------------------------------------------------------------------

    /** IME 未確定入力の開始（compositionstart）。 */
    public void compositionStart(HtmlNode field) {
        if (!isTextField(field)) return;
        state(field).startComposition();
        field.dispatchEvent(CoreEvent.composition("compositionstart", ""));
        version++;
    }

    /** IME 未確定文字列の更新（compositionupdate）。 */
    public void compositionUpdate(HtmlNode field, String data, int cursor) {
        if (!isTextField(field)) return;
        TextEditing.State st = state(field);
        if (!st.isComposing()) st.startComposition();
        st.updateComposition(data, cursor);
        field.dispatchEvent(CoreEvent.composition("compositionupdate", st.compositionText));
        version++;
    }

    /** IME の確定または取り消し（compositionend）。確定文字列があれば欄に反映する。 */
    public void compositionEnd(HtmlNode field, String data) {
        if (!isTextField(field)) return;
        TextEditing.State st = state(field);
        String committed = data != null ? data : st.endComposition();
        st.endComposition();
        field.dispatchEvent(CoreEvent.composition("compositionend", committed));
        if (committed != null && !committed.isEmpty()) apply(field, TextEditing.type(st, valueOf(field), committed));
        version++;
    }

    // ------------------------------------------------------------------
    // ポインタ（文書の座標。CSS px）
    // ------------------------------------------------------------------

    /**
     * 欄の上の押下。1 回目はキャレットを置き、続けて押すと単語（2 回）・行（3 回。1 行の欄は全体）を選ぶ。1 回目だけドラッグで選択を広げる。
     * 欄がシーンに無ければ何もしない。
     */
    public void press(HtmlNode field, double x, double y) {
        if (!isTextField(field)) return;
        int at = caretAt(field, x, y);
        int count = countClick(field, x, y);
        dragField = null;
        if (at < 0) return;
        TextEditing.State st = state(field);
        String text = valueOf(field);
        if (count == 2) {
            int[] w = TextEditing.wordRange(text, at);
            st.anchor = w[0];
            st.caret = w[1];
        } else if (count >= 3) {
            int[] l = field.is(com.nishiyu.enderframelib.core.dom.element.ElementRole.TEXTAREA) ? TextEditing.lineRange(text, at) : new int[]{0, text.length()};
            st.anchor = l[0];
            st.caret = l[1];
        } else {
            st.set(at, false);
            dragField = field; // 単語・行の選択はドラッグで崩さない
        }
        version++;
    }

    /** 押したままの移動。1 回目の押下の欄なら、キャレットを動かして選択を広げる。 */
    public void drag(double x, double y) {
        if (dragField == null) return;
        int at = caretAt(dragField, x, y);
        TextEditing.State st = state(dragField);
        if (at >= 0 && at != st.caret) {
            st.caret = at;
            version++;
        }
    }

    /** 押下の終わり（ドラッグの選択を終える）。 */
    public void release() {
        dragField = null;
    }

    private int countClick(HtmlNode field, double x, double y) {
        long now = clickClock.getAsLong();
        boolean chained = field == lastClickField && now - lastClickAt <= MULTI_CLICK_MS
                && Math.abs(x - lastClickX) <= MULTI_CLICK_PX && Math.abs(y - lastClickY) <= MULTI_CLICK_PX;
        clickCount = chained ? clickCount + 1 : 1;
        lastClickAt = now;
        lastClickX = x;
        lastClickY = y;
        lastClickField = field;
        return clickCount;
    }

    /** 点（文書の座標）の下の文字の位置。欄がシーンに無い・書体が無ければ -1。 */
    public int caretAt(HtmlNode field, double x, double y) {
        SceneLocation loc = view.locate(field);
        OutlineFontFace face = loc != null ? TextFieldOverlay.face(fonts(), loc) : null;
        if (face == null) return -1;
        return TextFieldOverlay.caretAt(loc, face, valueOf(field), field.is(com.nishiyu.enderframelib.core.dom.element.ElementRole.TEXTAREA), x, y);
    }

    // ------------------------------------------------------------------
    // 重ね描き
    // ------------------------------------------------------------------

    /** 欄の選択範囲（行ごとの矩形）・IME の未確定文字列・キャレットを {@code out} へ足す（シーンの外の重ね描き）。 */
    public void overlay(OverlayOps out, HtmlNode field) {
        if (!isTextField(field)) return;
        SceneLocation loc = view.locate(field);
        OutlineFontFace face = loc != null ? TextFieldOverlay.face(fonts(), loc) : null;
        if (face == null) return;
        TextFieldOverlay.build(out, field.key(), loc, face, valueOf(field), field.is(com.nishiyu.enderframelib.core.dom.element.ElementRole.TEXTAREA), state(field));
    }

    /** 欄のキャレットの矩形 {x, y, w, h}（文書の座標。IME の候補窓の位置）。欄がシーンに無ければ null。 */
    public float[] caretRect(HtmlNode field) {
        if (!isTextField(field)) return null;
        OverlayOps out = new OverlayOps();
        overlay(out, field);
        float[] caret = OverlayOps.boundsOf(out.build(), field.key() + "_caret");
        if (caret != null) return caret;
        SceneLocation loc = view.locate(field);
        return loc == null ? null
                : new float[]{loc.x() + loc.bL() + 4f, loc.y() + loc.bT() + 4f, 1f, Math.max(1f, loc.h() - loc.bT() - loc.bB() - 8f)};
    }

    private FontResolver fonts() {
        return view.host().fontResolver();
    }
}
