package io.github.bulixengine.core.layout.fragment;

import io.github.bulixengine.core.box.BoxNode;
import io.github.bulixengine.core.css.Style;
import io.github.bulixengine.core.text.model.FontFace;
import io.github.bulixengine.core.text.model.FontResolver;

import java.util.HashMap;
import java.util.Map;

/**
 * 1 ビューのレイアウトの実行文脈（Engine v3 M2a）。書体の解決器・ビューポート・{@link LayoutCache} を持つ。
 * 状態はすべてこの実例に閉じ、プロセス共有の表・エポック・{@code ThreadLocal} は持たない。
 */
public final class LayoutSession {
    private final FontResolver fonts;
    private final LayoutCache cache = new LayoutCache();
    private final Map<String, FontFace> faces = new HashMap<>();
    /** 要素の言語が指定されている（非 null）ときの書体表（2 段引きで鍵の文字列を作らない。ビューの寿命に閉じる。M6f-3H）。 */
    private final Map<String, Map<String, FontFace>> langFaces = new HashMap<>();
    private float viewportW, viewportH;
    private Map<String, io.github.bulixengine.core.css.PositionTryRule> positionTryRules = Map.of();
    /**
     * 今組んでいる流れの書字方向（{@code WritingModes} の定数。M8-2）。箱のスタイルの読み方（{@link BoxGeometry}・{@link LogicalBox}）と、
     * 子へ渡す制約（{@link #space}）の書字方向。書字方向の根の中身を組む間だけ根の書字方向になる（{@link OrthogonalFlow#within}）。
     * レイアウトの 1 回の呼び出しの中だけの値で、フレームを跨がない（{@link FragmentLayout} が横書きで始める）。
     */
    private int writingMode;
    /** 断片の値を集める作業域（箱ごとに作らない。{@link #fragment}）。 */
    private final LayoutFragment.Builder fragment = new LayoutFragment.Builder();

    public LayoutSession(FontResolver fonts) {
        this.fonts = fonts != null ? fonts : FontResolver.FALLBACK;
    }

    public LayoutCache cache() { return cache; }

    /**
     * 断片を作り始める（{@link LayoutFragment#of} と同じ。値を集める作業域を 1 つ使い回す）。{@code build()} まで別の箱を整形しない:
     * 中身・流れの外の箱を整形し終えてから始める（重ねて始めると {@code assert} が落とす）。
     */
    LayoutFragment.Builder fragment(BoxNode box, ConstraintSpace space, float width, float height) {
        return fragment.start(box, space, width, height);
    }

    public float viewportW() { return viewportW; }

    public float viewportH() { return viewportH; }

    void viewport(float w, float h) {
        viewportW = w;
        viewportH = h;
    }

    /** シートの {@code @position-try} の規則（M2b-5。名前 → 規則。シートが変われば箱の木を作り直すので、キャッシュは古くならない）。 */
    public Map<String, io.github.bulixengine.core.css.PositionTryRule> positionTryRules() {
        return positionTryRules;
    }

    /** 駆動側がフレームの始めにシートの規則を渡す。 */
    public void positionTryRules(Map<String, io.github.bulixengine.core.css.PositionTryRule> rules) {
        positionTryRules = rules != null ? rules : Map.of();
    }

    /** {@code font-family} と言語（{@link io.github.bulixengine.core.css.InheritedStyle#language}）の書体（組ごとに 1 度だけ引く。M6f-3H）。 */
    public FontFace face(Style st) {
        String family = st.inherited.fontFamily;
        String lang = st.inherited.language;
        String key = family != null ? family : "";
        if (lang == null) {
            FontFace f = faces.get(key);
            if (f == null) {
                f = fonts.resolve(family, null);
                faces.put(key, f);
            }
            return f;
        }
        Map<String, FontFace> byFamily = langFaces.computeIfAbsent(lang, k -> new HashMap<>());
        FontFace f = byFamily.get(key);
        if (f == null) {
            f = fonts.resolve(family, lang);
            byFamily.put(key, f);
        }
        return f;
    }

    /**
     * 制約を作る。照合は {@code ==} の高速路つきの値等価（案 A）。M2a の実測で、ビュー内インターン（案 B）はヒット率・確保量が
     * 同じで時間が同等〜やや遅かった（表の探索の分）ので採らない（計画書 §3.3 B の判定基準 3）。
     */
    ConstraintSpace space(float availableWidth, float fixedWidth, float fixedHeight, float percentHeightBase, int flags) {
        return new ConstraintSpace(availableWidth, fixedWidth, fixedHeight, percentHeightBase, flags, writingMode);
    }

    /** 使えるブロックの寸法 {@code availableBlockSize} も持つ制約（{@link ConstraintSpace#availableBlockSize}）。 */
    ConstraintSpace space(float availableWidth, float fixedWidth, float fixedHeight, float percentHeightBase, float availableBlockSize, int flags) {
        return new ConstraintSpace(availableWidth, fixedWidth, fixedHeight, percentHeightBase, availableBlockSize, flags, writingMode);
    }

    /**
     * 子 {@code child} へ渡す制約（M8-5 ②）。包含ブロックの確定したブロックの寸法 {@code cbBlock}（NaN なら不定）を、子が読む欄にだけ載せる
     * （鍵の粗粒化。読まない子は親の高さが変わっても記憶に当たる）: % の高さの基準は % の高さ・相対位置の % を持つ子だけ
     * （{@link BoxGeometry#usesPercentHeight}）、使えるブロックの寸法は直交フローの根だけ（{@link OrthogonalFlow#readsAvailableBlockSize}）。
     * 2 つの欄に別の値を渡す親（行を決める前のグリッド）は {@link #space(float, float, float, float, float, int)} を直に呼ぶ。
     */
    ConstraintSpace childSpace(BoxNode child, ConstraintSpace base, ConstraintSpace withPct) {
        float cb = withPct.percentHeightBase;
        boolean pct = !Float.isNaN(cb) && BoxGeometry.usesPercentHeight(child.style, this);
        if (Float.isNaN(cb) || !OrthogonalFlow.readsAvailableBlockSize(child, writingMode)) return pct ? withPct : base;
        return new ConstraintSpace(base.availableWidth, base.fixedWidth, base.fixedHeight, pct ? cb : Float.NaN, cb, base.flags, base.writingMode,
                base.edgeBasis, base.exclusions, base.extras);
    }

    /**
     * 流れの子 {@code child} の制約（{@link #childSpace(BoxNode, float, float, float, float, int)} と同じ規則）。{@code base} は基準を
     * 持たない制約、{@code withPct} はそれに包含ブロックの確定したブロックの寸法を % の基準として載せた制約で、どちらも親が子の間で使い回す
     * （新しく作るのは直交フローの根だけ）。
     */
    ConstraintSpace childSpace(BoxNode child, float availableWidth, float fixedWidth, float fixedHeight, float cbBlock, int flags) {
        if (Float.isNaN(cbBlock)) return space(availableWidth, fixedWidth, fixedHeight, Float.NaN, flags);
        return space(availableWidth, fixedWidth, fixedHeight, BoxGeometry.usesPercentHeight(child.style, this) ? cbBlock : Float.NaN,
                OrthogonalFlow.readsAvailableBlockSize(child, writingMode) ? cbBlock : Float.NaN, flags);
    }

    /** 今組んでいる流れの書字方向（{@link #writingMode}）。 */
    public int writingMode() { return writingMode; }

    /** 書字方向を {@code wm} にし、前の値を返す（呼び手が {@code finally} で戻す。{@link OrthogonalFlow}・{@link FragmentLayout}）。 */
    int enterWritingMode(int wm) {
        int prev = writingMode;
        writingMode = wm;
        return prev;
    }
}
