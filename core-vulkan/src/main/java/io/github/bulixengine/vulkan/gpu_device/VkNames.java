package io.github.bulixengine.vulkan.gpu_device;

import static java.lang.foreign.ValueLayout.JAVA_LONG;

import io.github.bulixengine.spi.lifetime.OwnedResources;
import io.github.bulixengine.vulkan.native_calls.VkStack;
import java.lang.foreign.MemorySegment;
import java.util.function.LongConsumer;
import java.util.function.LongToIntFunction;

/** Vulkan の物を 1 つ作り、その場で持ち主へ渡す（BX-389。作った直後の失敗で残さない）。 */
public final class VkNames {
    private VkNames() { }

    /**
     * {@code make}（出力のハンドルの番地を受ける作る関数 {@code op}）を呼び、作れたハンドルの壊し方 {@code destroy} を {@code owner} に渡して返す。
     * 作れなければ投げる。
     */
    public static long create(VkStack stack, OwnedResources owner, String op, LongToIntFunction make, LongConsumer destroy) {
        long handle;
        try (VkStack s = stack.push()) {
            MemorySegment p = s.calloc(8);
            VkContext.vkCheck(make.applyAsInt(p.address()), op);
            handle = p.get(JAVA_LONG, 0);
        }
        owner.own(() -> destroy.accept(handle));
        return handle;
    }
}
