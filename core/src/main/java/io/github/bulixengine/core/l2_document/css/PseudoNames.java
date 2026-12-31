package io.github.bulixengine.core.l2_document.css;

import io.github.bulixengine.core.l2_document.css.Selector.Condition;
import io.github.bulixengine.core.l2_document.css.StyleResolver.PseudoType;
import io.github.bulixengine.core.l2_document.css.model.ElementState;

/**
 * 擬似クラス・擬似要素の名前の表（BX-328 で {@link CompoundParser} から分けた）: 名前が何に当たり、どこに書けて、引数を取るか。
 * 読み手（{@link CompoundParser}）は字句を読むことと、引数を取る擬似クラス（{@code :is()}・{@code :nth-child()} など）の中身を読むこと
 * だけを持つ。名前を足すときはこの表だけを直す。
 */
final class PseudoNames {
    private PseudoNames() {}

    /** 直前の擬似要素の種類（後ろに書けるものが違う）: 無し・一般・{@code ::part()}・{@code ::slotted()}・{@code ::before}/{@code ::after}。 */
    static final int NO_PSEUDO = 0, ELEMENT = 1, PART = 2, SLOTTED = 3, BEFORE_AFTER = 4;

    /**
     * 引数の無い擬似クラスの意味: 状態のビット（{@link ElementState}）・条件のビット（{@link Condition}）・持たない状態のビット・
     * 位置の条件（{@link #FIRST_CHILD} ほかの和）。
     */
    record SimpleClass(int state, int conditions, int absent, int positions) {
        /** 位置の条件: 最初・最後の子、同じ型の最初・最後。{@code :only-child} は最初と最後の両方。 */
        static final int FIRST_CHILD = 1, LAST_CHILD = 2, FIRST_OF_TYPE = 4, LAST_OF_TYPE = 8;
    }

    /**
     * 引数の無い擬似クラス {@code name}（小文字）の意味。知らない擬似クラスは null（無効なセレクタ。ブラウザが知らない擬似クラスを扱うのと
     * 同じ。{@code :user-valid}・{@code :autofill}・{@code :fullscreen} など。README の "Not supported"）。{@code :scope} は
     * {@code @scope} の根で決まるので呼び手が扱う。
     */
    static SimpleClass simple(String name) {
        return switch (name) {
            case "hover" -> state(ElementState.HOVER);
            case "active" -> state(ElementState.ACTIVE);
            case "focus" -> state(ElementState.FOCUS);
            case "focus-visible" -> state(ElementState.FOCUS_VISIBLE);
            case "focus-within" -> state(ElementState.FOCUS_WITHIN);
            case "checked" -> state(ElementState.CHECKED);
            case "disabled" -> state(ElementState.DISABLED);
            case "indeterminate" -> state(ElementState.INDETERMINATE);
            case "open" -> state(ElementState.OPEN);
            case "modal" -> state(ElementState.MODAL);
            case "popover-open" -> state(ElementState.POPOVER_OPEN);
            case "enabled" -> new SimpleClass(0, Condition.ENABLED.bit, ElementState.DISABLED, 0);
            case "required" -> condition(Condition.REQUIRED);
            case "optional" -> condition(Condition.OPTIONAL);
            case "link", "any-link" -> condition(Condition.LINK);
            // 履歴を持たないので、どのリンクも未訪問。シャドウ木が無いので :host は何にも当たらない
            case "visited", "host" -> condition(Condition.NEVER);
            case "placeholder-shown" -> condition(Condition.PLACEHOLDER_SHOWN);
            case "read-only" -> condition(Condition.READ_ONLY);
            case "read-write" -> condition(Condition.READ_WRITE);
            case "valid" -> condition(Condition.VALID);
            case "invalid" -> condition(Condition.INVALID_VALUE);
            case "in-range" -> condition(Condition.IN_RANGE);
            case "out-of-range" -> condition(Condition.OUT_OF_RANGE);
            case "defined" -> condition(Condition.DEFINED);
            case "target" -> condition(Condition.TARGET);
            case "empty" -> condition(Condition.EMPTY);
            case "root" -> condition(Condition.ROOT);
            case "first-child" -> position(SimpleClass.FIRST_CHILD);
            case "last-child" -> position(SimpleClass.LAST_CHILD);
            case "only-child" -> position(SimpleClass.FIRST_CHILD | SimpleClass.LAST_CHILD);
            case "first-of-type" -> position(SimpleClass.FIRST_OF_TYPE);
            case "last-of-type" -> position(SimpleClass.LAST_OF_TYPE);
            case "only-of-type" -> position(SimpleClass.FIRST_OF_TYPE | SimpleClass.LAST_OF_TYPE);
            default -> null;
        };
    }

    private static SimpleClass state(int bit) {
        return new SimpleClass(bit, 0, 0, 0);
    }

    private static SimpleClass condition(Condition c) {
        return new SimpleClass(0, c.bit, 0, 0);
    }

    private static SimpleClass position(int positions) {
        return new SimpleClass(0, 0, 0, positions);
    }

    /** 旧記法の擬似要素（{@code :before}・{@code :after}・{@code :first-line}・{@code :first-letter}）か。 */
    static boolean isLegacyPseudoElement(String name) {
        return name.equals("before") || name.equals("after") || name.equals("first-line") || name.equals("first-letter");
    }

    /** 引数の無い擬似要素で描くもの（{@code ::before} ほか）。描かない・知らない擬似要素は null。 */
    static PseudoType rendered(String name) {
        return switch (name) {
            case "before" -> PseudoType.BEFORE;
            case "after" -> PseudoType.AFTER;
            case "marker" -> PseudoType.MARKER;
            case "placeholder", "-webkit-input-placeholder", "-moz-placeholder" -> PseudoType.PLACEHOLDER;
            case "selection" -> PseudoType.SELECTION;
            case "backdrop" -> PseudoType.BACKDROP;
            case "first-line" -> PseudoType.FIRST_LINE;
            case "first-letter" -> PseudoType.FIRST_LETTER;
            default -> null;
        };
    }

    /** 知っているが描かない擬似要素（詳細度は数え、要素には当たらない）。ブラウザもベンダ接頭辞の擬似要素は知らなくても無効にしない。 */
    static boolean isKnownUnrendered(String name) {
        return switch (name) {
            case "file-selector-button", "cue", "spelling-error", "grammar-error", "target-text",
                 "details-content", "checkmark", "picker-icon" -> true;
            default -> name.startsWith("-webkit-") || name.startsWith("-moz-");
        };
    }

    /**
     * 2 つ目の擬似要素を書けるか: {@code ::part()} の後ろ（何でも）・{@code ::slotted()} の後ろ（{@code ::before}・{@code ::after}）・
     * {@code ::before} と {@code ::after} の後ろ（{@code ::marker}。CSS Pseudo 4 §4）だけ。
     */
    static boolean secondPseudoElementFits(int previous, String name) {
        return switch (previous) {
            case NO_PSEUDO -> true;
            case PART -> !name.equals("part");
            case SLOTTED -> name.equals("before") || name.equals("after");
            case BEFORE_AFTER -> name.equals("marker");
            default -> false;
        };
    }

    /**
     * 擬似要素の後ろに書ける擬似クラス: 利用者の操作（と論理の組み合わせ）。{@code ::part()} の後ろは木の構造を読まない擬似クラス全て
     * （CSS Shadow Parts §4.2。{@code :state()}・{@code :lang()}・{@code :checked} など）。{@code ::slotted()} の後ろは書けない。
     */
    static boolean allowedAfterPseudoElement(String name, int mode) {
        if (mode == SLOTTED) return false;
        if (mode == PART) {
            return switch (name) {
                case "empty", "root", "scope", "has", "host", "host-context", "first-child", "last-child", "only-child",
                     "first-of-type", "last-of-type", "only-of-type", "nth-child", "nth-last-child", "nth-of-type",
                     "nth-last-of-type" -> false;
                default -> true;
            };
        }
        return switch (name) {
            case "hover", "active", "focus", "focus-visible", "focus-within", "is", "where", "not" -> true;
            default -> false;
        };
    }

    /** 引数の有無が擬似クラスに合うか（{@code :host} は両方の形がある）。 */
    static boolean argumentsFit(String name, boolean hasArguments) {
        return switch (name) {
            case "host" -> true;
            case "not", "is", "where", "has", "lang", "dir", "host-context", "state",
                 "nth-child", "nth-last-child", "nth-of-type", "nth-last-of-type" -> hasArguments;
            default -> !hasArguments;
        };
    }
}
