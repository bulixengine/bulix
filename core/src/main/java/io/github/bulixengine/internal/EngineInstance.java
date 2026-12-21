package io.github.bulixengine.internal;

import io.github.bulixengine.host.ResourceBudget;
import io.github.bulixengine.host.View;
import java.util.List;
import org.jetbrains.annotations.ApiStatus;

/**
 * 1 つのエンジンの実体（{@link io.github.bulixengine.host.BulixEngine} が持ち、{@link EnginePlatform#createEngine} が作る）。
 * モジュールの外へ出さない起動用の橋（M6f-7H-4）。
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
