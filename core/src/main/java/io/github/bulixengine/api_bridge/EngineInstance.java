package io.github.bulixengine.api_bridge;

import io.github.bulixengine.api.View;
import io.github.bulixengine.api.frame.ResourceBudget;
import java.util.List;
import org.jetbrains.annotations.ApiStatus;

/**
 * 1 つのエンジンの実体（{@link io.github.bulixengine.api.BulixEngine} が持ち、{@link EnginePlatform#createEngine} が作る）。
 * モジュールの外へ出さない起動用の橋（BX-367D）。
 */
@ApiStatus.Internal
public interface EngineInstance {
    View createView(ViewSpec spec);

    ResourceBudget budget();

    int workerThreads();

    /** 開いているビュー（作った順）。 */
    List<View> views();

    boolean isClosed();

    /** 開いているビューを先に閉じてから、作業スレッドを止める。2 度目からは何もしない。 */
    void close();
}
