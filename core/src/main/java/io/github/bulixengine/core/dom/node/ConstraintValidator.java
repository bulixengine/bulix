package io.github.bulixengine.core.dom.node;


import io.github.bulixengine.web.HTMLButtonElement;
import io.github.bulixengine.web.HTMLInputElement;
import io.github.bulixengine.web.HTMLSelectElement;
import io.github.bulixengine.web.ValidityState;
import org.jetbrains.annotations.Nullable;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * HTML5 フォーム制約検証（Constraint Validation）エンジン。
 */
public final class ConstraintValidator {

    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[a-zA-Z0-9.!#$%&'*+/=?^_`{|}~-]+@[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?(?:\\.[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?)*$");

    private ConstraintValidator() {
    }

    public static record HtmlValidityState(
            boolean badInput,
            boolean customError,
            boolean patternMismatch,
            boolean rangeOverflow,
            boolean rangeUnderflow,
            boolean stepMismatch,
            boolean tooLong,
            boolean tooShort,
            boolean typeMismatch,
            boolean valueMissing,
            boolean valid
    ) implements ValidityState {
        @Override public boolean isBadInput() { return badInput; }
        @Override public boolean isCustomError() { return customError; }
        @Override public boolean isPatternMismatch() { return patternMismatch; }
        @Override public boolean isRangeOverflow() { return rangeOverflow; }
        @Override public boolean isRangeUnderflow() { return rangeUnderflow; }
        @Override public boolean isStepMismatch() { return stepMismatch; }
        @Override public boolean isTooLong() { return tooLong; }
        @Override public boolean isTooShort() { return tooShort; }
        @Override public boolean isTypeMismatch() { return typeMismatch; }
        @Override public boolean isValueMissing() { return valueMissing; }
        @Override public boolean isValid() { return valid; }
    }

    /** 検証に加わるか（HTML §4.10.20.1）: 使える部品のうち、ボタン（送信ボタンのほか）・{@code hidden}・{@code readonly} の欄・{@code datalist} の中を除く。 */
    public static boolean willValidate(HtmlElement element) {
        if (element == null || !element.definition().formControl()) return false;
        if (element instanceof HTMLInputElement input) {
            switch (input.getType()) {
                case "hidden", "reset", "button" -> {
                    return false;
                }
                default -> {
                    if (element.hasAttribute("readonly") && FormRules.isTypedInto(input)) return false;
                }
            }
        } else if (element instanceof HTMLButtonElement) {
            if (!FormRules.isSubmitButton(element)) return false;
        } else if (element.is(io.github.bulixengine.core.dom.element.ElementRole.TEXTAREA) && element.hasAttribute("readonly")) return false;
        return !FormRules.isDisabled(element) && !FormRules.insideDatalist(element);
    }

    public static ValidityState computeValidity(HtmlElement element, @Nullable String customError) {
        boolean custom = customError != null && !customError.isEmpty();
        if (!willValidate(element)) {
            return new HtmlValidityState(false, custom, false, false, false, false, false, false, false, false, !custom);
        }

        boolean badInput = false;
        boolean patternMismatch = false;
        boolean rangeOverflow = false;
        boolean rangeUnderflow = false;
        boolean stepMismatch = false;
        boolean tooLong = false;
        boolean tooShort = false;
        boolean typeMismatch = false;
        boolean valueMissing = false;

        String tag = element.getTagName().toLowerCase(Locale.ROOT);
        String lowerType = element instanceof HTMLInputElement input ? input.getType() : tag;
        String val = getControlValue(element);
        boolean empty = val.isEmpty();

        // 1. required 検査 (valueMissing)
        if (element.hasAttribute("required") && FormRules.canBeRequired(element)) {
            if ("checkbox".equals(lowerType)) {
                valueMissing = !element.hasAttribute("checked");
            } else if ("radio".equals(lowerType)) {
                valueMissing = FormRules.radioGroup(element).stream().noneMatch(r -> r.hasAttribute("checked"));
            } else if (element instanceof HTMLSelectElement) {
                valueMissing = SelectOptions.isValueMissing(element);
            } else {
                valueMissing = empty;
            }
        }

        // 2. 非空値に対する検証
        if (!empty) {
            if ("email".equals(lowerType)) {
                if (element.hasAttribute("multiple")) {
                    for (String part : val.split(",")) {
                        if (!EMAIL_PATTERN.matcher(part.trim()).matches()) {
                            typeMismatch = true;
                            break;
                        }
                    }
                } else {
                    typeMismatch = !EMAIL_PATTERN.matcher(val).matches();
                }
            } else if ("url".equals(lowerType)) {
                try {
                    URI uri = new URI(val);
                    if (uri.getScheme() == null || uri.getScheme().isBlank()) {
                        typeMismatch = true;
                    }
                } catch (URISyntaxException ignored) {
                    typeMismatch = true;
                }
            } else if ("color".equals(lowerType)) {
                typeMismatch = !val.matches("^#[0-9a-fA-F]{6}$");
            }

            // 数値系属性 (number, range 等)
            if (isNumericInput(lowerType)) {
                Double num = parseDouble(val);
                if (num == null) {
                    badInput = true;
                } else {
                    String minStr = element.getAttribute("min");
                    Double min = parseDouble(minStr);
                    if (min != null && num < min) {
                        rangeUnderflow = true;
                    }

                    String maxStr = element.getAttribute("max");
                    Double max = parseDouble(maxStr);
                    if (max != null && num > max) {
                        rangeOverflow = true;
                    }

                    String stepStr = element.getAttribute("step");
                    if (stepStr != null && !"any".equalsIgnoreCase(stepStr.trim())) {
                        Double step = parseDouble(stepStr);
                        if (step != null && step > 0) {
                            double base = min != null ? min : 0.0;
                            double diff = Math.abs((num - base) / step);
                            if (Math.abs(diff - Math.round(diff)) > 1e-7) {
                                stepMismatch = true;
                            }
                        }
                    }
                }
            }

            // pattern 属性
            if (element.hasAttribute("pattern") && supportsPattern(tag, lowerType)) {
                String patternStr = element.getAttribute("pattern");
                if (patternStr != null) {
                    try {
                        Pattern p = Pattern.compile("^(?:" + patternStr + ")$");
                        patternMismatch = !p.matcher(val).matches();
                    } catch (PatternSyntaxException ignored) {
                    }
                }
            }

            // minlength / maxlength
            if (supportsPattern(tag, lowerType)) {
                int minLength = parseInt(element.getAttribute("minlength"), -1);
                int maxLength = parseInt(element.getAttribute("maxlength"), -1);
                if (minLength >= 0 && val.length() < minLength) {
                    tooShort = true;
                }
                if (maxLength >= 0 && val.length() > maxLength) {
                    tooLong = true;
                }
            }
        }

        boolean valid = !(badInput || custom || patternMismatch || rangeOverflow
                || rangeUnderflow || stepMismatch || tooLong || tooShort
                || typeMismatch || valueMissing);

        return new HtmlValidityState(badInput, custom, patternMismatch, rangeOverflow,
                rangeUnderflow, stepMismatch, tooLong, tooShort, typeMismatch, valueMissing, valid);
    }

    public static String getValidationMessage(HtmlElement element, ValidityState state, @Nullable String customError) {
        if (state.isValid()) return "";
        if (customError != null && !customError.isEmpty()) return customError;
        if (state.isValueMissing()) return "Please fill out this field.";
        if (state.isTypeMismatch()) return "Please enter a valid value.";
        if (state.isPatternMismatch()) return "Please match the requested format.";
        if (state.isTooShort()) return "Please lengthen this text.";
        if (state.isTooLong()) return "Please shorten this text.";
        if (state.isRangeUnderflow()) return "Value must be greater than or equal to minimum.";
        if (state.isRangeOverflow()) return "Value must be less than or equal to maximum.";
        if (state.isStepMismatch()) return "Please enter a valid value.";
        if (state.isBadInput()) return "Please enter a number.";
        return "Validation failed.";
    }

    /** 部品の今の値（検証・送信が使う。{@code select} は選ばれている最初の選択肢の値）。 */
    public static String getControlValue(HtmlElement element) {
        if (element instanceof HTMLSelectElement) return SelectOptions.valueOf(element);
        String tag = element.getTagName().toLowerCase(Locale.ROOT);
        if (ElementRegistry.of(tag, null).role() == io.github.bulixengine.core.dom.element.ElementRole.TEXTAREA) {
            String val = element.getAttribute("value");
            return val != null ? val : (element.getTextContent() != null ? element.getTextContent() : "");
        }
        String val = element.getAttribute("value");
        return val != null ? val : "";
    }

    private static boolean isNumericInput(String type) {
        return "number".equals(type) || "range".equals(type);
    }

    private static boolean supportsPattern(String tag, String type) {
        if (ElementRegistry.of(tag, null).role() == io.github.bulixengine.core.dom.element.ElementRole.TEXTAREA) return true;
        if (ElementRegistry.of(tag, null).role() != io.github.bulixengine.core.dom.element.ElementRole.INPUT) return false;
        return switch (type) {
            case "text", "search", "url", "tel", "email", "password" -> true;
            default -> false;
        };
    }

    private static Double parseDouble(String str) {
        if (str == null || str.trim().isEmpty()) return null;
        try {
            return Double.parseDouble(str.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static int parseInt(String str, int fallback) {
        if (str == null || str.trim().isEmpty()) return fallback;
        try {
            return Integer.parseInt(str.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}