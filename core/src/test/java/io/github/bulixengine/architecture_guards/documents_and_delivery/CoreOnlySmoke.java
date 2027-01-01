package io.github.bulixengine.architecture_guards.documents_and_delivery;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.platform.GpuApi;
import io.github.bulixengine.host.View;

/** BX-128: {@code :core} だけで動くことの確認。失敗したら例外で終了コードが非 0 になる。 */
public final class CoreOnlySmoke {
    private CoreOnlySmoke() {}

    public static void main(String[] args) throws Exception {
        for (String leaked : new String[]{"org.lwjgl.Version", "org.lwjgl.opengl.GL", "org.lwjgl.glfw.GLFW", "org.lwjgl.vulkan.VK"}) {
            try {
                Class.forName(leaked, false, CoreOnlySmoke.class.getClassLoader());
                throw new AssertionError(leaked + " が :core のクラスパスにある");
            } catch (ClassNotFoundException expected) {
                // 無いのが正しい
            }
        }
        try (View s = BulixEngine.html("<body style=\"background:#336699\"><p>core only</p></body>").size(64, 48).build()) {
            s.frame(0, true);
            if (s.texture().isPresent()) throw new AssertionError("SOFTWARE の面にテクスチャがある");
        }
        expectFailure("GPU + GL", "core-lwjgl", () -> BulixEngine.html("<p>x</p>").size(8, 8)
                .target(BulixEngine.Target.GPU).gpu(GpuApi.GL).build());
        expectFailure("GPU + VULKAN", "core-vulkan", () -> BulixEngine.html("<p>x</p>").size(8, 8)
                .target(BulixEngine.Target.GPU).gpu(GpuApi.VULKAN).build());
        expectFailure("GPU + AUTO", "core-lwjgl", () -> BulixEngine.html("<p>x</p>").size(8, 8)
                .target(BulixEngine.Target.GPU).build());
        expectFailure("openWindow", "core-lwjgl", () -> BulixEngine.html("<p>x</p>").size(8, 8).openWindow());
        System.out.println("CORE-ONLY-SMOKE ok");
    }

    private static void expectFailure(String what, String mentions, Runnable r) {
        try {
            r.run();
        } catch (IllegalStateException e) {
            if (!String.valueOf(e.getMessage()).contains(mentions)) {
                throw new AssertionError(what + ": 例外の文言に " + mentions + " が無い: " + e.getMessage());
            }
            return;
        }
        throw new AssertionError(what + ": 失敗するはずが成功した");
    }
}
