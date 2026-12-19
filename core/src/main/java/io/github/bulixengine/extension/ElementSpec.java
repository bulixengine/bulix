package io.github.bulixengine.extension;

import org.jetbrains.annotations.ApiStatus;

/**
 * 1 つの独自要素の定義（{@link ElementDefinitions#define}）。何も選ばなければ、性質を持たない要素（{@code span} と同じ扱い。見た目は
 * CSS）として登録する。{@link #expand} と {@link #image} はどちらか 1 つ。
 */
@ApiStatus.AvailableSince("2.0")
public interface ElementSpec {

    /**
     * 文書を読み込んだとき、要素 1 つを {@code template} が返す標準の HTML の断片に展開する（参照や状態を持つ部品は展開せず、要素を残して
     * {@link #behavior} で扱う）。
     */
    ElementSpec expand(ElementTemplate template);

    /**
     * 画像として描く置換要素にする（固有の大きさは画像の大きさ）。{@code reference} が返す参照先をビューの画像の解決へ渡す。
     */
    ElementSpec image(ImageReference reference);

    /**
     * 文書につながったこの要素ごとに {@code factory} で振る舞いを作り、接続・切断と {@code observedAttributes} の変更を知らせる
     * （{@link ElementBehavior}）。
     */
    ElementSpec behavior(BehaviorFactory factory, String... observedAttributes);

    /**
     * 定義を確定する。
     *
     * @throws IllegalStateException 同じタグを他の拡張（またはこの拡張）が登録済み
     */
    void register();
}
