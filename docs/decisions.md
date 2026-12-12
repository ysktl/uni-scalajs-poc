# 設計判断

検証中に選んだこと、その理由、影響。

## D1. sbt 2.x を使う（sbt 1.x ではなく）

- **理由**: `sbt-uni`（uni-ui.css のコピー）と `sbt-uni-playwright`（ブラウザでの単体テスト）は sbt 2.x 向けにだけ公開されている。Uni 本体も sbt 2.1.2 でビルドされている。
- **影響**: sbt 2 では `%%` が Scala.js の接尾辞（`_sjs1`）も付けるので `%%%` は不要。`jsEnv` のような直列化できない設定値は `Def.uncached(...)` で包む必要がある。初回はサーバーをバックグラウンドで起動する（`sbt --batch` でもthin clientになる）。sbt 1.x の既存プロジェクトにUniを入れる場合、この2プラグインは使えない。

## D2. Vite 連携は公式の `@scala-js/vite-plugin-scalajs` を使う

- **理由**: Uni のドキュメントと examples（electron-app, uni-harness）がこの方法を使っている。独自スクリプトを書かずに `vite`/`vite build` から `sbt print app/<fast|full>LinkJSOutput` が実行され、`import 'scalajs:main.js'` が解決される。
- **影響**: Vite 起動時に1回だけ sbt を実行する。Scala の変更を反映するには別プロセスで `sbt ~app/fastLinkJS` が必要（Viteは出力ファイルの変更を検知して再読込する。HMRによる状態保持はない）。

## D3. Monaco は `@JSImport` で `editor.api` だけを読み込む

- **理由**: 型付きの facade を書けて、言語定義を全部含む `editor.main` よりバンドルが小さい。ドキュメントには `window` 経由（`@JSGlobal`）の方法もあるが、ESModule 出力 + Vite なら不要だった。
- **影響**: Worker は `web/monaco-env.js` で `?worker` インポートし `self.MonacoEnvironment` を設定する。Scala側からは触らない。Monaco の言語登録はグローバルなレジストリに入るため、`lazy val` で1回だけ行う（マウントごとに登録すると補完候補が重複していく）。

## D4. `onMount` で確保するリソースはガードする

- **理由**: uni-dom は `onMount` を MutationObserver のコールバックから呼ぶ。同じタスク内でマウントとアンマウントが起きると、`beforeUnmount` の**後**に `onMount` が来る（`LifecycleOrderTest` で再現）。そのとき確保したリスナーやタイマーは解放されない。
- **対応**: `beforeUnmount` でフラグを立て、`onMount` はフラグが立っていれば何もしない。`MonacoEditor` と `LabWidget`（`OnMountGuard.Guarded`）がこの形。Uni 側で順序が保証されるまでは、外部ライブラリを `onMount` で初期化するコンポーネントすべてに必要。

## D5. 大きなリストでは行ごとに共有 `RxVar` を購読しない

- **理由**: `RxVar` は購読者を `Vector` に持ち、解除のたびに `filterNot` する（O(n)）。1万行がそれぞれ `selected.map(...)` を購読していると、行の大量削除で解除が O(n²) になる（計測値は results.md）。また、購読している全行の属性が値の変化のたびに書き直される。
- **対応**: 選択状態を行の値に含め（`visibleWithSelection: (Employee, Boolean)`）、`each` のキー一致 + 値比較で変化した行だけを再描画する。比較のため旧方式を `GridMode.PlainRowRx` として残している。

## D6. ドメイン層をUIから分離し、Node.jsでテストする

- **理由**: クエリ言語・スキーマ・データ生成はDOMを使わない。Node.js で数秒で回せ、型の制約（コンパイルエラーになるべきコード）も `scala.compiletime.testing.typeCheckErrors` で検証できる。
- **影響**: `app` のテストだけがブラウザ（sbt-uni-playwright）を必要とする。

## D7. 計測は MutationObserver と `performance.now()` をアプリ内に置く

- **理由**: 「1行更新時の再描画範囲」を数値で出すため。操作ごとに、同期部分（Rx伝播 + DOM更新）、次フレームまで、DOMの追加/削除/属性/テキスト変更数、Long Task数を記録し、`window.__pocMetrics` に出す。Playwright はそこから読む。
- **影響**: 計測自身のDOM更新（メトリクス表）を数えないよう、観測範囲はグリッドのコンテナに限っている。グローバルなリスナー数は `web/probes.js` が `window`/`document` の `addEventListener` を包んで数える。
