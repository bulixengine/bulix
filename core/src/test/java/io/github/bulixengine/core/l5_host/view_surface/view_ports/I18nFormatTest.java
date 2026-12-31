package io.github.bulixengine.core.l5_host.view_surface.view_ports;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * {@code View.Builder#i18n} の差し込みは引数つきの翻訳（{@code {{i18n:key, arg…}}}）にも効き、訳文の書式へ引数を入れる（BX-365F。以前は
 * MOD がプロセスに 1 つの文脈の欄へ書式を差し込んでいた）。
 */
class I18nFormatTest {

    @Test
    void argumentsFillTheTranslatedFormat() {
        assertEquals("Hi Steve (3)", ViewSetup.formatI18n("Hi %s (%d)", new Object[]{"Steve", 3}));
        assertEquals("b a", ViewSetup.formatI18n("%2$s %1$s", new Object[]{"a", "b"}), "位置つきの書式");
    }

    @Test
    void aTranslationWithoutAFormatOrAMismatchedFormatStaysAsIs() {
        assertEquals("plain", ViewSetup.formatI18n("plain", new Object[]{"x"}));
        assertEquals("%d", ViewSetup.formatI18n("%d", new Object[]{"not a number"}), "書式が合わなければ訳文のまま");
        assertEquals("%s", ViewSetup.formatI18n("%s", new Object[0]));
        assertEquals(null, ViewSetup.formatI18n(null, new Object[]{"x"}));
    }
}
