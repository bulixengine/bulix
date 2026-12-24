package io.github.bulixengine.common.input;

import io.github.bulixengine.common.view.EngineView;
import io.github.bulixengine.common.view.PanelSpace;
import io.github.bulixengine.core.dom.node.EditableDom;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.TextControls;
import io.github.bulixengine.core.paint.OverlayOps;
import io.github.bulixengine.core.paint.scene.SceneLocation;
import io.github.bulixengine.platform.window.Clipboard;
import io.github.bulixengine.platform.window.KeyCodes;
import org.jetbrains.annotations.Nullable;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.DoubleSupplier;

/**
 * 1 つのビューのテキスト編集の受け口（{@code <input>} の文字の欄・{@code <textarea>}・{@code contenteditable} の編集の根。M4-3a・M6f-3E・M6a-9）。
 *
 * <p>欄の種類ごとの編集は {@link TargetEditor} の 2 つの実装に任せ、ここは種類に依らないものだけを持つ: キャレットの点滅（{@link CaretBlink}）・
 * 取り消しとやり直し（{@link EditHistory}）・続けた押下の数えとドラッグの選択・クリップボード・描き直しの合図。</p>
 *
 * <p>スレッドセーフではない（ビューの論理のスレッドだけが呼ぶ）。</p>
 */
public final class TextEditController {
    private static final int MULTI_CLICK_MS = 500;
    private static final double MULTI_CLICK_PX = 4;

    private final EngineView view;
    private final EditHistory history = new EditHistory();
    private final FieldEditor fields;
    private final HostEditor hosts;
    /** 取り消した操作のある欄へフォーカスを移す口。 */
    private final Consumer<HtmlNode> refocus;
    private final CaretBlink blink;
    private Clipboard clipboard = Clipboard.inMemory();
    /** キャレット・選択・未確定文字列・値・点滅のどれかが変わるたびに増える。 */
    private int version;

    // 押下の数え（ダブル・トリプルクリック）とドラッグの選択
    private DoubleSupplier clickClock;
    private HtmlNode dragField;
    private HtmlNode lastClickField;
    private double lastClickAt;
    private double lastClickX, lastClickY;
    private int clickCount;

    TextEditController(EngineView view, FieldInput input, Consumer<HtmlNode> refocus) {
        this.view = view;
        this.fields = new FieldEditor(view, input, history);
        this.hosts = new HostEditor(view, history);
        this.refocus = refocus;
        this.clickClock = () -> view.clock().now();
        this.blink = new CaretBlink(view, () -> version++);
    }

    // ------------------------------------------------------------------
    // 編集の対象
    // ------------------------------------------------------------------

    /** この欄がフォームの文字入力欄（{@code <input>} の文字の種類・{@code <textarea>}）か。 */
    public static boolean isTextField(HtmlNode node) {
        return node != null && node.definition().textEntry();
    }

    /** 編集の対象（フォームの文字入力欄または {@code contenteditable} の編集の根）か。 */
    public static boolean isEditableTarget(HtmlNode node) {
        return isTextField(node) || EditableDom.isEditingHost(node);
    }

    /** 編集の対象 {@code target} の種類の編集。 */
    TargetEditor editor(HtmlNode target) {
        return isTextField(target) ? fields : hosts;
    }

    /** 欄の編集の状態（無ければ値の末尾にキャレットを置いて作る）。 */
    public TextEditing.State state(HtmlNode field) {
        return fields.state(field);
    }

    /** 編集の状態が変わった回数（描き直しの合図）。 */
    public int version() {
        return version;
    }

    /** クリップボード（ホストの接続。null なら部品の中だけのクリップボード）。 */
    public void clipboard(Clipboard clipboard) {
        this.clipboard = clipboard != null ? clipboard : Clipboard.inMemory();
    }

    /** 連続した押下を数える時計（テストは手で進める時計を渡す）。 */
    public void clickClock(DoubleSupplier clock) {
        this.clickClock = clock != null ? clock : () -> view.clock().now();
    }

    /** 全ての編集状態・履歴・点滅タイマーを捨てる（文書を入れ替えたとき）。 */
    public void clear() {
        blink.stop();
        fields.clear();
        hosts.clear();
        history.clear();
        dragField = lastClickField = null;
        clickCount = 0;
        version++;
    }

    /** 現在のフォーカス先に合わせて点滅と初期選択を整える（JS が既に置いた選択は上書きしない）。 */
    void syncFocus(@Nullable HtmlNode focused) {
        boolean editable = isEditableTarget(focused);
        if (!editable || editor(focused) != hosts) hosts.leave();
        if (!editable) blink.stop();
        else blink.sync(focused, editor(focused).focus(focused));
    }

    /** 編集か移動をしたなら、点滅を始めからにして、描き直しの合図を出す。 */
    private boolean changed(boolean done) {
        if (!done) return false;
        syncFocus(view.interactionState().focusedNode());
        blink.resetVisible();
        version++;
        return true;
    }

    // ------------------------------------------------------------------
    // 編集
    // ------------------------------------------------------------------

    /** 文字列 {@code s} を打つ（文字の入力・IME の確定・ホストの挿入）。入ったか。 */
    public boolean type(HtmlNode target, String s) {
        return s != null && !s.isEmpty() && isEditableTarget(target) && changed(editor(target).type(target, s));
    }

    /** 文字の入力（Unicode のコードポイント）。制御文字は入れない。入ったか。 */
    public boolean typeCodePoint(HtmlNode target, int codePoint) {
        if (codePoint < 0x20 || codePoint == 0x7F) return false;
        return type(target, new String(Character.toChars(codePoint)));
    }

    /**
     * 編集のキー（矢印・Home / End・Backspace / Delete・Enter（textarea / contenteditable）・Ctrl+A / C / X / V / Z / Y）。
     */
    public boolean key(HtmlNode target, int key, int mods) {
        if (!isEditableTarget(target)) return false;
        if ((mods & (KeyCodes.MOD_CONTROL | KeyCodes.MOD_SUPER)) != 0 && (key == 'Z' || key == 'Y')) {
            changed(travel(key == 'Y' || (mods & KeyCodes.MOD_SHIFT) != 0));
            return true;
        }
        return changed(editor(target).key(target, key, mods, clipboard));
    }

    /** 編集を 1 つ行う（ドラッグの移動・ドロップ）。{@code owner} の今の選択が、取り消したときに戻る選択になる。変わったか。 */
    boolean edit(HtmlNode owner, BooleanSupplier body) {
        return changed(history.record(() -> editor(owner).selected(owner), body));
    }

    /**
     * 最後の操作を取り消す（{@code redo} なら、取り消した操作をやり直す）。履歴はビューに 1 本なので、別の欄の操作も新しい順に戻り、フォーカスは
     * その欄へ移る。{@code beforeinput} は操作を始めた欄へ、{@code input} は操作の変えた全ての欄へ送る（どれも Chrome と同じ）。
     */
    private boolean travel(boolean redo) {
        hosts.finish();
        String type = redo ? "historyRedo" : "historyUndo";
        EditHistory.Unit unit = history.next(redo);
        if (unit == null || !unit.targets().stream().allMatch(t -> editor(t).writable(t))) return false;
        if (!editor(unit.owner()).allows(unit.owner(), type)) return false;
        unit = history.next(redo); // 受け手が何かを変えていれば、その後で戻せる操作
        if (unit == null) return false;
        history.apply(redo);
        restored(unit, redo, type);
        return true;
    }

    /**
     * 今の操作（{@link #edit} の中）をやめる: ここまでの変更を元に戻し、選択とフォーカスも操作の前へ戻す。変わった欄は、もう送った {@code input} の後で
     * 中身が戻ったことを {@code input} で知る。
     */
    void abandon() {
        EditHistory.Unit unit = history.unit();
        unit.rollback();
        restored(unit, false, "historyUndo");
    }

    /** 変更を戻した（{@code redo} ならやり直した）操作 {@code unit} の選択とフォーカスを戻し、変わった欄へ {@code input} を送る。 */
    private void restored(EditHistory.Unit unit, boolean redo, String type) {
        EditHistory.Selected to = unit.place(redo);
        if (to.target() != view.interactionState().focusedNode()) refocus.accept(to.target());
        editor(to.target()).select(to);
        for (HtmlNode t : unit.targets()) if (t.isConnected()) editor(t).sendInput(t, type);
    }

    /** キャレットを {@code index} へ置く（{@code extend} なら選択を広げる。入力欄用）。 */
    public void placeCaret(HtmlNode field, int index, boolean extend) {
        if (!isTextField(field)) return;
        TextControls.select(field, extend ? state(field).anchor() : index, index);
        changed(true);
    }

    // ------------------------------------------------------------------
    // IME
    // ------------------------------------------------------------------

    /** IME 未確定入力の開始（compositionstart）。 */
    public void compositionStart(HtmlNode target) {
        if (!isEditableTarget(target)) return;
        editor(target).compositionStart(target);
        composed(target);
    }

    /** IME 未確定文字列の更新（compositionupdate）。 */
    public void compositionUpdate(HtmlNode target, String data, int cursor) {
        if (!isEditableTarget(target)) return;
        editor(target).compositionUpdate(target, data, cursor);
        composed(target);
    }

    private void composed(HtmlNode target) {
        syncFocus(target);
        version++;
    }

    /** IME の確定または取り消し（compositionend）。確定文字列があれば反映する。 */
    public void compositionEnd(HtmlNode target, String data) {
        if (!isEditableTarget(target)) return;
        editor(target).compositionEnd(target, data);
        changed(true);
    }

    // ------------------------------------------------------------------
    // ポインタ（画面の座標。CSS px）
    // ------------------------------------------------------------------

    public void press(HtmlNode target, double x, double y) {
        if (!isEditableTarget(target)) return;
        int count = countClick(target, x, y);
        boolean placed = changed(editor(target).press(target, x, y, count));
        dragField = placed && count == 1 ? target : null;
    }

    public void drag(double x, double y) {
        if (dragField != null) changed(editor(dragField).drag(dragField, x, y));
    }

    public void release() {
        dragField = null;
    }

    private int countClick(HtmlNode field, double x, double y) {
        double now = clickClock.getAsDouble();
        boolean chained = field == lastClickField && now - lastClickAt <= MULTI_CLICK_MS
                && Math.abs(x - lastClickX) <= MULTI_CLICK_PX && Math.abs(y - lastClickY) <= MULTI_CLICK_PX;
        clickCount = chained ? clickCount + 1 : 1;
        lastClickAt = now;
        lastClickX = x;
        lastClickY = y;
        lastClickField = field;
        return clickCount;
    }

    /** 画面の点の下の文字の位置。対象がシーンに無い・書体が無ければ -1。 */
    public int caretAt(HtmlNode target, double x, double y) {
        return isEditableTarget(target) ? editor(target).hit(target, x, y) : -1;
    }

    // ------------------------------------------------------------------
    // 重ね描き・IME 情報
    // ------------------------------------------------------------------

    /** 選択範囲・IME の未確定状態・キャレットを {@code out} へ足す（シーンの外の重ね描き）。 */
    public void overlay(OverlayOps out, HtmlNode target) {
        if (!isEditableTarget(target)) return;
        syncFocus(target);
        HtmlNode panel = PanelSpace.panelOf(target);
        if (panel != null) { // 板の絵の上に描く（P6c）
            SceneLocation at = view.locate(panel);
            if (at == null) return;
            out = out.inPanel(panel.nodeId(), at.x(), at.y());
        }
        editor(target).overlay(out, target, blink.isVisible());
    }

    /** キャレットの矩形 {x, y, w, h}（画面の座標。IME の候補窓の位置）。無ければ null。 */
    public float[] caretRect(HtmlNode target) {
        float[] rect = isEditableTarget(target) ? editor(target).caret(target) : null, seen = PanelSpace.toScreen(view, target, rect);
        return seen != null ? seen : rect; // 視点の後ろの板: 位置は決まらないが、編集の状態は答える
    }

    /** 編集対象 {@code target} の {@link EditSnapshot}（{@code InputFacts} / {@code EditState} 用）。 */
    @Nullable
    EditSnapshot snapshot(HtmlNode target) {
        float[] caret = caretRect(target);
        return caret == null ? null : editor(target).snapshot(target, caret);
    }
}
