package io.github.bulixengine.demo.voxel;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l5_host.scene3d_api.SceneService;
import io.github.bulixengine.demo.DemoLaunch;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 小さなブロックのゲーム（{@link VoxelGame}）を窓で遊ぶ。塊の形は 2 本の作業スレッドで組む。
 *
 * <pre>
 * ./gradlew :core-desktop:runVoxel                                       窓で遊ぶ
 * ./gradlew :core-desktop:runVoxel --args="--png voxel.png --after 3000" 窓なしで PNG
 * </pre>
 *
 * <p>{@code --at x,y,z,yaw,pitch} で始める所と向き、{@code --hour 18.5} で時刻を選ぶ。</p>
 */
public final class VoxelApp {
    private VoxelApp() {}

    public static void main(String[] args) throws Exception {
        // 窓なしの PNG は決まった時刻の 2 フレームだけを描くので、作業スレッドを待たずに同じスレッドで組む
        boolean still = Arrays.asList(args).contains("--png");
        ExecutorService pool = Executors.newFixedThreadPool(2, r -> {
            Thread t = new Thread(r, "voxel-builder");
            t.setDaemon(true);
            return t;
        });
        List<String> rest = new ArrayList<>(Arrays.asList(args));
        String at = take(rest, "--at"), hour = take(rest, "--hour");
        DemoLaunch.open("core-demo/src/main/resources/voxel/voxel.html", 1280, 720, rest.toArray(new String[0]), view -> {
            VoxelGame game = wire(view, still ? Runnable::run : pool, still ? 1000 : 4);
            if (hour != null) game.hour(Double.parseDouble(hour));
            if (at == null) return;
            double[] p = Arrays.stream(at.split(",")).mapToDouble(Double::parseDouble).toArray();
            game.stand(p[0], p[1], p[2], p[3], p[4]);
        });
    }

    /** {@code name} とその値を引数から取り除いて、値を返す（無ければ null）。 */
    private static String take(List<String> args, String name) {
        int i = args.indexOf(name);
        if (i < 0) return null;
        args.remove(i);
        return args.remove(i);
    }

    static VoxelGame wire(StandaloneHost view, Executor builders, int perFrame) {
        return new VoxelGame(view.document(), new SceneService(view.ui(), what -> { }), builders, view::post, perFrame, 8);
    }
}
