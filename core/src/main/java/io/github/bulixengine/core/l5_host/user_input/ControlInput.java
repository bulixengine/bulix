package io.github.bulixengine.core.l5_host.user_input;

import io.github.bulixengine.core.l5_host.user_input.text_editing.form_field_editing.FieldInput;
import io.github.bulixengine.core.l5_host.user_input.text_editing.focus_and_clipboard.InputFocus;
import io.github.bulixengine.core.l5_host.user_input.text_editing.focus_and_clipboard.UiFocus;
import io.github.bulixengine.core.l5_host.live_view.node_geometry.BoxLayoutQuery;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l5_host.live_view.pointer_state.InputSessionState;
import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.computed_style.WritingModes;
import io.github.bulixengine.core.l2_document.css.keyword_types.Visibility;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ControlKind;
import io.github.bulixengine.core.l2_document.dom.event_objects.CoreUIEvent;
import io.github.bulixengine.core.l2_document.dom.form_controls.FormRules;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.form_controls.NumberRange;
import io.github.bulixengine.core.l2_document.dom.form_controls.TextControls;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHit;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneLocation;
import io.github.bulixengine.platform.window.KeyCodes;
import java.util.List;
import java.util.function.Consumer;
import org.jetbrains.annotations.Nullable;

/**
 * 値を持つ部品の操作（BX-402）: つまみ（{@code <input type=range>}）のドラッグとキー、ラジオボタンの矢印、数の欄の上下の矢印。動く先の値は
 * {@link NumberRange}、ラジオボタンの組は {@link FormRules} が決める。動作は Chrome と同じ（{@code chrome_comparison/controls/chrome-keys.txt}）。
 *
 * <p>何が壊れていたか: 矢印は、つまみとラジオボタンの値を変えずに隣の部品へフォーカスを移し、数の欄では何もしなかった。</p>
 */
public final class ControlInput {
    /** つまみの幅（CSS px）。 */
    private static final float THUMB = 16f;
    /** ドラッグの間に {@code input} を送る間隔（値は動かすたびに書く。溜めた分は、次に動かしたときか、放したときに送る）。 */
    private static final long INPUT_INTERVAL_MS = 40;

    /** つまんだつまみと、押したときの値。放したときに値が違えば {@code change} を送る。 */
    private record Grip(HtmlNode slider, String value) {}

    private final EngineView view;
    private final FieldInput fields;
    private final InputFocus focus;
    /** つまんでいるつまみ（つまんでいなければ null。離さずに終わったドラッグの分は、次に押すか放すまで残る）。 */
    @Nullable
    private Grip grip;
    /** 書いた値の {@code input} をまだ送っていないか。 */
    private boolean untold;
    private double toldAt;

    ControlInput(EngineView view, FieldInput fields, InputFocus focus) {
        this.view = view;
        this.fields = fields;
        this.focus = focus;
    }

    // ------------------------------------------------------------------
    // つまみのドラッグ
    // ------------------------------------------------------------------

    /** つまみの部品の中の位置（左か上から）を、0〜1 の割合に直す。両端のつまみの半径の分を除いた長さで割る。 */
    public static double rangeRatio(double at, float length) {
        return Math.clamp((at - THUMB / 2) / Math.max(1f, length - THUMB), 0, 1);
    }

    /** {@code pressed} を押した。使えるつまみならつまみ（丸の外なら、押した所へ動かす）、つまんだかを返す。 */
    boolean press(@Nullable HtmlNode pressed, SceneHit hit) {
        if (!isUsableSlider(pressed)) return false;
        HtmlNode slider = pressed;
        InputSessionState state = view.inputState();
        state.dragging = slider;
        state.draggingScrollbarPart = "";
        grip = new Grip(slider, NumberRange.of(slider).text());
        untold = false;
        toldAt = Double.NEGATIVE_INFINITY;
        Style style = styleOf(slider);
        boolean vertical = isVertical(style);
        double fraction = NumberRange.of(slider).fraction(), from = ((vertical ? hit.height() : hit.width()) - THUMB) * (isFromEnd(style) ? 1 - fraction : fraction);
        double at = vertical ? hit.localY() : hit.localX();
        if (at < from || at >= from + THUMB) drag(slider, hit);
        return true;
    }

    /** {@code slider} をつまんだまま {@code hit} の所へ動いた。頁は、途中で種類を変えることも、使えなくすることもある。 */
    void drag(HtmlNode slider, SceneHit hit) {
        if (grip == null || grip.slider != slider || !isUsableSlider(slider)) return;
        Style style = styleOf(slider);
        double ratio = isVertical(style) ? rangeRatio(hit.localY(), hit.height()) : rangeRatio(hit.localX(), hit.width());
        untold |= write(slider, NumberRange.of(slider).at(isFromEnd(style) ? 1 - ratio : ratio));
        double now = view.clock().now();
        if (!untold || now - toldAt <= INPUT_INTERVAL_MS) return;
        toldAt = now;
        untold = false;
        tell(slider, "input");
    }

    /** 放した。{@code slider} は、引いていた要素（途中で文書から外れたなら null。スクロールバーの持ち主のこともある）。 */
    void release(@Nullable HtmlNode slider) {
        Grip held = grip;
        grip = null;
        if (slider == null || held == null || held.slider != slider || !isSlider(slider)) return;
        if (untold && !tell(slider, "input")) return;
        if (isSlider(slider) && !held.value.equals(NumberRange.of(slider).text())) tell(slider, "change");
    }

    private static boolean isSlider(@Nullable HtmlNode node) { return node != null && node.definition().control() == ControlKind.RANGE; }

    private static boolean isUsableSlider(@Nullable HtmlNode node) { return isSlider(node) && !FormRules.isDisabled(node); }

    // ------------------------------------------------------------------
    // キー
    // ------------------------------------------------------------------

    /** フォーカスのある {@code focused} が、このキーを自分の値のために使ったか。{@code click} は、選んだラジオボタンを押す口。 */
    boolean key(HtmlNode focused, int key, int mods, Consumer<HtmlNode> click) {
        ControlKind kind = focused.definition().control();
        if (isSlider(focused)) return slide(focused, key);
        if (kind == ControlKind.RADIO && focused instanceof HtmlElement radio) return choose(radio, key, mods, click);
        if (key != KeyCodes.UP && key != KeyCodes.DOWN || !isWritableNumber(focused)) return false;
        if (key == KeyCodes.DOWN && (mods & KeyCodes.MOD_ALT) != 0) return false; // 一覧を開く組み合わせ
        commit(focused, NumberRange.of(focused).stepped(key == KeyCodes.UP ? 1 : -1));
        return true;
    }

    private static boolean isWritableNumber(HtmlNode node) {
        return node instanceof io.github.bulixengine.web.HTMLInputElement i && i.getType().equals("number")
                && !FormRules.isDisabled(node) && !node.hasAttribute("readonly");
    }

    private boolean slide(HtmlNode slider, int key) {
        if (FormRules.isDisabled(slider)) return false;
        NumberRange range = NumberRange.of(slider);
        String next = switch (key) {
            case KeyCodes.HOME -> range.at(0);
            case KeyCodes.END -> range.at(1);
            case KeyCodes.PAGE_UP -> range.moved(1, true);
            case KeyCodes.PAGE_DOWN -> range.moved(-1, true);
            case KeyCodes.UP, KeyCodes.DOWN, KeyCodes.LEFT, KeyCodes.RIGHT -> range.moved(direction(slider, key), false);
            default -> null;
        };
        if (next == null) return false;
        commit(slider, next.equals(range.text()) ? null : next);
        return true;
    }

    /** 矢印が値を増やす（1）か減らす（-1）か。つまみの動く向きの矢印は見た目どおりに、それと直交する矢印は、上と行の終わりの側が増える。 */
    private int direction(HtmlNode slider, int key) {
        Style style = styleOf(slider);
        boolean fromEnd = isFromEnd(style), vertical = isVertical(style);
        boolean upward = !vertical || fromEnd, rightward = vertical ? !WritingModes.lineLeftAtBottom(flowOf(style)) : !fromEnd;
        return switch (key) {
            case KeyCodes.UP -> upward ? 1 : -1;
            case KeyCodes.DOWN -> upward ? -1 : 1;
            case KeyCodes.RIGHT -> rightward ? 1 : -1;
            default -> rightward ? -1 : 1;
        };
    }

    /** 矢印で、組の次か前の選べるボタンへ移って押す（端からは反対の端へ回る。ほかに選べるボタンが無ければ、その場に留まる）。 */
    private boolean choose(HtmlElement radio, int key, int mods, Consumer<HtmlNode> click) {
        if (key != KeyCodes.UP && key != KeyCodes.DOWN && key != KeyCodes.LEFT && key != KeyCodes.RIGHT) return false;
        if ((mods & ~KeyCodes.MOD_SHIFT) != 0) return true;
        boolean forward = key == KeyCodes.DOWN || key == (isRtl(styleOf(radio)) ? KeyCodes.LEFT : KeyCodes.RIGHT);
        List<HtmlNode> group = FormRules.radioNeighbours(radio);
        int at = group.indexOf(radio), n = group.size();
        for (int i = 1; i < n; i++) {
            HtmlNode next = group.get(Math.floorMod(at + (forward ? i : -i), n));
            if (!UiFocus.isMouseFocusable(next) || !isShown(next)) continue;
            focus.focus(next, true);
            click.accept(next);
            return true;
        }
        return true;
    }

    // ------------------------------------------------------------------

    /** 使える部品 {@code control} の値を、利用者の代わりに {@code value} にする（読み上げの道具など。BX-222A）。値を受け取れない部品・読むだけの欄・数でない値なら偽。 */
    boolean enter(HtmlNode control, String value) {
        if (isSlider(control)) {
            String near = NumberRange.of(control).nearest(value);
            if (near != null && !near.equals(NumberRange.of(control).text())) commit(control, near);
            return near != null;
        }
        if (!control.definition().textEntry() || !TextControls.isMutable(control)) return false;
        String text = control.definition().control() == ControlKind.TEXTAREA ? value : value.replaceAll("[\\r\\n]", ""); // 1 行の欄に改行は入らない（HTML §4.10.5.1.2）
        if (!text.equals(TextControls.value(control))) commit(control, text);
        return true;
    }

    /** 値を書いて {@code input} と {@code change} を送る（{@code value} が null なら何もしない）。 */
    private void commit(HtmlNode control, @Nullable String value) {
        if (value != null && write(control, value) && tell(control, "input")) tell(control, "change");
    }

    /** 今と違う値なら書く。書いたか。 */
    private boolean write(HtmlNode control, String value) {
        if (isSlider(control) && value.equals(NumberRange.of(control).text())) return false;
        fields.write(control, value);
        if (control.definition().textEntry()) TextControls.select(control, value.length(), value.length());
        return true;
    }

    /** イベントを送る。送った後も、部品が文書に居続けているか。 */
    private boolean tell(HtmlNode control, String type) {
        return view.inputState().events.tell(control, new CoreUIEvent(type, true, false, 0));
    }

    /** 直近のフレームの算出スタイル（箱が無ければ null）。 */
    @Nullable
    private Style styleOf(HtmlNode node) {
        ComputedStyle style = view.v3().styleOf(node);
        return style == null ? null : style.typed();
    }

    private static int flowOf(@Nullable Style style) { return style == null ? WritingModes.HORIZONTAL : WritingModes.flowOf(style.inherited.writingMode); }

    private static boolean isVertical(@Nullable Style style) { return WritingModes.isVertical(flowOf(style)); }

    private static boolean isRtl(@Nullable Style style) { return style != null && style.facts.rtl; }

    /** つまみの最小の側が、右（縦書きなら下）か。 */
    private static boolean isFromEnd(@Nullable Style style) { return WritingModes.inlineFromEnd(flowOf(style), isRtl(style)); }

    /** 箱があって見えているか（{@code display: none}・{@code visibility: hidden} の部品へは移らない）。 */
    private boolean isShown(HtmlNode node) {
        Style style = styleOf(node);
        SceneLocation box = BoxLayoutQuery.locate(view.scene(), view.propertyTrees(), node);
        return box != null && !box.displayNone() && style != null && style.inherited.visibility == Visibility.VISIBLE;
    }
}
