# Bulix 機能計画（GA の後）

**2026-12-24 改訂**　v2.0.0 GA の後にエンジンへ足す機能・ホスト・道具と、3D（`extension.scene3d`）の契約を定める。GA までに行うことは [再設計計画](ENGINE_REARCHITECTURE_PLAN.md)（以下「本編」）が扱い、本書はその段を前提として参照するだけにする。

この改訂で全体を書き直し、3D の計画書を [§3.4](#p6) に統合した。書き直す前の全文は [記録 17](archive/17_feature_plan_through_p6.md)（本書）と [記録 19](archive/19_engine_3d_plan_p6.md)（3D の設計・実測の全表・実装の記録）にある。

[現在地](#status) ｜ [方針](#policy) ｜ [優先順位](#priority) ｜ [性能](#p1) ｜ [ホスト](#p3) ｜ [ツールキット](#p5) ｜ [開発体験](#p8) ｜ [3D](#p6) ｜ [比較と WPT](#p7) ｜ [KPI](#kpi) ｜ [固有の規則](#rules) ｜ [関連文書](#references)

<a id="status"></a>

## 0. 現在地

| 項目 | 2026-12-27 の状態 |
| --- | --- |
| 完了した段 | P1a（書体の目録）、P4（リポジトリの分割）、**P6a〜P6g（3D）**、P7c ①（構文と算出値の表）、P8f-6a（時刻を注入する面）、P8f-8a〜8h（前後の版の比較の道具） |
| 本編へ移した段 | 書体・Win32 と Wayland のホスト・GL と Vulkan の FFM・動画と音・公開 API の形・WPT の段と道具・ファズ・公開の手順。どれも GA の条件なので、本編の [§3.6](ENGINE_REARCHITECTURE_PLAN.md#ga) が扱う |
| 途中の段 | P7a: Chrome との比・起動・プロセスのメモリは測った。残りは Firefox・JavaFX などの相手と、ヒープの測り方をそろえること |
| 前提が無い段 | P1b の判定、P1d ②④、P7a の残り、P7f ②。いつでも始められるが、本編の段を先にする |
| GA まで凍結 | P3 の全て（X11、macOS、Metal、ハードウェアの復号）。macOS は環境ができてから |
| 3D の残り | 無い。MOD の要望から足した [P6f](#p6f)・[P6g](#p6g) も済んだ（2026-12-27）。P6a〜P6e は、rc.11 の公開の後に MOD へ取り込んだ（本編の [M6a-16](ENGINE_REARCHITECTURE_PLAN.md#m6a-16)）。P6f・P6g は rc.12（2026-12-27）に入れて渡した。MOD への取り込みはまだ |

**利用者が決めること**

- 開発ツールの P8f-1〜3（部品の木を見る、ソースへ飛ぶ、状態を保った描き直し）を、GA を待たずに進めるか。前提の P5b-0 は済んでいる。
- AWT の窓のホストを撤回した理由を、1 行で残すか。AWT は [§1.2](#pure-java) の定義では純 Java で、3 つの OS で IME とクリップボードが使える。Swing・JavaFX のアプリへ埋め込む部品は P5d で検討する。

<a id="policy"></a>

## 1. 方針

### 1.1 位置づけ

Bulix は Minecraft に依存しない汎用の HTML/CSS エンジンで、MOD は利用者の 1 つ。目標は、JavaFX や Compose Multiplatform Desktop と並ぶ Java の UI 基盤にすること。次の順で強い分野を広げる。

1. **描画ループへの埋め込みと、決定的なヘッドレス描画**（GA まで）。LWJGL・libGDX・jMonkeyEngine・Minecraft などの GL・Vulkan の中で動き、ネイティブを同梱しない。JavaFX が苦手な領域を先に取る。
2. **汎用のツールキット**（P5・P8）。JavaFX にあって Bulix に無いもの（アクセシビリティ、高機能の部品、OS との統合、開発ツール）を埋める。
3. **3D と HTML の融合**（P6）。3D の中の HTML を深度つきで操作できる。ブラウザの Three.js では作りにくい。

比べる相手は分野ごとに分ける。「HTML/CSS で書く Java の UI」は JavaFX の WebView・JCEF・JxBrowser、「描画ループへの埋め込み」は imgui-java・scene2d・Nifty GUI、「汎用のツールキット」は JavaFX・Swing・Compose Desktop。JavaScript の実行と Web 全体との互換は目標にしない。

<a id="pure-java"></a>

### 1.2 純 Java と Java の版

- **純 Java の定義**　配布物に JNI のネイティブを入れず、LWJGL と JNA に依存しない。OS が元から持つ共有ライブラリ（`user32`・`vulkan-1`・Media Foundation・`libwayland-client`・GStreamer・Cocoa など）は呼んでよい。LWJGL を使うのは、任意のモジュール `:core-lwjgl` だけ。
- **Java の版**　MOD が使うモジュール（`:core`・`:core-gl`・`:core-lwjgl`）は `--release 21`。FFM を使うモジュール（`:core-vulkan`・`:core-desktop`）は Java 25。Java 22 以降の API は後者だけで使う。
- **値の型**　長さ・座標・色は final にし、`==`・`synchronized`・`identityHashCode` に依らない。値クラスが正式になったときに、そのまま移せる。Vector API は incubator の間は使わない。
- **脱 LWJGL の理由は速さではない**　窓の自由度、動く OS、同梱のネイティブが 0 であること、書体の解析の安全のため。重い動画の復号は OS に任せ、H.264 や VP9 の純 Java の復号器は作らない。

<a id="api-style"></a>

### 1.3 Java で画面を書く API の方針

JavaScript を持たないので、画面の振る舞いは Java で書く。目標は「始めるのは簡単で、極めると奥が深い」API。P5b と P8f はこの 7 つで判断する。

1. **道具は最初から最後まで同じ**。初心者向けと上級者向けで API を分けない。
2. **奥行きは組み合わせから出す**。新しい機能は、先に下の 4 つの部品で書けないかを問い、書けるなら API を足さない。
3. **標準の部品は公開 API だけで作る**。エンジンの中だけの近道を置かない。
4. **どの段にも下へ降りる道を残す**。型付きの CSS → 文字列、部品 → `ref` で取る `Element`、全体 → `View`。
5. **名前は HTML・CSS・Web API にそろえる**。
6. **魔法と儀式を置かない**。依存は引数で明示する。アノテーション処理・コード生成・設定ファイルが無くても動く。
7. **教えるエラーを出す**。何が起きたか、どう直すか、どの行か（例:「`#count` が見つからない。似た id: `counter`（catalog.html:12）」）。

| 部品 | 今の型（`ui` パッケージ） | 役割 |
| --- | --- | --- |
| 値 | `Signal`・`WritableSignal`。`Signals.signal`・`computed`・`effect`・`batch` | 値と購読。依存は引数で渡す |
| 寿命 | `UI.render` が返す `Mount` と、その内側の範囲 | 部分木を外すと、中の購読と受け手も外れる |
| 働きかけ | `Prop`（`UI.on`・`bind`・`attr`・`key`・`ref`） | 要素への 1 つの働きかけ。自作も標準と同じ資格 |
| 部品 | `VNode`（`UI.element`・`dynamic`・`text`） | 値として渡せる画面の部品 |

HTML と CSS はレイアウトとデザインに徹する。新しい機能は Java の API として出し、エンジン独自の CSS のプロパティ・属性・要素を足さない（本編の決定 CH）。

<a id="priority"></a>

## 2. 優先順位表

本書の唯一の表。本編の段が先で、「前提なし」の段だけは並行して進めてよい。

| 順 | 段 | 中身 | 前提 | 完了の条件 |
| ---: | --- | --- | --- | --- |
| 1 | [P7a](#p7) | Chrome 以外の相手との比較。メモリの測り方をそろえる | なし | 比の行列が 3 回の中央値で ±15% 以内に再現する |
| 2 | [P7f ②](#p7) | 平行移動・倍率・無関係な兄弟で結果が変わらないことを、乱数の文書で確かめる | なし | 全ての性質が緑 |
| 3 | [P1b・P1d](#p1) | 起動の短縮の判定、JVM の既定、画像を表示の大きさで復号 | なし | 起動 200 ms 以下。書体と画像を含む文書のヒープと RSS を §4 に置く |
| 4 | [P5a](#p5) | アクセシビリティ | 本編 M6 | 見本の業務画面を、3 つの OS のスクリーンリーダーで操作できる |
| 5 | [P5b](#p5) | 状態と部品のモデルの仕上げ | 本編 M6 | 書き心地の 4 課題を置き、標準の部品が公開 API だけで書けている |
| 6 | [P8f・P8a](#p8) | 開発ツールとホットリロード | P5b-0（済） | F12 で部品の木と状態を見て書き換えられる |
| 7 | [P5c-0・P5c](#p5) | 画面の外のレイアウトを省く。仮想化した一覧・表・木、日付、分割の部品 | 本編 M6 | 10 万行の表のスクロールで 144 Hz |
| 8 | [P1c](#p1) | 文書のビルド時コンパイル、Native Image、シェーダの事前コンパイル | 本編 M6 | `showcase` を開く 2.6 ms 以下 |
| 9 | [P2](#p2) | 再スタイルとレイアウトの並列化 | 本編 M6 | ワーカー 2 本で 1 スレッドの 0.75 倍以下 |
| 10 | [P5e・P5h](#p5) | 複雑な文字体系と書体の機能、`shape-outside` などの未実装の CSS、`<object>` での HTML の埋め込み | 本編 M6 | 該当する WPT と参照の画像を基準に足す |
| 11 | [P5g](#p5) | UA の影の木で作るフォーム部品 | Shadow DOM | 部品専用の描画のコード 0 |
| 12 | [P3・P5d](#p3) | X11・macOS・Metal・ハードウェアの復号、OS との統合 | 本編 M6。macOS は環境 | 窓と描画の組み合わせの試験が全て合格 |
| 13 | [P5f・P8b・P8d・P8e](#p8) | 比較の公開、文書のサイト、見本アプリ、保守の体制 | 本編 M6 | 見本アプリ 3 本を文書の手順だけで作れる |
| 14 | [P7d・P7e](#p7) | スクリプトで組む reftest の前処理、UI のよくある形の組 | 本編 M6 | 一覧を固定し、後退を見張る |
| 15 | [P7g](#p7g) | JavaScript を使う WPT の対象を広げる | ほかの段の後 | 版ごとの一覧を固定し、CI で後退を見張る |

P5 の中の順（P5a → P5b → P5c → P5d）と、P7g を最後にすることは、以前からの決定。P5e・P5f・P5h は並行して進めてよい。

<a id="tracks"></a>

## 3. 各段の手順と完了条件

### 3.1 性能（P1・P2）

<a id="p1"></a>

#### P1 起動・開く時間・プロセスのメモリ

**今の値**　`showcase` を開いて最初のフレームまで、JDK 21 / 25 / 25 と AOT で 477 / 421 / 202 ms（OS の書体。2026-11-30）。低性能 PC でプロセスの最初の 1 回は 1.0〜1.5 秒（Chrome は 0.10〜0.24 秒）。温まった JVM で開く時間は 4.35 ms（GL・OS の書体）。

| 段 | 内容 | 完了条件 | 状態 |
| --- | --- | --- | --- |
| P1a | 書体の目録をディスクに置き、起動ごとの全走査をやめた。書体の読み込み 243 → 24 ms | — | 完了 |
| P1b | 計測の道具 `:core:coldStartAb` で、AOT キャッシュ（JEP 483）を使う単体アプリの起動を今の版で測り直し、足りない分の内訳を出す。低性能 PC でも測る。動かし始めて約 1 秒（600 フレームの後）の CPU 時間も、JIT のコンパイルの内訳を出す（どちらも Chrome 比で未達。600 フレームの後は、比べられる 65 場面のうち 25 が 1.15 倍を超える〈2026-12-30〉。本編の[決定 DW](ENGINE_REARCHITECTURE_PLAN.md#decisions)）。Java の下限かどうかは、この内訳を見て判断する | 開発機で 200 ms 以下。低性能 PC と、最初の約 1 秒の目標は、内訳を見て決める | 道具は済み |
| P1c-1 | **文書のビルド時コンパイル**　HTML と CSS を、解析済みの DOM・選択子の索引・シートの二進形式にする。実行時のパーサも同じ形式を出し、経路を 1 本にする。入力の形式であって記憶ではないので、本編 §2.3 の表には足さない | 書き出して読み戻した DOM と画素が一致 | 未着手 |
| P1c-2 | **Native Image の単体アプリ**　スパイクで起動・RSS・温まった後の性能を JIT 版と交互に比べ、配るかを決める。MOD は対象外 | 採否と目標の値を §4 に書く | 未着手 |
| P1c-3 | **シェーダの事前コンパイル**　GL の program binary と Vulkan の pipeline cache を保存する。装置とドライバーの版が違えば使わない | 2 回目以降の起動でシェーダのコンパイル 0 | 未着手 |
| P1d ② | 単体アプリの JVM の既定（Compact Object Headers、GC、ヒープの大きさ）を、ヒープの内訳と RSS の交互の比較で決める | 採った設定と差を §4 に置く | 未着手 |
| P1d ④ | **画像を表示の大きさで復号する**　使う大きさ（DPR 込み）へ縮めながら復号し、元の大きさの画素を持たない。大きさが変わったら復号し直す | 画像を含む文書の RSS が下がり、画素の基準が変わらない | 未着手 |

P1c 全体の目標は、`showcase` を開く時間を温まった JVM・GL・OS の書体で 2.6 ms 以下にすること。

<a id="p2"></a>

#### P2 再スタイルとレイアウトの並列化

**前提**　不変の断片とシーン、`PropertyTrees`、論理と描画のスレッドの境界（本編の M3d・M3f・M4 で完了）。全要素の再スタイルでは、並列にできる箱の木とレイアウトが 1 フレームの約 8 割を占める。作業スレッドの池 `LayoutTaskPool` は既にあるが、今使うのは CPU の描画だけ。

1. **再スタイル**　部分木ごとに仕事を奪い合って解き、不変の `Style` の群を `==` で共有する。
2. **レイアウト**　独立した整形文脈（BFC・flex や grid の項目）を `LayoutTaskPool` で並べて解く。
3. **描画のスレッドで進めるスクロール**（任意）　受け手のある入力まで描画の側で受けるもの。スクロールの減速を描画の側で進めるのは本編の [M9-6](ENGINE_REARCHITECTURE_PLAN.md#m9-6) で済んだので、残る遅れを測ってから要否を決める。

コアを分け合うホストを考え、ワーカー 1〜2 本の値を主に見る。

**完了条件**　`varied-list-2000` の文字の大きさの変更で、同じ実行の 1 スレッドとの比がワーカー 2 本で 0.75 倍以下、4 本で 0.6 倍以下。基準の仕事との比で 1 スレッド 4.6 以下、2 本 3.4 以下、4 本 2.8 以下。`voidwave` を開く時間は基準の仕事の 1.9 倍以下（GL・描画込み）。何本で解いても、断片と画素が 1 スレッドの結果と一致する。

<a id="p3"></a>

### 3.2 ホスト（P3）

Windows の Win32、Linux の Wayland、GL と Vulkan の FFM、動画と音は、本編の M6 で入れた。残りは GA まで凍結する。X11 だけの環境と macOS の窓は、それまで `:core-lwjgl` の GLFW で開く。

| 段 | 内容 | 前提 |
| --- | --- | --- |
| P3b-3 | **ハードウェアの復号とコピーなしの受け渡し**　Media Foundation に D3D11 を渡す。まず読み戻し、次に `WGL_NV_DX_interop2`。macOS は IOSurface | 本編 M6 |
| P3f-2 | **X11 のホストと、延期した窓の仕上げ**　X11（XIM・`_NET_WM_MOVERESIZE`）、Win32 の透ける背景と部分的な転送、Wayland の `xdg_popup`、HTML と画像のクリップボード、OS のポップアップの窓 | 本編 M6 |
| P3g | **macOS のホスト（Cocoa）**　`objc_msgSend` ほかを FFM で呼ぶ。呼び出しの部品は「使うメソッドと型の一覧」から生成し、全ての呼び出しを macOS の CI で一度は通す（型の誤りは JVM ごと落ちるため）。IME は `NSTextInputClient`、起動は `-XstartOnFirstThread`。表示はソフトウェア描画で、非推奨の GL は飛ばす。動画は VideoToolbox（AVFoundation は WebM を再生できない） | 本編 M6、macOS の環境 |
| P3h | **Metal の描画器 `:core-metal`**　RHI を Metal に対応させる。頂点は共有メモリ、表示は `CAMetalLayer`。シェーダは、ビルド時に変換した MSL を資源で持ち、OS の `newLibraryWithSource` に渡す | P3g |

**完了条件**　窓 {X11、Cocoa} × 描画 {CPU、GL、Vulkan、Metal} の試験が合格する。macOS で MP4・WebM・MP3・GIF を再生できる。ハードウェアの復号で 1080p30 の CPU 時間が上限以内。新しいホストに切り替えた OS では、同じ段で既定の窓も替える。

### 3.3 汎用のツールキットと開発体験（P5・P8）

<a id="p5"></a>

#### P5 JavaFX と並ぶ UI 基盤へ

| 段 | 内容 | 前提 |
| --- | --- | --- |
| P5a | **アクセシビリティ**　DOM と ARIA から、役割・名前・状態の不変の木を作る。それを Windows UI Automation・AT-SPI・NSAccessibility へ出す | 木: 本編 M6。OS へ出す部分: その OS の窓のホスト |
| P5b | **状態と部品のモデルの仕上げ**　行ごとの状態を持つ一覧、時計に結んだタイマー、上の部品から下へ値を渡す口、裏のスレッドで読んで UI のスレッドで反映する口、自作の `Signal`、`Object...` を型付きにするかの採否、`id` と種別の食い違いを教えるエラー | 本編 M6 |
| P5c-0 | **画面の外のレイアウトを省く**　`content-visibility: auto` は、今は描画と当たり判定だけを省く。レイアウトも省き、`contain-intrinsic-size` か最後に測った大きさを置く | 本編 M6 |
| P5c | **高機能の部品**　仮想化した一覧・表・木、日付の選択、分割した枠 | P5b・P5c-0 |
| P5d | **OS との統合**　OS のメニュー、ファイルのダイアログ、OS の窓のポップアップ（アプリの間の文字とファイルのドラッグは M6f-3G で済み）。Swing と JavaFX のアプリへ埋め込む部品（AWT）の要否もここで決める | P3 |
| P5e | **複雑な文字体系**　アラビア文字の語の中の形、インド系文字の並べ替えなど、文字体系ごとの成形。入口は `OtShaper#scriptOf` の札で分けてあり、今は既定の成形だけを持つ（GSUB・GPOS・可変書体・COLR・CBDT は実装済み）。ほかに `smcp` の無い書体での `small-caps` の合成、SVG の字形、可変書体の `wdth` 軸、代わりの書体の選び方の棚卸し | 本編 M6 |
| P5f | **比較と公開**　同じ画面を JavaFX と Compose Desktop でも作り、起動・保持ヒープ・フレームの時間を交互に測って公開する。道具は P7a と共有する | 本編 M6 |
| P5g | **Shadow DOM と、影の木で作るフォーム部品**　① 影の木・スロット・スタイルの範囲・事象の付け替えを Web 標準の API で入れる。② `input`・`select`・`textarea`・`progress`・`meter` を、UA の影の木と `ua.css` の普通の箱で作り、部品ごとの描画の関数を消す（決定 DM） | 本編 M6 |
| P5h | **CSS と HTML の未実装の機能**　css-shapes（`shape-outside`。段 2 の 202 件）、css-text-decor の未実装のプロパティ、`<object>` での HTML の埋め込み（段 1 の 24 件） | 本編 M6 |

**P5b の判定**　カウンター、TodoMVC、入力の検査つきのフォーム、ゲームの HUD の 4 課題を、見本を兼ねた試験として置く。使う概念の数と行数を §4 に記録し、悪化を見張る。

**P5c-0 の作り方**　どこが見えているかはスクロールの量で決まるので、レイアウトの鍵には入れず、見える・見えないの切り替わりを `ChangeLedger` から入れる。見える帯の決め方は、シーンの窓と同じものを使う。8,000 行の文書を開く時間の上限はスパイクで決め、css-contain の WPT を基準に足す。

**P5g の判定**　部品専用の描画のコードが 0。css-ui と html/rendering の WPT の該当分を基準に足す。影の木で増える節の分を内訳で見積もってから、部品の多い文書の開く時間とヒープの上限を置く。

**P5 の完了条件**　フォーム・表・木・メニュー・ダイアログのある業務アプリの見本を、Windows・macOS・Linux のスクリーンリーダーで操作できる。JavaFX・Compose との比較の表を公開している。

<a id="p8"></a>

#### P8 開発体験と信頼

| 段 | 内容 | 状態 |
| --- | --- | --- |
| P8a | **ホットリロード**　HTML と CSS を保存すると、開いているビューの文書を差し替える。ファイルを見張るのはホストの側で、変更は `ChangeLedger` から入れる | 未着手 |
| P8b | 文書のサイト、チュートリアル、JavaFX・Swing からの移行の案内、独自タグの一覧（IDE の補完に使える形） | 未着手 |
| P8d | 見本アプリ 3 本（業務フォーム・ゲームの HUD・3D のパネル）と、採用の事例 | 未着手 |
| P8e | 協力者の受け入れと運営の形 | 未着手 |
| P8f-1 | F12 の部品のタブ。部品の木、範囲の中の状態の一覧と書き換え、作り直しの理由、値ごとの購読の数 | 未着手 |
| P8f-2 | ソースへ飛ぶ。部品と値を作った場所を `StackWalker` で記録し、`(App.java:161)` の形で出す | 未着手 |
| P8f-3 | 状態を保った描き直し。根から全ての範囲を描き直し、HotSwap と組む | 未着手 |
| P8f-4 | 例外を画面に重ねて示し、ソースへ飛べるようにする | 未着手 |
| P8f-5 | 部品の見本の一覧。テーマ・大きさ・状態を切り替えて見る | 未着手 |
| P8f-6a・8a〜8h | 時刻を注入する面 `manualTime()` と、前後の版の比較の道具（下） | 完了 |
| P8f-6b | `getByText(…).click()` のような問い合わせで部品を試す道具。6a の面の上に置く | 未着手 |
| P8f-7 | HTML の `id` から型付きの束を生成する（任意）。先に P5b の種別の照合で足りるかを見る | 未着手 |
| P8f-9 | 要素ごとの描画の費用をインスペクタで見せる。点線・画像・`backdrop-filter`・大きいぼかし・3D・GPU の命令の数まで式を広げる | 未着手 |

**守ること**　開発ツールの記録は、開発モードのときだけ、ビューの中に持つ。描くフレームの費用には入れない。

**前後の版の比較の道具（完了）**　公開 API `testing` にある。2 つの版に同じ時刻つきの入力を流し、層（DOM の形・規則・計算済みのスタイル・位置・画素）ごとに、違いが最初に現れた時刻と直前の入力を返す。

| 型 | 役割 |
| --- | --- |
| `UiCase`・`InputScript`・`Sampling` | 版、時刻つきの入力、標本の時刻 |
| `UiDiff`・`UiRules` | 同時に流した 2 つの版の比較。規則の層は `@keyframes` の中の変更も名指しする |
| `UiBaseline` | 前の版の全ての標本をテキストのファイルに書き、コミットをまたいで比べる。画素は面に書体を渡したときに OS をまたいで一致する |
| `UiReport` | 時間の帯と、前・後・差の画像を HTML にする |
| `UiSweep` | 1 つの入力の時刻を動かし、違いの出る時刻の範囲を探す |
| `UiWatch`（`:core:runUiWatch`） | HTML・CSS・Java の配線を保存するたびに比べ直す |

分かっている欠け: 1 つの要素が動かす `animation` は 1 つだけ（`@keyframes` のある最後の名前）で、キーフレームの `transform` の中の `var()` は置き換えない。段に書いた緩急は本編の [M9-3B](ENGINE_REARCHITECTURE_PLAN.md#m9-3b) で効くようになった。

**P8 の完了条件**　見本アプリ 3 本を文書の手順だけで作れる。F12 で部品の木と状態を見て書き換えられる。

<a id="p6"></a>

### 3.4 3D（P6）

**決定**　HTML と CSS は、3D を映す窓と UI を配置する。世界は Java が持つ。公開する専用のタグは、公式の拡張が登録する `<viewport-3d>` 1 つだけ。世界の寿命と映す窓の寿命を分け、同じ世界を何枚の窓でも映せる。

**結果**（2026-12-24）　P6a〜P6e を終えた。掘って集めて作って置けるボクセルの世界に、HUD・持ち物・工作・メニュー・3D の中のフォームを載せた見本 `demo.voxel` が、Minecraft の中で 144 fps を保つ。UI と 3D が描画のスレッドで使う時間は、どの場面でも p95 2.5 ms 以下。

**MOD への取り込み**　rc.11 の公開の後に済ませた（2026-12-26。手順と結果は本編の [M6a-16](ENGINE_REARCHITECTURE_PLAN.md#m6a-16)）。

**MOD の要望から足した段**　[P6f](#p6f)（材質・テクスチャ・霧の設定と GL の命令の費用）と [P6g](#p6g)（表示の値のままの計算と光の表）。どちらも済んだ。MOD の要望の採否は、本編の [§1.5](ENGINE_REARCHITECTURE_PLAN.md#mod-requests)。

<a id="p6-api"></a>

#### 書き方

```html
<viewport-3d id="main"></viewport-3d>
<viewport-3d id="map"></viewport-3d>
```

```java
// ビューの組み立てで .extension(OfficialExtensions.scene3d()) を渡し、論理のスレッドで組む。
Scene3D engine = view.extensions().require(Scene3D.class);
Scene scene = engine.createScene();
Mesh player = scene.createMesh(scene.createBoxGeometry(1, 1, 1),
                               scene.createMaterial().setColor(0x2299ff));
scene.add(player);
scene.add(scene.createAmbientLight(0xffffff, 1));

PerspectiveCamera eye = scene.createPerspectiveCamera(70, 0.1, 1000);
eye.setPosition(0, 2, 5);
eye.lookAt(0, 0, 0);
Viewport3D main = engine.viewport("main").orElseThrow();
main.setScene(scene);
main.setCamera(eye);

OrthographicCamera overhead = scene.createOrthographicCamera(40, 0.1, 1000);
overhead.setPosition(0, 40, 1);
overhead.lookAt(0, 0, 0);
Viewport3D map = engine.viewport("map").orElseThrow();
map.setScene(scene);          // 同じ世界を別の視点で映す
map.setCamera(overhead);
```

Java だけで組むなら `engine.createViewport()` で窓を作り、`getElement()` を文書へ足す（`engine.mount(container)` は両方を行う）。HUD は普通の HTML と CSS を窓に重ね、深度を持つ UI だけを板 `Scene#createPanel` にする。モデルは `loadGltf`、当たりは `viewport.pick` か `Raycaster` を使う。

```java
// 遠くでちらつかない絵の表と、動く絵（水面は 1 枚だけを書き換える）
TextureAtlas atlas = new TextureAtlas(16, 64, 2);      // 1/2・1/4 に縮めた画像も持つ
int water = atlas.add(frames[0]);
Texture tiles = atlas.createTexture(scene).withFilter(TextureFilter.NEAREST);
atlas.update(tiles, water, frames[1]);

Material crack = scene.createMaterial().setMap(cracks) // 掘っている面に重ねるひび
        .setBlending(Blending.MULTIPLY).setUnlit(true).setPolygonOffset(-1, -1);
Material flame = scene.createMaterial().setMap(fire).setBlending(Blending.ADDITIVE).setUnlit(true);
scene.setFog(0xc0d8ff, 96, 128, FogShape.CYLINDER);    // 水平の遠さで消える

// Minecraft と同じ色にする: 表示の値のまま計算し、頂点の光で 16×16 の表を引く
scene.setWorkingColorSpace(ColorSpace.SRGB);
Texture light = scene.createTexture(16, 16, lightTable); // 横がブロックの光、縦が空の光
Material ground = scene.createMaterial().setMap(tiles).setUnlit(true).setLightMap(light);
light.update(0, 0, 16, 16, nightTable);                // 時刻が変わったら、表だけを書き換える
```

<a id="p6-contract"></a>

#### 持ち主と寿命

| 対象 | 持つもの | 終わり方 |
| --- | --- | --- |
| `Scene3D`（ビューのサービス） | 同じビューの世界と窓の対応。別のビューの物は受け付けない | ビューの終わりに、残る購読と資源を回収する |
| `Scene` | 物・形・材質・光・骨・動き・背景・霧 | `dispose()`、文書の交換、ビューの終わり。描画の側が写しを読み終えてから資源を放す |
| `Texture`（世界の画像） | 画素の写しと、描画の側の GPU のテクスチャ | `dispose()`（使う材質からも外れ、読み終えたら放す。後から使うと `IllegalStateException`）か、世界の終わり。捨てずに使わなくなったものは、しばらく描かれなければ放す |
| `Viewport3D` | 要素、世界とカメラへの参照、寸法、MSAA・Bloom・露出・操作、描画先 | 要素を外すと、この窓の入力と描画先だけを放す。同じ要素を戻せば、設定ごと続く |
| `Panel3D` | 世界の中の板と、その中の HTML | 要素を外すか `dispose()` で終わる。窓を 1 枚閉じても、ほかの窓では操作できる |

- 窓が 1 枚も無くても、世界は生きて時計も進む。1 つの世界の動きは、窓の数によらず 1 フレームに 1 回だけ進む。
- 別の世界に替えると、カメラは窓の既定のカメラへ戻る。
- 板の CSS の基準の大きさはビューの大きさで、映す窓の大きさによらない。板の中に置いた窓は、入れ子の板を映さない。
- 物への事象は、物 → 親 → 世界 → 窓の要素 → DOM と伝わる。受け手は `Object3DEvent#getViewport` で窓を知る。
- 物の姿勢や材質を DOM の属性で変える口は作らない。DOM と Java の両方から書けると、どちらが新しいかが決まらないため（以前のタグ `<scene-3d>`・`<mesh-3d>` ほかは削除し、`RemovedTypesGuardTest` が見張る）。

<a id="p6-mechanism"></a>

#### 中の仕組み

| 部分 | 形 |
| --- | --- |
| 世界の写し | `Scene3DWorld` の変更は、写しの後の最初の 1 回だけ `ChangeLedger#appendViewport` に届く。文書は組み直さない。`Scene3DSnapshot` は 64 個ごとの塊のうち、変わった塊だけを作り直す。窓の写し `ViewportSnapshot` はカメラだけを添えて、同じ世界の写しを共有する |
| 形の置き場 | `GeometryPool` が頂点（40 B）と添字を direct buffer のページに置く。書き換えた形は空いた区間へ書き、古い区間は描画の側が読み終えてから使い回す。変わった形だけを GPU へ送る |
| 期限の切れた写し | `MeshBuffers#pin` は、読めない写しを最新で代えない。そのフレームは描かず、前の絵を保つ |
| 描画 | GL と Vulkan が同じ計画と固定のシェーダを使う。照明・合成・霧は、世界が選んだ計算の値（`WorkingColor`。既定は線形）で行い、最後の 1 パスで露出とトーンマップを掛けて表示の色にする。影は、最初の平行な光の 1 枚 |
| 当たり | 境界箱の木 `BoxTree3D` は、動いた箱と祖先だけを直す。作り直すのは、物が増減したときと、箱の表面積の和が 2 倍を超えたとき |
| 板 | 中の HTML は独立に組んだ層になる。CPU の画素へ変わった範囲だけを描き、その範囲だけをテクスチャへ送る。何枚の窓で見えても、組むのと描くのは 1 度 |
| 板の入力 | 画面の点と板の点は、1 つの射影の対応 `PanelProjection` で移す。文字の編集・IME・一覧・スクロールは、移した後に普段と同じコードを通る |
| ゲームの入力 | W3C Pointer Lock の形。捕捉の間は、移動・ボタン・ホイールが捕捉した要素へ直に届く |
| 描く設定 | 材質の合成・奥行き・書き方は `DrawState` 1 つにまとめ、1 つの組が 1 つのパイプラインになる。GL の装置は、開いているパスで前の命令から変わった物だけを設定し（`GlPassState`。パスを開くたびに忘れる）、プログラムは設定の違うパイプラインで分け合う |
| テクスチャ | 書き換えても替わらない持ち場 `TextureSlot` と、その時の中身の不変の版 `Texture3D` に分ける。書き換えは、触れた 32×32 の升目だけを写した新しい版を作り、替わった升目だけを GPU へ送る（`TexelGrid`）。初めての書き換えは、升目に分けるため全体を 1 度送る |
| 骨と動き | 骨の番号と重みは別のページに置く。GPU と CPU が同じ式 `SkinRange#move` で動かす。動きの時刻は利用者が `AnimationMixer#update` へ渡す |

**守る制約**　Java 21 と配布物の依存 0。新しい機能は GL と Vulkan に同じ段で入れる。CPU の描画は、基本の材質での許容差つきの一致を保つだけにする。固定のシェーダを共用し、中間表現から複数の言語のシェーダを作る仕組みは入れない。Three.js の公式の例との画素の比較で合否を決めない。

#### 実測

Minecraft（NeoForge 1.21.1・GL・1280×720・約 200 塊・上限 144 fps・RTX 3070 Ti）で、描画のスレッドで Bulix が使った時間。単位は ms で、中央値 / p95。

| 場面 | 3D あり | 3D なし |
| --- | ---: | ---: |
| 読み込み | 1.47 / 2.46 | 0.53 / 0.79 |
| 歩く・掘る・置く | 1.38 / 1.64 | 0.48 / 0.64 |
| 持ち物 | 1.83 / 2.29 | 0.98 / 1.27 |
| 看板に IME で書く | 1.32 / 1.75 | 0.46 / 0.61 |

- **上限**　この場面で p95 3.5 ms（144 Hz の 1 フレームの半分）。1920×1009 では持ち物が 4.0 ms になった。この大きさの上限と、低性能 PC の値は決めていない。
- **1 万個のうち 1 個が動く描画**　Vulkan 0.592 ms（前の版と交互に測った値）。別の日の比較では、Bulix 1.870 ms、Three.js の Mesh 14.185 ms、InstancedMesh 0.220 ms。
- **レイ 1 本**（1 個動かした直後）　0.0056 ms（直す前は 2.642 ms）。
- **GL の命令**　400 命令の描画が 0.55 ms（[P6f](#p6f) の前は 2.68。Vulkan は 0.57 前後）。
- **確保**　変わらない 3D を描くフレームで、GL 16 B、Vulkan 1.4 KB。命令の数によらない。動く写しは使い回さず、場面全体で 1 フレーム約 15 KB。

測った条件と全ての表は [記録 19](archive/19_engine_3d_plan_p6.md#measurements)。回し直しは `:core-desktop:voxelBench`、見本は `:core-desktop:runVoxel`。

<a id="p6-limits"></a>

#### 制限と、見送ったもの

| 分野 | 制限 |
| --- | --- |
| 遅いフレーム | 最初に世界を映すフレームと、板の絵の細かさの段が替わるフレームは、1 フレームの予算を超える（後者は 8〜19 ms） |
| 影 | GPU で描くときだけで、1 灯・1 枚。透ける物は影を落とさない |
| 材質 | テクスチャは色だけ。法線の絵、環境の光、線と点が無い。平行な光は 1 灯。1 つの形の中の半透明の三角形は並べ替えない |
| 合成 | 掛け算は、先に描いた物にだけ効き、場面の背景と窓の後ろの文書の色は変えない。背景が透ける窓では、足し算は文書の色へ足せず、光の強さの分だけ不透明な色として重なる |
| 奥行き | 同じ組の中の透けない物を描く順は決めていない（同じ面に重ねる物は `setPolygonOffset` でずらす）。色を書かない物が隠せるのは、後に描く透ける物だけ |
| CPU の描画 | 縮めた画像の段の選び方と奥行きのずらしは、GPU の装置の計算の近似。[P6f](#p6f) の試験の場面では、GL との差が 12 階調を超える画素が場面ごとに 40 以下 |
| 動き | glTF のモーフと、動きの終わりの通知が無い。骨で動くモデルは、読むたびに形も持つ |
| 板 | 中の HTML は CPU の画素なので、要素の描き手が GPU のテクスチャを返しても描かれない。トーンマップが板の色にも掛かる。板の中のモーダルの `dialog` と `popover` は、頁の Top Layer に出る。交差する板どうしは中心の距離で並べる |
| 確かめていない所 | Wayland での実機のマウスの捕捉、低性能の機械、Minecraft の中の Vulkan（MOD は GL で描く） |

| 見送ったもの | 入れる条件 |
| --- | --- |
| `InstancedMesh` | 数万個を並べる場面が出たら。1 万個での利得は約 0.5 ms |
| 頂点の範囲だけの更新 | 塊より細かい単位で、毎フレーム書き直す場面が出たら。今は 2,304 頂点の書き直しが 0.024 ms |
| `Sphere`・`Plane`・`Frustum` などの型、ワールドの回転と拡大の分解 | 使う例が出たら |
| ホストの GPU のテクスチャを材質に貼る | `HostDrawing.texture` と約束をそろえられない。寿命の約束は「そのフレームを描き終えるまで」だが、3D は世界の写しを何枚もの窓とフレームで読む。約束の形式は線形に直らない `RGBA8` の 1 段なので、既定の世界では画素の間の色がほかの画像と違い、縮めた画像も使えない。CPU では描けない。今の代わりは `Texture#update`。毎フレーム全体が変わる大きな絵で、画素を送る費用が問題になる場面が出たら、寿命の約束から決め直す |
| 独自のシェーダ、描画先の直接の制御 | 事例（MOD の発光の輪郭とポータル）は出たが、2026-12-26 に見送った。Vulkan のシェーダはビルド時に SPIR-V へ変換し、配布物に変換器を入れないので、利用者のシェーダを実行時に受けられない。物の輪郭を光らせるなどの使い道が増えたら、固定のシェーダの機能として検討する |
| 形の部分的な木への挿入 | 毎フレーム物が増減する場面が出たら。今は 1 万個で、最初のレイに 3.2 ms かかる |

<a id="p6f"></a>

#### P6f　材質・テクスチャ・霧の設定と、GL の命令の費用

**完了**（2026-12-27）。Minecraft のような場面で足りなかった設定を、Three.js の名前にそろえて足した。固定のシェーダのまま、CPU・GL・Vulkan が同じ式で描く。

| 足した物 | 口 | 決めたこと |
| --- | --- | --- |
| 合成 | `Material#setBlending`（`Blending`: `NORMAL`・`ADDITIVE`・`MULTIPLY`） | 普通でない合成は、`setTransparent` に依らず透ける物として描く。霧の中では、足す物は 0 へ、掛ける物は 1 へ寄せて消す |
| 奥行きの比べ方 | `setDepthFunc`（`DepthFunc` の 8 種） | 既定を「より手前」から `LESS_EQUAL` に変えた。同じ面に後から描いた絵が見える |
| 奥行きのずらし | `setPolygonOffset(factor, units)` | 0・0 ならずらさない。有効にする口は別に置かない |
| 奥行きと色の書き方 | `setDepthWrite`・`setColorWrite` | 書き方を決めるまでは、透ける物だけが奥行きを書かない。色を書かない物は影を落とす |
| 光る色に頂点の色を掛ける | `setEmissiveVertexColors` | 既定は掛けない |
| ミップマップ | `Texture#withMipmaps(levels)`、`new TextureAtlas(大きさ, 数, levels)` | 線形の光の量で平均し、透明な画素の色を混ぜない。表は絵の周りを 2^levels 画素ずつ伸ばす |
| テクスチャの一部の更新 | `Texture#update(x, y, 幅, 高さ, argb)`、`TextureAtlas#update` | 描いている途中のフレームは前の中身のまま。縮めた画像も合わせる |
| 霧の形 | `Scene#setFog(…, FogShape)`（`SPHERE`・`CYLINDER`） | 円筒は、水平の距離と高さの差の大きい方。正投影のカメラは形に依らず奥行き |

装置の契約 `platform.gpu` は、`PipelineDesc` の合成（`BlendOp`）・比べ方（`CompareOp`）・色の書き方、`TextureDesc` の段の数、`GpuFrame#upload` の段、`GpuPass#depthBias` が増えた。自分で装置を実装したものは直さないと使えない（公式の 2 つのほかには無い）。

**結果**

- 期待する色を式で決めた場面の全てで、CPU・GL・Vulkan が式と 1 階調以内。GL と Vulkan の画素の差は、GPU では 0（`SceneMaterialTest`・`GlSceneMaterialTest`・`VkSceneMaterialTest`）。CPU で動く Mesa の OpenGL（Linux の CI）だけは、縮めた画像の段の選び方が近似なので、段の間を混ぜる場面で 4 階調まで違う。
- 今までの口だけの 24 場面（計 96 万画素）を段の前の版と比べた差は、CPU 0・GL 5・Vulkan 33 画素。`DepthFunc.LESS` を明示すると 0 になるので、奥行きの既定を変えた分だけ。
- GL の 400 命令の描画は 2.68 → 0.55 ms（交互に 3 回ずつの中央値）。Vulkan は 0.57 ms 前後で変わらない。命令を増やしても、1 フレームの確保は増えない。
- 途中で、GL のホストが入れたままの奥行きのずらし（`GL_POLYGON_OFFSET_FILL`）が 3D に効いて場面が消える、古い不具合を直した。

<a id="p6g"></a>

#### P6g　表示の値のままの計算、光の表、ホストのテクスチャ

**完了**（2026-12-27）。3 つのうち 2 つを足し、ホストのテクスチャは見送った（理由は [制限の表](#p6-limits)）。

| 足した物 | 口 | 決めたこと |
| --- | --- | --- |
| 表示の値のままの計算 | `Scene#setWorkingColorSpace`（`ColorSpace`: `LINEAR_SRGB`〔既定〕・`SRGB`） | 名前は Three.js の `workingColorSpace` から。材質・頂点・画像・光・霧・背景・板の色を、線形へ直さずに計算する。後から変えられる（使っている画像を GPU へ送り直す） |
| 光の表 | `Material#setLightMap(Texture)` | 頂点の `light` で引く。横がブロックの光、縦が空の光で、0 と 1 が端の画素の中心。ライトを受ける材質では、環境光とブロックの光の代わりになる。受けない材質では、基本の色に掛ける。頂点は 40 B のまま |

- **トーンマップと露出**　どちらの設定でも、線形の光の量に掛ける。`SRGB` の世界では、掛ける前に線形へ直す。どちらも初めの値なら直さず、計算した値のまま出す。
- **Bloom**　しきい値とにじみは、選んだ値で計算する。Bloom のある窓だけ ACES が既定になる規則は変えない。
- **板**　`SRGB` の世界では、板の半透明の色も表示の値で重なり、頁の 2D と同じ色になる。
- **縮めた画像**　どちらの設定でも、線形の光の量で平均する。設定を変えても画素を作り直さずに済む。

**中の形**　変換は、計算へ入れる所（`WorkingColor.channel`、シェーダの `efWork`、GPU の画像の形式）と、出す所（`Bloom3D.finish`、仕上げのシェーダ）だけにある。間の照明・重ね・霧・Bloom は 1 つの式で、シェーダも固定のまま。

**結果**

- 期待する色を式で決めた場面（2 つの設定 × 重ね・補間・霧・光・画像・仕上げ・光の表の 256 段）の全てで、CPU・GL・Vulkan が式と 1 階調以内。GL と Vulkan の画素の差も 1 階調以内（`SceneColorTest`・`GlSceneColorTest`・`VkSceneColorTest`）。
- 設定を選ばない 15 場面（60 万画素。材質 160 個・ライト 4 つ・霧・影・Bloom・MSAA・板）は、CPU・GL・Vulkan のどれも段の前の版と 1 画素も違わない。
- 400 命令の 1 フレームは、交互に 3 回ずつの中央値で、GL 3.19 → 3.16 ms、Vulkan 0.276 → 0.279 ms、CPU 5.30 → 5.38 ms（どれもばらつきの内側）。1 フレームの確保も増えない。

<a id="p7"></a>

### 3.5 比較と WPT（P7）

| 段 | 内容 | 状態 |
| --- | --- | --- |
| P7a | **他エンジンとの比較の行列**　Chrome（済）、Firefox、JavaFX、Compose Desktop、JavaFX の WebView・JCEF・JxBrowser（評価版の使用条件を確かめてから）、imgui-java。同じ書体・同じ大きさ・同じ変更で、1 フレームの CPU 時間、開く時間、起動、保持ヒープ、RSS と NMT、GC の停止を測る | Chrome・起動・RSS は済み |
| P7c ① | 構文と算出値の試験を WPT から表に抜き出し、Java のパーサに直接かける。`check-layout-th.js` の試験も同じ形で判定する | 完了（本編 [§4.3](ENGINE_REARCHITECTURE_PLAN.md#wpt-gates)） |
| P7d | （任意）スクリプトで DOM を組む reftest。Chrome で組んだ DOM を書き出し、静的な HTML として読ませる。画素の参照には Chrome を使わない | 未着手 |
| P7e | UI のよくある形の組（カード・ナビゲーション・フォーム・表・モーダル・縦書き・ruby）。参照の画像は、Chrome の描画を人が確かめて取り込む | 未着手 |
| P7f ② | **変わらないはずの性質の試験**　全体を平行移動しても画素が同じ、倍率 2 倍で描いて縮めると許容差の内、無関係な兄弟を足しても対象の断片が同じ。乱数の文書と変更の列にかける。増分と全体の両方が同じ誤りを返す場合を見つけられるので、`FrameOracle` を補う | 未着手 |
| P7g | JavaScript を使う WPT を広げる（下） | 最後 |

**完了条件**　比較の行列が 3 回の中央値で ±15% 以内に再現する。変わらないはずの性質が全て緑。段 1 の合格率（数えられる種類）90% 以上、その後 95%。段 2 は 70% 以上。合格の一覧を Linux の CI でも判定する。

<a id="p7g"></a>

#### P7g JavaScript を使う WPT

エンジンは JavaScript を実行しない。試験の側だけで GraalJS を動かし、公開 API を Web の名前へ束ねて、WPT の原文を走らせる。今は [代表の 7 件](../../scripts/wpt-js/src/main/resources/wpt-js/selection.tsv) を固定している。

| 部品 | 場所 |
| --- | --- |
| 実行器 | 別のビルド `scripts/wpt-js`（公開した JAR だけを読む）。タスク `:core:wptJsSmoke`、引数 `-Pwpt.root`・`-Pwpt.only`・`-Pwpt.update`・`-Pwpt.diag` |
| 束縛の元 | 対応表 `web-idl-mapping.txt` |
| 一覧 | `selection.tsv`（版・区分・参照・依存の資源・期待する小試験） |
| 無いもの | `document.write`、モジュール、`readyState`、`iframe`、`testdriver.js`、`idlharness.js`、画像と書体を待つ `load` |

1. 固定した WPT の版で、`script`・`reftest-script`・DOM を組む layout・JavaScript を使う crashtest を数え直す。
2. 走らない理由を、束縛の不足・公開 API の不足・実装の不一致に分ける。直すと走る小試験の数で順を決める。
3. 合格した原文と小試験の一覧を版ごとに固定し、CI で後退を見張る。落ちないことと、描画や DOM の合格は分けて数え、段 1・段 2 の率には足さない。

GraalJS は `dev` の試験だけで使い、配布物に入れない。

<a id="kpi"></a>

## 4. KPI

時間は交互の比較の中央値で主張する。フレームの時間・ヒープ・WPT・Chrome との比は [本編 §4](ENGINE_REARCHITECTURE_PLAN.md#gates) にあり、ここには本書の段で動かす値だけを置く。

| 軸 | 指標 | 今 | 目標 |
| --- | --- | --- | --- |
| 起動 | `showcase` を開いて最初のフレームまで（JDK 21 / 25 / 25 と AOT） | 477 / 421 / 202 ms（OS の書体）。プロセスの始まりからは 443 / 385 / 219 ms（書体なし。2026-11-30） | 200 ms 以下（P1b） |
| 起動 | プロセスの始まりから最初のフレームを CPU で描き終えるまで（JDK 21・OS の書体。`showcase` / 2,000 行の一覧） | 731 / 632 ms（2026-12-28・M9-10）。同時に測った Chrome 159 は 278 / 275 ms（GPU）で、2.64 / 2.29 倍 | P1b で決める |
| 起動 | `showcase` を開く（温まった JVM・GL・OS の書体） | 4.35 ms（2026-11-30。同じ日の Chrome 158 は 5.20 ms） | 2.6 ms 以下（P1c） |
| 起動 | 2 回目以降の起動でのシェーダのコンパイル | 未計測 | 0（P1c-3） |
| メモリ | 書体と画像を含む文書のヒープと RSS | 未計測 | 行を置き、P1d ②④ で下げる |
| 並列 | `voidwave` を開く（GL・1 スレッド。基準の仕事との比） | 3.1（17.2 ms） | 1.9 以下（P2） |
| 並列 | `varied-list-2000` の文字の大きさの変更。ワーカー 2 本 / 4 本の、1 スレッドとの比 | 未計測 | 0.75 / 0.6 以下（P2） |
| 開発体験 | 4 課題で使う概念の数と行数 | 未作成 | 置いて、悪化させない（P5b） |
| 部品 | 10 万行の表のスクロール | 部品が無い | 144 Hz（P5c） |
| 正しさ | 決定的な再生。同じ入力で分かれた結果の数 | 1 通り（244 回。2026-12-01） | 1 通りを保つ（`ManualTimeTest`） |
| 3D | Minecraft の中で UI と 3D が使う時間（1280×720） | p95 1.61〜2.46 ms | p95 3.5 ms 以下 |
| 3D | 変わらない場面を描くフレームの確保（GL / Vulkan） | 16 B / 1.4 KB。骨・影・命令の数によらない | 増えない |
| 3D | 世界の写しの確保（止まった場面 / 1 つ動く。64〜6,400 物） | 0 B / 6.6〜7.0 KB | 物の総数に比例しない（`Scene3DWorldTest`） |
| 3D | 形の書き換え 1 回 / 変わらない板 1 枚の確保 | 832〜912 B / 640 B | 頂点の数と板の大きさによらない |
| 3D | 描画の一致 | GL と Vulkan の差 0。CPU とは許容差つき（差の平均 0.5 未満） | 維持（`VkScene3DParityTest`・`Scene3DSoftwareParityTest`） |

3D の不変条件（木の当たりと総当たりの一致、部分だけ作り直した写しと最初から組んだ写しの一致、板の中の操作と頁に置いた同じ HTML の一致）は、`Raycaster3DTest`・`Scene3DWorldTest`・`ScenePanelInputTest` が見張る。

<a id="rules"></a>

## 5. 本書に固有の規則

[本編の §5](ENGINE_REARCHITECTURE_PLAN.md#rules) をそのまま使い、次を足す。

1. **Java の版**　MOD が使うモジュールは `--release 21` を保つ（[§1.2](#pure-java)）。
2. **OS を呼ぶ口の実装は 2 つまで**　各 OS の呼び方は Java 21 で 1 度だけ書き、口（`GlApi`・`NativeCall`）の実装は、LWJGL か JNA を使うものと FFM のものに限る。3 つ目の実装・切り替えのフラグ・代わりの経路を足さない。
3. **呼び出しの部品は生成物**　GL・Vulkan・Wayland・Objective-C の部品は、Khronos の XML などの一覧から生成し、手で直さない。
4. **ホストの切り替えは OS ごとに 1 段で行う**　同じ段で既定の窓も替える。`:core-lwjgl` の GLFW の窓は、口の実装の 1 つとして残してよい。
5. **3D は GPU が主**　新しい機能は GL と Vulkan に同じ段で入れる。CPU は基本の材質の一致を保つだけにする。CI で走らない GPU の分は、不変条件の試験と、手元の参照の画像で守る。
6. **重い処理は先にスパイク**　上限を決めてから着手する。
7. **他エンジンは物差しで、合否の基準にしない**　Chrome を使うのは、比較（P7a・3D の計測）、WPT の前処理（P7d）、人が確かめて取り込む参照の画像（P7e）だけ。Chrome の出力と項目ごとに一致させる番人は作らない。
8. **Java の API は 4 つの部品の組み合わせで足す**（[§1.3](#api-style)）　標準の部品は公開 API だけで作る。
9. **依存は配布物に入れない**　JavaScript のエンジン・Node・Chrome・JavaFX・Python・Jazzer・見本の動画を使う検証は、全てを持つ枝 `dev` に置く。
10. **HTML と CSS に機能のための独自の印を足さない**　3D も、映す窓 `<viewport-3d>` だけを登録する。
11. **機能を足したら、必ず鍵を見直す**　本書の全ての段で、[本編の §2.3 の手順](ENGINE_REARCHITECTURE_PLAN.md#key-review) を実装の後に行う。鍵か前提が変わったら、全件の取り直しと、鍵の扱いの変更を検討する。

<a id="references"></a>

## 6. 関連文書

| 文書 | 中身 |
| --- | --- |
| [本編](ENGINE_REARCHITECTURE_PLAN.md) | GA までの順番、設計の契約、公開 API の契約、検証、KPI |
| [記録 17](archive/17_feature_plan_through_p6.md) | 2026-12-24 の改訂の前の本書の全文（最適化の候補の採否、P8f-8a〜8h の記録、範囲を決めた点検） |
| [記録 19](archive/19_engine_3d_plan_p6.md) | 3D の設計・修正した問題・実測の全表・実装の記録 |
| [見本の一覧](../../core/demo/README.md) | 3D の見本 `runVoxel`、比較の道具 `runUiWatch` ほか |
| [文書の目次](../README.md) | 公開している文書の一覧 |
