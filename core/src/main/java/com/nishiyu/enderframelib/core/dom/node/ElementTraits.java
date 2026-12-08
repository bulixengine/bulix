package com.nishiyu.enderframelib.core.dom.node;

import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import java.util.Locale;

/**
 * 要素の性質（タグ名・type 属性から決まる分類）の唯一の表（S2）。
 *
 * <p>「フォーム部品か」「テキスト入力か」「チェックできるか」などを各段が自分のタグ名比較で持つと、
 * 部品を足したときの直し漏れが「ある段では部品、別の段では普通の箱」という食い違いになる。
 * 各段はここを引く。タグ名は大文字小文字を区別しない（パーサは小文字で持つが、DOM API 経由は保証しない）。
 * 確保なし（小文字化は既に小文字なら同じ文字列を返す）。
 */
public final class ElementTraits {
    private ElementTraits() {}

    /** 送信対象・検証対象になるフォーム部品（input / button / select / textarea）。 */
    public static boolean isFormControl(String tag) {
        return switch (lower(tag)) {
            case "input", "button", "select", "textarea" -> true;
            default -> false;
        };
    }

    public static boolean isFormControl(HtmlNode node) {
        return node != null && isFormControl(node.tag);
    }

    /** {@code value} を持つ部品（input / textarea / select）。button は含まない。 */
    public static boolean isValueControl(String tag) {
        return switch (lower(tag)) {
            case "input", "textarea", "select" -> true;
            default -> false;
        };
    }

    /** 行の断片に分けず 1 つの塊として描く要素（テキスト・画像・フォームの部品・ゲージ・canvas・svg）。 */
    public static boolean isNonFragmented(String tag) {
        return switch (tag == null ? "" : tag) {
            case "#text", "img", "input", "select", "progress", "meter", "textarea", "canvas", "svg" -> true;
            default -> false;
        };
    }

    /** 標準の置換画像（img / canvas / svg）。ホストが足す画像相当は {@code ReplacedElements} が持つ。 */
    public static boolean isBuiltinReplacedImage(String tag) {
        return switch (tag == null ? "" : tag) {
            case "img", "canvas", "svg" -> true;
            default -> false;
        };
    }

    /** 標準の置換メディア（画像・video・iframe）。 */
    public static boolean isBuiltinReplacedMedia(String tag) {
        return isBuiltinReplacedImage(tag) || "video".equals(tag) || "iframe".equals(tag);
    }

    /** {@code display} の宣言が無いときにインラインとして扱うタグ。ホスト登録の置換要素は {@code ReplacedElements} が足す。 */
    public static boolean isDefaultInline(String tag) {
        return switch (tag == null ? "" : tag) {
            case "br", "span", "a", "b", "i", "strong", "em", "img", "canvas", "svg", "input", "button", "select", "progress" -> true;
            default -> false;
        };
    }

    /** 閉じた {@code details} の中で、箱を作らない子か（{@code summary} 以外）。 */
    public static boolean isHiddenByClosedDetails(HtmlNode details, boolean open, HtmlNode child) {
        return !open && "details".equalsIgnoreCase(details.tag) && !"summary".equalsIgnoreCase(child.tag);
    }

    /** click の既定の操作を持つ要素（button / select / summary）。 */
    public static boolean isClickActivated(String tag) {
        return switch (tag == null ? "" : tag) {
            case "button", "select", "summary" -> true;
            default -> false;
        };
    }

    /** Tab で到達できる要素（type=hidden でない input・button・select・textarea・summary・href 付きの a）。 */
    public static boolean isNaturallyFocusable(HtmlNode node) {
        return switch (lower(node.tag)) {
            case "input" -> !"hidden".equalsIgnoreCase(node.attrs.getOrDefault("type", ""));
            case "button", "select", "textarea", "summary" -> true;
            case "a" -> node.attrs.containsKey("href");
            default -> false;
        };
    }

    /** スライダー（type が range の input）。 */
    public static boolean isRangeInput(HtmlNode node) {
        return node != null && "input".equals(node.tag) && "range".equalsIgnoreCase(node.attrs.getOrDefault("type", "").trim());
    }

    /** 数値の表示部品（progress / meter）。 */
    public static boolean isGauge(String tag) {
        return switch (lower(tag)) {
            case "progress", "meter" -> true;
            default -> false;
        };
    }

    /** チェックできる部品（type が checkbox / radio の input）。 */
    public static boolean isCheckable(HtmlNode node) {
        if (node == null || !"input".equalsIgnoreCase(node.tag)) return false;
        String type = node.attrs.getOrDefault("type", "");
        return "checkbox".equalsIgnoreCase(type) || "radio".equalsIgnoreCase(type);
    }

    /** キャレットを持つテキスト入力（textarea、または文字を打てる type の input）。 */
    public static boolean isTextControl(HtmlNode node) {
        return node != null && isTextControl(node.tag, node.attrs.getOrDefault("type", "text"));
    }

    /** タグ {@code tag}・{@code type} 属性 {@code type}（null は既定の text）の要素がキャレットを持つテキスト入力か（属性を写しから読む呼び手向け）。 */
    public static boolean isTextControl(String tag, String type) {
        if ("textarea".equalsIgnoreCase(tag)) return true;
        if (!"input".equalsIgnoreCase(tag)) return false;
        return switch ((type == null ? "text" : type).trim().toLowerCase(Locale.ROOT)) {
            case "text", "search", "url", "email", "password", "tel", "number", "" -> true;
            default -> false;
        };
    }

    /** ラジオボタン（type が radio の input）。 */
    public static boolean isRadio(HtmlNode node) {
        return node != null && "input".equalsIgnoreCase(node.tag) && "radio".equalsIgnoreCase(node.attrs.get("type"));
    }

    // ── 役割ごとの名前つきの判定（タグ名の文字列比較を各段に書かせない。大文字小文字は区別しない） ──

    public static boolean isTextarea(String tag) {
        return "textarea".equalsIgnoreCase(tag);
    }

    public static boolean isSelect(String tag) {
        return "select".equalsIgnoreCase(tag);
    }

    public static boolean isOption(String tag) {
        return "option".equalsIgnoreCase(tag);
    }

    public static boolean isDetails(String tag) {
        return "details".equalsIgnoreCase(tag);
    }

    public static boolean isFieldset(String tag) {
        return "fieldset".equalsIgnoreCase(tag);
    }

    public static boolean isCanvas(String tag) {
        return "canvas".equalsIgnoreCase(tag);
    }

    public static boolean isLegend(String tag) {
        return "legend".equalsIgnoreCase(tag);
    }

    /** {@code br}（強制改行）か。 */
    public static boolean isLineBreak(String tag) {
        return "br".equalsIgnoreCase(tag);
    }

    /** {@code wbr}（折り返しの機会だけを作る要素）か。 */
    public static boolean isWordBreakOpportunity(String tag) {
        return "wbr".equalsIgnoreCase(tag);
    }

    public static boolean isOrderedList(String tag) {
        return "ol".equalsIgnoreCase(tag);
    }

    /** 埋め込みの {@code video} / {@code iframe}（中身を描かない置換要素。既定の大きさ 300 x 150）。 */
    public static boolean isEmbeddedMedia(String tag) {
        return "video".equalsIgnoreCase(tag) || "iframe".equalsIgnoreCase(tag);
    }

    /** 引用の {@code q}（UA の {@code ::before} / {@code ::after} が引用符を出す）。 */
    public static boolean isQuote(String tag) {
        return "q".equalsIgnoreCase(tag);
    }

    /** 語の途中で開いて閉じる書式の要素（{@code text-transform: capitalize} の語の続きはこの外へ出て探す。旧経路と同じ並び）。 */
    public static boolean isWordInlineFormatting(String tag) {
        return "span".equals(tag) || "b".equals(tag) || "i".equals(tag) || "a".equals(tag) || "em".equals(tag);
    }

    public static boolean isImage(String tag) {
        return "img".equalsIgnoreCase(tag);
    }

    public static boolean isButton(String tag) {
        return "button".equalsIgnoreCase(tag);
    }

    public static boolean isAnchor(String tag) {
        return "a".equalsIgnoreCase(tag);
    }

    public static boolean isInputTag(String tag) {
        return "input".equalsIgnoreCase(tag);
    }

    public static boolean isLabel(String tag) {
        return "label".equalsIgnoreCase(tag);
    }

    public static boolean isSvg(String tag) {
        return "svg".equalsIgnoreCase(tag);
    }

    public static boolean isForm(String tag) {
        return "form".equalsIgnoreCase(tag);
    }

    /** 再生部品（video / audio）。 */
    public static boolean isMediaPlayer(String tag) {
        return "video".equalsIgnoreCase(tag) || "audio".equalsIgnoreCase(tag);
    }

    private static String lower(String tag) {
        return tag == null ? "" : tag.toLowerCase(Locale.ROOT);
    }
}
