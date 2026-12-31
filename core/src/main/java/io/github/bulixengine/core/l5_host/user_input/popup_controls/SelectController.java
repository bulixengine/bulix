package io.github.bulixengine.core.l5_host.user_input.popup_controls;

import io.github.bulixengine.core.l5_host.user_input.text_editing.form_field_editing.FieldInput;
import io.github.bulixengine.core.l5_host.live_view.PanelSpace;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.platform.window.KeyCodes;

import io.github.bulixengine.core.l2_document.dom.form_controls.FormRules;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.form_controls.SelectOptions;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.OverlayOps;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHit;

import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneLocation;
import java.util.function.BiConsumer;

/**
 * 1 つのビューの {@code <select>} の選択の一覧（BX-246B。計画書 §3.6 の {@code InputController} のポップアップの部品）。一覧の中身と位置は
 * {@link SelectPopup}、ここは開閉・押下・キー・選んだ値の反映（{@link FieldInput#enter} で {@code input} と {@code change}）と、シーンの外の
 * 重ね描きを持つ。スタンドアロンのビュー（{@code StandaloneHost}）と MOD の画面・世界の面が同じ部品を使い、一覧は面の重ね描きで描く
 * （以前は MOD が同じ一覧を Minecraft の描画で描き直し、押下とキーの扱いも別に持っていた）。
 *
 * <p>座標は文書の CSS px。スレッドセーフではない（ビューの論理のスレッドだけが呼ぶ）。</p>
 */
public final class SelectController {
    private final EngineView view;
    private final FieldInput fields;
    private final SelectPopup popup = new SelectPopup();
    /** 開閉・ハイライトが変わるたびに増える（ホストが描き直すかを決める）。 */
    private int version;

    public SelectController(EngineView view, FieldInput fields) {
        this.view = view;
        this.fields = fields;
    }

    /** 一覧の中身と位置（読むだけ。テスト・ホストの判定）。 */
    public SelectPopup popup() {
        return popup;
    }

    public boolean isOpen() {
        return popup.isOpen();
    }

    /** 開いている一覧の持ち主の id（閉じていれば空）。 */
    public String openSelectId() {
        return popup.isOpen() ? popup.select().key() : "";
    }

    /** 開閉・ハイライトが変わった回数（描き直しの合図）。 */
    public int version() {
        return version;
    }

    /** {@code select} の一覧を開く（その下の空きが足りなければ上へ開く）。開いたか（無効・選択肢が無い・シーンに無ければ開かない）。 */
    public boolean open(HtmlNode select) {
        SceneLocation at = select != null ? view.locate(select) : null; // 3D の板の中の select でも、一覧は画面に開く（BX-213J）
        float[] box = at == null ? null : PanelSpace.toScreen(view, select, new float[]{at.x(), at.y(), at.w(), at.h()});
        boolean opened = popup.open(select, box, view.rootH());
        version++;
        return opened;
    }

    public void close() {
        if (!popup.isOpen()) return;
        popup.close();
        version++;
    }

    /** 部分木 {@code subtree} が文書から外れた: 中の {@code <select>} の一覧は閉じる。閉じたか。 */
    public boolean removed(HtmlNode subtree) {
        if (!subtree.contains(popup.select())) return false;
        close();
        return true;
    }

    /** 点の上に一覧があるか。 */
    public boolean contains(double x, double y) {
        return popup.isOpen() && popup.contains(x, y);
    }

    /** ポインタの移動（一覧の上ならハイライトを動かす）。 */
    public void hover(double x, double y) {
        if (!popup.isOpen()) return;
        int before = popup.highlightedIndex();
        popup.hover(x, y);
        if (popup.highlightedIndex() != before) version++;
    }

    /**
     * 一覧が開いている間の押下: 選択肢の上なら選んで閉じ、外なら閉じる。対になる解放も使ったか（一覧の中・持ち主の select の上の押下は、
     * 文書へ渡さない。持ち主の上の押下で開き直さないため）。選んで値が変わったら {@code onChosen} に（持ち主, 値）を渡す。
     */
    public boolean press(double x, double y, BiConsumer<HtmlNode, String> onChosen) {
        if (!popup.isOpen()) return false;
        String chosen = popup.valueAt(x, y);
        boolean inside = popup.contains(x, y);
        HtmlNode owner = popup.select();
        close();
        if (chosen != null) commit(owner, chosen, onChosen);
        return inside || ownerUnder(owner, x, y);
    }

    /**
     * 一覧が開いている間のキー（GLFW のキーコード）。使ったか。{@code Esc} で閉じ、{@code ↑↓} でハイライトを動かし、{@code Enter}・{@code Space}
     * で選ぶ。{@code Tab} は閉じるだけで false（続けてフォーカスを移す）。
     */
    public boolean key(int key, BiConsumer<HtmlNode, String> onChosen) {
        if (!popup.isOpen()) return false;
        switch (key) {
            case KeyCodes.ESCAPE -> close();
            case KeyCodes.UP -> moveHighlight(-1);
            case KeyCodes.DOWN -> moveHighlight(1);
            case KeyCodes.ENTER, KeyCodes.KP_ENTER, KeyCodes.SPACE -> {
                HtmlNode owner = popup.select();
                String value = popup.highlightedValue();
                close();
                if (value != null) commit(owner, value, onChosen);
            }
            case KeyCodes.TAB -> {
                close();
                return false;
            }
            default -> { }
        }
        return true;
    }

    /** {@code select} の項目のうち、値か見せる文字が {@code wanted} のもの（使える最初のもの）を、一覧から選んだのと同じに選ぶ。その項目があったか（BX-222A）。 */
    public boolean choose(HtmlNode select, String wanted) {
        for (HtmlNode option : SelectOptions.of(select)) {
            if (SelectOptions.isDisabled(option) || !wanted.equals(SelectOptions.value(option)) && !wanted.equals(SelectOptions.label(option))) continue;
            if (popup.select() == select) close();
            commit(select, SelectOptions.value(option), null);
            return true;
        }
        return false;
    }

    /** 一覧をシーンの外の重ね描きとして {@code out} へ足す（閉じていれば何もしない）。 */
    public void overlay(OverlayOps out) {
        popup.overlay(out);
    }

    private void moveHighlight(int delta) {
        popup.moveHighlight(delta);
        version++;
    }

    /** 選んだ値を反映し、変わっていれば {@code input} と {@code change} を送ってから {@code onChosen} へ知らせる。 */
    private void commit(HtmlNode select, String value, BiConsumer<HtmlNode, String> onChosen) {
        if (select == null || FormRules.isDisabled(select) || view.interactionState().isInert(select)) return;
        HtmlNode current = SelectOptions.current(select);
        if (current != null && value.equals(SelectOptions.value(current))) return;
        fields.enter(select, value);
        if (onChosen != null) onChosen.accept(select, value);
    }

    private boolean ownerUnder(HtmlNode owner, double x, double y) {
        SceneHit hit = view.hitTest(x, y);
        return owner != null && owner == view.target(hit);
    }
}
