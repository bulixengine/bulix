# Bulix エンジン再設計計画

**2026-12-24 改訂**　v2.0.0 GA までに行うことと、守る設計の契約を定める。対象は `:core`・`:core-gl`・`:core-lwjgl`・`:core-vulkan`・`:core-desktop`。GA の後に足す機能と 3D は [機能計画](ENGINE_FEATURE_PLAN.md) が扱う。利用者の MOD は別のリポジトリ `nishiyu24/EnderFrameLib` にあり、以下「MOD」と書く。

この改訂で全体を書き直し、公開 API の設計書を [§2.5](#public-api) と [§3.6](#ga) に統合した。書き直す前の全文は [記録 16](archive/16_rearchitecture_plan_through_m6a10.md)（本書）と [記録 18](archive/18_public_api_design_through_m6f11.md)（公開 API）にある。

[現在地](#status) ｜ [できていること](#audit) ｜ [直す不具合](#defects) ｜ [設計決定](#decisions) ｜ [既知の制限](#limits) ｜ [設計の契約](#contracts) ｜ [公開 API](#public-api) ｜ [優先順位](#roadmap) ｜ [rc.11 まで](#ga) ｜ [WPT](#fixes) ｜ [完了した段](#stage-index) ｜ [検証](#gates) ｜ [KPI](#structure-kpi) ｜ [運用](#rules) ｜ [関連文書](#references)

<a id="status"></a>

## 0. 現在地

**目標**　低性能 PC でも入力とスクロールが滑らかに続き、同じ表示・同じ操作で Chrome を上回る、Java の HTML/CSS エンジンにする。平均の時間だけでなく、遅いフレーム、入力から表示までの遅れ、長く動かしたときのメモリも見る。

**再設計の方針は維持し、rc.11 の公開は止める。** DOM → 箱 → 断片 → シーンの分離、変わった所だけの組み直し、不変のフレーム、公開 API の形は、実装も検査もそろっている。一方、2026-12-24 の外からの点検（Codex）で、文字の消失、選択の破壊、要素の取り違え、別のビューへの入力の誤配送が見つかり、手元の `99d37c211` でも再現した。

**共通の原因**　DOM を変えた後に「どの要素が、どの文書に属し、どの状態を引き継ぐか」を、処理ごとに別々に判断している。症状ごとに直さず、この判断を 1 か所に集める段 [M6a-11〜15](#ga) を足した。これが済んでから rc.11 を出す。

| 項目 | 2026-12-24 の状態 |
| --- | --- |
| 公開版 | プレリリース `2.0.0-rc.10`（`3df0525e1`）。MOD もこの版に固定している。rc.11 は未公開 |
| 開発枝 | `dev` のコードは `99d37c211`。GitHub より、本書を作り直したコミットを含めて 15 コミット先（`bb91d9c75` から。未 push） |
| 直す不具合 | [§1.2](#defects) の 13 件。うち 5 件は文字や入力の取り違えに当たる P0 |
| 手元の検査 | `99d37c211` で `:core:test` 5,267 件・失敗 0。1 つ前の `b919327a4` では、全モジュールの試験・`memoryAndLatencyGate`・外部利用例・WPT の JS 7 件・差分のファズ 2,760 回が合格（点検の記録） |
| まだ回していない検査 | `99d37c211` での性能の検査・ほかのモジュール・独立照合・WPT の段の全件・Linux・MOD。`costGate` は、6 行の実測が基準より 13〜21% 軽くなったための不合格が残る（基準を締める） |
| GitHub の CI | 最後に push した `27d0fd336` の `build` が不合格（Linux で `VoxelGameTest` の 1 件。[§1.2](#defects) の 13）。Windows と装置のジョブ、同じ版の夜の全件は合格 |
| WPT | 段 1 は 12,316 / 15,754（78.2%）、段 2 は 1,075 / 2,001（53.7%）。構文と算出値は 6,537 / 10,637（[§4.3](#wpt-gates)） |
| Chrome との比 | 71 場面のうち、1.15 倍以下は開発機で 34、低性能 PC で 59。超えるのは 32 と 6（[§4.6](#targets)。2026-12-18） |
| 3D | [P6a〜P6e](ENGINE_FEATURE_PLAN.md#p6) は完了。MOD への取り込みは rc.11 の公開の後 |
| 配布 | alpha の準備は済み。公開には利用者の鍵とトークンが要る |

**次にやること**　優先順位の表は [§3.1](#roadmap)、手順は [§3.6](#ga)。

1. [M6a-11](#m6a-11)　要素を外す・戻す・移す・並べ替えるときの手順を 1 つにする。
2. [M6a-12](#m6a-12)　編集の移動と取り消しで、文字を失わず、片側だけを戻さない形にする。
3. [M6a-13](#m6a-13)　フォームの持ち主と「無効」の判定を、それぞれ 1 つにする。
4. [M6a-14](#m6a-14)　装置・窓・復号器・通信の、途中の失敗と閉じる順をそろえる。
5. [M6a-15](#m6a-15)　変更の経路を横断して点検し、全ての検査を取り直して rc.11 を公開する。MOD へ 3D の変更を入れる。
6. [alpha](#m6a) を出し、WPT と性能の残りを進めて beta・GA へ向かう。

**利用者が用意するもの・決めること**

- alpha の公開: Central Portal の User Token、署名の鍵、GitHub の環境 `maven-central`。
- MOD の実機で、人の手でしか確かめられない項目（音・IME の変換・YouTube ほか）を rc.11 で回すか、以前の版の合格を引き継ぐか。
- GA の条件「全場面で Chrome 比 1.15 倍以下」に届かない場面が残ったときの扱い（[M9-5](#m9-5)）。

<a id="audit"></a>

## 1. エンジンの現状と設計判断

### 1.1 できていること

| 分野 | 今の形 | 見張り |
| --- | --- | --- |
| CSS | 宣言の表 `PropertySpecs` 1 つから、型・文法・公開 API を生成する。解いた値は不変で、同じ値の群を共有する | `CssPropertyContractTest`、構文と算出値の表 |
| レイアウト | 箱から不変の断片を作る純粋な計算。段組は再開の位置から上へ組み、表・flex・grid は塊ごとに使い回す | `FrameOracle`（最初から組んだ結果との一致）、`ItemCountScalingTest` |
| 描画 | CPU・GL・Vulkan が同じシーンを読む。保持層の仕組みと補間の持ち手は各 1 つ | 3 者の画素の比較、`RealDocumentFramesTest` |
| フレーム | 論理と描画を分け、確定したフレームは DOM を読まない。静止中の起床は 0 | `LayoutPaintGuardTest`、`IdleWakeTest` |
| 編集 | キャレットの位置は、見える文字と 1 対 1 の平文から求める。欄と `contenteditable` が同じ履歴を使う | 実機の Chrome で取った移動 4,272 行・続けた操作 3,904 通り・ドラッグ 418 場面の表 |
| 寿命 | 利用者の取っ手は中身を借りるだけで、ビュー・文書・場面の終わりに一度に外れる。閉じたビューに残る量は 0.01 MB 未満 | `ClosedHandlesTest`、常駐メモリの検査 |
| 公開 API | 5 成果物が明示の JPMS モジュール。公式の装置モジュールと MOD の内部参照は 0。Bulix 単独の fastutil・LWJGL への依存も 0 | `ApiSignatureTest`、`JpmsDescriptorTest`、外部利用例 |
| ホスト | Windows は Win32 と WGL・Vulkan（FFM）、Linux は Wayland の窓・GL・Vulkan、Java 21 は GLFW。書体は純 Java、動画と音は OS の復号器 | 模擬の窓、画面なしの Wayland、`ci-linux.ps1 -Full` |
| 3D | 世界は Java が持ち、HTML は映す窓 `<viewport-3d>` だけを置く。Minecraft の中の目標の場面で 144 fps | [機能計画 §3.4](ENGINE_FEATURE_PLAN.md#p6) |

**残す構造**　DOM・箱・断片・シーンの分離、変わった所だけの組み直し、不変の描画の写し、`PropertyTrees`、変更の入口 `ChangeLedger`、寿命の `Lease` と `OwnedResources`。下の不具合は、これらを通らない経路と、使い回しの条件の一部しか見ない経路で起きている。

<a id="defects"></a>

### 1.2 直す不具合

外からの点検（対象は `b919327a4`）の指摘を、1 コミット先の `99d37c211` で回し直した。再現のプログラムと記録は `build/review-b919/` にある（Git の管理外）。「追加」は、回し直したときに見つけた広がり。

| 番 | 重さ | 起きること | 原因 | 段 |
| ---: | --- | --- | --- | --- |
| 1 | P0 | 文字を別の編集対象へドラッグで移す途中に頁が元の側を組み直し、挿入が止まると、運んだ文字が消える。移し終えた後の Ctrl+Z でも、片側が組み直されていると文字が消えるか 2 つになる | 削除と挿入の間で頁のコードが走る。履歴 `EditHistory.Replaced` は、文書から外れた節も「戻せる」と数える | [M6a-12](#m6a-12) |
| 2 | P0 | 移し終えた後に頁が同じ文字の節へ文字を足すと、Ctrl+Z が別の文字を消す（`XY987cd` → `XY9cd`） | `Replaced` が今の文字を照らさず、覚えた位置と長さで書き換える | [M6a-12](#m6a-12) |
| 3 | P0 | 一覧 `data-list` の行を逆順にすると、行をまたぐ選択が空になり、選択の削除が別の文字を消す | `TreeOps.arrange` は外れる子と加わる子の分だけ範囲を直し、残る子の入れ替わりを直さない | [M6a-11](#m6a-11) |
| 4 | P0 | 描いた要素を外し、同じフレームの中で別の要素の後に戻すと、2 つの要素が同じ番号で描かれる。当たりから要素へ戻せず、片方を隠すと両方が消える。追加: 親ごと戻した子と、塊ごと使い回した子でも起きる | 外した番号がすぐ空きに戻る（`NodeNumbering`）。箱と塊の使い回し（`BoxTreeCompiler`）は番号の変化に気づかない | [M6a-11](#m6a-11) |
| 5 | P0 | Pointer Lock 中の要素を外し、次のフレームの前に戻すか別のビューへ移すと捕捉が続く。元のビューのクリックが、別のビューの要素へ届く | `PointerLock#element` は、聞かれたときに文書につながっているかだけを見る | [M6a-11](#m6a-11) |
| 6 | P1 | スクロールした要素と、観測者の対象が、外してもビューを閉じるまで残る（40 個中 40 個） | 量の写し `ScrollOffsets` と観測者が節を強く持つ | [M6a-11](#m6a-11) |
| 7 | P1 | 表示中に付けた `checked`・`disabled`・`open`・`indeterminate` を、要素を外している間に消すと、戻した後も `:checked` などが当たる | 属性で決まる状態を `StateFlags` にも二重に持つ | [M6a-11](#m6a-11) |
| 8 | P1 | 無効な `fieldset` の中の欄を編集・送信できる。追加: `:disabled` が当たらず、フォーカスとクリックが届き、検証の対象にもなる | 無効かどうかを、各所が自分の `disabled` 属性だけで決める | [M6a-13](#m6a-13) |
| 9 | P1 | `form` 属性の先が無いか空の欄は、`getForm()` が null なのに親のフォームの送信に入る | 持ち主を決める所が `HtmlElementKinds#formOf` と `FormController#getFormOwner` の 2 つある | [M6a-13](#m6a-13) |
| 10 | P1 | `select` の値が送信に入らず、リセットでも戻らない | `FormController` が `input`・`button`・`textarea` だけを扱う | [M6a-13](#m6a-13) |
| 11 | P2 | `requestSubmit` に送信ボタンでない要素を渡しても送信される | 種類の検査が無い | [M6a-13](#m6a-13) |
| 12 | P1 | GL のバッファの作成が途中で失敗すると、作った物が残り、結び付けも戻らない。閉じる途中で 1 つ失敗すると残りが消えず、もう 1 度閉じても続かない（失敗を注入した試験。実際のドライバの不具合ではない） | `GlDevice` の作成と終了が途中の失敗を扱わない。ほかの装置・窓・復号器は未点検 | [M6a-14](#m6a-14) |
| 13 | 未定 | 3D の見本で、3 本のスレッドで組んだ世界の画素が、1 本で組んだものと 1 度だけ違った（Linux の CI。地面の画素が背景の色）。`99d37c211` を手元で 60 回くり返しても出ない | 分かっていない。見本の組み立てか、3D の描画か | [M6a-15](#m6a-15) |

**点検の提案の採否**　大方針の維持、rc.11 の保留、点検の 6 項目を採った。提案は 1 つの段 M6a-11 だったが、原因と完了条件が違うので 5 段に分け、M6a-10 の残り（組 2・組 3）もそこへ移した。4 の直し方は、点検の案の 1 つ（使い回す箱の番号を照らす）だけでは足りないことを追加の確認で見たので、番号の返し方から直す。

**直ったもの・正しかったもの**　`data-list` の行の削除で例外になる不具合は `99d37c211` で直っていた。3D の投影と当たり 16 通り、古いフレームの描き直し、差分のファズ 2,760 回は正しい。

<a id="decisions"></a>

### 1.3 設計決定

破ってはいけない決定だけを置く。決定 A〜CP の全文は [記録 09](archive/09_plan_v3_through_m3g.md)、CQ〜DQ の経緯は [記録 11](archive/11_plan_through_m9-2-1.md)・[記録 16](archive/16_rearchitecture_plan_through_m6a10.md#decisions)。

| 決定 | 守る契約 |
| --- | --- |
| CC・CF | 開発の枝は全てを持つ `dev`、配布の枝 `main` は `dev` から生成する。配布物の外部依存と同梱ネイティブは 0 |
| CH | HTML と CSS はレイアウトとデザインに徹する。機能は Java の API で出し、独自の CSS・HTML の属性を足さない |
| CQ・CR・CS | CSS の知識は `PropertySpecs` だけに書き、型・検証・公開 API を生成する。文法・色・数式・論理プロパティを、カスケードと補間まで共有する |
| CT・CU・CV | レイアウトは論理軸。双方向と成形は行の文脈の全体で解く。段組は再開の位置から上へ組み、後から帯を切らない |
| CW・CX・DB | 保持層は 1 本。描画命令は見た目の情報だけを持つ。CSS の型と派生値の決定元は 1 つ |
| DD・DF | 未解決の位置指定は、子を置いた後に親へ一度だけ渡す。描画順・座標・切り抜き・効果・スクロールの参照先を別々に持つ |
| DE | Top Layer の所属と順は対話の状態が決め、描画と入力が同じ値を読む。通常の `z-index` は整数のまま |
| DG・DI・DJ | 保持を断った理由ごとに再評価の条件を持つ。GPU は確保した寸法と使う範囲を分け、実バイト数で管理する。背景を読む効果は読む範囲を持つ |
| DH・DO | 費用は変わった量に比例させる。件数を増やした検証で、二次の増加が無いことに加え、1 件の変更で組み直す量が総数に比例しないことを見る |
| DK | フレームが要るかの照会で仕事を作らない。Chrome とは同じ操作・同じ表示・同じ区間で比べ、低性能の実機で判定する |
| DL | エンジンは MOD を読まない。Minecraft 固有のものはホストの API から渡す |
| DM | 要素の扱いは `ElementRegistry` 1 つから引く。レイアウト・描画・当たり判定は要素の名前を読まない |
| DN | 確定したフレームは生きた DOM を読まず、書かない。要素の番号と `id` は箱を作るときに写す |
| DP | 論理のスレッドからの位置の問いは、未反映の変更を確定してから答える。1 件の問いのために全体の索引を作らない |
| DQ | Web 標準の型は `web` に限り、Java UI・ホスト・拡張・装置・診断を分ける。公式モジュールと MOD も、第三者と同じ公開面を使う |
| **DR** | 中身は持ち主ごとの 1 つの物に集め、終わりはその物ごと手放す。閉じる物は `OwnedResources`、利用者の取っ手は `Lease` を通す（2026-12-24・M6a-10） |
| **DS** | 編集の位置は、箱から作る平文 `EditText` の添字 1 つ。操作 1 回が履歴 1 つ（2026-12-24・M6a-9） |
| **DT** | 状態の値の束縛は節が持ち、DOM の API と同じ口で書く。知らせずに DOM を書く口を置かない（2026-12-24・M6a-10） |
| **DU** | 3D の世界は Java だけが持つ。HTML は窓 `<viewport-3d>` だけを置く（2026-12-23・P6） |

<a id="limits"></a>

### 1.4 既知の制限

直す段があるものは段を示す。無いものは、直す理由ができるまで制限として残す。3D の制限は [機能計画 §3.4](ENGINE_FEATURE_PLAN.md#p6-limits)。

| 分野 | 制限 | 段 |
| --- | --- | --- |
| 描画 | 重ねの文脈を作らないスクロールコンテナの外に包含ブロックがある箱は、コンテナの後に描く。そのコンテナの中身は層にしない | — |
| 描画 | 層を保たない CPU の描画では、画面の縁のぼかしが画面の外の中身を読めず、縁の画素を繰り返す。σ ≥ 96 のぼかしは式との差が 6〜11 | — |
| 描画 | ホストの画像（`item:` など）の敷き詰めは、格子の範囲に 1 枚だけを描く。別の出所の画像の `image-orientation: none` を区別できない | [M9-3B](#m9-3b) |
| 描画 | 変形した箱のはみ出しと窓の外からの描画がある文書は、文書のスクロールで見える帯を描き直す | — |
| 文字 | `smcp` を持たない書体で `font-variant: small-caps` を合成しない。アラビア文字の語の中の形と、インド系文字の並べ替えが無い | [P5e](ENGINE_FEATURE_PLAN.md#p5) |
| 動き | `@keyframes` の段に書いた `animation-timing-function` を無視し、要素の緩急で全区間を進む | [M9-3B](#m9-3b) |
| 配置 | 高さを指定した `<button>` の文字が縦の中央に来ない（ブロックの `align-content` が無い） | [M8-19](#m8-19) |
| 入力 | フォーカスの無いスクロール領域は PageDown で動かない。ホイールは、手前の箱が背後への入力を遮らない場合がある。複数の指の同時の押下は無い | — |
| 編集 | つなげるのはブロックの中の行だけで、表のセルを越えない。ドラッグで移すのは文字だけ。`disabled` か編集禁止にした要素はフォーカスを保つ。Ctrl+Z は編集できる対象にフォーカスがあるときだけ効く | — |
| メディア | 外部のメディアを断っている間に開けなかった動画は、許した後も頁を開き直すまで黒い。同時に開くのは 16 本まで | — |
| ホスト | OS からの実際のドロップ（Win32・Wayland）と、Wayland・macOS の実際の窓は確かめていない | [M6j](#m6j) |

### 1.5 監査の結果と行き先

<a id="performance-audit"></a><a id="structure-audit"></a><a id="scaling-audit"></a><a id="wpt-audit"></a>

2026-12-08 から 22 の監査で見つけた問題は、下を除いて直した。当時の再現条件と数値は [記録 16](archive/16_rearchitecture_plan_through_m6a10.md#performance-audit) の §1.6〜§1.9。

| 監査 | 残っているもの | 段 |
| --- | --- | --- |
| 件数と構造（2026-12-22） | 深さや件数で急に遅くなる配置・解き直し、規則の追加での全体の組み直し、論理が塞がる間のスクロールの停止 | [M8-24](#m8-24)・[M7-9](#m7-9)・[M9-6](#m9-6) |
| 性能（2026-12-12・18） | 1 要素を解く費用、幅の変更での行の前処理、動く項目の走査、描き直す面積 | [M9-5](#m9-5) |
| CSS の値（2026-12-10） | プロセスに 1 つの記憶 `CssSyntax#VALUE_CACHE` | [M9-3B](#m9-3b) |
| WPT の不合格の分類（2026-12-14） | 段 1 の不合格の 79% は、実装済みの名前だけで書かれた試験。機能の追加より、既にある機能の規則の誤りが多い | [M8-16〜20・M7-8・M9-3B](#m8-wpt) |

<a id="contracts"></a>

## 2. 設計の契約

### 2.1 設計原則

1. **入力と出力を分ける**　レイアウトは `(BoxNode, Style, ConstraintSpace)` から不変の `LayoutFragment` を作る純粋な計算。途中の状態を断片に残さない。段組の再開の入力 `BlockBreakToken` は、その容器を 1 回組む間だけ使う。
2. **スタイルは型付きの不変の値**　継承するもの・箱の寸法・見た目などの群に分け、同じ値を共有する。読み手が文字列を解き直さない。
3. **シーンは階層で持ち、動く値を分ける**　`SceneEmitter` が断片と最新の箱から `DisplayScene` を作る。スクロール・補間・変形は `PropertyTrees` に置く。
4. **変更の入口は 1 つ**　変更はビューごとの追記専用の `ChangeLedger` に書く。DOM の汚れ印、版の数え、プロセスに 1 つの状態を足さない。
5. **論理と描画を分ける**　`LogicLoop` が確定した不変の `RenderFrame` だけを描画のスレッドが読む。描画は DOM を読まない。
6. **知識は 1 つの表から生成する**　CSS のプロパティは `PropertySpecs`、HTML の要素は `ElementRegistry`。
7. **論理軸で組む**　書字方向・双方向・空白・成形は行の文脈の全体で解く。段組は列ごとに再開の位置から上へ組む。
8. **描画命令は見た目だけを持つ**　要素や部品の種類を書かない。保持層の仕組みは `RetainedLayers`・`LayerStore` の 1 本。
9. **状態は節が持ち、外れる所は 1 つ**　節に付く状態は節と一緒に離れ、文書やビューの側に節を鍵にした表を置かない。節が子の並びから外れる所は `DocumentLink.detached` だけで、片付けもそこから行う。[M6a-11](#m6a-11) で全体へ広げる。

### 2.2 層と責務

| 層 | 持つもの | 境界 |
| --- | --- | --- |
| L5 ホスト・ビュー | `EngineView`、`LogicLoop`、入力、時計、ホストのサービス | 確定した `RenderFrame` を描画の側へ渡す |
| L4 シーン・合成・描画 | `DisplayScene`、`PropertyTrees`、描画命令、保持層 | 最新の箱と断片を受け取る。CPU・GL・Vulkan は同じ合成の契約を使う |
| L3 レイアウト | 論理座標、`ConstraintSpace`、断片化、内在サイズ | 未解決の位置指定も断片に含める |
| L2 DOM・CSS・箱 | `ChangeLedger`、スタイル、`BoxNode`、`BoxExtras` | 表示に要る対話の状態は、箱を作るときに確定する |
| L1 基盤 | 文字の成形、メディア、ラスタ、3D、装置の抽象（RHI） | 上の層に依存しない |

### 2.3 中間表現と記憶の予算

DOM の後、描画器の前に置く中間表現は `BoxNode` → `LayoutFragment` → `DisplayScene` の 3 段だけ。フレームをまたぐ記憶は下の表が全てで、足すときは先に表と `cross-frame-state.txt` を直す。鍵の欄の一覧は、表に書いた鍵の型の宣言を正とする。

| 層 | 記憶 | 鍵 | 注意 |
| --- | --- | --- | --- |
| L2 | `BoxNode` | 台帳の `touches`、親の継承の群 `==`、`InheritanceRecipe`、文脈の符号 | 番号の変化も条件に要る（いまは見ていない。[M6a-11](#m6a-11)） |
| L2 | `StyleSource#sharing` | `(親の Style ==, MatchedRules, hidden, 寸法の容器 ==)` | 1 回の箱の組み立ての間だけ |
| L3 | `LayoutFragment` | `(BoxNode ==, ConstraintSpace 値等価, BreakToken 値等価)`。塊は `FlowChunk.slots`（4） | 前回の候補は親の前回の子の並びから引く（`PriorChildren`）。% の高さの基準と使える高さは、読む子だけに渡す |
| L3 | `MinMaxSizes` | `(BoxNode ==, MinMaxContext 値等価)`。1 箱に 2 文脈 | 文脈は箱自身の宣言と書字方向で要る欄だけに絞る。子から親へ「使い回せるか」の印を伝えない |
| L3 | 表の行の帯 `TableBand` | `(BoxChunk ==, TableBand.Input 値等価)` | `rowspan` が帯の外へ届けば次の帯とまとめ、鍵を持たない。`border-collapse` の表は要約を使わない |
| L3 | flex の要約 `FlexRun` と区画 `FlexSegment` | `(BoxChunk ==, FlexRun.Context 値等価)`、`(BoxChunk ==, FlexSegment.Input 値等価)` | 縦の位置は流れの `chunkY` が持ち、前の項目が伸びても区画を組み直さない。`order` を使う容器は鍵を持たない |
| L3 | grid の要約 `GridRun`・配置 `GridPlaced`・列の寄与 `GridCols` | `(BoxChunk ==, GridRun.Context)`、`(GridRun ==, GridPlaced.Key)`、`(GridPlaced ==, GridCols.Key)` | `order`・dense・主軸の明示の位置・`auto-fit`・サブグリッドとして測る容器は、1 つの占有表で全てを置く |
| L3 | grid の行の帯 `GridBand` | `(BoxChunk ==, GridBand.Input)` | 行を全体で解く容器（`fr` と % の行、確定した高さ、サブグリッドほか）は帯を 1 つにする |
| L4 | `DisplayScene` / `PropertyTrees` | 断片・最新の箱・塊の同一性、描く窓と更新の範囲、受け取った経路 `OofRoute.same` | フレームの中の番号だけで前回と照らさない |
| L4 | `PropertyTreesMemo`（直近 1 つ） | シーンの根・`ScrollOffsets`・`MotionFrame`・`PaintOffsets` の `==`、ビューポートの大きさ、動く節があるときだけ時刻 | 文書ごと（`LiveDocument`） |
| L4 | `RetainedLayers` / `LayerStore` | `Layerization.Shape`、DPR、`LayerDamage` | 拒否の記憶 `RetainRefusal` は直近 1 件。形と入力が同じで、変わった範囲が重ならない間だけ使う |
| L4 | `ScrollLayerization` | 変形の木の層割り、スクロール量が 0 でない容器の列、根の層の参照 | 1 層だけ。窓は 64px 単位で持ち、`LayerStore.shift` でずらす |
| L4 | 背景を読む効果の範囲 `BackdropRecord` | 要素の番号 | 描き直した範囲に掛かる記録は持ち越さない |
| L4 | GPU の作業層 `GpuWorkLayers` | 物理寸法（使う範囲を 64px 刻みに切り上げ） | 前の画素を前提にしない。空きは 8 フレームで閉じる |
| L4 | 動画と音の再生 | 要素の再生の状態 `MediaPlayback ==`（GIF は URL） | 確定したシーンに無くなれば閉じる。同時に 16 本 |
| L4 | 取得した画像 `HttpImageFetcher` | URL | 使っていないものだけを 256 件まで残す。バイトの上限は [M9-6](#m9-6) |
| L4 | `HostContentCollector` | `(PropertyTrees ==, 聞くホスト ==)` | — |
| L5 | 起床の条件 | 未処理の入力、確定したフレーム、補間、次の期限 | 照会は読むだけで、仕事を作らない |
| 入力 | 編集の平文 `EditText` | ブロックごとに `BoxNode ==` | フォーカスのある編集の根 1 つだけ |
| DOM | 状態の値の束縛 `NodeBinding` | 項目ごとに最後に写した値 | 節が持つ。降りる先は `SelectorIndex#nameBits` で絞る |
| L1 | `TextMemo` | 書体 `==`、文字列、整形の指定 | 語は範囲で引き、外れたときだけ文字列を作る |
| L1 | `DeclarationMemo`、`RuleSet`、`Style#transitions` | （プロパティの添字、字句）、`RuleSet ==`、`Style ==` | — |
| L1 | `OtShaper.FaceLayout#lookups`、`SelectorQueryCache` | `OtShaper.Request` 値等価（面ごと 64 件）、セレクタの文字列（256 件） | いっぱいになれば空にする |

GPU の資源の会計（`ResourcePool`・`ResourceAccount`）は記憶ではない。予算はホストが持ち、確保と解放は描画のスレッドだけが行う。

### 2.4 今の実装の形

境界ごとの入力と責務だけを書く。段ごとの実装の詳細は [記録 12](archive/12_plan_implementation_notes.md#contracts)、改訂前の全文は [記録 16](archive/16_rearchitecture_plan_through_m6a10.md) の §2.4。

**モジュールと利用者**

| 経路 | 形 |
| --- | --- |
| モジュール | `:core`・`:core-gl`・`:core-lwjgl` は Java 21、`:core-desktop`・`:core-vulkan` は Java 25。パッケージは `io.github.bulixengine`。モジュールをまたぐ同じパッケージは 0。起動引数は `bulix.*` で、エンジンの本体は読まない |
| MOD | 単独のビルド。`bulix-{core,gl,lwjgl}` を `bulix_version` で引き、配布 JAR の `META-INF/jarjar/` に JAR ごと内包する。`bulix-lwjgl` の LWJGL は `requires static` で、LWJGL の無い専用サーバーでは「使えない」と答える |
| 内部の境界 | `core.*`・`common.*` は実装。`common` は `document` ← `view` ← `input` ← `host` の一方向。公開の型が内部を呼ぶのは、export しない橋 `internal` を通る、台帳に書いた組だけ |
| 利用者のコードの例外 | リスナー・タイマー・観測者・スクリプト・拡張・状態・作業スレッドの例外は、ビューに 1 つの `UserErrors` へ 1 度ずつ届く。受け手は `View.Builder#onError`、無ければログ |

**ビューとフレーム**

| 経路 | 形 |
| --- | --- |
| エンジンとビュー | `EngineRuntime` が作業スレッドの池・総予算・復号の口・開いたビューを持つ。`EngineSurface`（`View`）は `ViewSetup` で組み、論理の実行列 `LogicLoop` を 1 本持つ。`EngineContext` が論理・並列・取得・描画の文脈。書体の目録は不変で、登録はビューごと |
| フレーム | `EngineView` → 凍結した `ChangeLedger` → `LogicLoop` → `RenderFrame`（確定の番号と文書の世代を持つ）。`View#frame` も `stepLogic`＋`render` も同じ経路。描いた時刻をホストが知らせ、カーソルと当たり判定はその時刻の変形を読む |
| 起床 | 仕事を片付けるたびに、ホストが起床の条件 `Wake` と問いの答えを公開する。窓は要るときだけフレームを頼み、`WindowApp` は最も早い起床まで眠る（上限 1 秒は知らせの漏れへの保険） |
| 文書とスクリプト | `Window` は文書ごとに 1 つ。マイクロタスクの列は Window ごと。`load` は論理の側の 1 つの仕事で文書と Window を替える。`<script>` は `View.Builder#scripts` を登録したビューだけが読む |
| 持ち主と解放 | 文書の間だけの物は `LiveDocument`・`HostedDocument`、続く物は `ViewSettings`・`InputDevice`、描画の側は `DrawSide`、開いた物は `ViewResources`、3D の場面は `SceneParts`。閉じる物は `OwnedResources`（作った逆順に 1 度）、利用者の取っ手は `Leases` が貸す `Lease` |
| 終了 | 要求 → 動いている仕事と文書の切り離しを待つ → 解放の順。各段は `CloseFailures` で個別に試す。エンジンは子が全て抜けてから共有の装置を解放する |

**DOM・スタイル・箱**

| 経路 | 形 |
| --- | --- |
| スタイル | `PropertySpecs` → 生成した型と文法 → `CompiledDeclarations` → 不変の群。寸法に依る長さは式で持ち、箱の寸法で px に解く |
| 補間 | 持ち手は `StyleAnimator` 1 つ。始まりはスタイルの解決の段で決め、項と曲線を 1 つの不変の表 `MotionTable` に載せて確定で公開する。描画と重ねの文脈は、その表を時刻で引く |
| 節の識別 | 箱は作るときに節の番号・鍵・使い捨ての印を写す。スクロール量と補間の表は番号で引き、`node ==` で照らす。文書の外の番号は 0 |
| 状態の値の束縛 | 何を結び、最後に何を写したかは節の `NodeBinding` が持つ。変わった名前と足した節を `ReactiveDomBinder` が、DOM の API と同じ口で写す |
| 箱 | `InvalidationSets`・`InvalidationScope` が作り直す範囲を決める。希少な入力は `BoxExtras`、置換要素は `ReplacedInput`、`::first-letter` は `FirstLetterBoxes`。要素の扱いは `ElementRegistry` から `BoxNode.def` へ渡し、後の層はタグ名を読まない |
| 画像・SVG | 取得の側が復号し、箱を作るときに候補を選んで写す。寸法・描画・当たり判定が同じ候補を読む。EXIF の向きは保存寸法と分ける |

**レイアウトと文字**

| 経路 | 形 |
| --- | --- |
| 寸法と位置 | `LogicalBox`・`BoxSizing`・`Baselines` が軸・寸法・基準線を決める。段組は `ColumnFlow`・`Fragmenter`。grid の自動配置は `GridOccupancy` |
| 塊ごとの組み | 表・flex・grid は、箱の塊ごとの要約と区画を `FlowChunk` にし、容器の結果は要約の足し合わせで決める。前回との突き合わせは `ChunkPriors`・`TablePriors` |
| 行 | `InlineItemsBuilder` → `InlineBidi` → `InlineLineBuilder`。折り返しの機会は `LineBreaker`（UAX #14 と生成した表）。要素の境目をまたぐ割れない並びは、続きの幅 `LineContinuation` を数えて一度で送る。描画の側で並べ替えない |
| 成形 | `OtShaper` が要求ごとの `Plan` を使い、どの lookup も当たらない並びは成形せずに測る。副表は要約 `GlyphDigest` で飛ばす |
| 流れの外の箱 | 子の未解決の位置指定は、親が子を置いた後に一度だけ上へ渡す。描く先が違えば `OofPath` → `OofRouter` → `OofRoute`。置くのは、道の上の重ねの文脈か、後に位置指定の中身を描くかもしれない兄弟がある最も内側の段 |
| ビューポート | `ViewportOverflow` が根か body の `overflow` を伝える。文書の根はビューポートの大きさのスクロールコンテナで、量は内側の箱と同じ `ScrollState` に持つ |

**描画と合成**

| 経路 | 形 |
| --- | --- |
| 描画命令 | 図形・文字・枠に分ける。置換の中身は `ItemContent`、SVG の画素は `RasterImage`。背景とマスクの敷き詰めは格子を持つ 1 項目 |
| 描き直し | CPU は `DamageRegion` の重ならない領域ごとに描く。GPU は `GpuLayerBatch` で重ならない不透明度だけの兄弟をまとめる。背景を読む効果の範囲は `SceneDamage`・`BackdropRecord` |
| 層割り | `MovingLayers` が動く節と祖先の印を持つ。保つ値打ちは層ごとの `LayerWorth` に、置き場の重み（CPU・GPU）を掛けて決める |
| 背景とマスク | キャンバスの背景は根を基準にビューポートへ描く。空のマスクは子孫も隠す。`mask-composite` は `add` のほかを CPU で合成する |
| Top Layer | 所属と順は対話の状態 `InteractionChains` だけが決め、箱へ写す。描画と当たり判定は `SceneLayer.compareStackOrder` の同じ順 |
| 資源の予算 | ビューはエンジンの予算に描画器ごとの `ResourceAccount` を開く。返すのは描くスレッドで、フレームの外。描画先・アトラス・画像は返さない |

**問い・入力・編集**

| 経路 | 形 |
| --- | --- |
| 位置の問い | 論理のスレッドからの問いは、未反映の変更を `buildPending` で組んでから答える。ほかのスレッドは確定したフレームで答える。要素の道は節の番号の範囲で絞る |
| 当たり判定 | `SceneHitTest` が描画の逆順に走る。`ClipScope` は、通常の子に親の、位置指定に包含ブロックの切り抜きを渡す。ホイールはスクロールできる候補を並べる |
| 入力 | `HostInput`・`WindowEvents` を `InputRouter` が受け、`PointerTracker` が値にする。マウス・ポインター・ホイール・ドラッグのイベントは同じ値を読む |
| 編集 | 欄 `FieldEditor` と編集の根 `HostEditor` は `TargetEditor` の 2 つの実装。いつも今の選択に行い、呼び手は範囲を覚えない。書いてよいかは `writable` 1 つ。取り消しは `EditHistory.Unit` で、ビューに 1 本（1,000 件） |
| 編集の位置 | 平文 `EditText` の添字 1 つ。文字・行を割る改行・物（U+FFFC）が、見える物と 1 対 1。変更は `EditDelete`・`EditInsert`・`EditSplit` の 3 つ |

<a id="public-api"></a><a id="api-contract"></a>

### 2.5 公開 API の契約

左の番号は、決めた段の番号（コードの注釈の「§2.5 の M6f-N」はこの行を指す）。完了条件・例・試験の組（M6f-10 の A〜F など）を含む実装の記録は、M6f-1〜7 が [記録 13](archive/13_public_api_through_7g4.md)、M6f-7H〜11 が [記録 18](archive/18_public_api_design_through_m6f11.md) にある。

<a id="m6f-1"></a>

**M6f-1　公開する面と依存の向き**

| 面 | 中身 | 許す依存と安定度 |
| --- | --- | --- |
| `web` | DOM・HTML の要素・CSSOM・Window・観測者・メディアの操作 | ほかの面に依存しない。安定 |
| `ui` | Signals、部品、生成した型付き CSS | `web` だけ。安定 |
| `host` | `BulixEngine`・`View`、入力、フレーム、出力、寿命、予算 | `web`・`extension`・要る装置の契約。安定 |
| `extension` | 要素・振る舞い・描く中身・資源の提供、3D | `web` と自分の値の型。安定 |
| `platform` | 装置・窓・転送・書体・復号の口と、`OwnedResources` | 低い水準の値の型。版は `bulix-core` と同じで、公式の装置は同じ版とだけ組む |
| `inspect`・`testing` | 診断の読み取り、入力の台本と再生 | 試験中。初回の公開では形を固めない |
| `internal` | 実装と公開の契約をつなぐ橋 | 公開しない。互換の保証の外 |

公開の署名に内部の型を出さない。安定した面の署名に、試験中の型と装置の実装の型を入れない。向きはモジュールの記述子とクラスパスの両方で検査する。

**動作の契約**

| 番号 | 守ること |
| --- | --- |
| <a id="m6f-2"></a>M6f-2 所有と実行 | ビューを閉じても、借りたエンジン・装置とほかのビューは残る。論理の仕事はビューごとに直列で、DOM は論理の側、装置は描画の側で触る。`load` は前の文書のタイマー・購読・要素の状態を片付け、遅れて届く知らせを捨てる。共有する資源の鍵には解決元と版を含める |
| <a id="m6f-3"></a>M6f-3A 対応表 | Web IDL と Java の型・メンバーの対応を記録し、未登録・未検査・理由の無い表記の差を 0 にする |
| M6f-3B DOM | 同一性、コレクション、例外、イベントの順、変更の直後の CSSOM を公開 API で検査する |
| M6f-3C JavaScript | 試験専用の GraalJS が公開 API だけで、固定した版の WPT の原文を回す。広げるのは [P7g](ENGINE_FEATURE_PLAN.md#p7g) |
| M6f-3D・M6f-3E・M6f-3F・M6f-3H | 属性と `HTMLElement` のプロパティ、アクセスキー・フォーカス・方向、`contenteditable`、ビューの中のドラッグ、言語ごとの書体と字形 |
| M6f-3G OS のドラッグ | Win32・Wayland は双方向、GLFW は受けるだけ。保護中は中身を読ませない |
| <a id="m6f-4"></a>M6f-4・M6f-4A フレーム | 確定したフレームと描き終えたフレームを分けて出す。補間中の当たり判定は、描いた時刻の位置に合わせる |
| M6f-4B 入力 | 受け付けたときの判定と、論理の処理の後の結果を分ける |
| M6f-4C 診断 | `Inspector.of(view)` に集める。使わないときに走査や起床を増やさない |
| <a id="m6f-5"></a>M6f-5・M6f-5A 拡張 | エンジンの既定、ビューの指定の順に明示して登録する。標準の HTML/CSS の意味を変えず、ビューの間で状態を混ぜない |
| M6f-5B 変換 | 独自の構文は解析の前の `DocumentTransform`。失敗したら前の文書を保ち、`onLoadFailed` で知らせる |
| M6f-5C 描く枠 | 論理の側が寸法と属性を決め、描画の側は写し `HostDrawSlot` を使う |
| <a id="m6f-6"></a>M6f-6・M6f-6A Java UI | 購読と効果は `Mount` の寿命に結ぶ。利用者が直に登録した購読は利用者が外す |
| M6f-6B 型付き CSS | `PropertySpec` から生成する。DOM で変えた `<style>` も同じ経路で反映する |
| <a id="m6f-7"></a>M6f-7 公式の利用者 | 装置のモジュールと MOD は公開 API だけを使う。Minecraft の書体・描画・通信の規則・音源・文書の変換・サーバーの木は MOD が持つ |
| M6f-7G-4 取得と寿命 | ホストの取得は `HttpFetcher` と `NetworkPolicy`（取得のたびに読む）。文書の寿命は `lifecycleListener`。OS の復号器は公開の作り手から作る |

**配布と互換の契約**

| 番号 | 守ること |
| --- | --- |
| <a id="m6f-7h"></a><a id="m6f-7h-1"></a>M6f-7H-1 終了 | `isClosed` は要求の時点で真。`onClosed` → `onDocumentDetached` → 復帰の順で、復帰の後の知らせは 0。論理の仕事の中からの自己終了は、状態を変える前に断る。割り込まれた終了は解放せずに投げ、呼び直しで続ける |
| <a id="m6f-7h-2"></a>M6f-7H-2 動画 | 再生は要素と `src` の組に 1 つ。同じ URL の要素・文書・ビューは分け合わない。外して戻した要素は今の位置から続ける |
| <a id="m6f-7h-3"></a>M6f-7H-3 署名と実装者 | 外が実装する型は台帳 `api-implementers.txt`、残りは `@ApiStatus.NonExtendable`。項目が増える値は record でなく `builder` を持つ final のクラス。装置の `priority()` は大きいほど先。公開の型は `AvailableSince` を持つ |
| <a id="m6f-7h-4"></a>M6f-7H-4 モジュール | 名前は `io.github.bulixengine.{core,gl,lwjgl,vulkan,desktop}`。公開の面だけを export し、`gl`・`vulkan` の実装は公式の装置に限って開く。`ServiceLoader` の呼び出しは全て `uses`、提供は `provides` と `META-INF/services` を一致させる |
| <a id="m6f-7h-5"></a>M6f-7H-5 MOD の同梱 | 3 JAR を展開せずに内包する。範囲は次の長版の手前まで、プレリリースはその版だけ。ゲームが持つ LWJGL・Gson・SLF4J を入れない |
| <a id="m6f-7h-6"></a>M6f-7H-6 候補 | 版ごとに 1 度だけ発行し、上書きしない。外部の利用例は POM と JAR だけで解き、クラスパスとモジュールパスの両方で動かす。モジュールパスの利用者は資源の口 `classpathResources` を渡す |
| <a id="m6f-9"></a>M6f-9 値の形 | 時刻は全て単調な時計の `double` のミリ秒で、`View#now()` が答える（負にもなる）。ポインタの入力は `PointerState` を添える。決めない修飾キーとボタンは、ビューが受けた押下から埋める。例外は `ErrorReport` で 1 度ずつ届く |
| <a id="m6f-10"></a>M6f-10 動作 | 削除・再利用・移動・失敗・終了の後の動作を `ViewCombinationContractTest`（乱数の順 × 60 手）で守る。`post` の例外は返した約束に入る。同じ `key` の部品は中身を変えず、変わる所は `Signal` で書く |
| <a id="m6f-11"></a>M6f-11 編集と起床 | 編集の位置は見えるものと 1 対 1（[決定 DS](#decisions)）。`untilNextFrameMs` は、最新の確定したフレームを自分の描画器か開いた出力のどれか 1 つが描けば休む。描画先を開く・閉じる・作り直すと 1 度 0 に戻る |

足しても互換を壊さないので後の版に回したもの: 複数の指の同時の押下、`loadAsync`、`openWindow` の窓の設定、`NetworkPolicy` を `View` に渡す口、装置の明示の注入、音量、1 枚だけを引き直す `Invalidation#images(String)`。次に足す口は [M6f-12](#m6f-12)。

<a id="phases"></a>

## 3. 残りの段と順番

<a id="roadmap"></a><a id="mod-progress"></a><a id="pre-split"></a>

### 3.1 優先順位

上から順に進める。GA までの順番を決める表はこれだけで、GA の後の段は [機能計画の §2](ENGINE_FEATURE_PLAN.md#priority) が持つ。各段は [§4.1](#checks) の共通の判定と、段に書いた完了条件の両方を満たして終える。

| 順 | 段 | できるようになること | 前提・状態 |
| ---: | --- | --- | --- |
| 1 | [M6a-11](#m6a-11) | 外す・戻す・移す・並べ替えるときの状態の引き継ぎを 1 つの手順にする（不具合 3〜7） | 着手できる |
| 2 | [M6a-12](#m6a-12) | 編集の移動と取り消しが、文字を失わず、片側だけを戻さない（不具合 1・2） | 順 1 の後（同じ「外れた節」の扱いを使う） |
| 3 | [M6a-13](#m6a-13) | フォームの持ち主・無効・送信・リセットの規則を 1 つにする（不具合 8〜11） | 順 1 と並行できる |
| 4 | [M6a-14](#m6a-14) | 装置・窓・復号器・通信の作りかけと終わりを、同じ持ち主の規則にそろえる（不具合 12） | 順 1 と並行できる |
| 5 | [M6a-15](#m6a-15) | 変更の経路を横断して点検し、rc.11 を公開する（不具合 13 を含む） | 順 1〜4 |
| 6 | [M6a](#m6a) | `2.0.0-alpha.1` を Maven Central へ出す | 順 5 と、利用者の鍵 |
| 7 | [M6f-12](#m6f-12) | クリップボードのイベントなど、足しても互換を壊さない口 | 順 6 の後 |
| 8 | [M9-3B](#m9-3b) の残り | HTML の `transform-box`、最後の共有の記憶の削除、背景と枠の WPT | 順 6 以降は並行できる |
| 9 | [M8-16](#m8-16) の残り | 文字の中の float、空白、マーカー、行の高さ | 進行中（①〜⑰ 済み） |
| 10 | [M8-17](#m8-17) | 表と、表の中の `display`（WPT 367 件） | 未着手 |
| 11 | [M8-18](#m8-18) | ブロックの寸法・比率・直交する書字方向（886 件） | 未着手 |
| 12 | [M8-19](#m8-19) | flex と grid の揃えと最小の大きさ（581 件） | 未着手 |
| 13 | [M7-8](#m7-8) | CSS の構文・値・カスケード（323 件） | 未着手 |
| 14 | [M8-20](#m8-20) | 断片化・包含・錨（452 件） | 未着手 |
| 15 | [M8-24](#m8-24) | 深さと件数で急に遅くなる配置と解き直しを無くす | 未着手 |
| 16 | [M7-9](#m7-9) | 規則の追加・照合・一括の削除を、変わった量に比例させる | 未着手 |
| 17 | [M9-6](#m9-6) | 論理が塞がってもスクロールが進み、描画のスレッドで画像を復号しない | 未着手 |
| 18 | [M9-5](#m9-5) | Chrome 比 1.15 倍を超える場面を無くす | 順 15〜17 の後に測り直す |
| 19 | [M6f-8](#m6f-8) | 配った alpha と照らして beta を出す | 順 6・7 |
| 20 | [M6j ④⑤](#m6j) | Wayland を Linux の既定にする | 独立。Linux の実機が要る |
| 21 | [M6g ②〜⑥⑧](#m6g) | WPT の目標の確定、ファズ、上限、`SECURITY.md` | 順 8〜14 の後 |
| 22 | [M6h](#m6h) | v2.0.0 GA | 全て |

<a id="exceptions"></a>

### 3.2 凍結した例外と、無い機能の番号

プロセスに 1 つの一時的な記憶は次の 1 つだけ（`static-state-classification.txt`）。増やさず、最後の読み手を移した段で消す。

| 例外 | 中身 | 消す段 |
| --- | --- | --- |
| `CssSyntax#VALUE_CACHE` | 値の文字列から字句の木を引く（256 件・512 字まで）。そのまま外すと `costGate` の 7 行が 5〜24% 重くなる。型付きの値・style 属性・単位と色・補間・変形・変数の置き換え・メディアの条件の読み手を、字句の木へ移してから外す | [M9-3B](#m9-3b) |

試験の `@Disabled("G<n> …")` の G 番号は [記録 09](archive/09_plan_v3_through_m3g.md) の §3.2 の穴の表を指す。

<a id="ga"></a><a id="views"></a>

### 3.6 rc.11 と v2.0.0 GA まで

節の番号は、コードと規約からの参照を保つために変えていない。先に行う段なので、この節を M7〜M9 より前に置く。

**M6a-11〜15 に共通の進め方**

- 不具合ごとに、点検のプログラムを自動の試験へ移し、今のコードで落ちることを確かめてから直す。直したら同じコミットで `regression-catalog.txt` に 1 行足す。
- 症状の場所に条件を足して塞がない。判断の元を 1 つにし、使わなくなった側は同じ段で消す。
- 性能の上限は変えない。費用が増えたら、増えた仕事を減らす。

<a id="m6a-11"></a>

#### M6a-11　外す・戻す・移す・並べ替える手順を 1 つにする

**直すもの**　[§1.2](#defects) の 3〜7。

**決めること**

1. **外れる所は 1 つ**　節が子の並びから外れるのは `DocumentLink.detached` だけ。文書とビューが外れた節のために持つ状態は、全て `DocumentState.removed` から片付ける。後で問われたときに `isConnected` を見て気づく形にしない。
2. **状態は節が持つ**　節を鍵にした表を文書やビューの側に置かない。節が離れれば状態も離れる。
3. **番号は、載せないフレームが確定してから返す**　一度フレームに載った番号は、その節を載せないフレームが確定するまで空きに戻さない。まだどのフレームにも載っていない番号は、すぐ返してよい（待つ番号の数は、直近のフレームの節の数を超えない）。
4. **戻った節は自分の番号を取り戻す**　待っている番号を取り戻せるのは、最後にその番号だった節だけ。別の文書へ移った節は新しい番号を取る。

| 作業 | 中身 |
| --- | --- |
| 番号 | `NodeIds` が自分の節の表と、返却を待つ列を持つ（§2.3 の表に足す）。列は次のフレームの確定で空にし、外した節を生かし続けない |
| 並べ替え | `TreeOps.arrange` で、残る子のうち順が替わったものを動いた子として扱い、範囲の境界へ DOM 標準の move と同じ手順を当てる。外してはいないので、フォーカス・開いたダイアログ・スクロール量は残す |
| ポインタの捕捉 | `PointerLock` と `setPointerCapture` を、外れた時点で放す。`pointerlockchange` は元の文書へ送る |
| スクロール量 | 外れた部分木の量を捨てる（Chrome も 0 に戻す）。`ScrollState` の弱い表を消す |
| 観測者 | 登録は対象の節が持ち、観測者は対象を弱く持つ（DOM 標準 §4.3）。知らせる順は作った順。外した部分木には次の知らせまでの登録を付ける。`IntersectionObserver` の `root` も弱く持つ |
| 対話の状態 | `checked`・`disabled`・`open`・`indeterminate` は属性だけから読み、`StateFlags.overridden` と `DomEdits#syncAttribute`、もう書く者のいない算出スタイルの欄を消す |
| 最後に触った節 | `InteractionChains.scratchChain`・`InputSessionState.lastClickNode`・`Tooltips.candidate` と、外した木の表を 8 つまで控える仕組みを消す |

**採らなかった案**　使い回す箱の根で番号を照らすだけの直し方は、親ごと戻した子と、塊ごと使い回した子を見落とす。番号が替わった部分木を台帳へ記録する案は、絵は直るが、先に渡したハンドルが切れる。

**試験**

- 同じフレームで外して別の要素の後に戻す（要素・親・塊ごと）→ 番号の重複 0、層の番号が節の今の番号と一致、ハンドルの往復、当たり判定、片方だけを隠す。前に確定したフレームは変わらない。`FrameOracle` と `MutationScenario` にこの操作を足す。
- 捕捉中の要素を外す・戻す・別のビューへ移す → 捕捉は外れ、クリックは元のビューにだけ届く。
- 行の逆順・巡回・一部の入れ替え → 選択の文字列と削除が、残した行の中だけに効く。
- 「作る → 触る → 外す」のくり返し（スクロール・`smooth`・`sticky`・観測者 3 種・ホバー・フォーカス・入力）→ 残る要素 0。取り消しの履歴（1,000 件）だけは例外。
- つないでいる間に付けた 4 つの属性を外している間に消し、戻す。

**完了条件**　使うほど増える残りが 0。同じ番号が 1 つのフレームに 2 つ載ることが無い。`costGate`・`memoryAndLatencyGate` の上限は変えない。

<a id="m6a-12"></a>

#### M6a-12　編集の移動と取り消しを、確かめてから行う

**直すもの**　[§1.2](#defects) の 1・2。

**移動の形**　削除と挿入の間に頁のコードを動かさない。

1. 移す元へ `beforeinput`（`deleteByDrag`）、落とす先へ `beforeinput`（`insertFromDrop`）を、どちらも変更の前に送る。
2. 挿入が止められたら何も変えない。削除だけが止められたら、許されていれば写しにする（今と同じ）。
3. 今の選択と落とす先をもう 1 度確かめ、削除と挿入を続けて行う。
4. 最後に両方の `input` を送る。途中でやめて元へ戻す口 `abandon` は要らなくなるので消す。

Chrome は「削除 → `input` → `beforeinput`」の順で送り、挿入が止まると文字は消えたままになる。Input Events の仕様はこの 2 つの順を定めていない。文字を失わないことを優先し、順の違いは `drag-differences.txt` に理由つきで載せる。

**取り消しの形**

- `EditHistory.Replaced` も、欄の `Valued` と同じく、今の文字が記録と同じかを確かめる。違えばその操作は戻せない。
- 操作 1 回の全ての段が今の文書で行えると分かってから、全てを行う。1 つでも行えなければ何も変えず、今の規則どおり飛ばして残す。
- 文書の外の節への書き込みを「戻せた」と数えない。同じ操作の前の段が戻す節は、戻った後の所で確かめる。

**試験**　点検の `DropRollback`（対照・組み直し・前に足す・取り消し・移した先だけの取り消し）と `DropShift`（1 文字・2 文字）。やり直し。`DraggedTextTest` の乱数の割り込みに、`innerHTML` での組み直しと文字の前置きを足す。`ContentEditableDragsTest`・`ContentEditableOperationsTest`・`EditPropertyTest`。

**完了条件**　どの割り込みでも、運んだ文字がちょうど 1 度だけ残り、無関係な文字が変わらない。Chrome の表との違いは全て理由つき。

<a id="m6a-13"></a>

#### M6a-13　フォームの規則を 1 つにする

**直すもの**　[§1.2](#defects) の 8〜11。

| 規則 | 形 |
| --- | --- |
| 持ち主 | `formOf` 1 つ。`form` 属性があれば、その id の form だけが持ち主になる。空・先が無い・form でないなら持ち主なし。`FormController#getFormOwner` を消し、`getForm`・`elements`・検証・送信・リセットが同じ答えを使う |
| 無効 | 自分の `disabled` か、無効な祖先の `fieldset`。その `fieldset` の最初の `legend` の中は除く。`:disabled`・`:enabled`・フォーカス・クリック・キー・編集・検証・送信・ポップアップ・アクセスキー・無効化の範囲が、全てこの 1 つを読む。今は 11 のクラスの 16 か所が `disabled` 属性を直に読む |
| 送信 | 送る項目は種類ごとの口から集める。`select`（`multiple` を含む）を足し、無効な欄と、選ばれていない `radio`・`checkbox` を除く |
| リセット | 種類ごとの口で初期の値へ戻す。`select` は `selected` 属性の状態へ |
| `requestSubmit` | 送信ボタンでない、または別の form のものなら、送信の前に断る。例外の種類は Javadoc と標準を照らして決める |

`fieldset` の `disabled` が変わったら、中の欄の `:disabled` が当たり直すように無効化の範囲を広げる。範囲は、その `fieldset` の中の欄の数に比例させる。

**試験**　持ち主の 4 通り（祖先・属性・空・先なし）× 照会・検証・送信・リセット。無効な `fieldset`、最初と 2 つ目の `legend`、入れ子、属性の付け外し、欄の移動。`select` の単一・複数・無効な選択肢。`requestSubmit` に送信ボタン・別の form のボタン・`div`。WPT の `html/semantics/forms` は段の選択に入っていないので、期待する値は仕様の文から決める。

**完了条件**　公開 API と内部の答えが全ての組で一致する。`disabled` 属性を直に読む所は規則の 1 か所と、属性そのものを映す `isDisabled` だけ。

<a id="m6a-14"></a>

#### M6a-14　装置・窓・復号器・通信の寿命をそろえる

**直すもの**　[§1.2](#defects) の 12 と、同じ形のまだ見ていない所。M6a-10 の組 3 を引き継ぐ。

**決めること**　開いた物は、開いた直後に持ち主の `OwnedResources` へ渡す。途中の失敗も普通の終わりも、作った逆順に 1 度だけ閉じ、1 つの失敗で残りを止めない。もう 1 度閉じれば続きから進む。GPU の物は使い終わりを待ってから壊し、作る前の結び付けを戻す。

**手順**

1. 閉じられる物を全て挙げ、持ち主・閉じる順・閉じた後の呼び出し・試験の 1 つの表にする（GL・Vulkan の装置と物、描画器、Win32・Wayland・GLFW の窓、動画と音の復号器、HTTP の流れ、スレッド）。
2. 失敗を注入する試験の代わりの部品（`GlApi`・`NativeCall`・Vulkan）で、作る途中と閉じる途中の全ての呼び出しの位置を 1 つずつ失敗させる。
3. 落ちた所を `OwnedResources` に載せ替える。`GlDevice` の作成と終了から始める。
4. 表に無い、閉じられる型を落とす番人を足す。

**完了条件**　どの位置で失敗しても、残る物 0・結び付けの差 0・閉じた回数は各 1。表の全ての行に試験がある。

<a id="m6a-15"></a>

#### M6a-15　変更の経路を横断して点検し、rc.11 を公開する

**1. 横断の点検**　経路と状態の全ての組を、`ViewCombinationContractTest` を広げて自動で見る。直した件だけでなく、同じ原因のほかの組が残っていないことを確かめるため。

- 経路: DOM の挿入・削除・置き換え、`innerHTML`、`textContent`、`splitText`、`replaceChildren`、別の文書への移動、`Range` の操作、`data-list` と `{{…}}` の更新、編集、解析器の挿入。
- 状態: 範囲と選択、フォーカス、ホバーと押下、Top Layer、ポインタの捕捉、スクロール量、観測者、番号とハンドル、フォームの持ち主、補間、メディア、取り消し。
- 見ること: 増分と作り直しの一致、当たりと要素の往復、別のビューの出力が変わらないこと、残る要素の数。

**2. CI の 1 件（不具合 13）**　`VoxelGameTest#whereAndWhenChunksAreBuiltDoesNotChangeTheWorld` の失敗の原因を、見本の組み立てと 3D の描画に分けて調べる。落ちたときに世界の形と画素を書き出すようにし、Linux で条件（コア数・脱出解析）を変えてくり返す。原因が分からないまま、やり直しの緑で合格にしない。

**3. 全ての検査**（最後のコードで 1 度に）

- `costgate-baseline.txt` の、軽くなった 6 行（`showcase`・`voidwave`・`surface_test`・`animation_test`・`media_test`・`item_block_test` の `open`）を締める。
- 全モジュールの試験、`ApiSignatureTest`、`-Dverify.oracle=true`、`costGate`・`memoryAndLatencyGate`、`:core:wptTiers`、`:core:wptJsSmoke`、`consumerChecks`、`scripts/ci-linux.ps1 -Full`、MOD の `scripts/check.sh --engine`。

**4. 発行**　push → CI が緑 → 前に作った未公開の `build/candidates/2.0.0-rc.11`（`4269c5fa0` のもの）を退避 → `bash scripts/publish-candidate.sh 2.0.0-rc.11` → 成果物・実窓・MOD の確認 → タグとプレリリース → 公開したファイルから取り直して MOD を確認。[変更時の扱い](#candidate-results) に従って 7H の自動の項目を取り直す。

**5. MOD への取り込み**　`build/p6-handoff/` の 2 つの差分（`mod-java-only-3d.patch`、次に `mod-voxel-check.patch`）を版の更新と一緒に当てる。`ReactiveStateStoreTest#testNumericStyleBindingsReachLayoutThroughThePatchTable` は、数の `style` が属性に見えないことを確かめているので 1 行直す。MOD の注釈と文書（19 ファイル）が引く「PUBLIC_API_DESIGN」は、[§2.5](#public-api) と [記録 18](archive/18_public_api_design_through_m6f11.md) へ付け替える。`docs/TEST_SPEC_MANUAL_7H7.html` のリンク 1 つは、エンジンの `dev` を push した時点で切れる。

**完了条件**　[§1.2](#defects) の P0・P1 が 0。未検査の項目が無い。公開した rc.11 で MOD の検査が合格する。

<a id="m6a"></a><a id="alpha-prep"></a>

#### M6a　alpha を Maven Central へ出す

準備は済んでいる（2026-12-23）。`main` の木は `scripts/MakeDistribution.java` が `dev` から作り、`main` の `release.yml` が署名し、`scripts/CentralBundle.java` が検査して Central Portal へ送る。公開は人が押す。手順は [CONTRIBUTING の「公開」](../../CONTRIBUTING.md)、記録は [記録 16](archive/16_rearchitecture_plan_through_m6a10.md#alpha-prep)。

- **残り**　利用者が User Token・署名の鍵・GitHub の環境 `maven-central` を用意する。Central への実際の送信と、GitHub での `release.yml` は、まだ 1 度も動かしていない。
- **完了条件**　`2.0.0-alpha.1` を空の環境から解決し、外部の利用例と MOD が動く。

<a id="m6f"></a><a id="m6f-12"></a>

#### M6f-12　alpha の後に足す口

どれも型へのメソッドの追加か新しい型で、互換を壊さない。MOD と Lunex の要望から来たもの。上から順に行う。

| 件 | 今 | 足す形 |
| --- | --- | --- |
| `copy`・`cut`・`paste` と `InputEvent#getDataTransfer` | イベントを送らない | Clipboard API の `ClipboardEvent` と、Input Events の `dataTransfer`。文字でない形式はビューの中だけで持つ |
| `scrollIntoView` の指定 | 引数なし（`block: "start"`）だけ | CSSOM View の `ScrollIntoViewOptions` |
| 見えないビュー | 知らせる口が無い | Page Visibility の `getHidden`・`getVisibilityState`・`visibilitychange`。見えない間は `requestAnimationFrame` を止め、タイマーを間引く |
| 温めの口 | 内部の `EnginePrewarm` だけ | `BulixEngine` の static の口。MOD の計測で差が出なければ、口を足さず `EnginePrewarm` を消す |

`<img>` と背景がホストのテクスチャを受ける口と、描き手をまとめて呼ぶ口は、MOD の計測の値が出てから決める。F5・F12 と IME の候補の窓は MOD の側の仕事。

<a id="m6f-8"></a>

#### M6f-8　配った alpha と照らして beta を出す

外部の利用例（利用者が実装する拡張を含む）を、配った alpha でコンパイルして保存する。次の候補では、依存の JAR だけを替えて動かす試験と、同じソースをコンパイルし直す試験を分けて行う。公開 API の形の変更を、この段まで先送りしない。

**完了条件**　説明の無い破壊的な差 0。対応表・Javadoc・安定度・既知の制限が配布物と一致する。GA の後の安定した API は SemVer に従い、廃止は少なくとも 1 つの小さい版で告げてから、次の大きい版以降で消す。

<a id="m6j"></a>

#### M6j ④⑤　Wayland を仕上げて既定にする

`fractional-scale-v1` と `viewporter`、`text-input-v3` の IME、`wl_data_device` のクリップボードを実装する。Linux の既定の窓の系を Wayland に替え、使えない環境では GLFW にする。`xdg_popup` は [P3](ENGINE_FEATURE_PLAN.md#p3) で扱う。

**完了条件**　実際の Wayland の窓で、表示・入力・IME・コピー・OS からのドロップ・画面の倍率の変化を確かめる。

<a id="m6g"></a>

#### M6g ②〜⑥⑧　WPT の目標と安全の検証

| 項 | 中身 |
| --- | --- |
| ② | WPT 段 1・段 2 の GA の目標の率を実測から決める。`-webkit-` の互換（`line-clamp` の 24 件ほか）を分母に入れるかもここで決める |
| ③⑧ | 対応する CSS の一覧と既知の制限を、`PropertySpecs` と試験の結果から生成する（`COVERAGE.html` の手書きの表は古い） |
| ④ | 解析器のファズを Jazzer で回す |
| ⑤⑥ | 残りの資源の上限、`FontSources` のパスの制限、`SECURITY.md` |

<a id="m6h"></a>

#### M6h　v2.0.0 GA

- MOD の依存を Maven Central の公開版にする。
- macOS の窓なしの CI、呼び出しのグラフによる使われていないメソッドの棚卸し。
- 同じ条件での Chrome との比（[§4.6](#targets)）と、低性能 PC の実機。
- 第三者の許諾、最小の文書、長時間の安定。

**完了条件**　[§4](#gates) の全ての判定と [§4.6](#targets) の GA の条件を満たす。

<a id="fixes"></a>

### 3.3 M7　CSS の生成・照合・無効化

CSS の追加と変更は `PropertySpecs` から始め、文法・格納する型・算出値・文字列化・下の層の読み手を一組で確かめる。

<a id="m7-8"></a>

#### M7-8　CSS の構文・値・カスケードの不整合（323 件）

- **対象**　CSS2/syntax 66（`@charset` 34・文字コード 8）、CSS2/css1 56、css-variables 55、css-color 60（古いシステム色の別名 23）、css-values 29、css-conditional 20、css-cascade 9、CSS2 の言語と属性の既定値のセレクタ。`white-space` を `white-space-collapse` と `text-wrap-mode` のショートハンドにする。
- **注意**　文法の厳しさを変えると reftest が落ちることがある。`WptParsingRatchetTest` に加えて `:core:wptTiers` も回す。

**完了条件**　[WPT の共通](#m8-wpt) に加え、構文と算出値の合格が減らない。

<a id="m7-9"></a>

#### M7-9　規則の追加・照合・一括の削除を変わった量に比例させる

| 今の費用（2026-12-22・開発機） | 直し方 |
| --- | --- |
| 規則を 1 つ足すと全体を組み直す（2,000 行で 13.4 ms・4,035 要素）。動いている補間が初めへ戻る | 先に補間の巻き戻りを直す: 元の参照でなく、補間の宣言と終わりの値で同じ変化かを見る。次に、足した・消した規則の対象のセレクタから解き直す要素を絞る。絞れない規則だけ全体へ退く |
| 5 段の子孫結合子が、深さ 10・20・40 で 0.10・0.87・8.9 ms | 「この祖先より上では合わない」と分かった段から上の結合子へ戻る。1 回の照合の中だけで使い、記憶を足さない |
| `querySelector("#id")` が 16,000 要素で 97 µs（`getElementById` は 1.8 µs） | id だけ・id で始まる問いは文書の索引から引く |
| `innerHTML = ""` が 64,000 子で 6.5 秒 | 子の全ての削除を 1 度に行い、通知を 1 組にする（DOM §4.2.3 replace all） |

**完了条件**　1 つの規則の追加で解き直す要素が当たる要素の数に、削除と照合が件数・深さに比例する。補間が巻き戻らない。`ItemCountScalingTest`・`FrameOracle`・WPT の `css/selectors`・`css-transitions`・`dom/nodes` で見る。

### 3.4 M8　配置の正しさと費用

<a id="m8-wpt"></a>

**WPT の段に共通の進め方**　件数は「直れば合格しうる上限」で、目標の値にしない。

- 系統ごとに代表の 1 例を、独立に決めた期待値（位置・大きさ・色）の単体の試験にする。書体や画像の読み込みの差と分ける。
- 情報が最初に失われた境界で直し、規則は決定元を 1 か所にする。
- 直した後に `:core:wptTiers` の全件を回し、新しい合格と後退を別々に記録する。相殺しない。
- 各段の完了条件: 系統ごとに原因・直した境界・増減を記録し、残した系統は理由を書いて次の段か機能計画へ回す。後退 0。

<a id="m8-16"></a>

#### M8-16　行と文字の整形の不整合（残り）

①〜⑰で段 1 は 11,288 → 12,162（+874）、後退 0。残りの試験ごとの原因は [記録 16](archive/16_rearchitecture_plan_through_m6a10.md#m8-16)。

| 残り | 直し方 |
| --- | --- |
| 文字の中の float（改行 2 件と、CSS2/floats の同じ形） | float を区間の境目にせず、行を組む側が行の中で float を置く |
| 空白 48 件（うち `textarea` 21 件） | `textarea` の中身を流れの文字として組む。`text-wrap: balance`、タブ、ぶら下がる空白のはみ出し |
| 生成内容とマーカー | `::marker` の UA のスタイル、`::before`・`::after` を `list-item` にしたもの、`display: inline flow-root list-item`、`text-overflow` の文字列 9 件 |
| `::first-letter` | `<q>` の引用符の生成、デーヴァナーガリーの結合のまとまり、背景の右端 |
| 行の高さ 5 件 | 負の行間の重なりほか。2 件は書体の環境の差で、不具合ではない |

行の分け方が変わると画素のゴールデンが変わる。書き直しは人が確かめる。

<a id="m8-17"></a>

#### M8-17　表と、表の中の display（367 件）

`*-applies-to`（表の中の `display` ごとに、全ての要素に効くプロパティを試す）、CSS2/tables（無名の箱 42・固定の表 14）、css-tables。表の中の箱の背景と枠を描く順と、無名の箱の生成を CSS 2.2 §17 に合わせる。`colgroup` の無い `<col>` の幅も読む。

<a id="m8-18"></a>

#### M8-18　ブロックの寸法・比率・直交する書字方向（886 件）

CSS2/normal-flow 255（最小と最大の寸法・%・置換要素）、aspect-ratio 99、contain-intrinsic-size 30、intrinsic-percent-replaced 17、margin と float、直交する流れの寸法、body からの書字方向の伝播 20、フォーム部品 58、css-overflow、css-ui。縦書きの絶対配置の残り約 32 件（ルートが `vertical-rl` のときの初めの包含ブロックと、大きさの変更の後の直交するルート）もここ。式は `BoxSizing` と `Baselines` に集め、整形ごとに写さない。

<a id="m8-19"></a>

#### M8-19　flex と grid の揃えと最小の大きさ（581 件）

css-grid/alignment 141、css-flexbox 220（最小の幅と高さ・比率を持つ画像・ベースライン）、grid-items 51、subgrid 33、layout-algorithm 26、css-align。位置指定の箱の `justify-self`・`align-self` と、ブロックの `align-content`（高さを指定した `<button>` の縦の中央もこれで直る）を含む。

<a id="m8-20"></a>

#### M8-20　断片化・包含・錨の不整合（段 2。452 件）

css-break 137、css-contain 123、css-anchor-position 119、css-multicol 34、css-ruby 17。size の封じ込めの内在サイズ（`contain-intrinsic-size`）と、ruby の注記の配置は未実装。注記の配置が入れば、偶然の一致が外れて落ちた 3 件（`ruby-base-different-size`・`ruby-bidi-004`・`letter-spacing-212`）が戻る。

<a id="m8-24"></a>

#### M8-24　配置と解き直しに残る、件数と深さの比例を外す

表示は正しいが、件数か深さで急に遅くなるもの。値は 2026-12-22 の開発機。

| 件 | 今の費用 | 直し方 |
| --- | --- | --- |
| float の横の BFC の入れ子 | 段ごとに倍。10 段で 86 ms・166 MB | 先に残りの幅を求めて 1 回で組む（`FloatAvoid.place`） |
| 割れない長い語 | 4 万字で 650 ms | 境目は語で 1 度、幅は行に入る範囲だけを測る（`InlineLineBuilder.breakWithin`） |
| カウンタとスクロール | 2,000 行のスクロールで 4,005 要素を解き直す | 箱に効かない `SCROLL` だけの台帳では、全体を解かない |
| 塊の鍵の無い流れ | 8,000 行の 1 件の編集が 2.4 → 22.8 ms | 鍵を作れる区間を塊に分け、鍵の無い塊を無くす（`BlockFlow`） |
| flex の項目の自動の最小の大きさ | 8,000 行の編集が 4.4 ms（`min-width: 0` なら 1.6） | 変わった子だけを測る |
| ビューポート単位を使う `--*` | 幅の変更で 2,004 要素 | 使った変数の値が変わった要素だけを解く |
| 親の背景だけの変化 | 8,000 子で 8,001 要素 | 継承を求めた欄が変わったときだけ、子を解き直す |

1 件ごとに、落ちる試験（数と確保量）→ 修正 → `FrameOracle` → 1 コミット。判定用の印や新しい記憶は足さない。`ItemCountScalingTest` に「塊の鍵の無い流れ」「長い段落」「入れ子の深さ」を足す。

**完了条件**　1 件の変更で組み直し・解き直す箱と確保量が、総数に比例しない。深さと文字数には 1 乗。

### 3.5 M9　描画・シーン・合成・補間

<a id="m9-3b"></a>

#### M9-3B　視覚値の残りと、背景・枠の不整合

背景・マスク・枠・影・置換の中身は型付きにした（[記録 12](archive/12_plan_implementation_notes.md#m9-3b)）。残りは次の 5 つ。

1. **HTML の `transform-box`**　枠と余白のある箱で基準の違いが現れる例を作り、静止・補間の途中・当たり判定・CSSOM の矩形を照らす。SVG の今の基準は変えない。
2. **`CssSyntax#VALUE_CACHE` を消す**（[§3.2](#exceptions)）。
3. **別の出所の画像**　出所を区別できる情報をエンジンと試験の側に持たせてから、別の出所での `image-orientation: none` を無視する（WPT 4 件と、同じ出所の対照）。
4. **キーフレームの中の緩急**　`@keyframes` の段に書いた `animation-timing-function` を無視し、要素の緩急で全区間を進む（2026-12-24 に再現）。段ごとの緩急を補間の表へ入れ、論理と描画で同じ値を使う。
5. **WPT 736 件**　CSS2/backgrounds 218、background-size 100、mask-image 63、枠と border-image、グラデーション 36、image-set 21、変形・フィルター・合成。値の解決（位置の %・比率・くり返し）の決定元を 1 つにする。

**完了条件**　描画での CSS の再解析 0、[§3.2](#exceptions) の例外 0。画像の候補を選ぶ所が 1 か所。視覚の機能 1 件の手の編集が 4 ファイル以内。3 者の画素が一致する。

<a id="m9-6"></a>

#### M9-6　論理と描画の待ち、画像の復号と転送

平均の時間は [M9-5](#m9-5)、遅いフレームを作る待ちはこの段で扱う。

| 今の形 | 直し方 |
| --- | --- |
| 滑らかなスクロールが論理の段だけで進み、論理が塞がる間は止まる。量を整数の px に丸める | 減速を、確定したフレームに載せた曲線として描画の側で進め、進んだ量を論理へ返す（補間と同じ形） |
| ローカルの画像を描画のスレッドで読んで復号する。128 枚を超えると全てを捨てる | HTTP と同じ 1 本の経路で、取得のスレッドが復号する。上限は枚数でなく画素のバイト数にして予算へ入れる。寸法は画素を手放しても残す |
| `HttpImageFetcher` に、使っている画像のバイトの上限が無い | 同上。手放した画像は、描くときだけ復号し直す |
| GPU が画像ごとに溜めた図形を吐く。Vulkan が提示のたびに完了を待つ | 同じ状態の画像をまとめて描く。待ちは面ごとのコマンドプールで無くす |

先に、論理を 200 ms 塞いだときの止まりと、画像 200 枚の頁の最初の描画の最大のフレームを数にする。GPU の装置の喪失からの作り直しが無いこと（調査の報告）も確かめる。

**完了条件**　論理が塞がってもスクロールが進む。描画のスレッドの復号 0。使っている画像が予算を超えても、取得と復号が収束する。

<a id="m9-5"></a>

#### M9-5　Chrome 比 1.15 倍を超える場面

| 残る費用 | 分かっていること |
| --- | --- |
| 1 要素を解く費用 | `showcase` のホバーは解き直す要素が Chrome と同じ 2 つで、0.14 ms 対 0.007 ms。計測の間は JIT の途中の段で動き、20 万フレーム回した後は Chrome の約 2 倍 |
| 行の前処理 | `varied-list` の幅の変更は 16.8 ms 対 7.9 ms。語の切り出し・語の幅・改行の分類・書体の選びを、幅が変わるたびにやり直す（レイアウトの 81%） |
| 動く項目の走査 | 静止中のアニメーションの描画が 3.53 倍。GL の文書の全体の font-size |
| 描き直す面積 | `showcase` の幅・style・ホバーの CPU と DPR 2 |
| 何も解き直さないフレーム | 5〜6 µs 対 3 µs。60 Hz の 1 フレームの 0.04% |

1. 順 15〜17 の後に測り直し、効く順に並べる。1.15 倍以下になった場面は外す。
2. 場面ごとに「数 × 1 件の費用」に分ける。
3. 算出値の共有と、行の前処理の保持は [§2.3](#contracts) に鍵を足す案になる。文字の編集では行の箱が必ず替わるので、箱でなく文字の節と書式を単位にする。効果と保持ヒープを測ってから、採るなら先に表へ書く。

**完了条件**　[§4.6](#targets) の全ての場面が 1.15 倍以下。届かない場面は内訳と理由を示して利用者に決めてもらう。条件を黙って緩めない。

<a id="stage-index"></a>

### 3.7 完了した段

結論と記録の場所だけを置く。

| 段 | 結果 | 記録 |
| --- | --- | --- |
| M0〜M2c | 計測の土台、型付きの不変のスタイル、不変の断片。旧 `LayoutBox` の経路を削除 | [07](archive/07_plan_m0_to_m2c_before_course_correction.md) |
| M3〜M5 | シーンと描画の 1 本化、段組の断片化、論理と描画の分離、保持層、DOM の整理 | [09](archive/09_plan_v3_through_m3g.md) |
| M6b〜M6e・M6i・M6j ①〜③ | 純 Java の書体、動画の口と OS の復号器、Win32・WGL・Vulkan の FFM、`:core-lwjgl`、Wayland の窓・GL・Vulkan | [09](archive/09_plan_v3_through_m3g.md) |
| M7-0〜6・M8-1〜9・M9-1 | CSS の生成と無効化、論理座標、行と書体、段組、grid と表、祖先の切り抜きと根の合成 | [11](archive/11_plan_through_m9-2-1.md) |
| <a id="m7-7"></a>M7-7 | 兄弟を対象にする `:has()` の探索の範囲と無効化をそろえた | [12](archive/12_plan_implementation_notes.md#m7-7) |
| <a id="m8-10"></a>M8-10 | 行の中の原子の未解決の子も、置いた後に一度だけ渡す | [12](archive/12_plan_implementation_notes.md#m8-10) |
| <a id="m8-11"></a>M8-11 | grid の占有表。全て空の `auto-fit` でも線の番号を保つ | [12](archive/12_plan_implementation_notes.md#m8-11) |
| <a id="m8-12"></a>M8-12 | 前回の子の断片を、先頭から探し直さずに引く | [12](archive/12_plan_implementation_notes.md#m8-12) |
| <a id="m8-13"></a>M8-13 | 文書の全体の文字の大きさの変更を 171 → 27.9 ms（Arial） | [12](archive/12_plan_implementation_notes.md#m8-13) |
| <a id="m8-14"></a>M8-14 | 解き直す要素の数が、測った全ての場面で Chrome と一致 | [12](archive/12_plan_implementation_notes.md#m8-14) |
| <a id="m8-15"></a>M8-15 | 流れの外の箱の静的位置と縦書き。段 1 +302・段 2 +6。残る 76 件は M8-18・M8-19 と `<object>`（[機能計画 P5h](ENGINE_FEATURE_PLAN.md#p5)） | [14](archive/14_roadmap_through_7g4.md#m8-15) |
| <a id="m8-21"></a>M8-21 | 変更の直後の位置の問いが、確定した値を答える | [14](archive/14_roadmap_through_7g4.md#m8-21) |
| <a id="m8-22"></a>M8-22 | 表・flex・grid を塊ごとに使い回し、画面の外を組まない | [14](archive/14_roadmap_through_7g4.md#m8-22) |
| <a id="m8-23"></a>M8-23 | 文書の全体のスクロールを、内側の箱と同じ経路にした | [14](archive/14_roadmap_through_7g4.md#m8-23) |
| <a id="m9-2a"></a>M9-2A | Top Layer の順を対話の状態に集め、CSS の整数を小数から分けた | [12](archive/12_plan_implementation_notes.md#m9-2a) |
| <a id="m9-2b"></a>M9-2B | 流れの外の箱の振り分けを線形にした | [12](archive/12_plan_implementation_notes.md#m9-2b) |
| <a id="m9-2c"></a>M9-2C | 描画順・位置・切り抜き・効果・スクロールを別々に持つ | [12](archive/12_plan_implementation_notes.md#m9-2c) |
| <a id="m9-2d"></a>M9-2D | 当たり判定とホイールが、描画の逆順と同じ切り抜きを使う | [12](archive/12_plan_implementation_notes.md#m9-2d) |
| <a id="m9-2e"></a>M9-2E | 保持を断った理由と、もう 1 度試す条件をそろえた | [12](archive/12_plan_implementation_notes.md#m9-2e) |
| <a id="m9-2f"></a>M9-2F | スクロールの中身を、補間と同じ保持の経路へ移した | [12](archive/12_plan_implementation_notes.md#m9-2f) |
| <a id="m9-2g"></a>M9-2G | 動く層の走査を分け合い、CPU と GPU の費用を分けた | [12](archive/12_plan_implementation_notes.md#m9-2g) |
| <a id="m9-2h"></a>M9-2H | GPU の作業層を使い回す。幅の往復で 96 → 3 枚 | [12](archive/12_plan_implementation_notes.md#m9-2h) |
| <a id="m9-2i"></a>M9-2I | 背景を読む効果の範囲だけを描き直す。全面 160 / 160 → 0 回 | [12](archive/12_plan_implementation_notes.md#m9-2i) |
| <a id="m9-2j"></a>M9-2J | 複数のビューの資源の予算と回収 | [12](archive/12_plan_implementation_notes.md#m9-2j) |
| <a id="m9-2k"></a>M9-2K | 層の出入りでの全面の描き直しを、360 フレーム中 35 → 1 回 | [12](archive/12_plan_implementation_notes.md#m9-2k) |
| <a id="m9-3a"></a>M9-3A | 変形・フィルター・切り抜き・画像を宣言のときに型付きにした | [12](archive/12_plan_implementation_notes.md#m9-3a) |
| <a id="m9-3c"></a>M9-3C | 要素の扱いを `ElementDefinition` に集めた。下の層のタグ名の読み 0 | [12](archive/12_plan_implementation_notes.md#m9-3c) |
| <a id="m9-3d"></a>M9-3D | 確定したフレームから DOM への読み書き 0 | [12](archive/12_plan_implementation_notes.md#m9-3d) |
| <a id="m9-4"></a>M9-4 | 補間の持ち手をビューに 1 つにした | [14](archive/14_roadmap_through_7g4.md#m9-4) |
| <a id="m6g-0"></a>M6g-0 | Chrome と比べる方法と負荷を固定した | [12](archive/12_plan_implementation_notes.md#m6g-0) |
| <a id="m6g-1"></a>M6g-1 | 表示を照らしてから比べる計測と、低性能 PC の初めの測定 | [14](archive/14_roadmap_through_7g4.md#m6g-1) |
| <a id="m6a-0"></a>M6a-0 | サービスと書体の登録をビューごとに分けた | [12](archive/12_plan_implementation_notes.md#m6a-0) |
| <a id="m6a-1"></a>M6a-1 | 静止中の起床 0 | [12](archive/12_plan_implementation_notes.md#m6a-1) |
| <a id="m6a-2"></a><a id="m6a-3"></a>M6a-2・3 | エンジンと MOD の結合を断ち、Minecraft 固有のものを MOD へ移した | [12](archive/12_plan_implementation_notes.md#m6a-2) |
| <a id="m6a-4"></a>M6a-4 | Bulix へ改名し、5 成果物の座標を固めた | [14](archive/14_roadmap_through_7g4.md#m6a-4) |
| <a id="m6a-5"></a><a id="m6a-5b"></a>M6a-5 | エンジンを `bulixengine/bulix` へ分けた（2026-12-22）。両側が相手なしで組めて検査できる | [16](archive/16_rearchitecture_plan_through_m6a10.md#m6a-5) |
| <a id="m6a-6"></a><a id="m6a-7"></a>M6a-6・7 | 公開の面の欠陥の修正と夜の検査。重複した実装 17 件の統合 | [12](archive/12_plan_implementation_notes.md#m6a-6)・[14](archive/14_roadmap_through_7g4.md#m6a-7) |
| <a id="m6a-8"></a>M6a-8 | CI で Linux・装置・Windows を回す。番人と整形の終わりの整理 | [16](archive/16_rearchitecture_plan_through_m6a10.md#m6a-8) |
| <a id="review-1224b"></a><a id="review-1224c"></a><a id="m6a-9"></a>M6a-9 | 編集の位置を 1 つの型にした。外からの点検 2・3 の 7 件を直した | [16](archive/16_rearchitecture_plan_through_m6a10.md#m6a-9) |
| <a id="m6a-10"></a>M6a-10 | 利用者の取っ手の寿命、外したときの手順、状態の値の束縛。残った組は M6a-11 と M6a-14 が引き継いだ | [16](archive/16_rearchitecture_plan_through_m6a10.md#m6a-10) |
| M6f-1〜7 | 公開 API の面・所有・Web の型・拡張・Java UI・公式の利用者 | [13](archive/13_public_api_through_7g4.md) |
| M6f-7H・9〜11 | 配布の検証（rc.1〜rc.10）、時刻・入力・例外の形、動作の契約、複数行の編集 | [18](archive/18_public_api_design_through_m6f11.md) |
| P6a〜P6e | 3D（`viewport-3d`） | [19](archive/19_engine_3d_plan_p6.md)・[機能計画 §3.4](ENGINE_FEATURE_PLAN.md#p6) |

<a id="gates"></a>

## 4. 検証と KPI

<a id="checks"></a>

### 4.1 各段の共通の判定

| 検証 | 判定の仕方 |
| --- | --- |
| 仕様どおりの値 | 直す前に落ちる例を固定し、位置・色・画素の数・当たった要素・操作の可否を独立に決める。増分と全面が同じ誤りを返す場合も見つける |
| 配置の保存 | 配置の対象 → 包含ブロック → 断片 → シーンの対応を照らし、消失と重複を 0 にする。正当な列の分割・非表示・窓の外の省略は分ける |
| 増分の更新 | `:core:test`、`-Dverify.oracle=true`（`-P` では効かない。既定と CI では無効）、部分と全面の描画の比較。変更の往復、別の履歴から同じ最後の状態、スクロールと補間の途中も含める |
| 描画器 | CPU・GL・Vulkan の画素と基準の画像。差があれば対象・許す条件・原因を書く。回していない環境を合格にしない |
| WPT | 常時のスモークに加え、対象の仕様と段の一覧を比べる。新しい合格と後退を別々に見て、相殺しない。偶然の合格を外すときは、試験と参照の画像と残る課題を残す |
| 性能 | `:core:costGate`・`:core:memoryAndLatencyGate` の上限を守る。時間の主張は同じ機械での交互の A/B の中央値。初回・定常・差分・保持ヒープを分ける |
| 計算量と資源 | 件数を増やし、全体の組みに二次の増加が無いことと、1 件の変更で組み直す数と確保が総数に比例しないことを見る（決定 DO）。GPU は使用中・完了待ち・空きの内訳と、回収の後の残りを比べる |
| 持ち主と境界 | 記憶の鍵・寿命・作り直しの試験を §2.3 と `cross-frame-state.txt` に載せる。層の依存、可変の static、消した型を番人で見る |
| 公開 API | [§2.5](#public-api) の契約試験、署名、依存の向き、Web IDL の対応表。beta の前は、配った alpha でコンパイルした物の実行と、コンパイルし直しを分けて見る |

<a id="candidate-results"></a><a id="rc10-results"></a><a id="split-rehearsal"></a>

#### 候補の記録と、変更時の扱い

**今の基準は `2.0.0-rc.10`**（2026-12-23、`3df0525e1`。Windows 11・Temurin 21・25・RTX 3070 Ti）。rc.1〜rc.9 と分割の予行の記録は [記録 16](archive/16_rearchitecture_plan_through_m6a10.md#candidate-results)、候補ごとの成果物の印は `build/candidates/<版>/manifest.tsv`。

| 項目 | rc.10 の結果 |
| --- | --- |
| 発行と配布物 | `publish-candidate.sh` の検査の問題 0。窓なしの外部利用例 6 通り、実窓 4 通り（GLFW・Win32 × クラスパス・モジュールパス）、WPT の JS 7 / 7 |
| 共通の回帰 | CI の Windows は core 4,959・desktop 70、Linux Full は 5,467、失敗 0。`costGate`・`memoryAndLatencyGate`（両 OS）。独立照合つきの変異の試験 115。WPT の段の全件は後退 0 |
| MOD（`84c1d614`） | 公開先から取った 9 ファイルを照合し、516 件・GameTest 6＋6 が合格 |
| 実機（配布 JAR） | 文字の入力と編集、品物、束縛、文書、描画、画像、動画、開き直しが期待どおり。例外 0 |
| 以前の版の合格を引き継いだ項目 | 音を耳で聞く確認、IME の変換、Shift を押しながらの選択、YouTube ほか（利用者の判断。2026-12-23） |
| 組み直し | 同じコミットと同じ JDK の版なら、バイト単位で一致する。WSL は JDK の版が違い、`module-info.class` と javadoc の付属と、それを含むハッシュだけが違った |

**変更時の扱い**

- エンジンの版・成果物・依存の情報が変わったら、新しい版を発行し、元のコミットの回帰の試験を含めて全体を取り直す。古い版の結果は記録に残す。発行した版を上書きしない。
- MOD だけの変更なら、5 成果物と依存の同一性を照らし、MOD の組み立て・同梱・全件・GameTest と、影響する実機の操作を取り直す。エンジンの結果を引き継ぐときは根拠を書く。
- 試験の環境か手順を変えたら、対象の結果を取り直す。回していない必須の項目、版の不一致、説明の無い試験の欠けがあれば保留にする。
- 結果には、日付、OS、JDK、装置、コマンドか操作、合格・失敗・飛ばした数、回していない理由を付ける。

### 4.2 位置指定の子が多い文書の確保量

`position:relative` の下に兄弟を並べ、各兄弟に `absolute` を 1 つ置く（400×300、DPR 1、CPU。M9-2B）。確保の差は兄弟の数に比例する。

| 兄弟 | 初回の構築の確保（opacity 1 / .5） | シーンの組み立て（経路なし / 各兄弟が主） |
| ---: | ---: | ---: |
| 1,000 | 23.2 / 26.6 MB | 3.12 / 4.56 ms |
| 2,000 | 44.6 / 50.2 MB | 12.01 / 15.14 ms |
| 4,000 | 82.8 / 95.3 MB | 22.07 / 28.57 ms |

番人は `OofRouteCostTest`（比べる回数と確保する枠が、子 1 つあたり 16 以下）と、`costGate` の `oof-siblings-1000 resizeexact`。回し直しは `CompareRunMain audit`。

<a id="wpt-gates"></a>

### 4.3 WPT の基準

[summary.tsv](../../core/src/test/resources/wpt/tiers/summary.tsv) の真の合格を使う。**主の指標は、合格に数えられる種類（reftest・layout・parsing）だけを分母にした率。** JavaScript を走らせる試験、crashtest、疑いのある一致は数えない。GA の目標は [M6g ②](#m6g) で決め、GA の後の目標 90% も同じ分母で見る。

| 区分 | 合格 / 分母 | 内訳と注意 |
| --- | --- | --- |
| 段 1 | **12,316 / 15,754（78.2%）** | reftest 11,594 / 14,224、layout 421 / 902、parsing 301 / 628。全件の分母では 58.6%（21,018） |
| 段 2 | **1,075 / 2,001（53.7%）** | 全件の分母では 1,075 / 3,414 |
| 構文と算出値 | 6,537 / 10,637 | `WptParsingRatchetTest`。315 プロパティの文法 |
| スモーク | 833 件・42 仕様 | 全 OS で常時 |
| 夜の全件 | 一覧と比べた後退 0 | Linux の書体で合わない 67 件は `platform-linux.txt` |
| JavaScript | 7 / 7 | 公開 API だけの [固定の例](../../scripts/wpt-js/src/main/resources/wpt-js/selection.tsv)。広げるのは [P7g](ENGINE_FEATURE_PLAN.md#p7g)。上の分母と合わせない |

段 1 の不合格 3,438 件の内訳は、直す段ごとに [§3.3〜§3.5](#fixes) に書いた（2026-12-14 の分類。その後に直った分を含む上限）。大きい系統は、値と寸法の規則（M8-18）、背景と枠（M9-3B）、flex と grid の揃え（M8-19）。

<a id="structure-kpi"></a>

### 4.4 構造と性能の基準

今の値と守る条件だけを置く。推移と測った条件は [記録 16](archive/16_rearchitecture_plan_through_m6a10.md#structure-kpi)。

**構造と境界**

| 指標 | 今 | 守ること |
| --- | --- | --- |
| 描画の経路 / 中間表現 / 1,000 行を超えるクラス / 見張りの無い状態 | 1 / 3 段 / 0 / 0 | 維持 |
| 保持層の仕組み / 補間の持ち手 / 要素の性質の決定元 | 1 / 1 / 1 | 維持 |
| 描画とレイアウトの CSS の再解析・DOM の読み | 0 / 0 | 維持 |
| 描画命令の部品の種類、描画の側の文字の並べ替え | 0 / 0 | 維持 |
| 可変の static / `ThreadLocal` / 旧い名前のファイル | 20 / 3 / 0 | 20 以下・3 以下・0 |
| 手で直すファイル: CSS の宣言 / 視覚の機能 / 要素 | 1 / 8〜12 / 1 と `ua.css` | 視覚の機能は 4 以内へ（[M9-3B](#m9-3b)） |
| 公開署名の内部の型、許可の外の参照、Web IDL の未登録 | 0 | 維持 |
| 記述子と登録の一致、モジュールをまたぐ同じパッケージ | 一致 / 0 | 維持（`JpmsDescriptorTest`） |
| 公式の装置と MOD の内部参照、Bulix 単独の fastutil・JNA・同梱ネイティブ | 0 | 維持 |
| 閉じたビューを持ち続けたときの残り | 0.002〜0.009 MB | 中身の量に依らない（`ClosedHandlesTest`） |
| 外した要素の残り（40 回のくり返し） | スクロール 40・観測者 40 | **0**（[M6a-11](#m6a-11)） |

**増えないことの基準**

| 指標 | 今 | 番人 |
| --- | --- | --- |
| 静止中の起床、照会で入る仕事 | 0 / 0 | `IdleWakeTest`・`AuditLoads`・`MediaLifetimeTest` |
| 1 件の文字の変更（16,000 件の一覧。CPU・1 スレッド） | 表 2.36 ms・flex 2.91 ms・grid 2.90 ms。確保は 0.17〜0.36 MB で総数に依らない | `ItemCountScalingTest` |
| 文書のスクロール（500 / 4,000 行） | 確保 1,744 B / フレーム。行の数に依らない | `costGate` の `page-list` |
| 変更の直後の位置の問い（16,000 行の表） | スクロール 0.066 ms・2.6 KB。問い 1 回 3.9 KB | `CssomAfterChangeTest` |
| dense の grid 2,000 件の幅の往復 | 5.10 ms・16.57 MB | `GridOccupancyTest` |
| 前回の子の照合 | 子 1 つあたり 8 回以下 | `PriorChildrenTest` |
| 兄弟を対象にする `:has()`（2,000 件） | `+` 0.20 ms・`~` 2.08 ms | `SiblingHasScanTest` |
| 背景を読む効果のある差分での全面の描画 | 0 回 | `BackdropDamageTest` と GL・Vulkan の同じ試験 |
| GPU の作業層（幅の往復） | 3 枚・442,368 B。静止で 0 | `GpuWorkLayersTest` |
| 予算の長時間の試験（30 分） | 最大は CPU 5.06 MB・GPU 3.17 MB で、分を重ねて増えない。閉じた後 0 | `:core:resourceSoak`・`ResourceSoakTest` |

**時間とメモリ**

| 指標 | 今 | 守ること |
| --- | --- | --- |
| `memoryAndLatencyGate`（3 回の中央値・1 スレッド） | `showcase open` 12.2 ms、`voidwave` 36.5、`fontsize` 31.1、`inherited` 4.59、`child` 1.89、`animate` 13.2 | 全ての行で今の上限 |
| CPU の描画（`showcase`・900×600） | 13.7 ms・確保 0.35 MB | 15 ms・1 MB 以下 |
| GPU の重い動く層（GL） | 0.109 ms | 非退行 |
| 保持ヒープ（`varied-list-2000` / `large-list-2000`） | 12.43 / 2.38 MB | 13.5 / 4.1 MB 以下 |
| GC の停止（`:core` 単体） | p99 4.65 ms | p99 10.5 ms・最長 16.7 ms 以下 |
| 段組の増分 / 全組み（400 段落 / 入れ子） | 0.110 / 0.185 | 0.25 / 0.30 以下 |

<a id="measurements"></a>

### 4.5 監査の負荷

2026-12-12 の監査（`4ae2a43d`）で見つけた遅い形を、`CompareRunMain audit`（`AuditLoads`）で回し直せるようにしたもの。低性能 PC の値や CI の上限には使わない。

| 負荷 | 条件 | 前 → 今 |
| --- | --- | --- |
| grid の幅の往復 | 400×300、10 列、2,000 件、380px と 390px の往復 | dense 129.31 → 5.10 ms、row 5.24 → 2.06 ms |
| 兄弟を対象にする選択子 | 2,000 要素の末尾の切り替え | `:has(+)` 11.49 → 0.20 ms、`:has(~)` 49.94 → 2.08 ms |
| GL の作業層 | ぼかしと `will-change` の要素の幅を 1px ずつ変える | 96 → 3 枚 |
| 差分の描画 | 800×600。離れた所の 10×10 の色だけを変える | 全面の描画 160 / 160 → 0 回 |
| 静止 | 動くものの無い文書で 100 回照会 | 起床 100 → 0 回 |

確保は呼び出しのスレッドの累積で、保持とは別。MB は 10⁶ バイト、MiB は 2²⁰ バイト。

<a id="targets"></a>

### 4.6 低性能 PC と Chrome との比

**GA の条件**　条件をそろえた全ての場面で、Chrome 比 1.15 倍以下。届かない場面は [M9-5](#m9-5) が受け持つ。これは互角の判定で、「上回った」と言うのは、同じ表示・同じ区間で比が 1 未満で、ばらつきを考えても差が残る場面だけ。測れなかった場面は未判定と書く。

| 機械（2026-12-18・71 場面） | 1.15 倍以下 | 超える | その他 | 超える主な場面 |
| --- | ---: | ---: | --- | --- |
| 開発機（i9-12900K・RTX 3070 Ti） | 34 | 32 | 未判定 1・「開く」は別の表 4 | CPU の `showcase` の文字 4.00・style 3.77・ホバー 2.21、GL の幅 2.23、`varied-list` のホイール 1.61、grid のホバー 2.69 |
| 低性能 PC（Surface Pro 8・i7-1185G7・DPR 2） | 59（1 未満 51） | 6 | 未判定 2 | 表の文字 1.35 / 1.24、`showcase` の幅 1.29・文字 1.25・style 1.23、flex のホバー 1.21 |

低性能 PC で比が良いのは Chrome の時間が大きく伸びたためで、Bulix が速くなったわけではない。M9-6・M8-24・M7-9 の後に測り直す。全場面の値は [BENCHMARK](../BENCHMARK.html)、測り方は [手順](../LOW_END_PC_MEASUREMENT.html)。

**低性能 PC の暫定の目標**　実機の内訳を見てから、採るかを決める。今の上限は緩めない。

| 指標 | 目標 | 初回の値 |
| --- | --- | --- |
| 静止中の描画と起床 | 0 | 未測定（開発機では 0） |
| ホバー・スクロール | p95 ≤ 4 ms | 大半は 1.3〜2.4 ms。`table-2000` のホバー 9.0〜9.3、`varied-list` のホイール 5.2〜6.4 |
| 入力の反映 | p99 ≤ 8 ms | `table-2000` の文字と子 30〜33、`varied-list` の文字の大きさ 74〜88・幅 47〜51（表の値は M8-22 の後に測り直す） |
| アニメーション | p99 ≤ 12 ms | 2.0〜2.6 ms |
| 60 Hz のフレーム落ち | 1% 未満 | 表の子と文字・`varied-list` の文字の大きさと幅で未達 |
| 通常の操作の確保 | 平均 256 KiB / フレーム以下 | 表の子は約 18 MB（M8-22 の前） |
| Chrome 比 | 主な場面で 0.8 倍以下を目指す | 1 未満が 51 場面 |
| プロセスで最初の 1 回の「開く」 | [P1b](ENGINE_FEATURE_PLAN.md#p1) で決める | 1.0〜1.5 秒（Chrome 0.10〜0.24 秒） |

ほかに見る環境: JVM のプロセッサ数 2 / 4 とヒープ 512 MiB の制限、DPR 1 / 1.5 / 2、Minecraft と同時の動作、30 分以上の負荷。

<a id="rules"></a>

## 5. 運用ルール

1. GA までの順番と状態は §3.1、GA の後は [機能計画](ENGINE_FEATURE_PLAN.md) の §2。ほかの場所に優先順位の表を作らない。
2. 不具合は、情報が最初に失われた境界で直す。足りない表現を補うためのキャッシュや後処理を足さない。
3. 変更の入口は `ChangeLedger` だけ。フレームをまたぐ状態は §2.3 と `cross-frame-state.txt` に、鍵と作り直しの試験を載せる。見張りの無い状態は 0。
4. プロセスに 1 つの可変の状態、`Shortcut`、共通のエポック、業務の `ThreadLocal` を足さない。例外は §3.2 だけ。
5. 1,000 行を超えるクラスは 0。手で書く新しいクラスは 600 行以内を目安にし、行数のために 1 つの子しか継がない親を作らない。生成物は除く。
6. 正しさと性能は §4.1 で判定する。測った区間と環境を書き、古い値・比べられる値・暫定の目標を分ける。測っていない値を達成の根拠にしない。
7. 新しい経路への切り替えと古い経路の削除を同じ段で行う。消す予定の型に、残す処理を足さない。
8. §0・§3.1・§4 は上書きし、契約が変わったら §1〜§3 も同じコミットで直す。実装の前は対象・手順・前提・試験・完了条件を詳しく書き、実装の後は結果と残る制約だけを短く残す。経緯と計測の内訳はコミットの本文か `archive/` へ移す。完了した段の番号は変えず、番号を付け替えた対応表は作らない。

<a id="references"></a>

## 6. 関連文書

| 文書 | 中身 |
| --- | --- |
| [機能計画](ENGINE_FEATURE_PLAN.md) | GA の後の段（P1〜P8）と 3D の契約 |
| [記録 16](archive/16_rearchitecture_plan_through_m6a10.md) | 2026-12-24 の改訂の前の本書の全文（rc.1〜rc.10 の記録、監査の再現条件、M6a-5〜10） |
| [記録 18](archive/18_public_api_design_through_m6f11.md)・[記録 13](archive/13_public_api_through_7g4.md) | 公開 API の決め方と試験の記録（M6f-7H〜11 / M6f-1〜7） |
| [記録 14](archive/14_roadmap_through_7g4.md)・[記録 12](archive/12_plan_implementation_notes.md) | 完了した段の実装と検証の記録 |
| [記録 11](archive/11_plan_through_m9-2-1.md)・[記録 09](archive/09_plan_v3_through_m3g.md) | M9-2 ① まで / M3g までの本編と決定 A〜CP |
| [旧計画と記録の索引](ENGINE_REARCHITECTURE_PLAN_ARCHIVE.md) | 全ての記録の一覧、持ち越す知見（付録 5.A）、`§6-1〜205` の知見（付録 3） |
| [ARCHITECTURE](../ARCHITECTURE.html)・[BENCHMARK](../BENCHMARK.html)・[COVERAGE](../COVERAGE.html) | 公開している構造・性能・対応範囲 |

**コードの注釈の番号の読み方**　注釈の「計画書 §x.y」は、書いた時点の計画書を指す。節の番号だけでは版が決まらないので、添えてある段（M8-22 など）か決定の記号で見分ける。

| 注釈の形 | 見る所 |
| --- | --- |
| 決定 CQ〜DU。§2.2〜§2.5。§3.2 の例外。M7・M8・M9 と M6a・M6f・M6g・M6h・M6j の段。§4.2・§4.5・§4.6。§5 | 本書。終えた段の経緯は [§3.7](#stage-index) の記録 |
| 監査の P0・P1（§1.1・§1.6〜§1.10） | [記録 16](archive/16_rearchitecture_plan_through_m6a10.md) の同じ節 |
| 決定 A〜CP（§1.4〜§1.20）。§2.1-N。`G<n>` の番号。M3〜M6e・M6i の段（§3.4〜§3.8・§3.5a〜d）。§4.1 の内訳 | [記録 09](archive/09_plan_v3_through_m3g.md) |
| M2 の段の §3.3 A〜C と §3.4.N | [記録 07](archive/07_plan_m0_to_m2c_before_course_correction.md) |
| `§6-N` | [索引](ENGINE_REARCHITECTURE_PLAN_ARCHIVE.md)の付録 3 |
| 2026-12-22 の分割より前のコミットの番号 | [対応表](archive/15_split_commit_map.txt) |
