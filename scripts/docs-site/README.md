# 利用者ガイドの生成と公開

Bulix のガイドと技術資料を、検索・目次・コードのコピー機能付きのサイトにまとめる。[site.json](site.json) が名前・一覧・掲載順を決める。生成の [build.py](build.py) は EnderFrameLib と同じものを両方のリポジトリに置く（直すときは両方を直す）。掲載言語は原稿に従う。計画書と調査資料は含めない。

## 原稿の編集

- `docs/` 直下の HTML はブラウザーで直接開ける。本文は `main > article` に置き、見出しを変更するときは目次のリンクも確認する。タグは閉じ、属性値を引用符で囲み、空要素は `<br />` のように書く。生成時に XML として読み込む。
- 対応表の第1〜4節は [生成スクリプト](../gen-coverage.py) で更新する。下記の依存を用意し、`./gradlew :core:compileJava` の後に `python scripts/gen-coverage.py` を実行する。手書きの第5・6節はそのまま残る。
- Java API とデモは `core/README.md` と `core/demo/README.md` を使う。新しいページは `site.json` の `guides` に追加する。

## ローカルで確認する

リポジトリ直下で Python 3.12 を使う。以下は PowerShell の例。

```powershell
python -m pip install --target build/docs-tools -r scripts/docs-site/requirements.txt
$env:PYTHONPATH = 'build/docs-tools'
python scripts/docs-site/build.py
python -m http.server 8000 --bind 127.0.0.1 --directory build/docs-site
```

[プレビュー](http://127.0.0.1:8000/) を開く。サーバーを使わずに `build/docs-site/index.html` を直接開いてもよい。生成時に内部リンク、見出し ID、出力先にある想定外のファイルを確認する。古いファイルが残っていた場合は内容を調べ、出力先を空にして再実行する。HTML の修正は原稿と生成スクリプトに反映する。

## GitHub Pages

公開先は `bulixengine/bulix` の Pages（分割の M6a-5C で初めて公開する。それまで[今の公開サイト](https://nishiyu24.github.io/EnderFrameLib/)に分割前の版が残る）。[公開ワークフロー](../../.github/workflows/docs-pages.yml) は開発者本人の手動実行に限定する。push やプルリクエストでは公開されない。

1. 公開する原稿と生成コードを確認し、既定ブランチ `dev` に反映する。
2. 開発者が **Actions → Documentation → Run workflow** で `dev` を選ぶ。
3. 実行画面の **Review deployments** で対象のコミットを確認して `github-pages` を承認する。公開後にトップページと検索を確認する。

公開対象は `build/docs-site/` だけ。生成ジョブはリポジトリを読み取り、公開ジョブだけが Pages と OIDC の書き込み権限を使う。再実行でも実行者を照合する。依存ライブラリを更新するときは配布元で wheel の SHA-256 を確認し、版とともに更新する。

リポジトリや所有者を変えるときは、各ワークフローのリポジトリの番号（`repository_id`）と実行者の番号（`actor_id`）、Pages の公開環境の許可ブランチと承認者、`site.json` と原稿のリンクを設定し直す。番号が合わないとジョブは失敗でなく skip になる。
