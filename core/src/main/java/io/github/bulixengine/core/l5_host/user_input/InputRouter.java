package io.github.bulixengine.core.l5_host.user_input;

import io.github.bulixengine.core.l5_host.user_input.popup_controls.ElementInspector;
import io.github.bulixengine.core.l5_host.user_input.popup_controls.SelectController;
import io.github.bulixengine.core.l5_host.user_input.popup_controls.Tooltips;
import io.github.bulixengine.core.l5_host.user_input.drag_and_drop.DragController;
import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.EditSnapshot;
import io.github.bulixengine.core.l5_host.user_input.text_editing.focus_and_clipboard.InputDevice;
import io.github.bulixengine.core.l5_host.user_input.text_editing.focus_and_clipboard.InputFocus;
import io.github.bulixengine.core.l5_host.user_input.text_editing.TextEditController;
import io.github.bulixengine.core.l5_host.user_input.text_editing.focus_and_clipboard.UiFocus;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l5_host.live_view.pointer_state.PointerTracker;
import io.github.bulixengine.platform.window.DragData;
import io.github.bulixengine.platform.window.DropEffect;
import io.github.bulixengine.host.PointerState;
import io.github.bulixengine.platform.window.KeyCodes;

import io.github.bulixengine.web.KeyboardEvent;
import io.github.bulixengine.core.l2_document.dom.node_tree.AccessKeys;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.event_objects.CoreEvent;
import io.github.bulixengine.core.l2_document.dom.node_tree.FormController;
import io.github.bulixengine.core.l2_document.dom.node_tree.FormRules;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.StandardDefaultActions;
import io.github.bulixengine.core.l2_document.dom.node_tree.TextControls;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.OverlayOps;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHit;
import io.github.bulixengine.core.l1_base.scene3d.ViewportState;


/**
 * 1 つのビューの窓の入力の振り分け（BX-247B。計画書 §3.6 の {@code InputController} の部品。{@link UiInput#router()}）: 窓から来たポインタ・
 * ボタン・ホイール・キー・文字・IME を、{@code <select>} の一覧（{@link SelectController}）・テキスト欄の編集（{@link TextEditController}）・
 * フォーカスとポインタの捕捉（{@link InputFocus}）・スクロール（{@link ScrollInput}）・文書のイベントの合成（{@link UiInput}）へ配り、
 * キーの既定動作（{@code Tab}・十字キー・{@code Enter}・{@code Space}・{@code F12} の要素インスペクタ）と、カメラを回せる 3D の窓の
 * {@code <viewport-3d>} のカメラの回転・ズームを行う。以前は {@code StandaloneView} が持っていた。窓のホスト（{@code StandaloneHost}）は
 * 窓の座標を CSS px にしてここへ渡すだけで、入力の状態を持たない。
 *
 * <p>座標は文書の左上が原点の CSS px。キーは GLFW のキーコード（{@code Keys}）。見た目が変わる入力（一覧・キャレット・選択・
 * インスペクタ）のあとは {@link #takeRedraw()} が true を返すので、ホストはそれで描き直す。スレッドセーフではない。</p>
 */
public final class InputRouter {
    /** ドラッグ 1 px でカメラを回す角度。 */
    private static final float ORBIT_RAD_PER_PIXEL = (float) Math.toRadians(0.4);
    /** ホイール 1 目盛りで近づく倍率（上に回すと近づく）。 */
    private static final double ORBIT_ZOOM_PER_NOTCH = 0.9;

    private final EngineView view;
    private final UiInput input;
    private final TextEditController edit;
    private final SelectController select;
    private final InputFocus focus;
    private final ScrollInput scrolling;
    /** {@code title} のツールチップ（BX-361D）。 */
    private final Tooltips tooltips;
    /** ビュー内のドラッグ＆ドロップ（HTML §6.11。BX-361F）。 */
    private final DragController drag;
    /** IME の変換の行き先。 */
    private final ImeInput ime;

    /** ビューの装置（ポインタの位置・押しているボタン。文書をまたいで続く）。 */
    private final InputDevice device;
    /** 前に描き直しを頼んだときの編集の版と、フォーカスのあるテキスト欄（{@link #caretChanged}）。 */
    private int seenEdit;
    private HtmlNode seenField;
    /** 前に {@link #hoverAfterScroll} が見たスクロールの版（文書の最初のフレームでは必ず当て直すので、無い版から始める）。 */
    private int hoverScrollVersion = -1;
    /** 押下を一覧が使ったので、対になる解放は文書へ渡さない。 */
    private boolean swallowRelease;
    /** 左ボタンを押した位置がカメラを回せる 3D の窓なら、その窓（ドラッグでカメラを回している間だけ非 null）。 */
    private ViewportState orbit;
    private boolean redraw;
    /** 今の入力の結果（{@link #beginInput}〜{@link #endInput}。{@code View#input} の {@code InputResult}。BX-362B）。 */
    private boolean outPrevented, outConsumed;
    /** 押下を使ったキー（対の解放も使ったことにする。押し続ける間だけ）。 */
    private final java.util.Set<Integer> consumedKeys = new java.util.HashSet<>();
    /** 今の押下をビューが使ったか（握っている要素は {@code InputSessionState#pressed}。要素が文書から外れても、離すまで残る）。 */
    private boolean heldConsumed;

    /** リンクの遷移先の振り分け: {@code #id} は同じページ内のスクロール、それ以外はホストへ。 */
    private final UiInput.ClickSink linkSink = new UiInput.ClickSink() {
        @Override
        public void action(String action, SceneHit clicked, int button) {
            if (action == null) return;
            if (action.startsWith("#")) scrolling.scrollToAnchor(action.substring(1));
            else device.navigate(action);
        }
    };

    public InputRouter(EngineView view, UiInput input) {
        this.view = view;
        this.input = input;
        this.device = input.device();
        this.edit = input.textEdit();
        this.select = input.select();
        this.focus = input.focus();
        this.scrolling = input.scrolling();
        this.tooltips = new Tooltips(view, () -> redraw = true);
        this.drag = new DragController(view, device, edit, focus, () -> redraw = true);
        this.ime = new ImeInput(edit, device, this::typingTarget);
    }

    /** ドラッグ＆ドロップの取りまとめ（状態の写し・外のドラッグの結果・OS へ渡すドラッグはここへ直に問う）。 */
    public DragController drag() {
        return drag;
    }

    /** 外からのドラッグの答え。受けるなら、ビューが入力を使ったことにする。 */
    private DropEffect taken(DropEffect eff) {
        if (eff != DropEffect.NONE) outPrevented = outConsumed = true;
        return eff;
    }

    /** 窓からのドラッグ入出力を委譲する（BX-361G）。 */
    public DropEffect dragEnter(double x, double y, int mods, DragData data) {
        return taken(drag.onExternalEnter(x, y, mods, data));
    }

    public DropEffect dragOver(double x, double y, int mods, DragData data) {
        return taken(drag.onExternalOver(x, y, mods, data));
    }

    public void dragLeave() {
        drag.onExternalLeave();
        consumed();
    }

    public DropEffect dragDrop(double x, double y, int mods, DragData data) {
        return taken(drag.onExternalDrop(x, y, mods, data));
    }

    public void completeExternalDrag(DropEffect effect) {
        drag.completeExternalDrag(effect);
        consumed();
    }

    /** 出ているツールチップ（文字と位置。出ていなければ null。BX-361D）。 */
    Tooltips tooltips() {
        return tooltips;
    }

    // ------------------------------------------------------------------
    // ホストとの受け渡し
    // ------------------------------------------------------------------

    /** 直近のポインタの位置（文書の左上が原点の CSS px。窓の外なら -1）。 */
    public double pointerX() {
        return device.pointerX();
    }

    public double pointerY() {
        return device.pointerY();
    }

    /** 前に呼んでから、見た目の変わる入力があったか（呼ぶと下ろす）。 */
    public boolean takeRedraw() {
        boolean was = redraw | caretChanged() | (view.document() != null && view.document().root instanceof HtmlDocument d && d.takeSelectionChange());
        redraw = false;
        seenEdit = edit.version();
        seenField = focusedTextControl();
        return was;
    }

    /** {@link #takeRedraw()} を下ろさずに見る。 */
    public boolean redrawPending() {
        return redraw || caretChanged() || view.document() != null && view.document().root instanceof HtmlDocument d && d.selectionChangePending();
    }

    /** 前に {@link #takeRedraw} を呼んでから、キャレットの見え方（点滅・編集・フォーカスのある欄）が変わったか。 */
    private boolean caretChanged() { return edit.version() != seenEdit || focusedTextControl() != seenField; }

    /** 入力 1 つの結果を数え始める（{@link #endInput} と対。BX-362B）。 */
    public void beginInput() {
        outPrevented = outConsumed = false;
    }

    /** 数えた結果のビット（{@link #PREVENTED}・{@link #CONSUMED}）。 */
    public int endInput() {
        return (outPrevented ? PREVENTED : 0) | (outConsumed ? CONSUMED : 0);
    }

    /** 入力の結果のビット: 文書のリスナーが既定動作を取り消した。 */
    public static final int PREVENTED = 1;
    /** 入力の結果のビット: ビューが入力を使った。 */
    public static final int CONSUMED = 2;

    private void consumed() {
        outConsumed = true;
    }

    /** 押下を握っている要素（押していなければ null）。 */
    public HtmlNode heldNode() {
        return view.inputState().pressed();
    }

    /**
     * 部分木 {@code subtree} が文書から外れた: 入力の途中経過が持つ中の節を放す（BX-386）。
     */
    public void removed(HtmlNode subtree) {
        if (subtree.contains(seenField)) {
            seenField = null;
            redraw = true;
        }
        if (select.removed(subtree)) redraw = true;
        edit.removed(subtree);
        drag.removed(subtree);
        tooltips.removed(subtree);
    }

    /** フォーカスのある要素から、フォーカスが離れる（まだ離れていない）: 変換はそこで終わる。頁のコードが動く。 */
    public void focusLeaves() { ime.leave(); }

    /** 表示領域の大きさが変わった: 位置が古くなる一覧を閉じる。 */
    public void resized() {
        select.close();
        redraw = true;
    }

    // ------------------------------------------------------------------
    // ポインタ
    // ------------------------------------------------------------------

    /** ポインタの移動。ホバー中の要素が変われば再スタイルを予約し、押している間はドラッグ（range・テキストの選択・3D の回転）も進める。 */
    public void mouseMove(double x, double y) {
        mouseMove(x, y, PointerState.DEFAULT);
    }

    /** {@link #mouseMove(double, double)} の、起きたときの状態を添える形。 */
    public void mouseMove(double x, double y, PointerState at) {
        PointerTracker pointers = view.inputState().pointer;
        pointers.place(at.id(), x, y);
        if (pointers.blocked(at.id())) return; // 押している指だけが動かす（位置は覚える）
        pointers.input(at, 0, false);
        pointers.moveTo(at.id());
        focus.movedTo(x, y);
        if (lockedMove()) return;
        if (orbit != null && device.leftDown()) {
            // ドラッグで回す: 右へ引くと対象が右へ回る（カメラは左へ回り込む）、下へ引くとカメラが上がって見下ろす
            orbit.dragBy(x - device.pointerX(), y - device.pointerY());
            orbit.orbit((float) (device.pointerX() - x) * ORBIT_RAD_PER_PIXEL, (float) (y - device.pointerY()) * ORBIT_RAD_PER_PIXEL);
        }
        device.pointerX(x);
        device.pointerY(y);
        if (device.inspector()) redraw = true;
        if (select.isOpen()) {
            select.hover(x, y);
            redraw = true;
            if (select.contains(x, y)) {
                consumed();
                return;
            }
        }
        if (device.leftDown() && drag.onMove(x, y)) { // HTML5 ドラッグ中はホバー・マウス移動・テキスト選択を抑止（BX-361F）
            consumed();
            return;
        }
        if (input.hover(x, y) || heldConsumed) consumed(); // 描いた所の上か、UI で押した押下のドラッグ
        view.scene3d().pointerAt(x, y);
        tooltips.pointerAt(view.interactionState().hoveredNode(), x, y);
        if (!device.leftDown()) return;
        input.drag(x, y);
        int before = edit.version();
        edit.drag(x, y);
        if (edit.version() != before) redraw = true;
    }

    /** 捕捉しているポインタが {@code (dx, dy)} だけ動いた（位置の無い相対の移動を渡す窓。BX-213J）。捕捉していなければ何もしない。 */
    public void mouseMoveBy(double dx, double dy, PointerState at) {
        if (focus.locked() == null) return;
        view.inputState().pointer.input(at, 0, false);
        focus.movedBy(dx, dy);
        lockedMove();
    }

    /** ポインタを捕捉した要素があれば、溜めた移動量をそこへ送る（位置は捕捉を始めた所のまま。文書のホバーへは渡さない）。 */
    private boolean lockedMove() {
        HtmlNode lock = focus.locked();
        if (lock == null) return false;
        input.move(lock, device.pointerX(), device.pointerY());
        consumed();
        return true;
    }

    /** ポインタの捕捉を放す（窓が前面でなくなった）。{@code refused} は窓が捕捉できなかった。 */
    public void releasePointerLock(boolean refused) { focus.unlock(refused); }

    /**
     * スクロールで中身が止まったポインタの下を動いた（前に見たスクロールの版から量が変わった）なら、同じ位置で {@code :hover} を当て直す。
     * ビューがフレームのスクロールの段の後・再スタイルの前に呼ぶ（{@code ViewHost#afterScrollSteps}。減速するスクロールはそのフレームの量で当てる）。
     * Chrome もそのフレームのスクロール量で当て直す（BX-353。前は当て直さず、ホイールで
     * 回した後もポインタの下から外れた行が {@code :hover} のまま、来た行は当たらなかった）。ポインタが文書の上に無い・開いた一覧の上なら当てない。
     */
    public void hoverAfterScroll() {
        if (focus.locked() != null) return;
        if (device.inside() && !(select.isOpen() && select.contains(device.pointerX(), device.pointerY()))) view.scene3d().pointerAt(device.pointerX(), device.pointerY()); // 3D の物が動いてポインタの下に来た・外れた
        int v = view.scrollState().version();
        if (v == hoverScrollVersion) return;
        hoverScrollVersion = v;
        rehover(true);
    }

    /** 今の位置で {@code :hover} を当て直す（{@code untimed} なら入力ではない変化で、イベントに前の入力の時刻を付けない）。 */
    private void rehover(boolean untimed) {
        if (focus.locked() != null || !device.inside() || (select.isOpen() && select.contains(device.pointerX(), device.pointerY()))) return;
        // ポインタの下の要素が変わらなければ何もしない（ポインタは動いていないので mousemove も送らない）
        SceneHit hit = view.hitTest(device.pointerX(), device.pointerY());
        HtmlNode under = view.target(hit); // UiInput#hover と同じ読み替え
        if (under != null && view.interactionState().isInert(under)) under = null;
        if (under == view.interactionState().hoveredNode()) return;
        if (untimed) view.inputState().pointer.untimed();
        input.hover(device.pointerX(), device.pointerY(), hit);
    }

    /**
     * ポインタが窓の外へ出た。何も無い所へ動いたときと同じ境界の事象（下の要素へ out → leave。UI Events §4.3.4。Chrome は窓を出るときに
     * 送る）を出た位置で送ってから {@code :hover} を外す（以前は {@code :hover} だけを外し、{@code mouseleave} が届かなかった）。
     */
    public void mouseLeave() {
        mouseLeave(PointerState.DEFAULT);
    }

    /** {@link #mouseLeave()} の、起きたときの状態を添える形。 */
    public void mouseLeave(PointerState at) {
        PointerTracker pointers = view.inputState().pointer;
        int id = pointers.resolve(at.id());
        pointers.forget(id);
        focus.left();
        if (!pointers.isAt(id) || focus.locked() != null) return; // ほかの指が離れた: 今のポインターの下は変わらない
        pointers.input(at, 0, false);
        tooltips.leave();
        if (drag.isActive()) {
            drag.onMouseLeave();
            device.leave();
            return;
        }
        view.scene3d().pointerLeft();
        if (device.inside()) input.hover(device.pointerX(), device.pointerY(), null);
        else view.edits().hover(null);
        device.leave();
    }

    /**
     * ボタンの押下と解放（GLFW の番号: 0=左・1=右・2=中）。左は押している間 {@code :active}、押した要素の上で離すと {@code click} と既定動作。
     * 押した要素から近いフォーカスできる祖先へフォーカスが移り、テキスト欄ならキャレットを置き、{@code <select>} なら一覧を開く。
     * 右・中は押下で {@code pointerdown} / {@code mousedown}、押した要素の上で離すと右は {@code contextmenu}、右と中は {@code auxclick}。
     * 一覧が開いている間の押下は選ぶか閉じるかだけで、その解放は文書へ渡さない。
     */
    public void mouseButton(boolean down, int hostButton) {
        mouseButton(down, hostButton, PointerState.DEFAULT);
    }

    /** {@link #mouseButton(boolean, int)} の、起きたときの状態を添える形。 */
    public void mouseButton(boolean down, int hostButton, PointerState at) {
        PointerTracker pointers = view.inputState().pointer;
        int id = pointers.resolve(at.id());
        if (pointers.blocked(id)) return; // 押せるポインターは同時に 1 つ
        pointers.input(at, UiInput.buttonsMask(UiInput.domButton(hostButton)), down);
        goTo(id);
        button(down, hostButton);
        pointers.pressing(device.leftDown() || device.otherButton() != -1 ? id : null);
    }

    /** 今の位置を、ポインター {@code id} が最後に居た所へ移す（下の要素が替われば {@code :hover} と境界のイベントも）。 */
    private void goTo(int id) {
        PointerTracker pointers = view.inputState().pointer;
        double[] p = pointers.isAt(id) ? null : pointers.placeOf(id);
        pointers.moveTo(id);
        if (p == null || p[0] == device.pointerX() && p[1] == device.pointerY()) return;
        device.pointerX(p[0]);
        device.pointerY(p[1]);
        rehover(false);
    }

    private void button(boolean down, int hostButton) {
        tooltips.dismiss();
        if (hostButton < 0 || hostButton > 2) return;
        HtmlNode lock = focus.locked();
        if (lock != null) {
            if (!down) forgetPress(); // 押している間に捕捉した
            input.lockedButton(lock, device.pointerX(), device.pointerY(), hostButton, down, linkSink);
            consumed();
            return;
        }
        if (!down && heldConsumed && (hostButton == 0 ? device.leftDown() : device.otherButton() == hostButton)) consumed(); // UI で押した押下の解放
        if (hostButton != 0) {
            otherButton(down, hostButton);
        } else if (down) {
            leftPressed();
        } else {
            device.leftDown(false);
            ViewportState orbited = orbit;
            orbit = null;
            edit.release();
            boolean dropped = drag.onLeftRelease(device.pointerX(), device.pointerY());
            if (!takeSwallowedRelease() && !dropped) input.release(device.pointerX(), device.pointerY(), 0, true, linkSink);
            else if (dropped) letGo();
            if (orbited != null) orbited.resetDrag(); // click を配った後
            heldConsumed = false;
        }
    }

    /** 文書の押下の途中（ドラッグ・文字の選択・3D の回転）を、離さずに忘れる。 */
    private void forgetPress() {
        if (!device.leftDown() && device.otherButton() == -1) return;
        device.leftDown(false);
        device.otherButton(-1);
        orbit = null;
        edit.release();
        drag.cancel();
        letGo();
        view.inputState().dragging = null;
        heldConsumed = false;
    }

    /** 押した要素を放す（{@code click} は起きない）。 */
    private void letGo() {
        view.edits().press(null);
        view.inputState().press(null, null);
    }

    /** 押下の結果 {@code pressed} を覚える（文書の描いた所の上なら使った押下）。 */
    private void hold(UiInput.PressResult pressed) {
        heldConsumed = pressed != null;
        if (heldConsumed) consumed();
    }

    private void leftPressed() {
        if (select.isOpen()) {
            redraw = true;
            if (select.press(device.pointerX(), device.pointerY(), null)) { // 閉じる押下が select 自身なら開き直さない
                swallowRelease = true;
                consumed();
                return;
            }
        }
        device.leftDown(true);
        HtmlNode root = view.rootNode();
        UiInput.PressResult pressed = input.press(device.pointerX(), device.pointerY(), 0, UiInput.Host.NONE);
        hold(pressed);
        if (view.rootNode() != root) return; // 受け手が文書を替えた
        SceneHit hit = pressed == null ? null : pressed.hit();
        orbit = view.target(hit) == null ? null : view.scene3d().orbitTarget(hit);
        if (orbit != null) orbit.resetDrag();
        HtmlNode focusable = focus.press(heldNode()); // 押した要素は、受け手が済むたびに読み直す（外れていれば null）
        edit.release();
        boolean isScrollbar = hit != null && hit.isScrollbar();
        boolean waits = !isScrollbar && orbit == null && drag.onLeftPress(heldNode(), focusable, device.pointerX(), device.pointerY());
        if (!waits && focusable != null && TextEditController.isEditableTarget(focusable)) {
            edit.press(focusable, device.pointerX(), device.pointerY()); // キャレット・単語・行の選択
            redraw = true;
        } else if (focusable != null && focusable.is(io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole.SELECT) && select.open(focusable)) {
            redraw = true;
        }
    }

    /** 左以外のボタン。押しているのは 1 つのボタンだけとして扱う（別のボタンの押下中の押下は無視）。 */
    private void otherButton(boolean down, int hostButton) {
        if (down) {
            if (device.leftDown() || device.otherButton() != -1) return;
            device.otherButton(hostButton);
            if (select.isOpen()) {
                select.close();
                redraw = true;
                swallowRelease = true;
                consumed();
                return;
            }
            hold(input.press(device.pointerX(), device.pointerY(), hostButton, UiInput.Host.NONE));
            return;
        }
        if (device.otherButton() != hostButton) return;
        device.otherButton(-1);
        if (!takeSwallowedRelease()) input.release(device.pointerX(), device.pointerY(), hostButton, true, linkSink);
        heldConsumed = false;
    }

    private boolean takeSwallowedRelease() {
        boolean was = swallowRelease;
        swallowRelease = false;
        return was;
    }

    /**
     * ホイール（上・左に回すと正の目盛り）。ポインタの下の要素へ {@code wheel} を送り、止められなければ、カメラを回せる 3D の窓なら
     * ズームし、そうでなければポインタの下のスクロールする箱を減速して動かす（{@link ScrollInput#glide}）。使ったか。
     */
    public boolean scroll(double notchesX, double notchesY) {
        return scroll(notchesX, notchesY, PointerState.DEFAULT);
    }

    /** {@link #scroll(double, double)} の、起きたときの状態を添える形。 */
    public boolean scroll(double notchesX, double notchesY, PointerState at) {
        PointerTracker pointers = view.inputState().pointer;
        int id = pointers.resolve(at.id());
        pointers.input(at, 0, false);
        if (!pointers.blocked(id)) goTo(id);
        tooltips.dismiss();
        HtmlNode lock = focus.locked();
        SceneHit top = lock != null ? null : view.hitTest(device.pointerX(), device.pointerY());
        if (top != null || lock != null) {
            HtmlNode node = lock != null ? lock : view.target(top);
            if (node != null && !view.interactionState().isInert(node)) {
                var wheel = CoreEvent.wheel(device.pointerX(), device.pointerY(),
                        scrolling.domDelta(notchesX, true), scrolling.domDelta(notchesY, true), view.inputState().pointer.current());
                view.scene3d().enter(top, false);
                try {
                    view.inputState().events.send(node, wheel);
                } finally {
                    view.scene3d().leave();
                }
                if (wheel.isDefaultPrevented()) {
                    outPrevented = true;
                    consumed();
                    return true;
                }
            }
            if (lock != null) { // 捕捉の間は頁だけが使う
                consumed();
                return true;
            }
            ViewportState zoomed = view.target(top) == null ? null : view.scene3d().orbitTarget(top);
            if (zoomed != null && notchesY != 0) {
                zoomed.zoom((float) Math.pow(ORBIT_ZOOM_PER_NOTCH, notchesY));
                consumed();
                return true;
            }
        }
        boolean used = scrolling.glide(device.pointerX(), device.pointerY(), notchesX, notchesY);
        if (used) consumed();
        return used;
    }

    /** {@code #id} へ、その要素を囲むスクロールする箱を減速して寄せる（{@link ScrollInput#scrollToAnchor}）。 */
    public boolean scrollToAnchor(String id) {
        return scrolling.scrollToAnchor(id);
    }

    // ------------------------------------------------------------------
    // キーボード・文字・IME
    // ------------------------------------------------------------------

    /**
     * キーの押下（GLFW のキーコードと修飾キー）。ポインタを捕捉していれば {@code Esc} は捕捉を放す。{@code keydown} を（フォーカス中の要素、無ければ文書へ）送り、
     * 止められなければ既定動作: {@code F12} でインスペクタ、開いた一覧の {@code ↑↓ Enter Esc}、手前の popover か dialog を閉じる {@code Esc}、{@code Tab} でフォーカス移動、コピー・切り取り・貼り付け、テキスト欄の
     * 編集と {@code Enter} の送信、{@code <select>} を開く、十字キーの空間移動、ボタン・リンクの {@code Enter} とチェックボックス・ボタンの {@code Space}。
     */
    public void keyDown(int key, int mods) {
        keyDown(key, mods, null, null, false);
    }

    /** {@link #keyDown(int, int)} の DOM の {@code key}・{@code code} を渡す形（null ならキーコードから。公開の {@code View#input}）。 */
    public void keyDown(int key, int mods, String domKey, String domCode, boolean repeat) {
        view.inputState().pointer.key(key, mods, true);
        tooltips.dismiss();
        if (drag.onKey(key, true)) { // 引いている間の入力は頁へ渡さない（HTML §6.11.5）
            keyUsed(key);
            return;
        }
        if (key == KeyCodes.ESCAPE && focus.locked() != null) { // 頁には届かない（ブラウザと同じ）
            focus.unlock(false);
            keyUsed(key);
            return;
        }
        HtmlNode focused = focus.focused(), root = view.rootNode();
        KeyboardEvent ev = keyEvent("keydown", focused, key, mods, domKey, domCode, repeat);
        if (ev == null) return;
        if (ev.isDefaultPrevented()) {
            outPrevented = true;
            keyUsed(key);
            return;
        }
        if (view.rootNode() == root && keyDefault(focused, focus.focused(), key, mods, ev)) keyUsed(key);
    }

    private void keyUsed(int key) {
        consumed();
        consumedKeys.add(key);
    }

    /**
     * キーの既定動作を、今フォーカスのある {@code focused} に行う（{@code told} は {@code keydown} を受けた要素。受け手がフォーカスを移していれば、違う）。
     * 動いたか（フォーカスを移した・編集した・一覧を開いた・押した・スクロールした）。
     */
    private boolean keyDefault(HtmlNode told, HtmlNode focused, int key, int mods, KeyboardEvent ev) {
        boolean shift = (mods & KeyCodes.MOD_SHIFT) != 0;
        if (key == KeyCodes.F12) {
            setInspectorEnabled(!device.inspector());
            return true;
        }
        if (select.isOpen()) {
            redraw = true;
            if (select.key(key, null)) return true;
        }
        if (key == KeyCodes.ESCAPE && StandardDefaultActions.dismissTopmost(view.inputState().events)) return true;
        if (accessKey(ev)) return true;
        if (key == KeyCodes.TAB) {
            focus.next(shift ? -1 : 1);
            return true;
        }
        ClipboardInput.Operation clip = ClipboardInput.of(key, mods);
        if (clip != null) {
            boolean used = input.clipboard().run(clip, shift);
            redraw |= used;
            return used;
        }
        if (focused == null) { // 文書のスクロールのキー（ビューポートか、囲むスクロールの箱。BX-356）
            boolean scrolled = scrolling.key(null, key, shift);
            if (scrolled) redraw = true;
            return scrolled;
        }
        if (input.controls().key(focused, key, mods, n -> input.dispatchClick(n, 0, 0, 0, null, linkSink))) return redraw = true;
        boolean enter = key == KeyCodes.ENTER || key == KeyCodes.KP_ENTER;
        if (TextEditController.isEditableTarget(focused)) {
            editKey(focused, key, mods, enter, ev);
            return true;
        }
        if (focused.is(io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole.SELECT)) {
            boolean opened = (enter || key == KeyCodes.SPACE || key == KeyCodes.UP || key == KeyCodes.DOWN) && select.open(focused);
            if (opened) redraw = true;
            return opened;
        }
        if (key == KeyCodes.UP || key == KeyCodes.DOWN || key == KeyCodes.LEFT || key == KeyCodes.RIGHT) return focus.spatial(key) != null;
        boolean activates = focused.is(io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole.LINK) ? enter
                : (focused.is(io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole.BUTTON) || focused.definition().checkable())
                && (enter || key == KeyCodes.SPACE && told == focused); // Space は、押し始めを受けた要素だけを押す
        if (activates && !FormRules.isDisabled(focused)) {
            input.dispatchClick(focused, 0, 0, 0, null, linkSink);
            return true;
        }
        if (!activates && scrolling.key(focused, key, shift)) { // 囲むスクロールの箱（BX-356）
            redraw = true;
            return true;
        }
        return false;
    }

    /** 描いている要素 {@code node} へ、利用者の代わりにフォーカスを移す（BX-222A）。移ったか（元からあれば真）。 */
    public boolean moveFocus(HtmlNode node) {
        if (!UiFocus.isMouseFocusable(node) || view.locate(node) == null) return false;
        if (focus.focused() != node) focus.focus(node, true);
        redraw = true;
        return focus.focused() == node;
    }

    /**
     * 読み上げの道具などが、要素 {@code node} を押した（BX-222A）: 受けられるならフォーカスを移し、Enter か Space と同じに動かす（{@code <select>} は一覧を開き、
     * 文字を打つ所はフォーカスだけ）。使えない要素なら何もせずに偽。
     */
    public boolean press(HtmlNode node) {
        if (FormRules.insideDisabledControl(node) || view.interactionState().isInert(node) || view.locate(node) == null) return false;
        moveFocus(node);
        redraw = true;
        if (TextEditController.isEditableTarget(node)) return true;
        if (node.is(io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole.SELECT)) return select.open(node);
        input.dispatchClick(node, 0, 0, 0, null, linkSink);
        return true;
    }

    /** 部品 {@code control} へ、利用者の代わりに値 {@code value} を入れる（{@link ControlInput#enter}。BX-222A）。入れられたか。 */
    public boolean enter(HtmlNode control, String value) {
        if (FormRules.isDisabled(control) || view.interactionState().isInert(control)) return false;
        boolean taken = control.is(io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole.SELECT) ? select.choose(control, value) : input.controls().enter(control, value);
        redraw |= taken;
        return taken;
    }

    /** {@code accesskey}（HTML §6.7.2）: 割り当てた要素をフォーカスし、押す動作があれば押す（リンクの移動はキーの Enter と同じ経路）。 */
    private boolean accessKey(KeyboardEvent ev) {
        int access = AccessKeys.pressedKey(ev);
        if (access < 0) return false;
        HtmlElement assigned = AccessKeys.find(view.rootNode(), access);
        if (assigned == null || view.interactionState().isInert(assigned)) return false;
        focus.focus(assigned, false);
        if (AccessKeys.hasActivationBehavior(assigned)) input.dispatchClick(assigned, 0, 0, 0, null, linkSink);
        redraw = true;
        return true;
    }

    /** キーの解放。{@code keyup} をフォーカス中の要素（無ければ文書）へ送る。 */
    public void keyUp(int key, int mods) {
        keyUp(key, mods, null, null);
    }

    public void keyUp(int key, int mods, String domKey, String domCode) {
        view.inputState().pointer.key(key, mods, false);
        boolean pressUsed = consumedKeys.remove(key);
        if (drag.onKey(key, false)) {
            consumed();
            return;
        }
        KeyboardEvent ev = keyEvent("keyup", focus.focused(), key, mods, domKey, domCode, false);
        if (ev != null && ev.isDefaultPrevented()) outPrevented = true;
        if (pressUsed || outPrevented) consumed();
    }

    private KeyboardEvent keyEvent(String type, HtmlNode focused, int key, int mods, String domKey, String domCode, boolean repeat) {
        return input.keyEvent(type, focused != null ? focused : view.rootNode(), key, domKey, domCode, repeat, (mods & KeyCodes.MOD_CONTROL) != 0,
                (mods & KeyCodes.MOD_SHIFT) != 0, (mods & KeyCodes.MOD_ALT) != 0, (mods & KeyCodes.MOD_SUPER) != 0);
    }

    /** 編集対象のキー: 1 行の入力欄の {@code Enter} は {@code change} と暗黙のフォーム送信、ほかは編集（{@link TextEditController#key}）。 */
    private void editKey(HtmlNode field, int key, int mods, boolean enter, KeyboardEvent ev) {
        if (enter && field.definition().textEntry() && !field.is(io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole.TEXTAREA)) {
            if (FormRules.isDisabled(field)) return;
            input.fields().submit(field, TextControls.value(field)); // change を送る
            FormController.submitImplicitly(view.inputState().events, field, button -> input.dispatchClick(button, 0, 0, 0, null, linkSink));
            return;
        }
        if (edit.key(field, key, mods)) redraw = true;
    }

    /** 文字の入力（Unicode のコードポイント）。フォーカス中のテキスト欄のキャレットの位置に入れる。入ったか。 */
    public boolean charTyped(int codePoint) {
        HtmlNode field = typingTarget();
        boolean changed = field != null && edit.typeCodePoint(field, codePoint);
        if (changed) redraw = true;
        return changed;
    }

    /**
     * 文字を打つか変換を始めたら受ける、フォーカス中の編集の対象（無ければ null）。あれば入力は使ったことにする（{@code beforeinput} で止められても、最大の長さで
     * 入らなくても）。ドラッグの間は渡さない（HTML §6.11.5。その前からの変換は、始めた対象で続く: {@link ImeInput}）。
     */
    private HtmlNode typingTarget() {
        HtmlNode field = focusedTextControl();
        if (field == null) return null;
        consumed();
        return drag.isActive() ? null : field;
    }

    /** IME 未確定入力の開始（{@code compositionstart}）。 */
    public void compositionStart() { converted(ime.start()); }

    /** IME 未確定文字列の更新（{@code compositionupdate}）。始めた対象にだけ届く。 */
    public void compositionUpdate(String data, int cursor) { converted(ime.update(data, cursor)); }

    /** IME の確定または取り消し（{@code compositionend}）。確定文字列があれば、変換を始めた対象に反映する。 */
    public void compositionEnd(String data) { converted(ime.end(data)); }

    private void converted(boolean used) {
        if (used) consumed();
        redraw |= used;
    }

    /**
     * フォーカス中のテキスト欄のキャレットの矩形 {x, y, w, h}（CSS px。IME の候補窓の配置用）。テキスト欄でないか、IME の変換を受ける対象がもう無ければ null
     * （窓は IME を外して、残った変換を終わらせる。終わりの知らせが来れば、また答える）。値を伏せる欄でも null: 変換の窓に打った文字が見え、IME が覚えるので、
     * IME を外す（Chrome と同じ。BX-410）。
     */
    public float[] imeCursorRect() {
        HtmlNode field = imeStranded() ? null : focusedTextControl();
        return field != null && !field.definition().secret() ? edit.caretRect(field) : null;
    }

    /** IME は変換の途中だが、受ける対象が無いか（{@code InputFacts} 用）。 */
    boolean imeStranded() { return ime.stranded(); }

    /** フォーカス中のテキスト欄（無ければ null）。 */
    public HtmlNode focusedTextField() {
        return focusedTextControl();
    }

    private HtmlNode focusedTextControl() {
        HtmlNode f = focus.focused();
        return TextEditController.isEditableTarget(f) ? f : null;
    }

    /** ポインタを捕捉した要素（{@code InputFacts} 用。無ければ null）。 */
    HtmlNode lockedNode() { return focus.locked(); }

    /** 編集対象 {@code target} の編集状態の写し（{@code InputFacts} 用）。 */
    EditSnapshot editSnapshot(HtmlNode target) {
        return edit.snapshot(target);
    }

    // ------------------------------------------------------------------
    // 重ね描き（キャレット・選択・一覧・インスペクタ）
    // ------------------------------------------------------------------

    /** 要素インスペクタ（{@code F12}）を開閉する。開いている間はポインタの下の要素を検査して重ねる。 */
    public void setInspectorEnabled(boolean on) {
        if (device.inspector() == on) return;
        device.inspector(on);
        redraw = true;
    }

    public boolean inspectorEnabled() {
        return device.inspector();
    }

    /** インスペクタが今見ている要素（開いていない・ポインタの下に要素が無いなら null）。 */
    public ElementInspector.Info inspected() {
        if (!device.inspector() || !device.inside()) return null;
        return ElementInspector.inspect(view, ElementInspector.pick(view, device.pointerX(), device.pointerY()));
    }

    /**
     * シーンの外の重ね描きを {@code out} へ足す: フォーカス中のテキスト欄の選択とキャレット（一覧が開いていなければ）・{@code <select>} の一覧・
     * インスペクタ（{@code viewW}・{@code viewH} は表示領域の CSS px）。
     */
    public void overlay(OverlayOps out, int viewW, int viewH) {
        HtmlNode field = focusedTextControl();
        if (field != null && !select.isOpen()) edit.overlay(out, field);
        else edit.syncFocus(null);
        seenEdit = edit.version(); // 点滅の始まり・終わりはこの重ね描きに入っている
        select.overlay(out);
        if (device.inspector()) ElementInspector.overlay(out, inspected(), viewW, viewH);
        tooltips.overlay(out, viewW, viewH);
        drag.overlay(out);
    }
}
