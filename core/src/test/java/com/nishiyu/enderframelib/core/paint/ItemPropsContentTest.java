package com.nishiyu.enderframelib.core.paint;

import static org.junit.jupiter.api.Assertions.*;

import com.nishiyu.enderframelib.core.paint.model.CanvasContent;
import com.nishiyu.enderframelib.core.paint.model.TextProps;
import com.nishiyu.enderframelib.core.paint.model.VideoContent;
import com.nishiyu.enderframelib.core.paint.scene.DrawOpsBuilder;
import org.junit.jupiter.api.Test;

/**
 * 部品の付帯情報 {@link ItemProps} は属性の写しの表を持たず（M9-3B ② で {@code events} を消した）、置換の中身の指定（{@code ItemContent}）と
 * 型付きの指定を、写し・作業用の複製・初期化で正しく引き継ぐ・捨てる。
 */
class ItemPropsContentTest {

    @Test
    void contentSurvivesCopyAndCopyFromAndResetClearsIt() {
        ItemProps p = new ItemProps().content(new CanvasContent(64, 32));
        assertEquals(new CanvasContent(64, 32), p.copy().content(), "copy は中身の指定を引き継ぐ");
        ItemProps w = new ItemProps();
        w.copyFrom(p);
        assertEquals(new CanvasContent(64, 32), w.content(), "作業用の複製も引き継ぐ");
        ItemProps c = p.copy().content(VideoContent.LOOPING_SILENT);
        assertEquals(new CanvasContent(64, 32), p.content(), "写しを変えても元は変わらない");
        assertSame(VideoContent.LOOPING_SILENT, c.content());
        assertNull(p.reset().content(), "reset は中身の指定を捨てる（前の要素の動画の指定が次の要素へ漏れない）");
        assertNull(new ItemProps().content());
    }

    @Test
    void typedTextPropsSurviveCopyResetAndHints() {
        TextProps tp = TextProps.font(700, true, 1f, null, 100f);
        ItemProps p = new ItemProps();
        p.text(tp);
        assertSame(tp, p.copy().text(), "copy は型付きの指定を引き継ぐ");
        ItemProps w = new ItemProps();
        w.copyFrom(p);
        assertSame(tp, w.text());
        DrawOpsBuilder.Hints h = new DrawOpsBuilder.Hints();
        p.writeHints(h);
        assertFalse(h.isEmpty(), "型付きの指定だけでも付帯情報は空でない");
        assertNull(p.reset().text());
    }

    @Test
    void videoContentSharesTheCommonPairs() {
        assertSame(VideoContent.PLAIN, VideoContent.of(false, false));
        assertSame(VideoContent.LOOPING_SILENT, VideoContent.of(true, true));
        assertEquals(new VideoContent(true, false), VideoContent.of(true, false));
    }

    @Test
    void canvasSizeFollowsTheHtmlDefaultsAndTheBudget() {
        assertEquals(new CanvasContent(64, 32), CanvasContent.of(64f, 32f));
        assertEquals(new CanvasContent(1, 150), CanvasContent.of(0f, Float.NaN), "0 は 1 画素、数でない辺は既定");
        assertEquals(new CanvasContent(300, 8192), CanvasContent.of(8193f, 8192f), "上限を超える辺は既定");
        assertThrows(IllegalArgumentException.class, () -> new CanvasContent(0, 1));
    }
}
