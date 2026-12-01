# EnderFrameLib 機能拡張プラン（Track P: 新しい機能・ホスト・配布）

> **更新日**: 2026-12-01（**P8f-8c**〔`UiReport` と監視モード `UiWatchApp`〕を完了。§0・§3.3）。2026-12-01（**P8f-8b**〔`UiBaseline` と `UiDiff.against`。あわせて `getBoundingClientRect` の変形と `getComputedStyle` の全ロングハンドを直し、文字の画素の OS 差の原因を特定した〕を完了。§0・§3.3）。2026-12-01（**P8f-8a**〔公開 API `api.testing` の `UiDiff`: 前後の版を同じ入力の台本で流し、DOM の形・計算済みスタイル・位置・画素の層ごとに最初の差を報告する。P8f-8 を新設〕を完了。§0・§3.3）。2026-12-01（**P8f-6a**〔`EnderEngine.Builder#manualTime()`: 面の時刻を `frame(nowMs)` だけで進め、入力の経路・イベントの時刻もビューの時計で読む。P8f-6 を a・b に分けた〕を完了。§0・§3.3・§4）。2026-11-30（**P7c ①**〔WPT の構文と算出値のテストの抜き出しとラチェット〕を完了し、**P7a** の Chrome との比とコールド起動を今の経路で測った〔本流の決定 Z。公開文書はこの値〕。§0・§3.7・§4）。2026-11-30（P2 段 0 の「継承群の参照の差し替えだけで済む要素」を本流の M5-10 へ移した。本流 §1.10）。2026-11-30（Java の書き心地の議論〔外からの型安全な UI DSL の提案の点検を含む〕で、「始めるのは簡単で、極めると奥が深い」API の方針を §1.8 に置き、**P5b-0**〔描画の範囲と購読の寿命。前提なし〕と **P8f**〔開発ツール〕を新設した）。2026-11-29（設計点検と方針の議論で、P6 を「Three.js 風の書き心地で 3D のゲームと空間 UI を作れる実用コア」に絞り直し、凍結を解く条件を本流の M3b・M4 の完了に改め、カスケードの文字列の経路を本流の M5-8 へ移した〔§1.7〕。同日、外からの評価の点検で、P2 段 0 の最初にカスケードの文字列の経路を置き、P3a・P3d〜P3h・P6 を凍結した〔§1.6〕）。2026-11-28（リファクタリングの計画書 [`ENGINE_REARCHITECTURE_PLAN.md`](ENGINE_REARCHITECTURE_PLAN.md) の §3.0b・§3.9 から Track P1〜P5 を移して分離した。同日 **P3 を「脱 LWJGL・純 Java のホストと OS のメディア」に作り直し**〔旧 P3 の AWT 窓ホストは撤回〕、**P6「Three.js 本家レベルの 3D と HTML の融合」**を新設した。同日、Chrome ほかのエンジンを越える方針〔§1.3・リファクタリングの計画書 §1.5〕に合わせて P1〔P1c・P1d〕と P2〔並列の再スタイル・合成スレッドでの実行。property tree の表現は本流の M3d〕を広げ、**P7「物差し: 他エンジンとの比較と WPT の拡張」**・**P8「開発体験と信頼」**を新設した。同日、計画の点検〔§1.4〕で P2 の目標・P3 と P6 の順序・P5a の前提・ライセンスを決める時期・P7 の範囲を直した。同日、計画の外にあった最適化の候補を §1.5 で段へ振り分け、**P5c-0**〔`content-visibility: auto` の前倒し〕・**P7f**〔ファズと変成テスト〕を新設した）
> **対象**: エンジン（`:core` 系）に足す機能・ホスト・配布。エンジン内部のデータ構造の刷新（本流 Phase M0〜M6）はリファクタリングの計画書が扱い、本書はその段（M3b・M4・M6）を前提として参照するだけにする。
> **ルール**: リファクタリングの計画書の §5（8 原則）をそのまま適用する（キャッシュの鍵・プロセスグローバルな可変状態の禁止・クラスの規模・旧経路の同時削除・判定は絶対の上限と外から見た正しさ・計画書は状態表）。本書に固有の追加ルールは §5。
> **この文書の書き方**: 状態表であり作業ログではない。§0 と §4 を作業のたびに上書きし、経緯はコミットの本文と [`ENGINE_REARCHITECTURE_PLAN_ARCHIVE.md`](ENGINE_REARCHITECTURE_PLAN_ARCHIVE.md)（付録 5.A に 1 行）へ書く。

---

## 0. 現在地（2026-12-01。作業のたびに上書きする）

| 項目 | 状態 |
| :--- | :--- |
| 完了 | **P1a**（書体の目録。2026-11-25）・**P4-1**（リポジトリの Core 主体化。MOD を `mod/` へ分離。2026-11-27）・**P7c ①**（構文と算出値。2026-11-30）・**P8f-6a**（時刻を注入する面 `manualTime()`。2026-12-01）・**P8f-8a**（前後の比較 `UiDiff`。2026-12-01）・**P8f-8b**（基準のファイル `UiBaseline`。2026-12-01）・**P8f-8c**（時間の上の報告 `UiReport` と監視モード。2026-12-01） |
| 進行中 | **P7a**（Chrome との比・コールド起動・AOT は 2026-11-30 に今の経路で測った。残りは他エンジン・RSS・GC の停止）。P1b は計測の道具 `:core:coldStartAb` まで |
| 次の一手 | **P7a〜P7c の残り**（本流の優先順位の ②。本流の決定 Z は 2026-11-30 に済）: P7a の残り（Firefox・JavaFX ほかの相手・RSS・GC の停止）、P7b（WPT の段と道具・Ahem・`fuzzy`）、P7c ②（`check-layout-th.js` のレイアウトの検査）。ほかに前提の要らない準備: P1d ①・P1b のゲートの判定・P3b-1・P3b-2 のスパイク・P7f・P1d ④・**P5b-0**（購読が解除されない不具合の修正。§1.8 の 1） |
| 凍結（2026-11-29） | **P3a・P3d〜P3h**（§1.6。本流の M6 が完了するまで着手しない。解く条件は §1.6 の表）。**P6** は範囲を絞り直し（§1.7）、本流の M3b と M4 の完了まで凍結する（その後は本流を壊さない前提で解いてよい） |
| 最適化の候補（2026-11-28） | §1.5 の表。どれも未計測で、採否は各段の最初のスパイクで決める（本流の側はリファクタリングの計画書 §1.7） |
| 止まっている条件 | 本流の M3b（P3a）・M3d と M4 と M5-5（P2。段 0 のスパイクは前提なし）・M3b と M3c（P5c-0）・M4（P3c〜P3e・P4-2）・M3b と M4（P6。§1.7）・M6（P3f〜P3h・P5） |
| 決めること（作者） | ①ライセンスは 2026-11-28 に決定・更新済み（`:core` 系 = `Apache-2.0`、`:mod` = `MIT`） ②旧 P3 の AWT 窓ホストを撤回した理由を §3.2 に 1 行で残す（AWT は §1.2 の定義では純 Java） ③P3a のヒンティングの扱い（今は FreeType の軽いヒンティング）をスパイクで決める（§1.4） ④P8f-1〜P8f-3（F12 の部品のタブ・ソースへ飛ぶ・状態を保った描き直し）を、P5b-0 の後に M6 を待たずに進めるか（本流 M3b との優先順位） ⑤`systemFonts(false)` の面の文字は、2026-12-01 に**書体を渡す使い方**に決めた（`UiCase#font`。`Builder#systemFonts` の説明を事実に合わせた。書体の同梱は採らない） |
| 一時的に無い機能 | なし（P3 で OS ごとに GLFW から切り替える間に開く穴は、ここに書く） |

---

## 1. 位置づけと方針

### 1.1 位置づけ（2026-11-25 確定。2026-11-28 に 3 を追加）

`:core` 系は Minecraft に依存しない汎用の HTML/CSS レイアウト・描画エンジンであり、MOD はその利用者の 1 つにすぎない（依存は MOD → Core の一方向）。目標は **JavaFX・Compose Multiplatform Desktop と並ぶ Java の汎用 UI 基盤**とする。勝ち筋の順序は次のとおり。
1. **先に強い分野を取る**（M6 まで）: 既存の GL/Vulkan の描画ループへの埋め込み（LWJGL・libGDX・jMonkeyEngine・Minecraft 等。JavaFX が苦手とする領域）と、決定的なヘッドレス描画。
2. **M6 の後に汎用ツールキットへ広げる**（群 C・Track P5）: JavaFX に対して欠けているもの（アクセシビリティ・状態バインディング・高機能部品・OS 統合）を埋める。
3. **3D と HTML の融合**（群 D・Track P6。2026-11-29 に絞り直した。§1.7）: Three.js と同じ語彙と考え方の Java の API で 3D のゲームと HTML/CSS の UI を書け、HTML の部品を 3D の中で深度つきで操作できる（ブラウザの Three.js では作りにくい領域）。Three.js の挙動・描画との完全一致は目指さない。

**分野ごとの比べる相手（2026-11-28）**: 「HTML/CSS で書く Java の UI」は JavaFX の WebView（WebKit）・JCEF・JxBrowser（Chromium を同梱）、「ゲーム・GL ループへの埋め込み UI」は imgui-java・libGDX の scene2d・Nifty GUI、汎用のツールキットは JavaFX・Swing・Compose Desktop。先に前の 2 つの分野で 1 位を取り、汎用の順位は P5・P8 と採用の実績で取る。

### 1.2 純 Java の定義と Java の版（2026-11-28 確定）

- **純 Java**: エンジンの配布物に JNI のネイティブ（`.dll`/`.so`/`.dylib`）を同梱せず、LWJGL・JNA に依存しない。OS が元から持つ共有ライブラリ（`user32`・`opengl32`・`vulkan-1`・Media Foundation・`libwayland-client`・`libEGL`・`libxkbcommon`・GStreamer・Cocoa・Metal・VideoToolbox）は呼んでよい。
- **Java の版の線引き**: MOD（Minecraft 1.21.1 = Java 21）が使うモジュールは `--release 21` を保ち、それ以外は Java 25（LTS）を使う。FFM（`java.lang.foreign`）は Java 22 で正式になったので、MOD の側では使わない。
- **値として扱う型の規約**（2026-11-28。§1.5 の 7）: `CssLength`・座標・色のように値として扱う型は final にし、同一性（`==`・`synchronized`・`identityHashCode`）に依らない形に保つ（値クラスが正式になったときに、単体アプリの側でそのまま移せる）。Vector API は incubator の間は使わない。

| 区分 | モジュール・機能 | Java | OS を呼ぶ手段 |
| :--- | :--- | :---: | :--- |
| MOD が使う | `:core`（ソフトウェア描画・書体・動画の分離器と同期・MP3/Opus/GIF）・`:core-gl` の `GlDevice`（GL の関数を口 `GlApi` 越しに呼ぶ）・OS のデコーダの呼び方（口 `NativeCall` 越し） | 21 | なし（OS を呼ぶのは口の向こう） |
| MOD の中だけ（`:mod`） | `GlApi` の LWJGL 版・`NativeCall` の JNA 版 | 21 | Minecraft が同梱する LWJGL・JNA（ネイティブを足さない） |
| 単体アプリだけ | 窓のホスト（Win32・Wayland・X11・Cocoa）・`GlApi`/`NativeCall` の FFM 版・`:core-vulkan`・`:core-metal` | 25 | FFM |

- **性能の考え方**: 脱 LWJGL は速さのためではない（窓の自由度・動く OS・ネイティブの同梱 0・書体の解析の安全性のため）。見込みは次のとおりで、判定は段ごとの絶対の上限と交互 A/B で行い、旧実装（FreeType・GLFW・`lunex_video.dll`）との比は記録だけにする（リファクタリングの計画書 §5 のルール 6）。
  - GL・Vulkan の呼び出し: FFM は JNI と同等。RHI がパスとバッチの単位で呼ぶので 1 フレームに数百回で、フレームの時間では見分けられない。
  - 書体: 温まった後は FreeType と同等、起動直後はやや遅い見込み。字形はアトラスに残るので毎フレームの費用ではない。単体アプリは AOT キャッシュ（JEP 483/515）で緩和する。
  - 動画: 重い復号は OS のデコーダ（ハードウェア）に任せる。純 Java の H.264・VP9 の復号器は作らない。
  - 窓: 自前の窓の手続きで移動・リサイズ中も描ける（GLFW では OS がメッセージループを握って止まる）。

### 1.3 Chrome ほかのエンジンを越える段の順序（2026-11-28）

範囲と決定はリファクタリングの計画書 §1.5（決定 M〜Q）。速さ・メモリ・起動・フレームの安定と、UI に要る仕様の範囲の正しさで上回る。JS・Web 全体の互換は目標にしない。他エンジンとの比は §4 に記録するだけで、各段の合否はその段の絶対の上限で決める。

| 順 | 中身 | トラック | 前提 |
| :---: | :--- | :--- | :--- |
| 1 | 物差し: 新経路で他エンジンと測り直す・RSS と p99 と GC の停止を測る・WPT の段を決める | P7 | なし（今すぐ。本番の比の値は M3b-4.24b の後） |
| 2 | 出力を詰める（詰めた描画命令・表示項目の列の削除） | 本流 M3b-4.8〜4.30 | 進行中 |
| 3 | property tree と合成の口・論理と描画のスレッドの境界 | 本流 M3d・M4 | M3b 完了 |
| 4 | 並列の再スタイルとレイアウト・合成スレッドでの実行 | P2 | 本流 M3d・M4 |
| 3 | メモリ（DOM・断片・行の詰めた表現・JVM の既定・書体の二重持ち） | 本流 M5-4・P1d | M5-4 の ①② と P1d は今から、M5-4 の ③④ は M3b の後 |
| 3 | 起動と開く時間（AOT・Native Image・文書のビルド時コンパイル・シェーダの事前コンパイル） | P1b・P1c | P1c-1 は M3b、P1c-2 は M4 の後 |
| 4 | UI の仕様（multicol・複雑な文字体系・編集と IME・アクセシビリティ・WPT の段 1 と段 2） | 本流 M3c・P5a・P5c・P5e・P7b・P7c | M3b 完了 |
| 5 | 比較の公開と開発体験 | P5f・P8・本流 M6 | M6 |

### 1.4 計画の点検（2026-11-28）

本書の決定を、位置づけ（§1.1）・本流の内訳（リファクタリングの計画書 §4.1）・実コードに照らして点検した（本流の側は同書 §1.6）。Java の版の線引き・口の実装 2 つ・復号を OS に任せること・他エンジンの比は記録だけ・P7 の分母は保つ。直したのは次の 6 点。

| # | 見つけたこと | 直し |
| :---: | :--- | :--- |
| 1 | **P2 の `fontsize` 4 スレッド `≤ 5.0 ms` は内訳から導けない**（1 スレッドは描画の前だけで 36.5 ms。完全に効いても約 9.1 ms）。本文の「ワーカー 1〜2 本を主に見る」とも向きが逆 | P2 に段 0（要素あたりの再スタイルの費用を測って構造で下げるスパイク）を足し、絶対値はそこで置き直す。それまでは同じ実行の 1 スレッドとの比で判定（本流 §1.6 決定 R）。Chrome 比の目安も置き直した（§4） |
| 2 | **P3 の範囲が位置づけと合わない**: 「先に埋め込みで勝つ」のに効くのは `GlApi` 化（ホストの LWJGL と衝突しない）と P3a だけで、窓 4 系統と Metal は汎用ツールキット向け | P3d（Win32）を関門にして費用と効果を記録し、P3f〜P3h は P5 と同じ M6 の後にする。それまで Linux・macOS の窓は GLFW のまま（OS ごとの切り替えと削除は同じ段。ルール 4 はそのまま） |
| 3 | **P3a にヒンティングの扱いが無い**: 今は `FT_LOAD_TARGET_LIGHT`（`LoadedFace`）で描いており、低 DPI の小さい字が変わる | P3a のスパイクで「ヒンティングなし」と「縦だけの軽い合わせ」を低 DPI の 12〜14 px で人が見比べて決める |
| 4 | **P5a の前提が漏れている**: OS のアクセシビリティ（UI Automation・NSAccessibility・AT-SPI）は OS の窓に結ぶ | P5a の OS へ出す部分の前提に P3d〜P3g を足す（不変の木を作る部分は M6 だけ） |
| 5 | **P6 は差別化の段が最後にある／全機能 × 全バックエンドは費用が機能の数 × 4** | `<ui-panel-3d>` を P6b の直後（P6b2）へ前倒しする。ルール 5 は中核の集合に限る（§5） |
| 6 | **P7 に JS なしで判定できる大きな母集団が抜けている**: `check-layout-th.js` 系（`data-expected-*`）は属性と幾何を比べるだけ | P7c に足す。P7 は本流の正しさの物差しそのものなので、Track P の中で最優先とする |

### 1.5 計画の外にあった最適化の候補（2026-11-28）

他のエンジンと他の分野の技術から、どの段にも無かった候補を集めて段へ振り分けた（本流の内部構造に関わるものはリファクタリングの計画書 §1.7・決定 X）。**どれも未計測**で、採否は各段の最初のスパイクで決める。効果が出ない候補は段から消し、ARCHIVE の付録 5.A に 1 行残す。

| # | 候補 | 段 | 注意 |
| :---: | :--- | :---: | :--- |
| 1 | **一致した規則の組でスタイルを引く記憶**（Blink の matched properties cache）: 鍵は `(一致した宣言の組 ==, 親の継承群 ==)`、値は `Style`。同じ class の行が並ぶ文書は解決 1 回と参照の差し替えになる。群を値で同一化（hash-consing）して、いとこ同士でも `==` を当てる | P2 段 0 | 記憶を足すので、本流 §2.3 の表に未実装の行として先に載せた。`fontsize` の再スタイル 26.3 ms で判定 |
| 2 | **セレクタと `calc()` のコンパイル**: 熱いセレクタを `MethodHandle` の組み合わせに直す（WebKit の CSS JIT の考え方。Java 21 で動く） | P2 段 0 | 効果は不確か。1 の後に残った費用を測ってから |
| 3 | **`content-visibility: auto` の前倒し**: 画面外のチャンクのレイアウトを省く（チャンクのカリングは M3b で既にある） | **P5c-0**（新設。前提 M3b・M3c） | 8,000 行を開く時間で判定 |
| 4 | **疎な帯のラスタライズ**（Vello の sparse strips）: 縁の画素だけを覆い率で持ち、内側は塗りつぶす。書体とパスで 1 つのラスタライザにする | P3a | Vector API は使わない（incubator のままで MOD の Java 21 に載らない）。素直な `int[]` のループにして JIT の自動ベクトル化に任せる |
| 5 | **文字の品質**: 線形の色空間での合成とガンマを合わせた文字の塗り | P3a（文字のゴールデンの取り直しを 1 回にまとめる） | 速さでなく見た目。人が見比べて決める |
| 6 | **画像を表示の大きさで復号する**: 元の大きさで持たず、縮めながら復号する | P1d ④ | RSS で判定 |
| 7 | **値クラス（Valhalla）への備え**: 値として扱う型（`CssLength`・座標・色）を final で同一性に依らない形に保つ（`==`・`synchronized`・`identityHashCode` を使わない） | §1.2（規約） | 今は費用なし。値クラスが正式になったら単体アプリ側で測る |
| 8 | **カバレッジ誘導のファズ**（Jazzer）: パーサと P3a の書体の解析にかける | **P7f**（新設） | テストだけの依存で、配布物に入れない（ネイティブを持つので §1.2 の対象外であることを明記する） |
| 9 | **変成テスト**: 全体を平行移動しても画素が同じ・DPR を 2 倍にして縮めると一致、のような正解の画像が要らない検査 | **P7f** | `FrameOracle` を補う。旧経路・他エンジンは使わない |

### 1.6 外からの評価を突き合わせた点検（2026-11-29）

2 つの独立した評価（Claude・Gemini）を突き合わせた（本流の側は同書 §1.8）。位置づけ（§1.1）と「先に埋め込みで勝つ」順序は保つ。直したのは次の 3 点。

| # | 見つけたこと | 直し |
| :---: | :--- | :--- |
| 1 | **P2 段 0 に、カスケードの文字列の経路を直す仕事が無い**: `StyleResolver` は一致した宣言を `StyleTable`（`Map<String, String>`）に書き、ショートハンドの展開を文字列で通してから `Style` を作る。段 0 の候補は記憶（§1.5 の 1）とコンパイル（2）だけだった | 段 0 の最初に文字列の経路を測り、型付きの宣言でやめる。記憶の候補はその後の費用で採否を決める（本流 §1.8 決定 AA） |
| 2 | **範囲が本流の残りに対して広い**: 純 Java の書体（P3a）・窓 4 系統と Metal（P3d〜P3h）・Three.js 水準の 3D（P6）は、それぞれが別のエンジン 1 つ分の仕事で、「埋め込みで 1 位」には要らない | **P3a・P3d〜P3h・P6 を凍結する**（本流の M6 の完了まで着手しない）。解く条件: P3a・P3d〜P3h は、FreeType・GLFW では解けない具体の事例（ホストとの衝突・配布の障害）を 1 つ本書に書いてから。P6 は、埋め込みの利用者から 3D の要望が出てから（`<ui-panel-3d>` の口から始める。**P6 の範囲と条件は 2026-11-29 に §1.7 で改めた**）。P3 で進めるのは P3b・P3c と、P3e のうち `GlDevice` を口 `GlApi` 越しに呼ぶ形にする部分（LWJGL 版の実装だけ。ホストの LWJGL と衝突しない。§1.4 の 2）だけ |
| 3 | **物差しが今の経路を測っていない**: 公開文書の Chrome との比は旧経路の値で、ゲートは簡易書体・1 スレッド・CPU の描画器だけ | P7a の前に公開文書へ注記（本流 §1.8 決定 Z）。P7a は本流の M3b-4.24b の後すぐに、GL の実フレーム・実書体・RSS で測る（順序は §1.3 の 1 のまま） |

### 1.7 設計点検と方針の議論（2026-11-29）

本流の点検（リファクタリングの計画書 §1.9。決定 AB〜AG）と合わせて本書の範囲を直した。本流の優先順位（① M3b の完了 → ② 本流の決定 Z と P7a〜P7c → ③ M4 の完了）を Track P でも先に置き、P3a・P3d〜P3h の凍結は保つ。

| # | 見つけたこと | 直し |
| :---: | :--- | :--- |
| 1 | **P6 の目的が「Three.js 本家の完全再現」へ膨らんでいた**: 公式 example 50〜100 本との画素比較・ノードの中間表現から 4 系統のシェーダの生成・ソフトウェアの参照レンダラとの全機能の一致・Draco と KTX2 の純 Java の復号・Physical の拡張・広い後処理は、それぞれが 3D エンジン 1 つ分の仕事で、HTML と融合した 3D の使い道に要らない | P6 を「**Three.js 風の書き心地で 3D のゲームと空間 UI を作れる実用コア**」に再定義した（§3.4）。物差しは本物の Minecraft（MOD）の中で動くミニ Minecraft と HTML/CSS の UI。上の 6 つは範囲の外 |
| 2 | **P6 の正しさの物差しが他エンジンの画素だった** | 構造と数学の不変条件（BVH のレイキャスト = 総当たり・行列・視錐台のカリング・半透明の並べ方の単体テスト・`<ui-panel-3d>` の入力のテスト）と、目標の場面のフレームの予算・定常の確保 0 B で判定する（§5 のルール 5・7 を直した） |
| 3 | **P6 の解く条件（M6 の後・外の要望待ち）が、本流のどの段を待つのかと結んでいない** | P6 が要るのは本流の M3b（`DisplayScene`・`SceneHitTest`・`SceneDamage` の形が定まる）と M4（`EngineView`・`InputController`・論理と描画のスレッドの境界）なので、**この 2 つの完了の後に、本流を壊さない前提で解いてよい**とした。それまでは凍結 |
| 4 | **カスケードの文字列の経路（P2 段 0 の最初）が、P2 の前提（M3d・M4）の後まで待つ形に見えた** | 本流の独立した段 M5-8 へ移した（本流の決定 AF）。P2 段 0 は、その後に残った費用で記憶とコンパイルの採否を決める |

### 1.8 Java の書き心地の方針（2026-11-30）

JS を持たないので、画面の振る舞いは Java で書く。外から受けた「型安全な Java の UI DSL」の提案（柱 1 要素ごとのスコープ付きビルダー・柱 2 依存を引数で強制する `State`・柱 3 型付き CSS への一本化・柱 4 HTML からの ViewBinding の生成）を、`core/demo` と `api.ui`（`UI`・`State`・`StyleClass`）に突き合わせて決めた。目標は **「始めるのは簡単で、極めると奥が深い」API**（P5b・P8f）。

| # | 見つけたこと | 直し |
| :---: | :--- | :--- |
| 1 | **購読が解除されない**（提案にも無い）: `State.onChange` の購読は、要素が DOM から外れても残る。`NoHtmlSiteApp` の `watch(activeTab, …)` はタブを切り替えるたびにページを作り直し、`statusFilter.map(…)` と `each(filteredTasks, …)` の購読が積もる（N 回切り替えると、1 打鍵で画面に無い一覧を N 個作り直す）。提案の `match`・`each` も同じ形 | **P5b-0**（前提なし）。描画の範囲が購読を持ち、作り直しでまとめて外す。範囲は mount の引数で渡し、「今の範囲」をグローバル・`ThreadLocal` に持たない（本流 §5） |
| 2 | **柱 2（`State`）**: 2 引数の `combine` は既にある。`Boolean.TRUE.equals` と文字列のタブの `switch` が雑音 | 採る: 3 引数の `combine`・`toggle`・null にならない真偽の読み出し、demo のタブとフィルタを `enum` に。依存の自動追跡（signals）は採らない（今計算中の購読者をグローバルに持つ必要がある）。まとめての更新はビューに持たせる |
| 3 | **柱 3（型付き CSS）**: `NAV_BTN, NAV_BTN.is(ACTIVE, s)` の二度書き | 採る: クラスと状態を一緒に付ける `StyleClass.with(modifier, state)`。見送る: `StyleClass<M extends Enum<M>>`（得るものに対して型の雑音が大きい）・文字列のインラインスタイルの全廃（計算した値の逃げ道として `Raw` と文字列を残し、型付きを主にする） |
| 4 | **柱 1（スコープ付きビルダー）**: タグ × ビルダーで API の面が増える・部品が値（`VNode`）でなく `Consumer` になり組み合わせにくい・「VNode の確保の削減」は未計測で動機にならない | 見送る。`Object...` を型付きの `Prop<E>` 系に締める中間案は P5b で採否を決める。「既存の `UI` と並行して実装」は本流 §5 のルール 7 に反するので、替えるなら同じ段で `UI` を置き換えて消す |
| 5 | **柱 4（ViewBinding の生成）**: 価値はあるが、Gradle のタスクと生成物の保守が要る | 後回し（P8f-7。任意）。先に `byId` に要素の種別の照合を足し、「demo の HTML を読み込んで配線するだけ」のテストで id の食い違いを捕まえる |

**原則**（P5b・P8f の判断の基準）:
1. **道具は最初から最後まで同じ**: 初心者向けと上級者向けで別の API を作らない。上級者は同じ部品を深く組み合わせる。
2. **奥行きは組み合わせから出す**: 新しい機能は、まず下の 4 つの基本の部品で書けないかを問う。設定の項目を増やさない。
3. **標準の部品は公開 API だけで作る**: `api.ui` に内部だけの近道を置かない（標準の表・木・ツールチップと同じものを利用者も作れる）。
4. **どの段にも下へ降りる道**: 型付き CSS → `Raw`、部品 → `ref`（生の `Element`）、全体 → `EngineView`。
5. **名前を HTML/CSS に揃える**: 奥行きの大半は CSS が既に持つ（grid・アニメーション・コンテナクエリー）。Web の知識がそのまま上達の道になる。
6. **魔法を置かない・最初の一歩に儀式を置かない**: 依存は明示する。アノテーション処理・コード生成・設定ファイルが無くても動く。
7. **教えるエラー**: 何が起きたか・どう直すか・どの行か（例: 「`#count` が見つからない。似た id: `counter`（catalog.html:12）」）。

**4 つの基本の部品**（ほかの機能は全てこの組み合わせで書く）:

| 部品 | 中身 | 極めると |
| :--- | :--- | :--- |
| `State` / `ReadState` | 値と購読 | 自作の源（ゲームの値・ネットワーク）・lens・record の状態・sealed の操作と網羅的な `switch` による遷移 |
| 範囲（scope） | 購読と寿命の持ち主 | 片付け・context（`provide`/`inject`）・非同期・まとめての更新・DevTools の部品の木 |
| `Prop` | 要素への 1 つの働きかけ | 振る舞いの部品化（ドラッグ・フォーカス・ツールチップ）。標準の `onClick` と同じ資格 |
| `VNode` | 部品の値 | 高階の部品・`@Preview`・テスト |

**段**: 0 = HTML ＋ Java 数行（`State` とイベントだけ）／1 = Java だけ・文字列のクラス名でよい／2 = 部品・型付きスタイル・派生した状態／3 = 範囲の機能（キーつきの `each` と行ごとの `State`・`onCleanup`・`Clock` に結んだタイマー・`provide`/`inject`・`async`・まとめての更新）／4 = 自作の `Prop`・`ReadState`・独自タグの部品（`<scene-3d>` と同じ道）。

---

## 2. 優先順位表（Track P の唯一の表）

| 群 | トラック | タイトル | 前提条件 | 完了時の定量的な成果 | 状態 |
| :--- | :--- | :--- | :---: | :--- | :--- |
| **A. 性能** | **P1** | コールド起動・開く時間・プロセスのメモリ（P1a〜P1d） | P1a・P1b・P1d: なし／P1c-1: M3b 完了／P1c-2: M4 完了 | P1a: 書体の読み込み `243 → 24 ms`。P1b: コールド起動 `≤ 200 ms`。P1c: `showcase` を開く `≤ 2.6 ms`（ウォーム・GL・実書体）・2 回目以降の起動でシェーダのコンパイル `0`。P1d: 書体と画像を足した文書のヒープ・RSS の行を §4 に置き、書体の分を半分以下 | P1a 完了・P1b 計測の道具まで・P1c・P1d 未着手 |
| **A. 性能** | **P2** | 並列の再スタイルとレイアウト・合成スレッドでの実行 | 本流の M3d・M4・M5-5 完了（段 0 のスパイクは前提なし） | `voidwave.html open`（GL・1 スレッド・描画込み）を基準の仕事との比 `≤ 1.9`（約 10.5 ms。本流 M3b-5a の 17.2 ms から M5-8 と 4 スレッドの完全な効きを引いた下限。以前の `9.15 → ≤ 5.5 ms` は旧経路の描画を含まない値で取り下げ）・`varied-list-2000 fontsize` はワーカー 2 本で同じ実行の 1 スレッドの `≤ 0.6x`（絶対値は段 0 のスパイクで置き直す。§1.4 の 1）・スクロールと transform・opacity のアニメーションのフレームがレイアウトの最中も p99 `≤ 6.94 ms` | 未着手 |
| **B. ホストと配布** | **P3** | 脱 LWJGL・純 Java のホストと OS のメディア（P3a〜P3h） | P3a: M3b 完了／P3b: なし（画面への組み込みは M3b の後）／P3c〜P3e: M4 完了／P3f〜P3h: M6 完了と P3d の関門（§1.4 の 2） | エンジンのモジュールで `org.lwjgl`・`com.sun.jna` が `0`・同梱のネイティブ `0`・MOD が使うモジュールは Java 21 のまま・Win32 / Wayland / X11 / Cocoa の窓を 144Hz・MP4 / WebM / MP3 / GIF を Windows・macOS・Linux で再生 | 未着手（2026-11-28 に作り直し。旧 P3 の AWT 窓ホストは撤回）。**P3a・P3d〜P3h は凍結**（2026-11-29。§1.6） |
| **B. ホストと配布** | **P4** | リポジトリの Core 主体化・分割・独立名への改名 | P4-1: M2c の完了の後（旧経路の削除で `:core` の API が落ち着いてから）／P4-2: M4 完了・API 確定（M6 と同時） | P4-1: `:core` 系だけのビルドで NeoForge の設定処理 0。P4-2: エンジンのリポジトリ単体で全ゲート緑・Maven Central 公開 | **P4-1 完了**（2026-11-27）・P4-2 未着手（前提 M4） |
| **C. 汎用ツールキット化** | **P5** | JavaFX と並ぶ汎用 UI 基盤へ（P5a〜P5f） | P5b-0・P5f の測定基盤: なし／P5c-0: M3b・M3c 完了／他: M6 完了（P5d と、P5a の OS へ出す部分は P3d〜P3g も） | 業務アプリ相当の見本がスクリーンリーダーで操作可能・JavaFX / Compose との交互 A/B の比較表を公開・書き心地のベンチ 4 課題（§3.3 P5b） | 未着手（P5b-0 は 2026-11-30 新設） |
| **C. 汎用ツールキット化** | **P8** | 開発体験と信頼（P8a〜P8f） | P8a: M4 完了／P8f: P5b-0 完了（M6 を待つかは §0 の決めること ④）／他: M6 完了 | ホットリロード・文書のサイトと移行ガイド・互換性の方針・見本アプリ 3 本を文書の手順だけで作れる・F12 で部品の木と状態を見て書き換えられる | 未着手（2026-11-28 新設。P8f は 2026-11-30 新設） |
| **D. 空間 UI（3D）** | **P6** | Three.js 風の書き心地で 3D のゲームと空間 UI を作れる実用コア（P6a〜P6e） | 本流の M3b・M4 完了（それまで凍結。§1.7） | 本物の Minecraft（MOD）の中で、ミニ Minecraft 相当の 3D のボクセルの世界と HTML/CSS の UI（HUD・インベントリ・メニュー）が外側のフレームレートを落とさずに動く・3D の定常フレームの確保 0 B・`<ui-panel-3d>` で 3D の中の HTML を文字入力と IME まで操作できる | **凍結**（2026-11-29。M3b・M4 の完了で解く。§1.7。2026-11-28 新設） |
| **E. 物差し** | **P7** | 他エンジンとの比較と WPT の拡張・ファズと変成テスト（P7a〜P7f） | なし（P7a の本番の値は M3b-4.24b の後）。**Track P の中で最優先**（§1.4 の 6） | 他エンジンとの比の行列が 3 回の中央値で ±15% 以内に再現・WPT の段 1 の合格率 `≥ 90%`（Chrome と Firefox がどちらも合格するテストのうち）・段 2 `≥ 70%`・合格の一覧を Linux の CI でも判定 | 進行中（2026-11-30: P7c ① 済・P7a は Chrome とコールド起動まで） |

---

## 3. 各トラックの詳細

### 3.1 群 A. 性能

#### Track P1・P2

- **Track P1: コールド起動の短縮**（前提なし）
  - **P1a 書体の目録〔完了 2026-11-25〕**: 起動ごとの全フォルダの走査を、ディスクの書体の目録（`FontCatalog`。走査は `core/text/font/FontScanner`）に置き換えた。書体の読み込み `243 → 24 ms`、実書体での起動 `786 → 718 ms`（交互 A/B・中央値）。検証は `FontCatalogTest`。
  - **P1b JVM の冷えた起動**（計測の道具 `:core:coldStartAb` まで完了）: JDK 25 + AOT キャッシュ（JEP 483）で `540 → 228 ms`（`0.42x`）。旧 `ColdStartMain` は書体なし（`FALLBACK`）で測っていた。ゲートはコールド起動 `≤ 200 ms` で、M2c-3 の後に判定する。
  - **P1c 開く時間と起動の先回り**（2026-11-28 新設）:
    1. **P1c-1 文書のビルド時コンパイル**（前提: M3b 完了）: 同梱の HTML/CSS を、解析済みの DOM・セレクタの索引・シートの二進形式にする。実行時のパーサも同じ形式を出す（経路は 1 本。記憶ではなく入力の形式なので、本流 §2.3 の表には足さない）。正しさは形式の往復（書き出し → 読み込み）で DOM と画素が一致すること。
    2. **P1c-2 GraalVM Native Image の単体アプリ版**（前提: M4 完了）: 先にスパイクで起動・RSS・ピーク性能を JIT 版と交互 A/B で比べ、配るかと目標の値を決める。MOD は対象外。
    3. **P1c-3 シェーダの事前コンパイル**（前提なし）: GL の program binary・Vulkan の pipeline cache を保存し、2 回目以降の起動で最初のフレームのコンパイル待ちを無くす（書体の目録〔P1a〕と同じ扱いのディスクの資源で、エンジンの記憶ではない）。
    - ゲート: `showcase` を開く `≤ 2.6 ms`（ウォーム JVM・GL・実書体。Chrome 5.30 ms の約 0.5x）・2 回目以降の起動でシェーダのコンパイル `0`。
  - **P1d プロセスのメモリ**（2026-11-28 新設。前提なし）:
    1. Web フォントの二重持ちを解く: `FontSources` が読んだ `byte[]`（`record.data()`・HTTP の取得結果の表）を残したまま、FreeType 用に `memAlloc` で写しを作っている（`LoadedFace#openRecord`）。片方にし、ローカルのファイルはパスで開く。
    2. 単体アプリの JVM の既定（JDK 25 の Compact Object Headers〔`-XX:+UseCompactObjectHeaders`〕・GC とヒープの大きさ）を、`heapBreakdown` と RSS の交互 A/B で決める。MOD は Minecraft の JVM なので対象外。
    3. 書体の表は P3a の純 Java の解析で `FileChannel.map` の slice から読み、ヒープへ写さない（P3a に含める）。
    4. 画像を表示の大きさで復号する（候補。§1.5 の 6）: 元の大きさの画素を持たず、使う大きさ（DPR 込み）へ縮めながら復号する。大きさが変わったら復号し直す。
    - ゲート: 書体と画像を足した文書のヒープ・RSS の行を §4 に置き、①で書体の分を半分以下。
- **Track P2: 並列の再スタイルとレイアウト・合成スレッドでの実行**（前提: 本流の M3d・M4 完了）: 不変の断片木と scene の上で、次を行う。property tree の表現は本流の M3d、論理と描画のスレッドの境界は本流の M4 で作り、P2 はその上で並列に動かす。
  0. **段 0 再スタイルの費用のスパイク**（2026-11-28。§1.4 の 1）: `varied-list-2000 fontsize` の再スタイル（1 スレッド 26.3 ms）を要素あたりの内訳に分けて測り、並列にする前に構造で下げられる分（解き直しの要らない群）を決める（継承群の参照の差し替えだけで済む要素は、継承する色の変更が Chrome の 13x と分かったので本流の M5-10 へ移した。2026-11-30。本流 §1.10 決定 AH）。ここで 1 スレッドと 4 スレッドの絶対の目標を根拠つきで置く。**カスケードの文字列の経路は本流の M5-8 へ移した**（2026-11-29。§1.7 の 4・本流の決定 AF。以前は本段の最初）: 段 0 は、M5-8 の後に残った費用で下の記憶の候補の採否を決める。候補（§1.5 の 1・2）: 一致した規則の組でスタイルを引く記憶と群の同一化（本流 §2.3 の表の L2 の行。採るなら行を確定し、採らないなら消す）・熱いセレクタと `calc()` のコンパイル。前提に本流の M5-5（`TextShaper` の記憶を規則に入れる。`ThreadLocal` の記憶は並列で競合の元になる）を足す（2026-11-29 完了: 旧 `TextShaper` は新経路から呼ばれない残骸で削除し、新経路の記憶は書体が持つ `TextMemo`〔スレッドで共有し、static・`ThreadLocal` を持たない〕にした。本流 §2.3 の L1）。
  1. 並列の再スタイル: 部分木ごとに仕事を奪い合って解き、不変の `Style` 群を `==` で共有する（Firefox の Stylo の形）。
  2. 並列のレイアウト: 独立した整形文脈（BFC・flex・grid の項目）を `LayoutTaskPool` で並べて解く。
  3. 合成スレッド: スクロールと transform・opacity のアニメーションは、M3d の property tree の値だけを替えて、レイアウトを待たずに保持層を合成して描く。
  4. MOD では、レイアウトを Minecraft の描画スレッドの外で解き、描画スレッドは合成だけを行う（UI がゲームのフレームを止めない）。
  - ゲート: 実文書の初回構築（`voidwave.html open` 等）は基準の仕事との比 `≤ 1.9`（GL・描画込み。本流 M3b-5a。以前の `9.15 → ≤ 5.5 ms` は取り下げ）。全要素の再スタイル（`varied-list-2000 fontsize`）はワーカー 2 本で同じ実行の 1 スレッドの `≤ 0.6x`、絶対値は段 0 で置き直す（以前の 4 スレッド・実書体 `10.76 → ≤ 5.0 ms` は取り下げた: 1 スレッドは再スタイル 26.3 ms＋レイアウト 10.2 ms で、4 スレッドが完全に効いても約 9.1 ms。本流の計画書 §1.4 決定 K・§1.6 決定 R）。スクロールと transform・opacity のアニメーションのフレームは、レイアウトの最中も p99 `≤ 6.94 ms`。ゲームのようにコアを分け合うホストを考え、ワーカー 1〜2 本の値を主に見る。

### 3.2 群 B. ホストと配布

#### Track P3: 脱 LWJGL・純 Java のホストと OS のメディア（2026-11-28 に作り直し）

**現状（2026-11-28 の実コード）**:
- `:core` は `org.lwjgl:lwjgl`・`lwjgl-freetype` を `api` 依存で持つが、使うのは FreeType の 7 ファイル（`LoadedFace` 948 行ほか。輪郭・SDF・COLR v0/v1・可変書体・SFNT の表・合成太字）だけ。
- `:core-gl` の `GlContext` は窓なしの描画でも見えない GLFW の窓で GL のコンテキストを作る。呼ぶ関数は GL が約 90（`GlDevice`）、Vulkan が約 98（SPIR-V は事前にコンパイルした資源）、GLFW が約 30（`:core-glfw` の `StandaloneViewer` 266 行）。
- `WindowHost` SPI は `show(html, w, h)`（閉じるまで戻らない）だけで、窓を扱う口が無い。`Keys.nameProvider` は GLFW が書く `static volatile`（ルール 4 の残り）。
- 動画は `lunex_video.dll`（Windows x64 専用）を JNA（`NativeVideoApi`）で呼ぶ。GIF は純 Java（`GifAnimation`）。
- MOD の 11 ファイルが直接使う `org.lwjgl`（Minecraft の GL・入力）は P3 の対象外（MOD の GL は Minecraft が持つ）。

**段**:

| 段 | 内容 | Java | 前提 | 状態 |
| :--- | :--- | :---: | :--- | :--- |
| **P3a** | **純 Java の書体エンジン**: FreeType を置き換える。sfnt の表（cmap・glyf/loca・CFF/CFF2・fvar/gvar/avar/HVAR・COLR/CPAL・CBDT/sbix・name・OS/2・hhea/hmtx）を要るときだけ読み、面積を累積する AA のラスタライザ・SDF の生成・合成太字と斜体を持つ。既存の `KerningTable` を使う（GSUB は未対応。未接続のまま残っていた自前の `GsubTable` は 2026-11-30 に消した。P5e で本流へ接続する形で作り直す。元の実装は a85dafd6）。同じ段で FreeType の経路を削除し、`:core` から `lwjgl`・`lwjgl-freetype` を外す。ゲート: WPT `≥ 170/260`・文字のゴールデンは人が違いを確かめて取り直す・不正な書体のファズで例外と過大な確保が外へ出ない・初回表示の文字の準備時間の絶対の上限（スパイクで決める）・ヒンティングの扱い（今は FreeType の軽いヒンティング。なしか縦だけの軽い合わせかを、低 DPI の 12〜14 px で人が見比べてスパイクで決める）。候補（§1.5 の 4・5）: ラスタライザを疎な帯の形にして書体とパスで共有する・線形の色空間での合成とガンマを合わせた文字の塗り（ゴールデンの取り直しは 1 回にまとめる） | 21 | M3b 完了（取り直しを M3b の画素の検証と重ねない） | 未着手 |
| **P3b** | **動画と音声（ブラウザ型）**: 対象は MP4（H.264/AAC）・WebM（VP8/VP9・Opus）・MP3・GIF。コンテナの分離・音と映像の同期（ビューの `Clock`）・バッファ・シーク・HTTP の範囲取得は Java で 1 つだけ書き、圧縮されたフレームの復号だけを OS のデコーダに借りる（Chrome・Firefox と同じ形。OS ごとに振る舞いが変わらない）。MP3・Opus・GIF は純 Java。音の出力は MOD が Minecraft の音（位置つきにできる）、単体アプリが `javax.sound.sampled`。段と OS の表は下の「P3b の段と OS のデコーダ」 | 21（FFM の口だけ 25） | なし（画面への組み込みは M3b の後） | 未着手 |
| **P3c** | **ホストの口と static の除去**: `WindowHost.show` を、`WindowSystem` → `PlatformWindow`（複数）→ `PresentTarget`（ソフトウェアの転送か GPU の swapchain）と、M4 の `InputController` へ入力を渡す口に置き換える。キー名の問い合わせを窓ごとにし、`Keys.nameProvider` の `static volatile` を消す。偽の `WindowSystem` を `Clock.Manual` と組み、ドラッグ領域・ポップアップ・DPI の変化をヘッドレスで確かめる | 21 | M4 完了 | 未着手 |
| **P3d** | **Win32 のホスト（FFM）**: 窓の手続きを upcall で受け、`WM_SIZE`・`WM_PAINT` の中で描く。`WM_NCHITTEST` を scene の当たり判定と CSS の `app-region: drag / no-drag` で答える（HTML のタイトルバー・リサイズの縁）。枠なし・DWM の透過と背景・Per-Monitor DPI v2・IMM32 の IME（候補窓をキャレットへ）・CSS の `cursor`・クリップボード（テキスト・HTML・画像）・`<select>`/メニュー/ツールチップを OS の窓として出すポップアップ・複数窓。表示はまずソフトウェア描画（`StretchDIBits`/`UpdateLayeredWindow`。描き直す範囲だけ送る）。同じ段で Windows の GLFW の経路を外す。**関門**: 終わりに、かかった規模・残った穴・得た窓の自由度を §0 に記録し、P3f〜P3h へ進むかを決める（§1.4 の 2） | 25 | P3c | 未着手 |
| **P3e** | **GPU の FFM 化**: GL は WGL / EGL で直接コンテキストを作る（見えない窓を使わない。窓なしは EGL の pbuffer か surfaceless）。Vulkan はローダを FFM で呼び、`VK_KHR_win32_surface`/`wayland_surface`/`xlib_surface` で窓に出す。呼び出しの部品は `scripts/GenGlBindings.java` が Khronos の XML から使う関数だけを生成する（手で直さない）。`GlDevice` は口 `GlApi` 越しに呼ぶ形にし（Java 21）、実装は FFM 版と LWJGL 版（`:mod` に置く）の 2 つだけ。`:core-gl`・`:core-vulkan` から LWJGL を外す | 21（`GlDevice`）/ 25 | P3d | 未着手 |
| **P3f** | **Linux のホスト（Wayland → X11）**: **P3f-1 Wayland**: `libwayland-client` を FFM で呼び、プロトコルは XML から生成する。枠は自分で描き（GNOME はサーバー側の枠を出さない）、移動とリサイズは `xdg_toplevel.move/resize`、ポップアップは `xdg_popup` + `xdg_positioner`（親からの相対）、`fractional-scale-v1` + `viewporter`・`text-input-v3`（IME）・`cursor-shape-v1`・`wl_data_device`・`frame` のコールバックで描く拍を合わせる。キーは `libxkbcommon`、連打は `Clock`。表示は `wl_shm`・EGL・Vulkan。コンポジタごとに使えるプロトコルを起動時に調べる。CI は Weston のヘッドレス。同じ段で Linux の GLFW の経路を外す。**P3f-2 X11**（Xfce・MATE・古い LTS。XIM・`_NET_WM_MOVERESIZE`）。P3f-2 まで、X11 だけの環境では窓を開かない（PNG の出力と埋め込みは使える） | 25 | P3e・M6 完了・P3d の関門 | 未着手 |
| **P3g** | **macOS のホスト（Cocoa）**: Objective-C の実行時（`objc_msgSend` ほか）を FFM で呼ぶ。呼び出しの部品は「使うメソッドと型の一覧」から生成し（型の誤りは例外でなく JVM ごと落ちるので手書きしない）、全ての呼び出しを macOS の CI で一度は通す。`NSWindow`/`NSView`・`NSTextInputClient`（IME）・retain/release と自動解放のまとまり・主スレッドの制約（jpackage の起動器で `-XstartOnFirstThread`）。表示はソフトウェア描画（`CALayer`）。**GL は飛ばす**（非推奨で 4.1 止まり・macOS だけのコンテキストの作り方が増えて後で捨てるため）。対象は Apple Silicon（macOS 26 が Intel の最後の版。Intel はできる範囲）。同じ段で `:core-glfw` を削除する（macOS の GPU 描画は P3h まで「一時的に無い機能」） | 25 | P3e・M6 完了・P3d の関門 | 未着手 |
| **P3h** | **Metal のバックエンド（`:core-metal`）**: RHI を対応させる（`GpuDevice` → `MTLDevice`・`GpuBuffer` → 共有メモリの `MTLBuffer`〔`contents()` へ直接書くのでコピーなし〕・`PipelineDesc` → `MTLRenderPipelineState` + `MTLDepthStencilState`・`GpuPass` → レンダーパスの記述・`GpuFrame` → 3 面のリングと `MTLSharedEvent`・表示は `CAMetalLayer`〔120Hz は `CADisplayLink`〕）。シェーダは 3D を P6b の中間表現から MSL で生成し、2D は当面ビルド時に SPIRV-Cross で変換した MSL を資源で持つ（実行時は OS の `newLibraryWithSource`。ネイティブのコンパイラを同梱しない）。命令の記録はどのスレッドからでもできる（P2 に有利）。動画は `CVMetalTextureCache` でコピーなし | 25 | P3g | 未着手 |

**P3b の段と OS のデコーダ**:

| 段 | 内容 | Java |
| :--- | :--- | :---: |
| **P3b-1** | 純 Java の部分: MP4（ISO BMFF）・WebM（Matroska）の分離器、MP3・Opus の復号器、音と映像の同期、HTTP の範囲取得（既存の `VideoStreamServer`・`SafeHttpClient` を使う。YouTube の yt-dlp は今のまま）、NV12 → RGB の変換（GPU はシェーダ、ソフトウェア描画は Java） | 21 |
| **P3b-2** | OS のデコーダ（下の表）と口 `NativeCall`（関数のポインタを呼ぶ・メモリを読み書きする・コールバックを受ける）。各 OS の呼び方は Java 21 で 1 度だけ書き、口の実装は JNA 版（`:mod`。Minecraft 1.21.1 が同梱する JNA を使う）と FFM 版（単体アプリ）の 2 つだけ。最初にスパイクで、1080p30 の H.264 と VP9 を各 OS で 1 フレームの時間内に解けることを確かめる。同じ段で `lunex_video.dll`・`NativeVideoApi` を削除し、`:core` から JNA を外す | 21 / 25 |
| **P3b-3** | ハードウェアの復号とコピーなしの受け渡し: Media Foundation に D3D11 を渡す（まず読み戻し、次に `WGL_NV_DX_interop2`）、macOS は IOSurface → GL / Metal のテクスチャ。P6 の `VideoTexture` もここを使う | 25 中心 |

| OS | 仕組み（使う層） | MP4（H.264/AAC） | WebM（VP9/Opus） | 注意 |
| :--- | :--- | :---: | :---: | :--- |
| Windows | Media Foundation（デコーダ MFT `IMFTransform`） | ◎（標準） | ○（VP9 は「VP9 Video Extensions」。大抵入っている。Opus は純 Java） | N エディションは Media Feature Pack が要る。HEVC の拡張は有料なので当てにしない |
| macOS | VideoToolbox（`VTDecompressionSession`。音は AudioToolbox） | ◎（ハードウェア） | △（VP9 は macOS 11 以降の `VTRegisterSupplementalVideoDecoderIfAvailable`。要確認） | AVFoundation（`AVPlayer`）は WebM を再生できないので使わない |
| Linux | GStreamer（`appsrc` → `decodebin` → `appsink`） | △（`gst-libav` か openh264 が要る） | ○（`gst-plugins-good`） | ハードウェアは VA-API のプラグインがあれば自動 |

OS にデコーダが無い形式は「この環境では再生できない」と表示して止める（純 Java の H.264・VP9 の復号器は作らない）。

**P3 の完了ゲート**:
- エンジンのモジュール（`:mod` を除く）で `org.lwjgl`・`com.sun.jna` の import が `0`（`ArchitectureHealthTest`）・同梱のネイティブ `0`・`:core-glfw` 削除済み。
- MOD が使うモジュールは `--release 21` でコンパイルする（Java 22 以降の API を使えば落ちる）。
- 窓 {Win32, Wayland, X11, Cocoa} × 描画 {SOFTWARE, GL, VULKAN, METAL（macOS）} の直交のテストが合格・144Hz で起動。
- MP4 / WebM / MP3 / GIF が Windows・macOS・Linux（OS のデコーダがある環境）で再生でき、音と映像のずれが 1 フレーム以内。
- 性能: GL の 1 フレーム（交互 A/B。旧実装との比は記録）・初回表示の文字の準備時間・コールド起動（P1b と合わせて `≤ 200 ms`）・1080p30 の動画の CPU 時間がそれぞれの上限内。
- 旧 P3 の AWT 窓ホストは撤回した（**理由は未記入**。AWT は §1.2 の定義では純 Java で、IME・クリップボードが 3 つの OS で手に入るので、撤回の理由を作者がここに 1 行で残す。§0）。Swing / JavaFX のアプリへ埋め込む部品（AWT）は P5d で検討する。
- P3f〜P3h は M6 の後なので、P3 の完了ゲートの判定も M6 の後になる。P3a〜P3e が済んだ時点の状態（`:core`・`:core-gl`・`:core-vulkan` の LWJGL `0`・Windows の GLFW `0`）は §4 に途中の値として書く。

#### Track P4

- **Track P4: リポジトリの Core 主体化・分割・独立名への改名**: リポジトリのルートは NeoForge のプロジェクトで、名前も MOD 由来である。
  - **P4-1（M2c の完了の後）**: 同じリポジトリの中で構成を変える。
    1. MOD を `mod/` サブプロジェクトへ移し、ルートを NeoForge 非依存の素の Gradle にする。
    2. MOD のテストが借りる `:core` のテスト出力を `testFixtures` にする。
    3. ルートの文書の主役を Core にする。
    - ゲート: 全ゲート緑・`:core` 系だけのビルドで NeoForge の設定処理 `0`。
    - **結果（2026-11-27 完了）**: ①ルートの `build.gradle` はプラグインなし（`wrapper` の設定だけ）。MOD は `mod/`（`build.gradle`・`gradle.properties`〔Minecraft・NeoForge・MOD の値〕・`src`・`run/`）。エンジンの座標は `engine_group_id`/`engine_version`/`engine_artifact_prefix`（ルートの `gradle.properties`）。`org.gradle.configureondemand=true` で、`:core:test` は root と `:core` 系だけを評価し `:mod` を評価しない（CI の build に検査の段を足した） ②`:mod` は `testFixtures(project(':core'))` だけを借りる（`GoldenFiles`・`TestBoxes`・`WptHarness`/`WptBehaviorTest`・`TransformParseTestBridge` と WPT の既知差分の台帳。公開物には載せない）。テストの資源はコアのもの（WPT・忠実度・書体・パーサのゴールデン・`machine_ui.html`）を `core/src/test/resources`、MOD だけのもの（表示リストのゴールデン・Chrome の矩形・サーバーの基準値）を `mod/src/test/resources` へ分けた。全テストの作業ディレクトリはリポジトリ直下 ③README・ARCHITECTURE・CONTRIBUTING・docs を `:mod` の構成に合わせ、`mod/README.md` を置いた。続けて文書を置き場で分けた: ルートは README・CONTRIBUTING・CLAUDE・ライセンスだけ、エンジンの文書（ARCHITECTURE・BENCHMARK・FIDELITY）は `docs/`、計画書と ARCHIVE は `docs/plan/`（旧 `core/archive/` は `docs/plan/archive/`、MOD 時代の旧 `REFACTORING_PLAN.md` は `archive/00`）、MOD の文書（導入・Headless State・ハイブリッド・コマンド・`COMMAND_GUIDE`・`TEST_SPEC_*`）は `mod/docs/`。公開物の出力先は `build/repo/`。`DocConsistencyTest` は `docs/`・`mod/docs/` の全体（`docs/plan/archive/` は原文の保存なので除く）のリンクを見る
    - **P4-2 へ持ち越す結合**（別リポジトリにすると切れるもの。今は同じリポジトリなので動く）: コアのテスト・計測が MOD の同梱の文書（`mod/src/main/resources/data/enderframelib/enderframe_ui`。showcase・voidwave ほか）を読む（約 20 ファイル。文書をコアの資料へ移す）・`ArchitectureHealthTest`/`PortabilityRatchetTest` などが MOD のソースを走査する（MOD 側の検査へ移す）・`WptManifestTest` が MOD の uievents の移植のソースを読む（M4 で uievents を `:core` へ）・MOD の `PacketBandwidthTest` が `core/src/test/resources/benchmark/machine_ui.html` を読む
  - **P4-2（M4 完了・API 確定の後。M6 と同時）**: エンジンを独立名へ改名する（パッケージ・`groupId`）。
    1. `git filter-repo` で履歴付きの別リポジトリへ切り出す。
    2. MOD は公開版に依存させる（同時に触るときは `includeBuild`）。
    3. CI はエンジン側へ移す。
    - ゲート: エンジン側のソースに `enderframelib` の名前 `0`。
    - 名前の候補（2026-11-25 の Web 検索。商標と GitHub の Organization 名は未確認なので、確定の前に再確認する）: **Weft**（候補）・**Quire**（候補）・**Facet**（次点）。Vellum（Minecraft 用の HTML の GUI ライブラリ「Vellum GUI」と重なる）と Tessera（ConsenSys の Java 製品と重なる）は不可。

### 3.3 群 C. 汎用ツールキット化

#### Track P5

- **Track P5: JavaFX と並ぶ汎用 UI 基盤へ**（前提: P5f の測定基盤は随時。それ以外は M6 完了。P5d は P3 も）。順序は P5a → P5b → P5c → P5d で、P5e・P5f は並行して進める。
  - **P5a アクセシビリティ**: DOM と ARIA から、役割・名前・状態のアクセシビリティツリーを不変の木として作る。それを OS の支援技術（Windows UI Automation・macOS NSAccessibility・Linux AT-SPI）へ出す。木を作る部分の前提は M6 だけで、OS へ出す部分は OS の窓に結ぶので、その OS の P3d〜P3g が前提（§1.4 の 4）。
  - **P5b-0 描画の範囲と購読の寿命の前倒し**（2026-11-30 新設。§1.8 の 1。前提なし）: `watch`・`each`・部品の範囲が、自分の中で作った購読（`State.map`・`StyleClass.is`・`when`・`bindText` ほか）を持ち、作り直す・外すときにまとめて外す。範囲は `VNode` の mount の引数で渡す（グローバル・`ThreadLocal` の「今の範囲」を持たない）。範囲に名前を付ける口（`component("TasksPage", s -> …)`・範囲の状態 `s.state(name, init)`・`s.onCleanup`）を置き、段 3 の機能（§1.8）を後から足せる形にする。mount の形を変えるので、`UI` の呼び手は同じ段で全部移す（本流 §5 のルール 7）。ゲート: `NoHtmlSiteApp` 相当でタブを 100 回切り替えた後、`statusFilter`・`filteredTasks` の購読の数と保持ヒープが 1 回目と同じ（再現テストを先に書き、`regression-catalog.txt` に 1 行）。
  - **P5b Java 側の状態バインディングと部品モデル**: 型付きスタイル API（`01edc0dc`）を延長し、Java の状態と画面を結ぶ。方針・原則・4 つの基本の部品・段は §1.8。中身: 段 3 の範囲の機能（キーつきの `each` と行ごとの `State`・`Clock` に結んだタイマー・`provide`/`inject`・裏のスレッドで読んで UI のスレッドで反映する `async`・ビューに持たせるまとめての更新）・段 4 の口（自作の `Prop`・`ReadState`・独自タグを部品として登録）・`State` の便利（3 引数の `combine`・`toggle`）・`StyleClass.with`・`Object...` を型付きの `Prop<E>` 系に締めるかの採否・`byId` の種別の照合と教えるエラー。ゲート: **書き心地のベンチ**（カウンター・TodoMVC・入力チェックつきのフォーム・ゲームの HUD の 4 課題を demo 兼テストに置き、使う概念の数と行数を §4 に記録して悪化を検出）・P5c の標準の部品が `api.ui` の公開 API だけで書けている。
  - **P5c-0 `content-visibility: auto` の前倒し**（2026-11-28 新設。§1.5 の 3。前提は本流の M3b・M3c だけ）: 画面外のチャンクのレイアウトと描画を省く（`contain-intrinsic-size` で大きさを置く）。見えているかはスクロール量で決まるので、レイアウトの入力へは G8 と同じく台帳から入れる（スクロール量を鍵に入れない）。ゲート: 8,000 行の文書を開く時間の上限（スパイクで決める）・`FrameOracle`・WPT の css-contain の該当分をラチェットに足す。
  - **P5c 高機能部品**: 仮想化した一覧・表・木（M3b のチャンク単位のカリングと P5c-0 の上に作る）・日付選択・分割ペイン。ゲート: 10 万行の表のスクロールで 144Hz。
  - **P5d OS 統合**（P3 の窓のホストの上）: ネイティブのメニュー・ファイルダイアログ・ドラッグ＆ドロップ（クリップボードの形式と複数窓は P3d〜P3g で入れる）。Swing / JavaFX のアプリへ埋め込む部品（AWT）もここで検討する。
  - **P5e 複雑な文字体系**: アラビア文字・インド系文字の字形処理（GSUB は未対応。単一・複数・合字の置換から HarfBuzz 相当まで。`ArchitectureHealthTest` の `UNWIRED_OR_REMOVED_TYPES` から `GsubTable` を外し、整形の経路へ接続してから戻す）とフォールバックの到達度を棚卸しして埋める。可変書体・カラー絵文字（COLR・CBDT）・縦書きと ruby もここで WPT の段（P7b）に合わせて埋める。ゲート: 該当する WPT と参照画像テストをラチェットに足す。
  - **P5f 比較測定と公開物**: 同じ画面を JavaFX と Compose Desktop でも作り、起動・保持ヒープ・フレーム時間を交互 A/B で比べる。測定の道具は P7a と共有する。比較の主張と公開は M6 の後に行う。
  - **完了ゲート**: 業務アプリ相当の見本（フォーム・表・木・メニュー・ダイアログ）が Windows / macOS / Linux でスクリーンリーダーから操作でき、JavaFX・Compose との交互 A/B の比較表を公開している。

#### Track P8: 開発体験と信頼（2026-11-28 新設）

UI ライブラリが選ばれる理由の多くはエンジンの外にある。JS を持たないので、画面の振る舞いは Java で書く。P5b（状態バインディングと部品モデル）が利用者から見て最も大事な部分で、P8 はその周りを埋める。
- **P8a ホットリロード**（前提: M4 完了。ホストの口が決まってから）: HTML・CSS を保存すると、開いているビューの文書を差し替える。ファイルの監視はホストの側で行い（コアは時刻とファイルを読まない）、変更は `ChangeLedger` の入口から入れる。
- **P8b 文書**: 文書のサイト・チュートリアル・JavaFX / Swing からの移行ガイド・独自タグの一覧（IDE の補完に使える形で出す）。
- **P8c 互換性の方針**: semver・非推奨の期間・`ApiSignatureTest` で破壊的な変更を検出して、版の上げ方に結びつける。
- **P8d 配布と実績**: Maven Central（P4-2・本流 M6）・見本アプリ（業務フォーム・ゲームの HUD・3D のパネル）・MOD を含む採用の事例。
- **P8e 保守の体制**: 協力者の受け入れ（CONTRIBUTING・良い入門の課題）・運営の形。ライセンスは 2026-11-28 にエンジン本体（`:core` 系）を `Apache-2.0`、Minecraft MOD（`:mod`）を `MIT` へ更新済み（§0。以前の LGPL-3.0 による Native Image・MOD 同梱時の制約を解消）。
- **P8f 開発ツール**（2026-11-30 新設。前提: P5b-0。§1.8）: 1 つの JVM で全部が動くことを生かす。記録は**開発モードの時だけ・ビューの中に**持ち、描くフレームの費用に入れない。ファイルの監視と HotSwap の検知はホスト側（コアは時刻とファイルを読まない）。
  - **P8f-1 F12 の部品のタブ**（`ElementInspector` を延長）: 部品の木（要素 ⇔ 持ち主の部品）・範囲の状態の一覧と書き換え（`String`・数・真偽・`enum`・record。型から編集欄を選ぶ）・作り直しの理由（どの `State` の変化か）・`State` ごとの購読の数（増え続けるものをリークの候補として示す）。
  - **P8f-2 ソースへ飛ぶ**: 部品と `State` を作った場所を `StackWalker` で記録し、インスペクタとログに `(NoHtmlSiteApp.java:161)` の形で出す（IDE のコンソールで開ける）。
  - **P8f-3 状態を保った描き直し**: 開発用のキーで根から全部の範囲を描き直す。HotSwap と組んで Fast Refresh 相当にする（状態は範囲の外の `State` が持つので残る）。
  - **P8f-4 エラーの重ね表示**: 描画・処理の例外を落とさずに画面へ重ね、スタックトレースからソースへ飛べる。
  - **P8f-5 `@Preview` の一覧**: `VNode` を返す見本のメソッドを並べ、テーマ・大きさ・状態を切り替えて見る（Storybook 相当）。
  - **P8f-6 部品のテストの道具**（2026-12-01 に a・b へ分けた）:
    - **P8f-6a 時刻を注入する面**（**完了** 2026-12-01。前提なし）: 公開 API の `EnderEngine.Builder#manualTime()` で、面の時計を `frame(nowMs)` の時刻そのものにする（タイマー・rAF・遷移・ホイールの減速・入力の間引き・dblclick・イベントの `timeStamp`）。入力の経路（`UiInput`）とイベントの時刻（最初に配送したときの文書の時計）が実時計を読んでいた不具合と、時刻 0 から始めるとスクロールの最初の 1 歩が 16 ms になる不具合を直した。試験専用の `StandaloneView#setClickClock` は消した（多重クリックの判定は既定でビューの時計を読む）。番人は `ManualTimeTest`（4 本の面を同時に流して 51 標本の画素と状態が一致）・`ClockInjectionTest`。見本の流し方は `testFixtures` の `ReplayScenario`、計測は `ReplayDeterminismMain`。
    - **P8f-6b 問い合わせの道具**（前提: P5b-0）: P8f-6a の面の上に `getByText(…).click()` 風の問い合わせを置く（時刻まで決定的）。
  - **P8f-7 ViewBinding の生成**（任意）: HTML の `id` とタグの種別から型付きの束を生成する（§1.8 の 5。先に P5b の種別の照合とテストで足りるかを見る）。
  - **P8f-8 前後の比較**（2026-12-01 新設。前提: P8f-6a）: 見た目の回帰テストを、動き（遷移・タイマー・スクロール）まで含めて揺れずに回し、差の理由を層で示す。
    - **P8f-8a 同じ実行の中の比較**（**完了** 2026-12-01）: 公開 API `api.testing` の `UiCase`（版）・`InputScript`（時刻つきの入力）・`Sampling`（標本の時刻とフレームの刻み）・`UiDiff`（2 つの版を同時に流し、DOM の形と文字（子要素の無い要素の `textContent`）・計算済みスタイル・位置と大きさ・画素の 4 層で、違った標本の数・最初の時刻と中身・直前の入力を返す。`assertNone`・`assertPixelsUnchanged`）。公開の読み口（`getComputedStyle`・`getBoundingClientRect`・`pixels`）だけで組む。遷移の長さだけを変えた版は「スタイルは 0 ms から・画素は hover の後の 250 ms から」と出る（`UiDiffTest`）。2.5 秒・51 標本の比較は約 1.2 秒。分かった穴 2 つは 2026-12-01 に直した: `getBoundingClientRect` が transform を含めなかった（`LayoutQuery#boundingRect`。当たり判定と同じ姿勢で、補間の途中の値も含める）、`getComputedStyle` が宣言したプロパティだけを列挙し、指定の無いものと `transition-*` に空を返した（全部のロングハンドを名前の順・初期値・一括指定から求めた値。WPT の構文と算出値 2,641 → 2,790）。同じ頁・同じ 4 つの変更（余白・遷移の長さ・文字・見た目を変えないリファクタリング）で Playwright と比べた記録は `core/src/bench-crossengine/px27/README.md`（既定の `toHaveScreenshot` は遷移の長さの変更を 5 回とも取り逃し、途中を撮る書き方は `page.clock` を足しても変更前の版で 20 回とも失敗。`UiDiff` は 4 つとも検出し、変更前の版どうしは 20 回とも差なし。記録だけ）。
    - **P8f-8b コミットをまたぐ比較**（**完了** 2026-12-01）: `UiBaseline`（`record`・`write`・`read`）が前の版の全標本（DOM の形と文字・計算済みスタイル・境界の矩形・画素のハッシュ）をテキストのファイルに書き（スタイルは親との差と前の標本との差だけ。51 標本・48 要素で 83 KB）、`UiDiff.against(基準, 今の版, 台本)` が今の版と比べる（台本が違えば比べない）。`assertUnchanged(層…)` で層を選べる。ファイルとの比較は、同時に流した比較と同じ層・時刻・標本の数になる（`UiBaselineTest`）。OS をまたいだ一致（2026-12-01 のスパイク）: 層の値は一致。画素は、面に書体を渡せば全標本が両 OS で一致し、渡さなければ文字だけ違う（`systemFonts(false)` の面でも描画は面に輪郭のある書体が無いと OS の書体へ切り替える。字の送り幅は内蔵の代用の書体の幅の表）。直し方は 2026-12-01 に**書体を渡す使い方**に決めた（`UiCase#font`。`Builder#systemFonts` の説明を事実に合わせた）。JDK 21 と 25 で同じ軌跡。保存ごとに比べ直す監視はホスト側（コアは時刻とファイルを読まない）で、まだ無い。同じ DejaVu Sans を渡すと `:core` は全標本が両 OS で一致し、Chrome 158 は Web フォントで渡しても全標本が違った（字を描く仕組みが OS ごとに違う。記録だけ。`px27/README.md` の ③）。あわせて `scroll-behavior: smooth`（CSSOM View §13）を入れた: ホイール・アンカー・プログラムからのスクロールの減速を `SmoothScrolls`（ビューに 1 つ。`flushInvalidation` がビューの時刻で進めるので MOD でも動く）にまとめ、`smooth` の箱への `scrollTop`・`scrollTo`・`scrollIntoView` は目標だけを置く（`ScrollBehaviorTest`）。全部入りの版の決定性は 110 回すべて 1 通り。
    - **P8f-8c 時間の上の報告と保存ごとの比較**（**完了** 2026-12-01。前提: P8f-8a）: `UiReport`（公開 API）が前後の比較を HTML にする（4 つの層 × 全標本の帯と、差が変わった標本ごとの層の差・画素が違う標本の前・後・差の画面。PNG は API の中の小さな書き手で書く）。監視モード `UiWatchApp`（`core/demo`。`./gradlew :core:runUiWatch`）がフォルダの HTML・CSS・台本（テキスト）を見張り、保存するたびに起動時の版と比べて報告を書き直す（見本 `core/demo/resources/uiwatch`。遷移を書き換えて保存してから 1.3 秒で「スタイル 0 ms・位置と画素 250 ms から」）。エンジンの外の開発用の道具で、エンジンの経路・フレームの費用・プロセス全体の状態には何も足さない。番人は `UiReportTest`・`UiWatchTest`。
- **完了ゲート**: 見本アプリ 3 本を文書の手順だけで作れる・互換性の方針を公開している・Maven Central で公開している・F12 で部品の木と状態を見て書き換えられる。

### 3.4 群 D. 空間 UI（3D）

#### Track P6: Three.js 風の 3D ゲームと空間 UI の実用コア（2026-11-28 新設。2026-11-29 に絞り直した。§1.7）

**目的**: Three.js の挙動・描画との完全一致ではなく、**Three.js 風の直感的な API の語彙と考え方（`Scene`・`Object3D`・`Mesh`・`Material`・`Raycaster`）で、3D のゲームと HTML/CSS の融合 UI を Java で書けること**。

**到達目標（実戦の物差し）**: 本物の Minecraft（MOD）の中で、ミニ Minecraft 相当の 3D のボクセルの世界（チャンクの動的なメッシュ・テクスチャのアトラス・光・霧・半透明）と HTML/CSS の UI（HUD・インベントリ・メニュー・3D の中のパネル）が、外側（Minecraft）のフレームレートを落とさずに動くこと。

**現状（2026-11-28 の実コード）**:
- 公開の `api.scene3d.Scene3DController` は int のノード番号で命令する形（形は箱と球・glTF、追加ライト 8 灯まで、Bloom、オービット）。
- Three.js 風の API（`Object3D`・`Mesh`・`Material` ほか）は `core/demo/java/.../demo/three` だけにあり配布物に入らない（S5 で降格）。`StandaloneHost`（M4-4b より前は `StandaloneView`）の内部に依存し、`System.nanoTime` を読み（時刻の注入の規則に反する）、hover を 16 ms の `setInterval` でポーリングする。
- 土台: オフヒープ SoA の `Scene3DArena`・インスタンスのバッチ・GGX の PBR・BVH のレイキャスト・Bloom・ソフトウェアのラスタライザ（`SoftwareScene3DRasterizer`）と RHI のレンダラ（`Scene3DRenderer`）。一致は許容差つき（`Scene3DSoftwareParityTest`: ソフトウェアと GL は差の平均 `< 0.5`・差が 2 を超える画素 `< 0.5%`・最大差 `≤ 24`、GL と Vulkan は最大差 `≤ 4`）。
- 穴: `<ui-panel-3d>` はタグの登録だけ・glTF のアニメーション・スキン・モーフが無い・テクスチャはベースカラーだけ・照明を表示空間（sRGB）で計算している・正投影・影・IBL・法線マップ・霧・線・点が無い・変更の検知がノードごとの `FLAG_DIRTY` と `changeCount` の合算の 2 本立て。

**設計の原則**:
1. **世界は 1 つ**: Java の API・HTML のタグ・glTF が同じ世界（オフヒープの `Scene3DArena`）に書く。`Object3D` は番号と世代のハンドルで、別の木を持たない。`Scene3DController` と `demo.three` は P6a で削除する（ルール 7）。
2. **変更の入口は 1 つ**: 3D の変更はビューの `ChangeLedger` に「どの世界が変わったか」として載せる。ノードごとの `FLAG_DIRTY` と `changeCount` の合算の二重の検知は廃止する。
3. **時刻は注入**: アニメーションと `animate` はビューの `Clock` とフレームの拍で回す（`demo.three` の `System.nanoTime` をやめる）。ヘッドレスでも同じ絵が出る。
4. **イベントは scene の当たり判定に統合**: 3D の物体をイベントの対象にし、`SceneHitTest` から pointerenter / leave / click を届ける（泡立ちは 物体 → `<scene-3d>` → DOM）。16 ms のポーリングは廃止する。
5. **シェーダは固定のウーバーシェーダ**: 材質とライトの組み合わせは、GL（GLSL）と Vulkan（SPIR-V）の固定のウーバーシェーダの切り替え（定数・特殊化）で賄う。ノードの中間表現（Three.js の TSL に相当）からの生成はしない。
6. **GPU が主軸**: リアルタイムの 3D は GPU（GL・Vulkan）の経路で作り、判定する。ソフトウェアのラスタライザ（`SoftwareScene3DRasterizer`）は今の範囲（基本の PBR・許容差つきの一致）を保つだけで、新しい機能を同じ段で入れる義務を負わない（§5 のルール 5）。
7. **正しさは不変条件と目標の場面で**: BVH のレイキャスト = 総当たり、行列とクォータニオンの演算、視錐台のカリング、半透明の並べ方、`<ui-panel-3d>` のレイ → UV → パネルの座標 → `SceneHitTest` の入力を単体テストで固定し、目標の場面のフレームの予算と定常の確保 0 B で判定する。Three.js（Chrome）との画素比較はしない。CI で走らない GPU の分は手元の GPU のゴールデン（`GpuBaselineTest` と同じ形）で守る。
8. **描画スレッドを止めない**: 本流の M4 の論理と描画のスレッドの境界の上で、チャンクのメッシュの構築とレイアウトを Minecraft の描画スレッドの外で解き、描画スレッドは確定した値を写して描くだけにする。

**範囲の外**（2026-11-29 に外した。§1.7 の 1）: Three.js 公式 example との参照画像のラチェット・ノードの中間表現から GLSL / SPIR-V / MSL / ソフトウェアの解釈器の 4 系統を生成すること・3D の全機能でのソフトウェアの参照レンダラとの一致・Draco と KTX2 の純 Java の復号器・Physical の材質の拡張（transmission・iridescence ほか）・広い後処理群。要る使い道が出たら、本書に事例を書いてから段に足す。

**段**:

| 段 | 内容 | 前提 | 状態 |
| :--- | :--- | :--- | :--- |
| **P6a** | **Three.js 風の API と本流への統合**: `api.scene3d` に `Scene`・`Object3D`・`Group`・`Mesh`・`PerspectiveCamera`・`OrthographicCamera`・`DirectionalLight` ほか・`BufferGeometry`/`BufferAttribute`・`Material`・`Texture`・`Raycaster`・Vector / Quaternion / Matrix / Color（中身は JOML）。裏は `Scene3DArena` と、ビューの `Clock`・`ChangeLedger`・`SceneHitTest` に結ぶ（原則 1〜4）。`Scene3DController`・`demo.three`（`System.nanoTime`・16 ms のポーリング・`FLAG_DIRTY` と `changeCount` の二重の検知）を同じ段で消し、`ApiSignatureTest` を更新する。定常のフレームの確保 0 B | 本流の M3b・M4 完了 | 未着手 |
| **P6b** | **ゲームの 3D の描画の最小セット**: チャンク単位で頂点のバッファを差し替える口（`BufferGeometry` の更新が定常で確保しない）・テクスチャのアトラス・頂点の色（日光とブロックの光）・線形の色空間と簡単なトーンマップ・霧・カットアウト（アルファテスト）と半透明の並べ替え・固定のウーバーシェーダ（GL・Vulkan）。3D のゴールデンを一度取り直す | P6a | 未着手 |
| **P6c** | **`<ui-panel-3d>` とゲームの入力**: DOM の部分木の `DisplayScene` を深度つきで 3D に置き、レイ → UV → `SceneHitTest` でホバー・クリック・文字入力・IME まで通す（描き直す範囲は `SceneDamage`）。相対のマウスの移動・WASD の捕捉と HTML の UI の操作を切り替える（本流の M4 の `InputController` の口） | P6a | 未着手 |
| **P6d** | **動き**: 階層のアニメーション・スキニング（glTF のスケルトン）・最低限の平行光源の影（1 枚のシャドウマップ） | P6b | 未着手 |
| **P6e** | **スレッドと実戦の物差し**: 本流の M4 の境界の上で、チャンクのメッシュの構築とレイアウトを描画スレッドの外で解く。目標の場面（Minecraft の中のミニ Minecraft）を MOD の GameTest と手元の計測器に固定する | P6b・P6c・P6d | 未着手 |

**P6 の完了ゲート**: 本物の Minecraft（MOD）の中で目標の場面が動き、P6 の 3D と UI が描画スレッドで使う時間が外側のフレームの予算（60Hz 16.6 ms・144Hz 6.94 ms）の中に収まる（上限の値は P6e の最初の実測で置く。本流の決定 R）・3D の定常フレームの確保 0 B・BVH のレイキャストが総当たりと一致・行列・視錐台のカリング・半透明の並べ方の単体テストが緑・`<ui-panel-3d>` のフォームを 3D の中で文字入力と IME まで操作できる（GL・Vulkan）。

### 3.5 群 E. 物差し

#### Track P7: 他エンジンとの比較と WPT の拡張（2026-11-28 新設）

**現状（2026-11-28）**: 他エンジンとの比較は旧経路の 2026-11-17 の値だけ（`docs/BENCHMARK.md`。道具は `core/src/bench-crossengine`）。WPT の reftest は 3 つの仕様の 260 組で、合格は flexbox 110/120・grid 23/34（grid-lanes の 46 組を除く）・text 31/60。選び方（`select_reftests.py`）はスクリプト・`@font-face`・`url()`・画像・フォームの部品・SVG・Ahem を使うテストを外しており、CSS のテストの多くが前提にする Ahem を外すので母集団の大半を捨てている。合格の一覧は書体の差のため Windows でだけ判定している。

**段**:

| 段 | 内容 | 前提 | 状態 |
| :--- | :--- | :--- | :--- |
| **P7a** | **他エンジンとの比較の行列**（2026-11-30: Chrome 158 との行列・コールド起動・AOT を今の経路で測った。値は BENCHMARK.md の「今の経路」の節）: `run-matrix.sh` を新経路で回し直す。相手: Chrome・Firefox・JavaFX・Compose Desktop（P5f と共有）・JxBrowser / JCEF / JavaFX の WebView（HTML を Java で描く分野。JxBrowser は評価版の使用条件を確かめてから）・imgui-java（埋め込み UI）・メモリの参考に Ultralight / Sciter。条件（Arial・800×600・同じ変更）を揃え、1 フレームの CPU 時間の p50 / p99・開く時間・コールド起動・保持ヒープ・プロセスのメモリ（RSS・NMT。Chrome は全プロセスの合計）・GC の停止を測る。Chrome のヒープの測り方を `:core` と揃え直す。結果は §4 に記録するだけ | なし（本番の値は M3b-4.24b の後） | 進行中（Chrome・コールド起動は済。残りは Chrome 以外の相手・RSS・NMT・GC の停止・ヒープの測り方の揃え直し） |
| **P7b** | **WPT の段と道具の拡張**: 段 1（UI の中核: CSS 2.1 の箱と整形・display・flexbox・grid・sizing・position・overflow・backgrounds・color・values・cascade・selectors・variables・text・fonts・inline・transforms・writing-modes・conditional〔コンテナクエリを含む〕・images・masking・filter と合成・pseudo・lists・tables・ui）、段 2（multicol・ruby・text-decor・anchor-position・scroll-snap・logical・contain・nesting・scrollbars・shapes）、入れない（印刷・regions・exclusions・grid-lanes〔2026-11-18 決定〕・speech・`-webkit-` の互換）。分母は同じ版で Chrome と Firefox がどちらも合格するテスト（wpt.fyi）。順位は Interop の重点分野を目安にする。道具: WPT の木を基準のディレクトリにして `url()`・`@font-face`・画像を読む・Ahem を同梱する（ライセンスを確かめてから）・`<meta name=fuzzy>` に対応する。Ahem で書体の差が消えるので、合格の一覧を Linux の CI でも判定する。一覧は `reftest-passing-v3.txt` の 1 つのまま、作業中の速い組（今の 260 組）は同じ一覧の部分集合として回す | なし | 未着手 |
| **P7c** | **構文と算出値のテストの抜き出し**: WPT の `css/*/parsing/*.html` の `test_valid_value`・`test_invalid_value`・`test_computed_value` を表に抜き出し、Java のパーサとスタイルの解決に直接かける（JS なし）。抜き出しは `scripts/` の生成物で、手で直さない。合格数をラチェットで固定する。**レイアウトの検査も同じ形で足す**（2026-11-28。§1.4 の 6）: `check-layout-th.js` を使うテストは、要素の `data-expected-width`・`-height`・`data-offset-x`・`-y` ほかの属性と幾何を比べるだけなので、スクリプトで DOM を組まないものを選び、`SceneQuery` の答えと直接比べる（JS なし。flexbox・grid の母集団が大きく増える） | なし | **① 済**（2026-11-30。`scripts/ExtractWptParsing.java` が固定版から段 1・段 2 の 9,084 件を `core/src/test/resources/wpt/parsing/` へ抜き出し、`WptParsingRatchetTest` が `getComputedStyle` で判定する。受理・棄却は「前の宣言に勝つ・前の宣言を残す」で外から見る。2,641 件合格・不正な値の棄却 0 件〔本流の M5-8〕。M5-8b〈2026-12-02〉で宣言を解析のときに検証して 3,009 件・棄却 356 件〔受理の 137 件は旧来の欠陥で偽って通っていた〕。未対応のプロパティが書いた文字列のまま返る不具合を直した）。② レイアウトの検査は未着手 |
| **P7d** | **（任意）スクリプトで DOM を組む reftest**: ヘッドレスの Chrome でスクリプトを実行して書き出した DOM を、静的な HTML として読ませる。Chrome は前処理にだけ使い、画素の参照には使わない | P7b | 未着手 |
| **P7e** | **UI のよくある形の組**: カード・ナビゲーション・フォーム・表・モーダル・縦書き・ruby。参照画像は Chrome の描画（Ahem か同じ書体・許容差つき）を人が確かめて取り込む（リファクタリングの計画書 §5 ルール 6 の「人が確かめたゴールデン」。取り込んだ後は Chrome を呼ばない） | P7b | 未着手 |

| **P7f** | **ファズと変成テスト**（2026-11-28 新設。§1.5 の 8・9）: ①カバレッジ誘導のファズ（Jazzer）を HTML・CSS のパーサと、P3a の後は書体の解析にかける。見つけた入力は回帰の資料として取り込む。テストだけの依存で配布物に入れない ②変成テスト: 全体の平行移動で画素が同じ・DPR を 2 倍にして縮めると許容差内・無関係な兄弟を足しても対象の部分木の断片が `==`・増分と全再計算の一致（既存の `FrameOracle`）を、乱数で作った文書と変更の列にかける | なし | 未着手 |

**P7 の完了ゲート**: P7f のファズを決めた時間だけ回して落ちない・変成テストが緑・P7a の行列が 3 回の中央値で ±15% 以内に再現する・WPT の段 1 の合格率 `≥ 90%`（その後 `95%`）・段 2 `≥ 70%`・合格の一覧を Linux の CI でも判定する・P7c の合格数を固定している。

---

## 4. KPI

時間の主張は交互 A/B の中央値だけ（絶対値はセッションで ±40% ずれる）。「現在」の列は作業のたびに上書きする。本流のフレーム時間とヒープはリファクタリングの計画書の §4 にある。

| 軸 | 指標 / シナリオ | 着手前 | 現在（2026-11-28） | 目標（段） |
| :--- | :--- | :---: | :---: | :---: |
| **性能** | コールド起動（`showcase`） | `546 ms`（書体なし。2026-11-24） | 書体の読み込み `243 → 24 ms`（P1a）・今の経路で JDK 21 / 25 / 25 + AOT の開く＋最初のフレーム `477 / 421 / 202 ms`（OS の書体）・プロセスから `443 / 385 / 219 ms`（書体なし。2026-11-30） | **`≤ 200 ms`**（P1b） |
| **性能** | `voidwave.html open` | `9.15 ms`（2026-11-24。旧経路・描画を含まない） | GL・1 スレッド・描画込み 17.2 ms（比 3.1。本流 M3b-5a の §4.1） | **比 `≤ 1.9`**（約 10.5 ms。本流 M5-8 + P2。以前の `≤ 5.5 ms` は取り下げ） |
| **構造** | リポジトリの構成（`:core` 系だけのタスクで設定する NeoForge のプロジェクト） | ルートが NeoForge の MOD | **0**（P4-1。`mod/`〔`:mod`〕分離） | `0`（P4-1。**達成**）→ P4-2 |
| **構造** | `org.lwjgl` / `com.sun.jna` を import するファイル（`:mod` を除くエンジンのモジュール） | — | `16` / `2`（`:core` 7 / 2・`:core-gl` 3・`:core-vulkan` 5・`:core-glfw` 1） | **`0` / `0`**（P3） |
| **構造** | 同梱のネイティブ | — | LWJGL（FreeType・GLFW・GL・Vulkan）・`lunex_video.dll` | **`0`**（P3） |
| **機能** | 動画・音声の形式 × OS | — | `lunex_video.dll` の形式を Windows x64 だけ（GIF は純 Java で全 OS） | MP4 / WebM / MP3 / GIF を Windows・macOS・Linux（P3b） |
| **機能** | 窓のホスト | — | GLFW（`:core-glfw`）だけ | Win32・Wayland・X11・Cocoa（P3d〜P3g） |
| **正しさ** | 3D: 不変条件（BVH のレイキャスト = 総当たり・行列・視錐台のカリング・半透明の並べ方）・`<ui-panel-3d>` の入力 | — | 一部（今の `Scene3D*` のテスト。一覧は P6a で作る） | 全部を単体テストで固定（P6） |
| **正しさ** | 3D: CPU / GL / Vulkan の一致 | — | 許容差つき（`Scene3DSoftwareParityTest`。基本の PBR だけ） | 今の範囲を保つ（P6 で新しい機能は GL・Vulkan だけ。§3.4 の原則 6） |
| **性能** | 3D: 目標の場面（Minecraft の中のミニ Minecraft）で P6 が描画スレッドで使う時間・定常の確保 | — | 未計測 | 外側のフレームの予算の中（上限は P6e の最初の実測で置く）・確保 0 B（P6） |
| **性能** | `showcase` を開く（ウォーム JVM・GL・実書体） | `4.19 ms`（旧経路。2026-11-17） | **`4.35 ms`**（今の経路。2026-11-30。Chrome 158 は 5.20 ms） | **`≤ 2.6 ms`**（P1c） |
| **性能** | スクロール・アニメーションの p99（レイアウトの最中） | — | 未計測 | **`≤ 6.94 ms`**（P2） |
| **正しさ** | 部品を作り直した後に残る購読（`NoHtmlSiteApp` 相当でタブを 100 回切り替えた後の、寿命の長い `State` の購読の数） | — | 切り替えのたびに増える（2026-11-30 にコードで確認。数は未計測） | **1 回目と同じ**（P5b-0） |
| **開発体験** | 書き心地のベンチ（カウンター・TodoMVC・入力チェックつきのフォーム・ゲームの HUD の使う概念の数と行数） | — | 未作成 | 4 課題を置いて記録し、悪化させない（P5b） |
| **正しさ** | 決定的な再生（`ReplayDeterminismMain`。遷移・キーフレーム・タイマー・ホイール・rAF の 2.5 秒の入力の列を流し、51 標本の画素と状態の列が分かれた数） | 実時計を読む経路あり（入力・イベント） | **1 通り**（2026-12-01。244 回: 1 JVM で 6 並列・24 並列＋空回り 24 本、6 JVM の並列＋空回り。24 コア。同じ頁の Chrome 158 の `--deterministic-mode` は 6 本並列で 60 回中 1 回・12 本並列で 50 回中 6 回ずれ、12 本中 2 本が止まった。記録だけ） | **1 通りを保つ**（`ManualTimeTest` が見張る。P8f-6a） |
| **メモリ** | 書体と画像を足した文書のヒープ・RSS | — | 未計測（ゲートは書体なしで測るので、書体と画像の分は本流 §4 のヒープに入らない） | 書体の分を半分以下（P1d） |
| **正しさ** | WPT の段 1 / 段 2 の合格率（Chrome と Firefox がどちらも合格するテストのうち） | — | 未計測（分母の絞り込みは P7b。今の 260 組は flexbox 110/120・grid 29/34〔grid-lanes を除く〕・text 31/60。構文と算出値は全件で 3,009 / 9,084〔段 1 2,812 / 7,414・段 2 197 / 1,670。M5-8b の後。P7c ① は 2,641〕） | 段 1 **`≥ 90%`** → `95%`・段 2 **`≥ 70%`**（P7b・P7c） |
| **比較（記録）** | Chrome との比の目安（同じ書体。合否には使わない） | 旧経路（2026-11-17）: hover・文字・スクロール `0.08〜0.18x`・全面の font-size `0.21x`・1 行の挿入 `1.08x`・開く `0.79x`・幅変更 約 `1.3x`・コールド起動 約 `1.8x`・ヒープ `1.55x` / `2.0x` | 今の経路（2026-11-30。P7a。本流 §4）: hover `0.79〜0.99x`・文字 `0.40〜0.79x`・スクロール `0.59〜0.90x`・挿入 `0.36〜0.52x`・開く `0.78〜0.89x`・全面の font-size `1.86x`・継承する色 `12.9x`・コールド起動 `1.5〜2.6x`。ヒープ・RSS は未計測 | 更新 `≤ 0.3x`・挿入 `≤ 0.5x`・font-size は P2 の段 0 で置く（以前の `≤ 0.15x` は根拠が無く取り下げ）・幅変更 `≤ 1.0x`・開く `≤ 0.5x`・起動 `≤ 0.67x`・ヒープ 約 `0.85x` / `1.3x`（M5-4 の後。本流 §4.1 の内訳からの計算。`≤ 0.5x` / `0.9x` はシーンを約 4.5 / 1.3 MB にする段を決めてから）・RSS は Chrome の全プロセス未満 |

---

## 5. 本書に固有の運用ルール（リファクタリングの計画書 §5 に足すもの）

1. **Java の版**: MOD が使うモジュールは `--release 21` を保つ。Java 22 以降の API は単体アプリのモジュールだけで使う。
2. **OS を呼ぶ口は、処理 1 つと薄い実装 2 つだけ**: 各 OS の呼び方（GL・Media Foundation・VideoToolbox・GStreamer）は Java 21 で 1 度だけ書き、口（`GlApi`・`NativeCall`）の実装は Minecraft の同梱物を使う版（`:mod`）と FFM 版（単体アプリ）の 2 つに限る。3 つ目の実装・切り替えのフラグ・フォールバックを足さない。
3. **呼び出しの部品は生成物**: GL・Vulkan・Wayland・Objective-C の呼び出しの部品は一覧（Khronos の XML・プロトコルの XML・メソッドと型の一覧）から生成し、手で直さない（`scripts/GenStyleGroups.java` の生成物と同じ扱い）。
4. **OS ごとの切り替えと旧経路の削除は同じ段で行う**: その OS で新しいホストに切り替えたら、同じ段でその OS の GLFW の経路を外す。間に開く穴は §0 の「一時的に無い機能」に書く。
5. **3D は GPU が主軸**（2026-11-29 に改めた。§1.7）: P6 の新しい機能は GL と Vulkan に同じ段で入れ、ソフトウェアのラスタライザは今の範囲（基本の PBR・許容差つきの一致）を保つだけにする。CI で走らない GPU の分は、不変条件の単体テストと手元の GPU のゴールデンで守る（以前の「中核の集合を全てのバックエンドに同じ段で」は取り下げた）。
6. **重い処理は先にスパイク**: 書体（P3a）と動画（P3b-2）は、先にスパイクで絶対の上限を決めてから着手する。旧実装（FreeType・GLFW・`lunex_video.dll`）との比は記録だけにする。
7. **他エンジンは物差しで、合否の基準にしない**: Chrome ほかとの比は §4 に記録するだけにする（リファクタリングの計画書 §1.5 決定 N）。Chrome を使うのは WPT の前処理（P7d）と、人が確かめて取り込む参照画像（P7e）だけにし、Chrome の出力と項目単位で一致させる番人は作らない。
8. **Java の API は 4 つの基本の部品の組み合わせで足す**（2026-11-30。§1.8）: 新しい機能は `State`・範囲・`Prop`・`VNode` で書けないかを先に問い、書けるなら API を足さない。標準の部品は `api.ui` の公開 API だけで作る。開発ツールの記録は開発モードの時だけ・ビューの中に持つ。

---

## 6. 関係する文書

- リファクタリング（本流 Phase M0〜M6。Track P の段の前提）: [`ENGINE_REARCHITECTURE_PLAN.md`](ENGINE_REARCHITECTURE_PLAN.md)（§0 現在地・§3 優先順位表・§4 KPI・§5 運用ルール）。
- 経緯と持ち越す知見: [`ENGINE_REARCHITECTURE_PLAN_ARCHIVE.md`](ENGINE_REARCHITECTURE_PLAN_ARCHIVE.md)（付録 5.A。本書の経緯もここへ 1 行で積む）。
- 文書の目次: [`../README.md`](../README.md)。
