package io.github.bulixengine.vulkan.native_calls;

/** Vulkan の関数の引き元（{@link VkLoader}。失敗を注入する試験は偽物を渡す）。{@code VkContext} が 1 つ持ち、最後に閉じる。 */
public interface VkProcs extends AutoCloseable {
    /** {@code instance}・{@code device}（まだ無ければ 0）で引いた関数の表。 */
    VkFunctions functions(long instance, long device);

    @Override
    void close();
}
