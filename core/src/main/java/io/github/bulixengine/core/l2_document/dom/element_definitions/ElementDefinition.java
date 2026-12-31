package io.github.bulixengine.core.l2_document.dom.element_definitions;

import java.util.Objects;

/**
 * 要素 1 つの定義（BX-323C・決定 DM）。要素の名前で決まる性質の唯一の出所で、標準の要素（{@link StandardElements}）もホストの要素
 * （{@link CustomElementPainter} を差し込んだもの）も同じ形で 1 件ずつ持つ。不変の値で、引くのは {@code ElementRegistry} だけ。
 *
 * <p>箱を作るときに 1 度だけ引いて箱（{@code BoxNode#def}）に写し、レイアウト・シーンの組み立て・描画・当たり判定は要素の名前を読まず
 * この欄を読む。論理の側（既定の操作・フォーム・フォーカス・セレクタ）も節の定義（{@code HtmlNode#definition}）の欄を読む。
 * CSS の既定（{@code display} ほか）は持たない（{@code ua.css} とホストの {@code styleSheet}。決定 CH）。</p>
 *
 * @param name           要素の名前（小文字。{@code input} の型の変種も {@code input}。文字の節は {@code #text}、文書の根は {@code root}）
 * @param role           アルゴリズムが名前で分ける要素の役割（{@link ElementRole}。役割の無い要素は {@link ElementRole#NONE}）
 * @param replaced       置換要素の大きさの決め方（{@link ReplacedContent}。置換要素でなければ {@link ReplacedContent#NONE}）
 * @param atomic         インライン水準なら原子（行の中の 1 つの塊）になるか（置換要素・部品・{@code button}）
 * @param fragmented     中身を行の断片に分けて描き、断片で当てるか（偽なら箱 1 つで描く: 文字・画像・部品・ホストの要素）
 * @param pseudoElements {@code ::before}・{@code ::after} の箱を作るか（値を持つ部品・置換の画像とメディア・{@code br}・{@code wbr} は作らない）
 * @param inlineFormatting 語の途中で開いて閉じる書式の要素か（{@code text-transform: capitalize} の語の続きはこの外へ出て探す。
 *                       {@code span}・{@code b}・{@code i}・{@code a}・{@code em}。旧経路と同じ並びで、Chrome とは違う。{@code AlgebraicEquivalenceTest} の
 *                       {@code span-name-residue}）
 * @param focus          Tab で到達できるか（{@link Focus}）
 * @param clickActivated click の既定の操作を持つか（{@code button}・{@code select}・{@code summary}）
 * @param forwardsClick  click を {@code for} の部品へ渡すか（{@code label}）
 * @param control        フォームの部品の種類（{@link ControlKind}。部品でなければ {@link ControlKind#NONE}）
 * @param hitTarget      背景が透明でも当たり判定の候補になるか（部品・リンク・置換要素・ホストの要素・click の既定の操作を持つ要素）
 * @param capturesPress  押下を自分で受け取るか（文字の入力・{@code select}・{@code textarea}・3D の場面。押下の後のドラッグを親へ渡さない）
 * @param part           見た目の部品（{@link ElementPart}。描画が部品の関数を引く鍵。部品を持たなければ {@link ElementPart#NONE}）
 * @param host           ホストの差し込み（採寸・参照先の書き換え。ホストの要素と {@code viewport-3d} だけ。他は null）
 */
public record ElementDefinition(String name, ElementRole role, ReplacedContent replaced, boolean atomic, boolean fragmented, boolean pseudoElements,
                                boolean inlineFormatting, Focus focus, boolean clickActivated, boolean forwardsClick, ControlKind control, boolean hitTarget,
                                boolean capturesPress, ElementPart part, CustomElementPainter host) {

    public ElementDefinition {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(replaced, "replaced");
        Objects.requireNonNull(focus, "focus");
        Objects.requireNonNull(control, "control");
        Objects.requireNonNull(part, "part");
    }



    /** Tab で到達できるか。 */
    public enum Focus {
        NONE,
        ALWAYS,
        /** {@code href} 属性を持つときだけ（{@code a}）。 */
        WITH_HREF
    }



    /** 既定でフォーカスを受けるか（{@code tabindex} の無いとき。{@code hasHref} は {@code href} 属性を持つか。HTML §6.6.3）。 */
    public boolean naturallyFocusable(boolean hasHref) {
        return focus == Focus.ALWAYS || focus == Focus.WITH_HREF && hasHref;
    }

    /** 送信・検証の対象になるフォームの部品か（{@code input}・{@code button}・{@code select}・{@code textarea}）。 */
    public boolean formControl() {
        return control != ControlKind.NONE;
    }

    /** 値を持つ部品か（{@code input}・{@code textarea}・{@code select}。{@code button} は含まない）。 */
    public boolean valueControl() {
        return control != ControlKind.NONE && control != ControlKind.BUTTON;
    }

    /** 値を部品の絵として描き、子の箱を描かない部品か（{@code input}・{@code select}。{@code textarea} の値は中の行に組む。BX-345 ⑳）。 */
    public boolean paintsValue() {
        return valueControl() && control != ControlKind.TEXTAREA;
    }

    /** キャレットを持つ文字の入力か（{@code textarea} と 1 行の文字の {@code input}）。 */
    public boolean textEntry() {
        return control == ControlKind.TEXT || control == ControlKind.PASSWORD || control == ControlKind.TEXTAREA;
    }

    /** 値を伏せて見せる部品か（{@code input type=password}。描く文字・ホストへ渡す文字・写す文字に、値を出さない。BX-410）。 */
    public boolean secret() {
        return control == ControlKind.PASSWORD;
    }

    /** チェックできる部品か（チェックボックス・ラジオボタン）。 */
    public boolean checkable() {
        return control == ControlKind.CHECKBOX || control == ControlKind.RADIO;
    }

    /** 再生部品か（{@code video}・{@code audio}）。 */
    public boolean mediaPlayer() {
        return role == ElementRole.VIDEO || role == ElementRole.AUDIO;
    }

    /** ホストの要素の定義（{@code painter} の性質で置換要素として採寸・描画する。標準の要素と同じ形）。 */
    public static ElementDefinition host(String name, CustomElementPainter painter) {
        if (name == null || name.isEmpty() || painter == null || painter.kind() == null) {
            throw new IllegalArgumentException("ホストの要素の定義が不正です: " + name);
        }
        boolean scene = painter.kind() == ReplacedKind.SCENE;
        return new ElementDefinition(name, ElementRole.HOST, scene ? ReplacedContent.HOST_SCENE : ReplacedContent.HOST_IMAGE, true, false, true, false, Focus.NONE,
                false, false, ControlKind.NONE, true, false, scene ? ElementPart.SCENE : ElementPart.MEDIA, painter);
    }

    // ── 表を書くための写し（標準の要素の表だけが使う） ──

    ElementDefinition withPart(ElementPart p) {
        return new ElementDefinition(name, role, replaced, atomic, fragmented, pseudoElements, inlineFormatting, focus, clickActivated, forwardsClick, control,
                hitTarget, capturesPress, p, host);
    }

    ElementDefinition withFragmented(boolean f) {
        return new ElementDefinition(name, role, replaced, atomic, f, pseudoElements, inlineFormatting, focus, clickActivated, forwardsClick, control,
                hitTarget, capturesPress, part, host);
    }

    ElementDefinition withAtomic() {
        return new ElementDefinition(name, role, replaced, true, fragmented, pseudoElements, inlineFormatting, focus, clickActivated, forwardsClick, control,
                hitTarget, capturesPress, part, host);
    }

    ElementDefinition withPseudos() {
        return new ElementDefinition(name, role, replaced, atomic, fragmented, true, inlineFormatting, focus, clickActivated, forwardsClick, control,
                hitTarget, capturesPress, part, host);
    }

    ElementDefinition withoutPseudos() {
        return new ElementDefinition(name, role, replaced, atomic, fragmented, false, inlineFormatting, focus, clickActivated, forwardsClick, control,
                hitTarget, capturesPress, part, host);
    }

    ElementDefinition withInlineFormatting() {
        return new ElementDefinition(name, role, replaced, atomic, fragmented, pseudoElements, true, focus, clickActivated, forwardsClick,
                control, hitTarget, capturesPress, part, host);
    }

    ElementDefinition withFocus(Focus f) {
        return new ElementDefinition(name, role, replaced, atomic, fragmented, pseudoElements, inlineFormatting, f, clickActivated, forwardsClick, control,
                hitTarget, capturesPress, part, host);
    }

    ElementDefinition withClickActivated() {
        return new ElementDefinition(name, role, replaced, atomic, fragmented, pseudoElements, inlineFormatting, focus, true, forwardsClick, control,
                true, capturesPress, part, host);
    }

    ElementDefinition withForwardsClick() {
        return new ElementDefinition(name, role, replaced, atomic, fragmented, pseudoElements, inlineFormatting, focus, clickActivated, true, control,
                hitTarget, capturesPress, part, host);
    }

    ElementDefinition withControl(ControlKind c) {
        return new ElementDefinition(name, role, replaced, atomic, fragmented, pseudoElements, inlineFormatting, focus, clickActivated, forwardsClick, c,
                hitTarget || c != ControlKind.NONE, capturesPress, part, host);
    }

    ElementDefinition withHitTarget() {
        return new ElementDefinition(name, role, replaced, atomic, fragmented, pseudoElements, inlineFormatting, focus, clickActivated, forwardsClick, control,
                true, capturesPress, part, host);
    }

    ElementDefinition withoutHitTarget() {
        return new ElementDefinition(name, role, replaced, atomic, fragmented, pseudoElements, inlineFormatting, focus, clickActivated, forwardsClick, control,
                false, capturesPress, part, host);
    }

    ElementDefinition withCapturesPress() {
        return new ElementDefinition(name, role, replaced, atomic, fragmented, pseudoElements, inlineFormatting, focus, clickActivated, forwardsClick, control,
                hitTarget, true, part, host);
    }

    ElementDefinition withoutCapturesPress() {
        return new ElementDefinition(name, role, replaced, atomic, fragmented, pseudoElements, inlineFormatting, focus, clickActivated, forwardsClick, control,
                hitTarget, false, part, host);
    }

    @Override
    public String toString() {
        return "ElementDefinition[" + name + "]";
    }
}
