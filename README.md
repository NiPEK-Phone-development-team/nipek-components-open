# NiPEK Components Open

DeVaOS向けのAndroid Viewコンポーネントです。既存のAndroidプロジェクト内で、
利用側モジュールの `build.gradle.kts` に `implementation(project(":nipek-components-open"))`
を追加してください。対象はAPI 34以降です。同梱の `:app` では、Wheel Pickerまたは
Listのプリセットで進捗率を変更し、TopBarの「リセット」で初期値に戻せます。

## Progress Indicator

処理の完了率を `0f` から `1f` で渡します。後から同じインスタンスの
`progress` を更新できます。

```kotlin
import com.example.nipek_components_open.NiPEKProgressIndicator

val indicator = NiPEKProgressIndicator(context).apply {
    progress = 0.75f
    contentDescription = "ファイルのアップロード"
}
container.addView(indicator)
```

`indicator.style = NiPEKProgressIndicator.Style(widthDp = 240f, heightDp = 8f, cornerRadiusDp = 4f)`
で表示寸法を指定できます。角丸を省略すると、実際のバーの高さに合わせて両端が丸くなります。
実装の既定値は幅160dp・高さ6dpで、親のレイアウト制約に従います。横幅いっぱいに配置する例はサンプルアプリにあります。
バーの塗りはNiPEK指定の4色で、未完了トラックはライト・ダークに合わせて切り替わります。
`progress` を更新すると現在の表示位置から短く移行し、状態とアクセシビリティの値は即座に更新されます。OSでアニメーションが無効な場合、または `reduceMotion = true` のときは表示も即時更新します。
正確な完了率を求められない処理には、読み込み中の表示やプレースホルダーを使ってください。
[公式仕様](https://devadesignsystemdocs.devadeepmind.workers.dev/docs/components/display/progress-indicator)

## Slider

範囲内の値を横方向のドラッグやタップで微調整するコンポーネントです。

```kotlin
import com.example.nipek_components_open.NiPEKSlider

val slider = NiPEKSlider(context).apply {
    contentDescription = "音量"
    setRange(min = 0f, max = 100f, step = 5f, value = 50f)
    unit = "%"
    accentColor = 0xFF007AFF.toInt() // 省略時はNiPEK既定の緑
    onValueChanged = { value -> volumeLabel.text = "${value.toInt()}%" }
}
container.addView(slider)
```

- ベースとなるトラックの色はライト・ダークに合わせて自動で切り替わります。強調色（現在値までの塗り）は `accentColor` で変更できます。
- `setRange(min, max, step = 0f, value = ...)` で最小値・最大値・刻み値・現在値をまとめて設定できます。`step = 0f` が連続値、正の値を指定すると小数も含め丸め誤差なく最小値基準の刻みに合わせます（最大値も選択できます）。
- 押下中は周囲のレイアウトを動かさずにトラックが縦に太くなり、離すと元に戻ります。操作キャンセル時は開始時の値に戻し、`onValueChanged` も戻した値で通知します。確定時のみ受け取りたい場合は `onValueChangeFinished` を使います。
- キーボード操作（左右キー・`+`/`-`・`Home`/`End`）とTalkBackの調整操作に対応します。連続値のキーボード増分は `keyStep` で変更できます（既定は範囲の1/20）。`selectionHapticsEnabled = false` で触覚を無効化でき、`reduceMotion = true` またはOSのアニメーション無効時は太さの変化を即時切り替えにします。
- `slider.style = NiPEKSlider.Style(widthDp = 240f, heightDp = 26f, activeHeightDp = 37f)` で表示寸法を調整できます。

[公式仕様](https://devadesignsystemdocs.devadeepmind.workers.dev/docs/components/selection/slider)

## Wheel Picker

候補を表示順に渡し、必要に応じて初期インデックスと変更リスナーを指定します。

```kotlin
import com.example.nipek_components_open.NiPEKWheelPicker

val picker = NiPEKWheelPicker(context).apply {
    contentDescription = "表示する期間"
    setItems(listOf("1週間", "2週間", "1か月", "2か月", "3か月"), selectedIndex = 2)
    onSelectionChanged = { _, value -> periodLabel.text = value }
}
container.addView(picker)
```

```kotlin
picker.style = NiPEKWheelPicker.Style(
    rowHeightDp = 52f,
    textSizeSp = 30f,
    horizontalPaddingDp = 16f,
    textColor = 0xFF183153.toInt(),
    backgroundColor = 0xFFF0F5FF.toInt(),
    adjacentTextScale = 0.82f,
    outerTextScale = 0.66f,
)
```

幅は親レイアウトの `LayoutParams`、書体は `Style(typeface = ...)` で指定できます。
実装の既定値は行高48dp・文字サイズ28spです。`rowHeightDp` は最小行高で、拡大した文字に合わせて行が広がります。
色を省略した場合、背景は透過し、文字色はライト・ダークに合わせて切り替わります。

- `selectedIndex` と `selectedValue` で現在の値を取得できます。空の場合はそれぞれ `-1` と `null` です。候補の端では範囲内の値だけを表示します。
- リスナーは操作中も中央に最も近い値が切り替わるたびに呼ばれます。`selectedIndex` や `setItems` による更新はリスナーを呼びません。画面を再生成する場合は必要に応じて選択を画面側で保存してください。
- スワイプ、行タップ、上下キー、スクリーンリーダーの前後の値への操作に対応します。指を離すと速度を引き継いで減速し、中央の値に整着します。回転中の再タッチは現在位置から追従し、操作キャンセル時は開始時の値に戻ります。`selectionHapticsEnabled = false` で触覚を無効化でき、高速操作では触覚の連続発生を抑えます。OSでアニメーションが無効な場合、または `reduceMotion = true` のときは、指を離した後の移動とスワイプ時の縮小を抑えます。

[公式仕様](https://devadesignsystemdocs.devadeepmind.workers.dev/docs/components/selection/wheel-picker)

## TopBar

画面上端に置くタイトルと操作の領域です。幅いっぱいに配置すると、背景のフェードが画面全幅に広がります。

```kotlin
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import com.example.nipek_components_open.NiPEKTopBar

val topBar = NiPEKTopBar(context).apply {
    title = "ライブラリ"
    setEndAction("更新") { refreshLibrary() }
}
container.addView(topBar, MATCH_PARENT, WRAP_CONTENT)
```

- `setStartAction` と `setEndAction` は標準のテキストボタンを配置します。独自の操作要素は `setStartContent(view)`、`setEndContent(view)` で差し替えられます。`null` を渡すと取り除けます。独自ビューの文字やアイコンの色には `topBar.foregroundColor` を使えます。
- ライトでは黒→透明のフェードと白文字、ダークでは白→透明のフェードと黒文字が既定です。画面固有の背景には `Style(backgroundTone = …)`、独自の配色には `gradientColor` と `foregroundColor` を指定できます。
- `Style` で最小行高、行の下に続くフェードの長さ、左右の余白、操作との間隔、タイトルの文字サイズと最大行数を調整できます。既定のタイトルは1行で、狭い画面では末尾を省略します。
- edge-to-edgeの画面でステータスバーの背後から描くときは、`avoidSystemBars = true` を指定します。タイトルと操作だけが上端・左右のセーフエリアを避け、背景は全幅に描かれます。ステータスバーのアイコン色は画面側で設定します。

[公式仕様](https://devadesignsystemdocs.devadeepmind.workers.dev/docs/components/navigation/topbar)

## List

関連する選択肢を縦に並べ、行全体をタップするとその行のアクションを実行します。

```kotlin
import com.example.nipek_components_open.NiPEKList

val choices = NiPEKList(context).apply {
    setItems(listOf(
        NiPEKList.Item("写真を撮る") { openCamera() },
        NiPEKList.Item("端末から選ぶ") { openPhotoPicker() },
    ))
}
container.addView(choices)
```

- 遷移、値の更新、ダイアログの表示などを行ごとに指定できます。無効な項目には `Item(..., enabled = false)`、リスト全体を一時的に無効にするには `choices.isEnabled = false` を使います。非同期処理では完了時に有効へ戻してください。
- 連続操作による二重遷移を抑えるため、既定では操作を受け付けてから350msの間、同じListでの次の操作をスキップします。`actionIntervalMillis` で間隔を調整でき、`0` で解除できます。
- `retainSelection = true` にすると、最後に操作した1行を選択表示します。`selectedItemId` でも選択を更新でき、`null` で解除できます。このプロパティを更新してもアクションは実行されません。`setItems` 後も同じIDがあれば選択を保持します。ラベルが変わる場合や重複する場合は、各行に固有の `id` を渡してください。画面再生成時の復元は、項目の設定後に画面側から `selectedItemId` を指定します。
- ライト・ダークの配色は画面のモードに自動で追従します。`Style` でモードごとの色、最小行高、余白、行間、角丸、ラベルの文字サイズを調整できます。コンテナの角丸は行の角丸と内側の余白に連動し、長いラベルや拡大文字は折り返して行の高さが広がります。
- 画面のスクロール領域に配置します。`setItems(emptyList())` では行と背景が消えます。空の理由、読み込み中、エラーと再試行は画面の文脈に合わせて表示してください。

[公式仕様](https://devadesignsystemdocs.devadeepmind.workers.dev/docs/components/layout/lists-and-cards)

## Sidebar

現在の画面の下層に配置するナビゲーションです。開くと手前のページ全体が右へスライドし、背面に留まったままの Sidebar が現れます。

```kotlin
import com.example.nipek_components_open.NiPEKSidebar

val sidebar = NiPEKSidebar(context).apply {
    header = "NiPEK"
    avoidSystemBars = true
    setItems(
        listOf(
            NiPEKSidebar.Item("home", "ホーム"),
            NiPEKSidebar.Item("library", "ライブラリ"),
        ),
        selectedItemId = "home",
    )
    onItemSelected = { item -> navigateTo(item.id) } // 成功時のみ true を返す
    setContentView(pageView)
}
setContentView(sidebar)
```

- `Navigation bar` と項目名・順序を揃えて使用します。`selectedItemId` は開閉状態とは独立して表示中の画面に結び付きます。`onItemSelected` が `false` を返すと選択状態を維持したままになります。
- 左端からの右スワイプで開き、開いたページ上の左スワイプまたはタップで閉じます。解放時は距離と速度から開閉どちらかへ確定し、キャンセル時は開始前の状態へ戻ります。
- 戻る操作では `sidebar.handleBackPressed()` を先に呼び出すと、開いている Sidebar を優先して閉じます。
- 状態は `State.CLOSED` / `State.DRAGGING` / `State.OPEN` の3状態で `onStateChanged` から監視できます。別の項目への切り替えが確定したときだけ短い触覚を1回返します（`selectionHapticsEnabled = false` で無効化可）。`reduceMotion = true` または OS のアニメーション無効時は大きな水平移動を抑えます。

[公式仕様](https://devadesignsystemdocs.devadeepmind.workers.dev/docs/components/navigation/sidebar)
