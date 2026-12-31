// BX-361C: 実行環境の testharnessreport.js（wptrunner が /resources/testharnessreport.js を差し替えるのと同じ。試験の原文は改変しない）。
// 結果の表示を止め、完了のコールバックから全サブテストを実行環境へ渡す。
setup({ output: false });
add_completion_callback(function (tests, harnessStatus) {
  __wptjsReport(JSON.stringify({
    status: harnessStatus.status,
    message: harnessStatus.message,
    tests: tests.map(function (t) { return { name: t.name, status: t.status, message: t.message }; }),
  }));
});
