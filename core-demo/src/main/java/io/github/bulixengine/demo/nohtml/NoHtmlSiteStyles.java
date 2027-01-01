package io.github.bulixengine.demo.nohtml;

import io.github.bulixengine.api.ui.css.Color;
import io.github.bulixengine.api.ui.css.CssClass;
import io.github.bulixengine.api.ui.css.CustomProperty;

import java.util.List;

import static io.github.bulixengine.api.ui.css.Css.*;
import static io.github.bulixengine.api.ui.css.Keyword.*;

/**
 * {@link NoHtmlSiteApp} の見た目（Java で書いたスタイルシート）。色はカスタムプロパティ、見た目はクラス、テーマはカスタムプロパティを
 * 宣言するクラス、状態は普通のクラス（{@code active} など）と複合セレクタ（{@code nested("&.active", ...)}）。
 * コンポーネント側は構造と状態だけを持ち、色や寸法を知らない。
 */
final class NoHtmlSiteStyles {

    private NoHtmlSiteStyles() {}

    // ---- カスタムプロパティとテーマ

    static final CustomProperty<Color> BG = CustomProperty.of("bg");
    static final CustomProperty<Color> SURFACE = CustomProperty.of("surface");
    static final CustomProperty<Color> SURFACE_MUTED = CustomProperty.of("surface-muted");
    static final CustomProperty<Color> BORDER = CustomProperty.of("border");
    static final CustomProperty<Color> TEXT = CustomProperty.of("text");
    static final CustomProperty<Color> TEXT_MUTED = CustomProperty.of("text-muted");
    static final CustomProperty<Color> HEADER_BG = CustomProperty.of("header-bg");
    static final CustomProperty<Color> FOOTER_BG = CustomProperty.of("footer-bg");
    static final CustomProperty<Color> ROW_BG = CustomProperty.of("row-bg");
    static final CustomProperty<Color> LINK_TEXT = CustomProperty.of("link-text");
    static final CustomProperty<Color> LINK_ACTIVE_BG = CustomProperty.of("link-active-bg");
    /** アクセント色（パレットで選んだ色を body のインラインで配る）。 */
    static final CustomProperty<Color> ACCENT = CustomProperty.of("accent");
    /** パレットのカードごとの見本色（カードの要素にインラインで与える）。 */
    static final CustomProperty<Color> SWATCH = CustomProperty.of("swatch");

    static final CssClass DARK = CssClass.of("theme-dark",
            BG.is(hex(0x0f172a)), SURFACE.is(hex(0x1e293b)), SURFACE_MUTED.is(hex(0x0b1220)),
            BORDER.is(hex(0x334155)), TEXT.is(hex(0xf8fafc)), TEXT_MUTED.is(hex(0x94a3b8)),
            HEADER_BG.is(hex(0x020617)), FOOTER_BG.is(hex(0x020617)), ROW_BG.is(hex(0x0f172a)),
            LINK_TEXT.is(hex(0xcbd5e1)), LINK_ACTIVE_BG.is(hex(0x334155)));

    static final CssClass LIGHT = CssClass.of("theme-light",
            BG.is(hex(0xf1f5f9)), SURFACE.is(hex(0xffffff)), SURFACE_MUTED.is(hex(0xe2e8f0)),
            BORDER.is(hex(0xcbd5e1)), TEXT.is(hex(0x0f172a)), TEXT_MUTED.is(hex(0x475569)),
            HEADER_BG.is(hex(0x1e293b)), FOOTER_BG.is(hex(0xe2e8f0)), ROW_BG.is(hex(0xf8fafc)),
            LINK_TEXT.is(hex(0x334155)), LINK_ACTIVE_BG.is(hex(0xe2e8f0)));

    private static final Color INK = hex(0x0f172a);
    private static final Color SUCCESS = hex(0x10b981);

    // ---- 状態（要素に付ける普通のクラス。UI.toggleClass で付け外しする）

    static final String ACTIVE = "active";
    static final String ON = "on";
    static final String DONE = "done";

    // ---- 並べ方（同じ間隔なら同じクラスを共有する）

    static CssClass column(int gapPx) {
        return CssClass.of("col-" + gapPx, display(Display.FLEX), flexDirection(FlexDirection.COLUMN), gap(px(gapPx)));
    }

    static CssClass row(int gapPx) {
        return CssClass.of("row-" + gapPx, display(Display.FLEX), alignItems(AlignItems.CENTER), gap(px(gapPx)));
    }

    static final CssClass WRAP = CssClass.of("wrap", flexWrap(FlexWrap.WRAP));
    static final CssClass GROW = CssClass.of("grow", flex(1));
    static final CssClass SPREAD = CssClass.of("spread", display(Display.FLEX), alignItems(AlignItems.CENTER),
            justifyContent(JustifyContent.SPACE_BETWEEN));

    // ---- 骨格

    static final CssClass PAGE = CssClass.of("page", margin(ZERO), fontFamily(FontFamily.SANS_SERIF),
            background(BG), color(TEXT));

    static final CssClass HEADER = CssClass.of("site-header", row(12),
            position(Position.ABSOLUTE), left(ZERO), top(ZERO), right(ZERO), height(px(64)), padding(ZERO, px(24)),
            background(HEADER_BG), color(hex(0xf8fafc)), borderBottom(px(1), BorderStyle.SOLID, hex(0x334155)));

    static final CssClass WORKSPACE = CssClass.of("workspace", display(Display.FLEX), overflow(Overflow.HIDDEN),
            position(Position.ABSOLUTE), left(ZERO), top(px(64)), right(ZERO), bottom(px(36)));

    static final CssClass CONTENT = CssClass.of("content", column(20), flex(1), overflowY(Overflow.AUTO), padding(px(24)));

    static final CssClass SIDEBAR = CssClass.of("sidebar", column(16), width(px(230)), flex(NONE),
            padding(px(20), px(16)), background(SURFACE), borderRight(px(1), BorderStyle.SOLID, BORDER));

    static final CssClass FOOTER = CssClass.of("site-footer", SPREAD,
            position(Position.ABSOLUTE), left(ZERO), right(ZERO), bottom(ZERO), height(px(36)), padding(ZERO, px(24)),
            fontSize(px(12)), background(FOOTER_BG), borderTop(px(1), BorderStyle.SOLID, BORDER), color(TEXT_MUTED));

    // ---- ヘッダの部品

    static final CssClass DOT = CssClass.of("dot", width(px(12)), height(px(12)), borderRadius(px(999)), background(ACCENT));
    static final CssClass BRAND_TITLE = CssClass.of("brand-title", fontSize(px(17)), fontWeight(FontWeight.BOLD));
    static final CssClass BRAND_SUB = CssClass.of("brand-sub", fontSize(px(11)), color(hex(0x94a3b8)));
    static final CssClass PILL = CssClass.of("pill", fontSize(px(12)), padding(px(4), px(10)), borderRadius(px(999)),
            background(hex(0x1e293b)), color(hex(0xcbd5e1)), border(px(1), BorderStyle.SOLID, hex(0x334155)));
    static final CssClass CLOCK = CssClass.of("clock", fontSize(px(12)), fontFamily(FontFamily.MONOSPACE),
            color(hex(0xcbd5e1)), padding(ZERO, px(8)));

    // ---- 文字

    static final CssClass TITLE = CssClass.of("title", margin(ZERO), fontSize(px(24)));
    static final CssClass HEADING = CssClass.of("heading", margin(ZERO), fontSize(px(18)));
    static final CssClass LEAD = CssClass.of("lead", margin(ZERO), fontSize(px(14)), color(TEXT_MUTED), lineHeight(1.6));
    static final CssClass NOTE = CssClass.of("note", margin(ZERO), fontSize(px(13)), color(TEXT_MUTED));
    static final CssClass CAPTION = CssClass.of("caption", fontSize(px(11)), color(TEXT_MUTED));
    static final CssClass LABEL = CssClass.of("label", fontSize(px(13)), color(TEXT_MUTED));
    static final CssClass STRONG = CssClass.of("strong", fontWeight(FontWeight.BOLD));
    static final CssClass MONO = CssClass.of("mono", fontFamily(FontFamily.MONOSPACE));
    static final CssClass SECTION_LABEL = CssClass.of("section-label", fontSize(px(11)), fontWeight(FontWeight.BOLD),
            letterSpacing(em(0.08)), color(TEXT_MUTED));

    // ---- 面

    static final CssClass CARD = CssClass.of("card", column(12), padding(px(20)), borderRadius(px(14)),
            background(SURFACE), border(px(1), BorderStyle.SOLID, BORDER));
    static final CssClass DIVIDER = CssClass.of("divider", height(px(1)), background(BORDER));

    // ---- ボタン

    static final CssClass BTN = CssClass.of("btn", padding(px(9), px(16)), border(NONE), borderRadius(px(8)),
            fontWeight(FontWeight.BOLD), cursor(Cursor.POINTER));
    static final CssClass BTN_PRIMARY = CssClass.of("btn-primary", BTN, background(ACCENT), color(INK));
    static final CssClass BTN_GHOST = CssClass.of("btn-ghost", BTN, background(SURFACE_MUTED), color(hex(0x94a3b8)),
            border(px(1), BorderStyle.SOLID, BORDER));
    /** 入切のボタン（{@code ON} で緑）。 */
    static final CssClass BTN_TOGGLE = CssClass.of("btn-toggle", BTN, background(hex(0x64748b)), color(Color.WHITE),
            nested("&.on", background(SUCCESS)));

    static final CssClass BTN_SMALL = CssClass.of("btn-small", padding(px(6), px(10)), border(NONE), borderRadius(px(6)),
            fontSize(px(12)), cursor(Cursor.POINTER), color(Color.WHITE));
    static final CssClass BTN_DANGER = CssClass.of("btn-danger", BTN_SMALL, background(hex(0xef4444)));
    static final CssClass BTN_STATUS = CssClass.of("btn-status", BTN_SMALL, padding(px(6), px(12)),
            fontWeight(FontWeight.BOLD), background(hex(0x334155)), nested("&.done", background(SUCCESS)));

    static final CssClass NAV_BTN = CssClass.of("nav-btn", padding(px(8), px(14)), border(NONE), borderRadius(px(8)),
            fontSize(px(13)), fontWeight(FontWeight.BOLD), cursor(Cursor.POINTER),
            background(hex(0x1e293b)), color(hex(0xe2e8f0)),
            nested("&.active", background(ACCENT), color(INK)));
    static final CssClass THEME_BTN = CssClass.of("theme-btn", padding(px(7), px(12)), borderRadius(px(8)),
            border(px(1), BorderStyle.SOLID, hex(0x475569)), background(INK), color(hex(0xf8fafc)),
            fontSize(px(12)), cursor(Cursor.POINTER));
    static final CssClass SIDE_LINK = CssClass.of("side-link", textAlign(TextAlign.LEFT), padding(px(9), px(12)),
            border(NONE), borderRadius(px(8)), fontSize(px(13)), cursor(Cursor.POINTER),
            background(Color.TRANSPARENT), color(LINK_TEXT), fontWeight(FontWeight.NORMAL),
            nested("&.active", background(LINK_ACTIVE_BG), color(ACCENT), fontWeight(FontWeight.BOLD)));
    static final CssClass FILTER_CHIP = CssClass.of("filter-chip", padding(px(7), px(14)), border(NONE),
            borderRadius(px(999)), fontSize(px(12)), fontWeight(FontWeight.BOLD), cursor(Cursor.POINTER),
            background(SURFACE_MUTED), color(TEXT),
            nested("&.active", background(ACCENT), color(INK)));

    // ---- 入力

    static final CssClass INPUT = CssClass.of("input", padding(px(9), px(12)), borderRadius(px(8)),
            border(px(1), BorderStyle.SOLID, BORDER), background(SURFACE_MUTED), color(TEXT));
    static final CssClass SEARCH = CssClass.of("search", INPUT, width(px(260)));

    // ---- ダッシュボード

    static final CssClass STAT_ROW = CssClass.of("stat-row", SPREAD, padding(px(8), px(10)), borderRadius(px(8)),
            background(ROW_BG));
    static final CssClass STAT_VALUE = CssClass.of("stat-value", fontSize(px(14)), fontWeight(FontWeight.BOLD));
    static final CssClass KPI = CssClass.of("kpi", column(6), flex(1), minWidth(px(190)), padding(px(16)),
            borderRadius(px(12)), background(SURFACE), border(px(1), BorderStyle.SOLID, BORDER));
    static final CssClass KPI_LABEL = CssClass.of("kpi-label", fontSize(px(12)), color(TEXT_MUTED));
    static final CssClass KPI_VALUE = CssClass.of("kpi-value", fontSize(px(26)), fontWeight(FontWeight.BOLD), color(ACCENT));
    static final CssClass SIGNAL_LABEL = CssClass.of("signal-label", LABEL, width(px(92)));
    static final CssClass TRACK = CssClass.of("track", flex(1), height(px(12)), borderRadius(px(999)),
            background(SURFACE_MUTED), overflow(Overflow.HIDDEN));
    /** 幅は要素ごと（{@code inline(width(...))}）。 */
    static final CssClass TRACK_FILL = CssClass.of("track-fill", height(pct(100)), borderRadius(px(999)), background(ACCENT));
    static final CssClass SIGNAL_VALUE = CssClass.of("signal-value", MONO, width(px(44)), textAlign(TextAlign.RIGHT),
            fontSize(px(12)));

    // ---- タスク

    static final CssClass TASK_ROW = CssClass.of("task-row", row(12), padding(px(14), px(16)), borderRadius(px(12)),
            background(SURFACE), border(px(1), BorderStyle.SOLID, BORDER));
    static final CssClass TASK_TITLE = CssClass.of("task-title", fontSize(px(14)), fontWeight(FontWeight.BOLD), color(TEXT),
            nested("&.done", color(TEXT_MUTED)));

    // ---- パレット（見本色は要素ごとに SWATCH で与える）

    static final CssClass SWATCH_CARD = CssClass.of("swatch-card", column(10), width(px(220)), padding(px(16)),
            borderRadius(px(12)), cursor(Cursor.POINTER), background(SURFACE), border(px(1), BorderStyle.SOLID, BORDER),
            nested("&.active", border(px(2), BorderStyle.SOLID, SWATCH)));
    static final CssClass SWATCH_PREVIEW = CssClass.of("swatch-preview", height(px(72)), borderRadius(px(8)), background(SWATCH));
    static final CssClass SWATCH_NAME = CssClass.of("swatch-name", fontSize(px(15)), fontWeight(FontWeight.BOLD), color(TEXT));
    static final CssClass SWATCH_CODE = CssClass.of("swatch-code", fontSize(px(12)), color(TEXT_MUTED));

    /** 診断（{@code CssCheck.run}）へ渡す全てのクラス。 */
    static final List<CssClass> ALL = List.of(DARK, LIGHT, WRAP, GROW, SPREAD, PAGE, HEADER, WORKSPACE, CONTENT, SIDEBAR, FOOTER,
            DOT, BRAND_TITLE, BRAND_SUB, PILL, CLOCK, TITLE, HEADING, LEAD, NOTE, CAPTION, LABEL, STRONG, MONO, SECTION_LABEL, CARD,
            DIVIDER, BTN, BTN_PRIMARY, BTN_GHOST, BTN_TOGGLE, BTN_SMALL, BTN_DANGER, BTN_STATUS, NAV_BTN, THEME_BTN, SIDE_LINK,
            FILTER_CHIP, INPUT, SEARCH, STAT_ROW, STAT_VALUE, KPI, KPI_LABEL, KPI_VALUE, SIGNAL_LABEL, TRACK, TRACK_FILL, SIGNAL_VALUE,
            TASK_ROW, TASK_TITLE, SWATCH_CARD, SWATCH_PREVIEW, SWATCH_NAME, SWATCH_CODE);
}
