package io.github.bulixengine.whole_page.view_lifetime;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 静止フレームの早期リターン: 何も変わらないフレームでは省き、変化があれば省かず結果が変わる。 */
public class IdleFrameTest {
    private static final String HTML = "<style>body{margin:0}#a{width:50px;height:10px;background:red}"
            + "#a:hover{background:blue}</style><div id=a>x</div><p id=p>hello</p>";

    private static List<String> sig(StandaloneHost v) {
        List<String> out = new ArrayList<>();
        for (TestItem i : TestItems.of(v.ui())) {
            out.add(i.id() + "|" + i.x() + "," + i.y() + "," + i.width() + "," + i.height() + "|" + i.text() + "|" + i.bgColor());
        }
        return out;
    }

    @Test
    public void quietFramesAreSkippedAndChangesAreNot() {
        StandaloneHost v = new StandaloneHost(HTML, 200, 100, FontResolver.FALLBACK);
        v.ui().flushInvalidation(); // 初回の構築は省かれない
        List<String> base = sig(v);

        long idle = v.ui().idleFrames();
        for (int i = 0; i < 10; i++) v.ui().flushInvalidation();
        assertEquals(idle + 10, v.ui().idleFrames(), "変化が無ければ毎回省く");
        assertEquals(base, sig(v));

        v.root().getNodeById("a").setAttribute("style", "width:120px");
        long before = v.ui().idleFrames();
        v.ui().flushInvalidation();
        assertEquals(before, v.ui().idleFrames(), "変更のあったフレームは省かない");
        assertTrue(!base.equals(sig(v)), "変更が反映される");

        v.ui().flushInvalidation();
        assertEquals(before + 1, v.ui().idleFrames(), "反映後はまた省く");
    }
}
