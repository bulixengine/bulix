package io.github.bulixengine.core.l3_layout.scroll_and_viewport;


/**
 * 置換要素の固有サイズ（画像やエンティティなど）を解決するためのインターフェース。
 * core パッケージが Minecraft やサーバー側のリソース状態に直接依存することを防ぎます。
 */
public interface IntrinsicSizeResolver {
    int[] getSize(String src);
}
