package io.github.bulixengine.api.accessibility;

import io.github.bulixengine.api.frame.ElementHandle;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import org.jetbrains.annotations.ApiStatus;

/**
 * 読み上げの木（{@link AccessibilityTree}）の節 1 つ（計画書 BX-222A）。木を取った時の写しで、後から変わらない（どのスレッドで読んでもよい）。
 *
 * <p>名前と説明は、W3C の Accessible Name and Description Computation 1.2 のとおりに求めた文（{@code aria-labelledby}・{@code aria-label}・{@code <label>}・
 * {@code alt}・中身の文字・{@code title} ほか。続く空白は 1 つにまとめてある）。役割の違う節の状態は、空か偽を答える。</p>
 *
 * <p>画面の中の位置は持たない。{@link #element} のハンドルで、フレームの写し（{@link io.github.bulixengine.api.frame.FrameSnapshot#bounds FrameSnapshot#bounds}）に尋ねる。</p>
 *
 * <p>役割・名前・説明・値・状態・要素・子の全てが同じ節は、{@code equals} で等しい。利用者は実装しない。</p>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface AccessibilityNode {

    /** チェックと、押したままのボタンの状態。 */
    @ApiStatus.AvailableSince("2.0")
    enum Toggle {
        OFF, ON,
        /** 一部だけ（子の一部だけにチェックの付いた、親のチェックボックスなど）。 */
        MIXED
    }

    /** 中身の変わったことを、頼まれなくても読むか（{@code aria-live}）。 */
    @ApiStatus.AvailableSince("2.0")
    enum Live {
        /** 今読んでいる文が終わってから読む。 */
        POLITE,
        /** 今読んでいる文を止めて、すぐ読む。 */
        ASSERTIVE
    }

    /** 役割。 */
    AccessibilityRole role();

    /** 名前（無ければ空）。{@link AccessibilityRole#TEXT} ならその文字、根（{@link AccessibilityRole#DOCUMENT}）なら文書の題。 */
    String name();

    /** 説明（無ければ空）。名前に続けて読む、補いの文。 */
    String description();

    /**
     * 値（無ければ空の {@code Optional}）: 欄に入っている文字・選ばれている項目・つまみや進み具合の今の値（{@code aria-valuetext} があればその文）・
     * 選んだ色。パスワードの欄は、入っている文字の数だけの伏せ字 {@code •}（元の文字は答えない）。
     */
    Optional<String> value();

    /** 値の数（つまみ・進み具合・数の欄）。数を持たない節と、不定の進み具合は空。 */
    OptionalDouble valueNow();

    /** 値の数の最小（決まっていなければ空）。 */
    OptionalDouble valueMin();

    /** 値の数の最大（決まっていなければ空）。 */
    OptionalDouble valueMax();

    /** チェックの状態（チェックボックス・ラジオボタン・スイッチ）。チェックを持たない節は空。 */
    Optional<Toggle> checked();

    /** 押したままの状態（{@code aria-pressed} の付いたボタン）。切り替えのボタンでなければ空。 */
    Optional<Toggle> pressed();

    /** 選んでいるか（選択肢・タブ・木の項目・格子のセル）。選べない節は空。 */
    Optional<Boolean> selected();

    /** 開いているか（{@code <details>} の見出し・{@code <select>}・{@code aria-expanded}）。開け閉めしない節は空。 */
    Optional<Boolean> expanded();

    /** 使えないか（{@code disabled}・{@code aria-disabled}）。 */
    boolean disabled();

    /** 入力が要るか（{@code required}・{@code aria-required}）。 */
    boolean required();

    /** 入力が正しくないか（制約の検証に通らない・{@code aria-invalid}）。まだ何も入れていない、要る文字の欄は偽。 */
    boolean invalid();

    /** 読むだけの欄か（{@code readonly}・{@code aria-readonly}）。 */
    boolean readOnly();

    /** フォーカスを移せるか（{@link ViewAccessibility#focus}）。 */
    boolean focusable();

    /** フォーカスがあるか。{@code aria-activedescendant} の指す項目は {@link AccessibilityTree#focused} が答える（ここは偽）。 */
    boolean focused();

    /** 行を分けて打てる欄か。 */
    boolean multiline();

    /** パスワードの欄か。打った文字を読み返さず、伏せ字の {@link #value} も読まないほうがよい。 */
    boolean password();

    /** 2 つ以上選べるか。 */
    boolean multiselectable();

    /** ほかを使えなくする対話の枠か（{@code showModal()}・{@code aria-modal}）。 */
    boolean modal();

    /** 中身を組み替えている途中か（{@code aria-busy}）。 */
    boolean busy();

    /** 段（見出しの段・一覧と木の項目の入れ子の深さ。1 から）。段の無い節は空。 */
    OptionalInt level();

    /** 押すと開く物の役割（{@code aria-haspopup}・{@code <select>}・候補つきの欄）。何も開かなければ空。 */
    Optional<AccessibilityRole> popup();

    /** 中身の変わったことを、頼まれなくても読むか。読まない節は空。変わった文は {@link AccessibilityUpdate#announcements} が答える。 */
    Optional<Live> live();

    /** 役割の代わりに読む語（{@code aria-roledescription}。無ければ空）。 */
    String roleDescription();

    /** 節の要素（文字は、その文字を囲む要素。根は文書の根の要素）。 */
    ElementHandle element();

    /** 子（読む順。変えられない）。 */
    List<AccessibilityNode> children();
}
