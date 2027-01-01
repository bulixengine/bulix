package io.github.bulixengine.demo.catalog;

import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.form.HTMLInputElement;
import io.github.bulixengine.api.ui.VNode;
import io.github.bulixengine.api.signal.WritableSignal;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.demo.DemoLaunch;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.IntConsumer;
import java.util.stream.IntStream;

import static io.github.bulixengine.api.signal.Signals.computed;
import static io.github.bulixengine.api.signal.Signals.signal;
import static io.github.bulixengine.api.ui.UI.*;

/**
 * Showcase とは別の、測定向けのテストサイト。アニメーション主体の Showcase に対し、こちらは
 * 「長いスクロール・多数のカード（flex-wrap）・文字の多い箱・毎秒の一部書き換え」というレイアウト／文字寄りの負荷。
 *
 * <p>Java UI（{@link io.github.bulixengine.api.ui.UI} と {@link io.github.bulixengine.api.signal.Signals}）で記述されています。</p>
 *
 * <pre>
 * ./gradlew :core-desktop:runCatalog                         窓で表示（-Dcatalog.items=N で件数、既定 3000）
 * ./gradlew :core-desktop:runCatalog --args="true"           可変ウィンドウで表示（最大化・マウスリサイズ可）
 * ./gradlew :core-desktop:runCatalog --args="1280 800 true"  幅・高さ・可変ウィンドウを指定
 * ./gradlew :core-desktop:runCatalog --args="--png out.png"  窓なしで PNG
 * </pre>
 */
public final class CatalogApp {
    private CatalogApp() {}

    public static void main(String[] args) throws Exception {
        DemoLaunch.open("core-demo/src/main/resources/catalog/catalog.html", 1280, 800, args, CatalogApp::wire);
    }

    private record CardProps(
            String name,
            String kind,
            String category,
            String hue,
            WritableSignal<Integer> price,
            WritableSignal<Integer> stock,
            WritableSignal<Boolean> flashed,
            WritableSignal<Boolean> visible
    ) {}

    /**
     * 単一のカタログカードを構築するビルダー。
     */
    /** 種類ごとのカテゴリー（サイドバーのチェックボックスに対応）。 */
    private static final Map<String, String> CATEGORY = Map.of(
            "Pickaxe", "Tools", "Lantern", "Tools", "Compass", "Tools", "Shield", "Tools",
            "Obsidian", "Blocks", "Barrel", "Blocks",
            "Bread", "Food",
            "Elytra", "Rare");

    /** 種類ごとの詳しい説明（モーダルに出す）。 */
    private static final Map<String, String> DETAIL = Map.of(
            "Pickaxe", "Forged from tempered iron with a hickory handle. Breaks stone and ore quickly and holds its edge through long mining sessions.",
            "Lantern", "A wind-proof lantern that burns for hours on a single charge of oil. Hang it from a ceiling or set it on any solid block.",
            "Compass", "Always points toward your spawn point. Brass casing, glass face, and a needle that never sticks, even deep underground.",
            "Bread", "Freshly baked from three bundles of wheat. Restores a fair amount of hunger and stacks neatly in your pack.",
            "Obsidian", "Formed where water meets lava. Nearly immune to explosions and the essential frame material for nether portals.",
            "Shield", "Oak planks bound with an iron rim. Blocks incoming melee and arrow damage when raised; can be decorated with a banner.",
            "Elytra", "Rare wings recovered from the end cities. Glide great distances from any height; pairs well with firework rockets.",
            "Barrel", "A sturdy storage barrel with 27 slots. Unlike a chest, it opens even with a block directly on top of it.");

    private static String shortDesc(int index, CardProps props) {
        return "Item " + index + ": a sturdy " + props.kind().toLowerCase()
                + " crafted for long expeditions, with enough text here to wrap across several lines.";
    }

    private static VNode Card(int index, CardProps props, IntConsumer onOpen) {
        var desc = shortDesc(index, props);
        return div(
                className("card"), className(computed(props.flashed(), f -> f ? "flash" : "")),
                style("display", computed(props.visible(), v -> v ? "" : "none")),
                onClick(e -> onOpen.accept(index)),
                div(className("thumb"), style("background", props.hue())),
                div(className("body"),
                        div(className("name"), props.name()),
                        div(className("desc"), desc),
                        div(className("row"),
                                span(className("price"), text(props.price(), p -> "$" + p)),
                                span(className("badge"), className(computed(props.stock(), s -> s < 8 ? "low" : "")),
                                        text(props.stock(), s -> "stock " + s))
                        )
                )
        );
    }

    public static void wire(StandaloneHost view) {
        var rnd = new Random(7);
        int n = Integer.getInteger("catalog.items", 3000);
        String[] kinds = {"Pickaxe", "Lantern", "Compass", "Bread", "Obsidian", "Shield", "Elytra", "Barrel"};
        String[] hues = {"#fca5a5", "#fcd34d", "#86efac", "#93c5fd", "#c4b5fd", "#f9a8d4"};

        Document doc = view.document();

        // 1. リアクティブな状態と DOM バインド
        var count = signal(n);
        var clock = signal("--:--:--");
        var updates = signal(0);
        var ticker = signal("");

        render(text(count, String::valueOf), doc.getElementById("count"));
        render(text(clock, String::valueOf), doc.getElementById("clock"));
        render(text(updates, String::valueOf), doc.getElementById("updates"));
        render(text(ticker, String::valueOf), doc.getElementById("ticker"));

        // 2. カード状態モデルの生成と #list への描画
        List<CardProps> cards = IntStream.range(0, n).mapToObj(i -> {
            String kind = kinds[i % kinds.length];
            return new CardProps(
                    kind + " #" + (1000 + i),
                    kind,
                    CATEGORY.get(kind),
                    hues[i % hues.length],
                    signal(5 + rnd.nextInt(995)),
                    signal(rnd.nextInt(50)),
                    signal(false),
                    signal(true)
            );
        }).toList();

        // 2b. 商品説明のモーダル。開いている間は選んだカードの値をモーダル用の状態へ写す
        var modalOpen = signal(false);
        var selected = new int[]{-1};
        var mName = signal("");
        var mCategory = signal("");
        var mHue = signal("#e5e7eb");
        var mDesc = signal("");
        var mPrice = signal(0);
        var mStock = signal(0);
        Runnable syncModal = () -> {
            if (selected[0] < 0) return;
            var c = cards.get(selected[0]);
            mPrice.set(c.price().get());
            mStock.set(c.stock().get());
        };
        IntConsumer openModal = i -> {
            var c = cards.get(i);
            selected[0] = i;
            mName.set(c.name());
            mCategory.set(c.category());
            mHue.set(c.hue());
            mDesc.set(DETAIL.get(c.kind()) + " " + shortDesc(i, c));
            syncModal.run();
            modalOpen.set(true);
        };
        Runnable closeModal = () -> {
            selected[0] = -1;
            modalOpen.set(false);
        };

        render(fragment(IntStream.range(0, n).mapToObj(i -> Card(i, cards.get(i), openModal)).toList()), doc.getElementById("list"));

        // 背景のクリックで閉じる。中身のクリックは先に（バブリングの内側で）印を立て、背景では閉じない。
        // display で消さずに .open の有無で切り替え、opacity と transform のトランジションでイージングして出し入れする
        // （閉じている間は透明で pointer-events: none なので、下のカードのクリックを妨げない）
        var insideClick = new boolean[]{false};
        Element modalHost = doc.createElement("div");
        doc.getBody().appendChild(modalHost);
        render(
                div(className("modal-backdrop"), className(computed(modalOpen, o -> o ? "open" : "")),
                        onClick(e -> {
                            if (!insideClick[0]) closeModal.run();
                            insideClick[0] = false;
                        }),
                        div(className("modal"),
                                onClick(e -> insideClick[0] = true),
                                div(className("thumb"), style("background", mHue)),
                                div(className("body"),
                                        div(className("head"),
                                                h2(className("name"), mName),
                                                span(className("cat"), mCategory)
                                        ),
                                        p(className("desc"), mDesc),
                                        div(className("row"),
                                                span(className("price"), text(mPrice, v -> "$" + v)),
                                                span(className("badge"), className(computed(mStock, v -> v < 8 ? "low" : "")),
                                                        text(mStock, v -> "stock " + v)),
                                                button(onClick(e -> closeModal.run()), "Close")
                                        )
                                )
                        )
                ), modalHost);

        // 3. タイマー更新ループ (毎秒クロック更新 + ランダム 10 枚の価格/在庫更新 + 6 枚フラッシュ)
        var timeFmt = DateTimeFormatter.ofPattern("HH:mm:ss");
        var flashed = new int[6];
        Arrays.fill(flashed, -1);

        view.timers().setInterval(() -> {
            clock.set(LocalTime.now().format(timeFmt));

            for (int i = 0; i < 10; i++) {
                var card = cards.get(rnd.nextInt(n));
                card.price().set(5 + rnd.nextInt(995));
                card.stock().set(rnd.nextInt(50));
                updates.update(u -> u + 1);
            }
            syncModal.run();

            for (int i = 0; i < flashed.length; i++) {
                if (flashed[i] >= 0) cards.get(flashed[i]).flashed().set(false);
                flashed[i] = rnd.nextInt(n);
                cards.get(flashed[i]).flashed().set(true);
            }
        }, 1000);

        // 4. 絞り込み: 検索窓（名前）とカテゴリーのチェックボックスの両方を満たすカードだけを出す
        var query = new String[]{""};
        Map<String, Element> categoryBoxes = Map.of(
                "Tools", doc.getElementById("cat-tools"),
                "Blocks", doc.getElementById("cat-blocks"),
                "Food", doc.getElementById("cat-food"),
                "Rare", doc.getElementById("cat-rare"));
        Runnable applyFilter = () -> {
            String lower = query[0];
            int shown = 0;
            for (var card : cards) {
                boolean nameHit = lower.isEmpty() || card.name().toLowerCase().contains(lower);
                boolean catHit = categoryBoxes.get(card.category()).hasAttribute("checked");
                boolean hit = nameHit && catHit;
                card.visible().set(hit);
                if (hit) shown++;
            }
            ticker.set(shown + " / " + n + " match");
            count.set(shown);
        };
        doc.getElementById("q").addEventListener("input", e -> {
            query[0] = ((HTMLInputElement) e.getTarget()).getValue().trim().toLowerCase();
            applyFilter.run();
        });
        for (var box : categoryBoxes.values()) {
            box.addEventListener("change", e -> applyFilter.run());
        }
        applyFilter.run();
    }
}
