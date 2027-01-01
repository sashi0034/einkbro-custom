# フォーク版の変更点

上流の [`plateaukao/einkbro`](https://github.com/plateaukao/einkbro) にはない、`sashi0034/einkbro-custom` 独自の変更点をまとめています。いずれも E-Ink 端末での日常的な閲覧体験を改善することを目的としています。

分岐点: 上流 16.5.0（`5f295eb3`）、上流 `main`（`b16f02c3`、16.7.1 以降）まで取り込み済み。

---

## 1. ツールバーのアイコン間隔

従来の 46 dp アイコン枠は隙間なく並んでいたため、リフレッシュの遅い E-Ink パネルでは誤タップしやすい問題がありました。アイコン間に余白を入れられる設定を追加しています。

- **設定**: 設定 → ツールバー / 情報バー → *アイコン間隔*（dp、0〜100、デフォルト 0）
- **Preference キー**: `sp_toolbar_icon_spacing`
- `view/compose/Toolbar.kt` で `Arrangement.spacedBy` を適用しており、実際のツールバーと並べ替え設定画面のプレビューの両方に反映されるため、見た目が一致（WYSIWYG）します。
- Spacer / Title の幅計算から挿入分の隙間（`totalGapWidth`）を差し引き、間隔を広げてもアイコンがバーからはみ出さないようにしています。

関連ファイル: `preference/UiConfig.kt`, `view/compose/Toolbar.kt`,
`activity/ToolbarConfigActivity.kt`, `setting/screens/ToolbarSettings.kt`,
`view/viewControllers/ComposeToolbarViewController.kt`

## 2. 2段目のツールバー（上＋下）

上流版では 4 辺のいずれか 1 箇所にしかツールバーを置けませんが、このフォークでは主ツールバーの反対側の辺にも、独立したアイコン構成の 2 本目のツールバーを表示できます。

- **設定**: 設定 → ツールバー / 情報バー → *2段目のツールバーを表示* / *2段目のツールバーアイコン*
- **Preference キー**: `sp_second_toolbar_enabled`, `sp_second_toolbar_icons`,
  `sp_second_toolbar_icons_for_large`
- デフォルトのアイコン構成: `ToolbarAction.defaultSecondActions`（戻る・進む・前ページ・次ページ・ブックマーク・検索）。
- 2段目のバーはアイコン専用です。タブ一覧・URL 入力バー・ページ内検索パネルは主ツールバー側に残ります。
- ツールバー表示状態の更新を `MainActivityLayout.setAppBarsVisibility()` に集約し、フルスクリーン（独立した WebApp ウィンドウを含む）・URL 入力・検索パネルの表示切替時に 2 本まとめて非表示／復元されるようにしています。
- `contentSeparator` と `contentSeparator2` はいずれも上流 16.6.0 以降の 5dp テーマ色帯ではなく、16.6.0 以前の細い 1px `DKGRAY` 境界線を維持しています。
- Android 15+ のスタートページでも、上端に 2段目バー（主ツールバーが下端のときの `appBar2`）が表示されている場合は、`ChromeSetupDelegate.updateTopInsetForPage()` が上部クロームとして扱うようにしています。
- `ChromeSetupDelegate.applyStatusbarConstraints()` を、ツールバー位置ごとの分岐ではなく「上端・下端を何が占有するか」を先に解決してステータスバーとコンテンツを連結する方式に整理しました。既存の 6 パターンをそのまま再現しつつ、2段目バーありの 2 パターンも同じルールで自然に処理されます。

**制限事項**: 水平配置（上／下）のみ対応です。左／右（縦配置）では 50 dp の列が 2 本になって画面を圧迫するため、2段目バーは非表示になります。EPUB リーダーも独自の専用アクションセットに差し替える仕様のため 1 本のままです。

関連ファイル: `view/MainActivityLayout.kt`, `unit/ViewUnit.kt`,
`view/viewControllers/ComposeToolbarViewController.kt`,
`activity/ToolbarConfigActivity.kt`, `setting/screens/ToolbarSettings.kt`,
`activity/delegates/{ChromeSetup,Fullscreen,InputBar,SearchPanel}Delegate.kt`,
`preference/UiConfig.kt`, `view/toolbaricons/ToolbarAction.kt`,
`res/values/ids.xml`

## 3. コンテンツ上下余白と、リーダーモード左右個別余白

従来のリーダーモードでは 4 辺すべてに 1 つの CSS padding 値を使っていました。CSS の上下 padding は本文と一緒にスクロールして消えてしまうため、ページを送ると本文がすぐツールバーに接触してしまいます。用途が異なるため、縦方向と横方向を別々の仕組みで扱うように変更しました。

**縦方向（上下）— 全ページに効く View インセット**

コンテンツ領域そのものを上下からインセットし、スクロールしても固定で残る余白を設けます。通常は上下どちらか片方にしかツールバーがないため、上と下は独立して設定できます。

- **設定**: 設定 → ツールバー / 情報バー → *コンテンツ余白 (上)* / *コンテンツ余白 (下)*（dp、0〜200、デフォルト 0）
- **Preference キー**: `sp_content_margin_top`, `sp_content_margin_bottom`
- `MainContentLayout.swipeRefreshLayout`（マージンが効くよう `MATCH_CONSTRAINT` に変更）のマージンとして実装し、`ViewUnit.updateContentMargins()` から適用します。余白がページの一部に見えるよう、`MainContentLayout.root` にテーマの背景色を塗っています。
- ページ送り位置の目印（§4）にも同じインセットを適用し、重ねて描画する WebView と座標系を一致させています。
- リーダーモード専用ではなくブラウザ枠側の設定として、すべてのページに適用されます。

**横方向（左右）— リーダーモードの CSS padding を左右独立化**

左右の余白は縦スクロールしても画面内に残るため、`body.mozac-readerview-body { padding: 0 Npx }` のまま維持しています。

片手持ち時に親指側の余白だけ広く取れるよう、左と右を独立して設定できるようにしました。

- **設定**: リーダーモードアイコン長押し（または 設定 → 画面調整 → リーダーモード設定）→ *ページ余白 (左)* / *ページ余白 (右)*
- **Preference キー**: `sp_reader_padding_left`, `sp_reader_padding_right`
- **マイグレーション**: 左右それぞれ旧単一設定 `sp_reader_padding_horizontal`、さらに旧 4 辺共通設定 `sp_padding_for_reader_mode` へフォールバックするため、アップデート後も元のレイアウトを維持します。
- 横向き 2 段組み時の `column-gap` は `left + right` としています。2 列目の開始位置が `left + 2*(colWidth + gap)` になるため、これを 1 ビューポート幅に合わせることで 1 回のページ送りがちょうど `webView.width` と一致し、見開き 2 ページの中央余白としても自然な見た目になります。

関連ファイル: `preference/UiConfig.kt`, `preference/DisplayConfig.kt`,
`unit/ViewUnit.kt`, `view/MainContentLayout.kt`, `view/WebViewReaderHelper.kt`,
`view/dialog/compose/ReaderSettingsDialogFragment.kt`,
`setting/screens/ToolbarSettings.kt`, `activity/BrowserActivity.kt`

## 4. ページ送り位置の目印（シームマーカー）

ページ送り時は前の画面と次の画面がオーバーラップするため、ページ送りの直後に元の画面の一部が残って読み直しや読み飛ばしが起きやすくなります。前の画面の末尾だった位置を点線で示す機能を追加しました。

- **設定**: 設定 → ジェスチャー → *ページ送り位置の目印*（デフォルト ON）
- **Preference キー**: `sp_page_turn_marker`
- **対象操作**: 音量キー・タッチ領域／端タップ・ツールバーのページ上／下アイコン。いずれも `WebViewNavigationHelper.pageUp/DownWithNoAnimation()` を通るため、フック箇所はその 1 点のみです。通常の指スクロールでは意図的に表示しません。
- 点線は次にページ送りするまで表示し続けます（E-Ink でフェードアウトタイマーを動かすと無駄な全画面リフレッシュが発生するため）。手動スクロール・ピンチズーム・ページ遷移時に消去します。ドラッグ検知は内部 CSS スクロールコンテナ（WebView 自体のスクロール座標が変わらないケース）にも対応しています。
- ページ送り前のビュー座標 `v` にある要素は、符号付きスクロール量 `d` の移動後に `v - d` に移ります。本文の表示範囲を `start` から `end` とすると、目印は `d > 0` のとき `end - d`、`d < 0` のとき `start - d` に表示します。縦書き（`vertical-rl`）と 2 段組みリーダーでは横方向の移動量を使い、縦線を描画します。
- `assets/fix_scrolling.js` から見えている本文の上下端と、ページ内のスクロール領域が実際に移動した量をビューポートの高さに対する割合で通知します（§15）。WebView 本体の `scrollY` が動かないページでも、本文の端を基準に目印を表示できます。

**制限事項**: `EpubReaderView` はページ送りメソッドを親実装を呼ばずにオーバーライドしているため、EPUB リーダーでは表示されません。

関連ファイル: `view/PageTurnMarkerView.kt`（新規）, `view/WebViewNavigationHelper.kt`,
`view/EBWebView.kt`, `view/MainContentLayout.kt`, `assets/fix_scrolling.js`,
`preference/TouchConfig.kt`, `setting/screens/GestureSettings.kt`,
`activity/BrowserActivity.kt`, `res/values/ids.xml`

## 5. リーダーモードのツールバーアイコンに ON/OFF 状態を反映

従来の `ReaderMode` ツールバーアイコンは状態を持たず、ツールバー上からはリーダーモードの ON/OFF が分かりませんでした。既存の `IconActiveInfo` によるアクティブ／非アクティブ切替を利用し、OFF は枠線アイコン、ON は同じシルエットの白黒反転アイコン（グレースケール E-Ink パネルでも確実に判別できるコントラスト）にしています。

状態ソース（`EBWebView.isReaderModeOn`）は Preference ではなく WebView ごとのフィールドのため、`isWebReaderMode` ラムダ経由で参照し、`BrowserActivity.toggleReaderMode()` から明示的に再描画しています。ページ遷移時はフラグがリセットされると同時に読み込み状態の変化でツールバーが再構築されます。

関連ファイル: `res/drawable/ic_reader_mode.xml`（新規）,
`res/drawable/ic_reader_mode_active.xml`（新規）,
`view/toolbaricons/ToolbarAction.kt`,
`view/viewControllers/ComposeToolbarViewController.kt`,
`activity/BrowserActivity.kt`

## 6. リーダーモード末尾のリンクから元ページの対応位置へ戻る

リーダーモードで抽出した記事の末尾にも元ページへの `link` を再掲するようにしました。アプリ内でその末尾リンクをタップすると、元ページの先頭から開き直すのではなく、リーダーモードを終了して抽出記事の末尾に対応する元 DOM 要素の位置へスクロールします。

- Readability の解析前に、クローン側の要素だけに一時インデックスを付与して元のライブ DOM と対応付けます。キャッシュされる元の body には最終的に選ばれた記事末尾要素の対応情報だけを保持し、一時インデックス自体はリーダー表示 HTML に一切出力されません。
- JSON-LD スコープ抽出でも一時インデックス付与後にクローンするため、同じ対応付けが維持されます。
- 対応する元要素が抽出後に残っていない場合はドキュメント末尾へフォールバックします。Android ブリッジ外（エクスポートしたリーダー HTML など）では通常の元 URL リンクとして機能します。
- 記事先頭の既存リンクや通常のリーダーモード解除の挙動は従来どおりです。

関連ファイル: `assets/MozReadability.js`,
`assets/disable_reader_mode_at_source_end.js`（新規）,
`view/WebViewJsBridge.kt`, `view/WebViewReaderHelper.kt`,
`browser/JsWebInterface.kt`, `activity/BrowserActivity.kt`

## 7. ReleaseAlt ビルドのランチャー名を区別

通常の release ビルドのランチャー名は **EinkBro Custom** のまま、並行インストール用の `.a` ビルドを **EinkBro Custom Alt** と表示するようにしました。パッケージ ID や保存データに影響を与えずに、ランチャーやアプリ情報画面で見分けられるようにしています。

関連ファイル: `src/releaseAlt/res/values/strings.xml`（新規）

## 8. 「新規タブでお気に入り開く」ツールバーアイコン

上流版ではメニューダイアログの *お気に入り開く*（`menu_openFav`）しかなく、現在のタブを上書きして開きます。閲覧中のページを失わずに 1 タップでお気に入り URL を**新規タブ**で開けるツールバーアイコンを追加しました。

- **ツールバーアクション**: `ToolbarAction.OpenFavInNewTab`（ホームアイコン）。設定 → ツールバー / 情報バー → ツールバーアイコン設定から追加可能。
- **ラベル**: `menu_openFav_newTab` — "Open homepage in new tab" / "新規タブでお気に入り開く"
- 現在のタブを更新する `UpdateAlbum` ではなく、`BrowserAction.AddNewTab(config.favoriteUrl)` を送出します。
- ツールバー設定は enum の ordinal を保存しているため、既存ユーザーのツールバー配置を壊さないよう enum の末尾に追加しています。

関連ファイル: `view/toolbaricons/ToolbarAction.kt`,
`view/handlers/ToolbarActionHandler.kt`, `res/values*/strings.xml`

## 9. BOOX の外部辞書アプリ一覧に表示しない

Onyx BOOX の辞書・翻訳ポップアップにある「外部アプリ」一覧は、`com.onyx.android.sdk.data.utils.EditorUtils.loadSupportedActivities()`（`com.onyx.kreader` 内で確認）によって生成されます。同処理は `android.intent.action.PROCESS_TEXT` + `text/plain` と `colordict.intent.action.SEARCH` の 2 回 `queryIntentActivities` を実行して結果を統合し、`com.onyx.dict` と自パッケージのみを除外します。BOOX 側で個別除外する設定がないため、いずれかのフィルタを宣言していると EinkBro が常に候補に出てしまいます。

そのため、`DictActivity` から intent-filter をすべて削除し `exported="false"` としました。削除したフィルタ:

- `colordict.intent.action.SEARCH` / `PICK_RESULT`（ColorDict プロトコル）
- `android.intent.action.PROCESS_TEXT`（同一の登録のため、他アプリのテキスト選択メニューからも EinkBro は除外されます）

`BrowserActivity` の `SEND` + `text/plain` フィルタは対象外でありそのまま残しているため、他アプリからのテキスト共有は引き続き動作します。`DictActivity.kt` 本体は変更しておらず、`colordict.*` / `PROCESS_TEXT` 分岐が到達不能になるだけのため、戻したい場合もマニフェスト 1 箇所の変更で元に戻せます。

関連ファイル: `AndroidManifest.xml`

## 10. デフォルトのテキスト選択メニューの「ウェブ検索」を EinkBro 内で開く

Android WebView / Chromium の標準テキスト選択メニューにある **ウェブ検索** は、暗黙的インテント `android.intent.action.WEB_SEARCH` を送出します。ホストブラウザを指定しないため、別ブラウザや検索アプリが起動してしまうことがあります。

**デフォルトのテキスト選択メニューを表示**が有効なとき、WebView 側のウェブ検索項目を識別して Chromium が暗黙的インテントを発行する前にクリックを横取りし、EinkBro 通常の検索経路（既存の **外部検索に同じタブを使用** 設定を尊重）で開くようにしました。コピー・共有・テキスト処理アクション・入力欄内の選択メニューは従来どおりです。Chromium の `select_action_menu_web_search` と旧フレームワーク WebView の `websearch` の両 ID を認識します。

関連ファイル: `activity/delegates/ActionModeDelegate.kt`, `activity/BrowserActivity.kt`

## 11. ページ送り後にスクロールバーを表示したまま維持

WebView のスクロールバーは従来、ページ送りから約 250ms 後にフェードアウトしていました。E-Ink ではページ送り時に画面全体を再描画しているため、そのフレームにスクロールバーを描くコストはゼロであり、次のページ送りまで表示し続けても負担はありません。一方フェードアウトは、読者が確認したい位置表示をわざわざアニメーションで消すだけのコストになります（`PageTurnMarkerView` にフェードアウトタイマーを入れないのと同じ理由です）。通常の指スクロールでは画面の動き自体が進捗を伝えるうえ、常時表示すると端に軌跡が残るため、OS 標準の挙動を維持します。

- すべてのページ送り経路の合流点である `WebViewNavigationHelper.reportPageTurn()` で `isScrollbarFadingEnabled = false` を設定し、通常表示・縦書き・2 段組みを一括カバーします。
- **例外**: `fix_scrolling.js` がページ内の CSS スクロールコンテナ（多くの SPA など）をスクロールした場合は WebView 本体の `scrollY` が動かないため、スクロールバーを固定表示すると誤った位置を示してしまいます。この経路では `nativeScroll = false` を渡して通常のフェード動作に戻します。
- `EBWebView.clearPageTurnMarks()` でシームマーカーとスクロールバー表示を同時に解除します（指スクロール・ピンチ・倍率変更で終了）。`isScrollbarFadingEnabled = true` に戻すと即座に非表示になるため、独自タイマーは不要です。
- `View.draw()` はスクロールバーも描画するため、`ViewUnit` では `captureDrawingCache()` を `withoutScrollbars {}` で囲み、スクリーンショット保存や画像翻訳の入力画像にスクロールバーが焼き込まれないようにしています。

EPUB リーダーでは `EpubReaderView` が `pageDownWithNoAnimation()` をオーバーライドして `WebViewNavigationHelper` を経由しないため対象外です。本機能にオン／オフ設定は設けていません。

関連ファイル: `view/WebViewNavigationHelper.kt`, `view/EBWebView.kt`,
`browser/NinjaWebViewClient.kt`, `unit/ViewUnit.kt`

## 12. OS の「戻る」ボタンでは履歴の先頭で必ずタブを閉じる

タブ履歴の最初のページにいるときの *戻るキーの動作*（設定 → 動作、`sp_close_tab_when_no_more_back_history`）は、「タブを閉じる」か「前のページがない旨のトーストを出す」かを切り替える設定です。この設定を**アプリ内の戻る操作のみ**に適用するように変更しました。OS ナビゲーションバーの戻るボタンは「この画面を離れる」システム共通の操作であり、トーストだけ返されるとツールバー以外でタブを抜けられなくなるため、設定にかかわらず常にタブを閉じます。

- `KeyInputController.handleBackKey()` に `fromSystemBack: Boolean = false` を追加し、既存の呼び出し元はデフォルト値のまま変更不要にしています。
- `KeyHandler` の `KEYCODE_BACK` 分岐のみ `true` を渡します。ツールバーの戻るボタン・戻るに割り当てたジェスチャー・音量キーのダブルクリックはアプリ内操作として引き続き設定に従います。
- 履歴が尽きる前の処理（タブ一覧ダイアログ・フルスクリーン動画・非表示ツールバーの復帰など）は従来どおりで、このフラグは履歴が空のときだけ参照されます。

関連ファイル: `browser/BrowserController.kt`, `activity/BrowserActivity.kt`,
`activity/WebAppActivity.kt`, `activity/KeyHandler.kt`

## 13. リーダーモード時の BOOX インライン辞書オーバーレイ自動表示

**デフォルトのテキスト選択メニューを表示**（`showDefaultActionMenu`）が有効で、かつ **リーダーモード**（`EBWebView.isReaderModeOn`）表示中のとき、BOOX 端末でテキストを選択すると Android 標準の選択メニューと併せてインライン辞書カードを自動表示します。毎回「辞書」をタップすることなく NeoReader に近い操作感で調べられます。

- **BOOX ContentProvider 照会**: `InlineDictionaryProvider` インターフェース配下の `OnyxDictionaryProvider` が `content://com.onyx.dict.DictionaryProvider` を照会し、`resultFileFd` から UTF-8 JSON 結果を読み込みます（BOOX 辞書サービスのコールドスタート時 `state == 2` は短時間リトライ）。非 BOOX 端末では `isAvailable()` が `false` となりオーバーヘッドなしで休止します。
- **反対側の半面に配置**: `WebViewJsBridge.getSelectionForDictionary()` が選択文字列と表示領域内での縦位置比率を返し、下半分での選択なら `MainContentLayout` の上端、上半分での選択なら下端にカードを配置します。
- **フォーカスを奪わない E-Ink 向け UI**: `InlineDictionaryOverlay` は `MainContentLayout` 内に `FOCUS_BLOCK_DESCENDANTS`・`elevation = 0f`・4 辺の前景枠線（内部の `WebView` に塗り潰されない構成）で配置します。辞書タブには太字＋下線を付け、拡張子を除いた辞書ファイル名（`dictPath` / `files` の stem、取れない場合は `name`）を表示し、極細区切り線・BOOX 外部辞書起動ボタン（`辞書`）・閉じるボタン（`×`）を備えます。表示・スクロール・タブ切替を行っても Android のフローティング ActionMode は閉じません。
- **ガードとライフサイクル**: 空白のみ・複数行・40 文字超の選択および編集可能フィールド内の選択では照会しません。選択ハンドルのドラッグ中は 250ms でデバウンスし、選択解除・ページ送り・再読み込み・タブ切替・リーダーモード終了・戻る操作・`onPause` でカードを閉じて実行中クエリをキャンセルします。設定トグルは追加していません。

関連ファイル: `unit/InlineDictionaryProvider.kt`（新規）,
`view/InlineDictionaryOverlay.kt`（新規）, `view/MainContentLayout.kt`,
`view/WebViewJsBridge.kt`, `view/EBWebView.kt`,
`activity/delegates/ActionModeDelegate.kt`, `activity/delegates/TabManager.kt`,
`activity/BrowserActivity.kt`, `assets/text_selection_change.js`,
`AndroidManifest.xml`, `res/values/ids.xml`,
`test/.../unit/InlineDictionaryProviderTest.kt`（新規）

---

## 14. アプリの PIN ロック

設定 → *アプリのPINロック* から、半角英数字（大文字・小文字区別）4〜64 文字の PIN ロックを有効にできます。既存インストール環境では初期状態オフのまま開始し、有効化しても同じアプリ ID・WebView プロファイル・設定・データベース・永続 Cookie を維持します。PIN を忘れた場合や Keystore 鍵が失われた場合はアプリデータの消去が必要で、リカバリー PIN はありません。

- プロセス新規起動時はロック状態から開始します。スリープ（画面消灯）時の再ロックはデフォルト ON、バックグラウンド再ロックはデフォルトオフ（1・5・15・30・60 分を選択可能）です。PIN 有効時に設定画面へ入るには現在の PIN を一度確認し、認証後は「ロックのタイミング」（*画面が消えたらロック* と、E-Ink 向け高コントラストダイアログによる *バックグラウンドでの再ロック*）と「PINの管理」（独立サブ画面の *PINを変更* と、確認ダイアログ付きの *PINを無効にする*）を分離して操作できます。
- ロック解除画面および設定認証画面では、システム IME を自動で開かずに大きめの高コントラスト独自キーパッドをデフォルト表示します。数字のみの PIN なら 3×4 の数字キーパッド、英字を含む PIN なら Shift / Caps Lock 対応の ASCII QWERTY＋数字キーパッドを出し分け、下部ボタンから 1 タップでシステム IME 入力にも切り替えられます。旧 v1 形式の PIN レコードも互換維持しており、ロック解除時に数字のみかどうかの判定フラグを自動で v2 形式へ移行します。
- すべての Activity でメモリ上の認証状態を共有します。新規起動時は WebApp や EPUB リーダーを含め、認証が済むまで Fragment の復元やインテント処理を行いません。ロック中に届いた外部リンクは最後の 1 件を解除後に処理します。
- Android 10 以降の通常のブラウザ画面では、ロック時にブラウザのビューをウィンドウから外し、PIN 入力画面だけに切り替えます。解除時に同じビューを戻すため、ページを再読み込みせずに閲覧を再開できます。全画面動画やダイアログの表示中、古い Android、プロセス終了時などは画面を作り直すため、未送信のフォーム入力などが失われる場合があります。
- ロック中はメディアのバックグラウンド再生設定にかかわらず、WebView の `onPause()` とプロセス共通の `pauseTimers()` を呼びます。JavaScript タイマーを一時停止しますが、実行中の通信やワーカーなど、すべての処理の停止は保証できません。PIN 有効時は自動動画 PiP を無効にし、通常タブの一時停止時には永続 Cookie を書き出します。
- スクリーンショットや最近のアプリのプレビューは許可しています。PIN 画面ではオートフィル・コンテンツキャプチャを除外し、対応 Android バージョンではオーバーレイウィンドウを非表示にします。
- ランダムソルト＋PBKDF2＋Android Keystore の HMAC 鍵により、検証情報をこの端末・インストールに紐づけています。検証情報と失敗回数カウンタは設定エクスポート対象外の `noBackupFilesDir` に保存します。5 回連続で失敗すると 15 秒から待機時間が始まり、以降倍増して最大 15 分まで延長されます。プロセス再起動や端末再起動でもカウンタはリセットされません。
- Release ビルドでは旧デバッグ設定の有無にかかわらずアプリのデバッグおよび WebView リモートデバッグを無効化しています。ダウングレード判定のため、保護機能導入前のバージョンコード `160701` より大きい `160702` を付与しました。Android の自動バックアップおよび端末間データ転送は無効化しています（ロック解除後の手動エクスポートは引き続き利用可能です）。

PIN ロックはアプリ操作のアクセス制御です。WebView のストレージや Cookie を PIN で暗号化せず、ロック中もログイン状態がメモリに残ります。許可済みの ADB 接続からは画面の取得や入力操作が可能です。OS が侵害された場合や root 権限を取得された場合はセッションが露出したりチェックを回避されたりする可能性があります。開発時以外は USB / ワイヤレスデバッグをオフにし、端末紛失時は速やかに各サービスのセッションを取り消してください。

**PIN 照合のビルド方法**　PBKDF2-HMAC-SHA256（60 万回）は JNI 経由で Mbed TLS 3.6.8 を使用します。保存形式や反復回数は従来と同じです。古い SHA-1 形式とネイティブライブラリを利用できない環境では Android 標準の実装を使用します。Android SDK の NDK 27.0.12077973 と CMake 3.22.1 が必要です。CMake は初回に公式のソースアーカイブを取得し SHA-256 を照合します。オフラインでビルドする場合は [公式アーカイブ](https://github.com/Mbed-TLS/mbedtls/releases/download/mbedtls-3.6.8/mbedtls-3.6.8.tar.bz2) をプロジェクト直下の `build/mbedtls-3.6.8.tar.bz2` に用意してください。

関連ファイル: `security/PinPolicy.kt`, `security/PinStore.kt`, `security/AppLock.kt`,
`security/PinScreen.kt`, `activity/ProtectedActivity.kt`,
`res/values*/pin.xml`, `res/drawable/ic_app_lock.xml`,
`res/xml/data_extraction_rules.xml`,
`test/.../security/PinPolicyTest.kt`

## 15. 固定バーを除いた本文の高さでページ送り

音量キー・タッチ領域・ツールバーで上下にページを送る際、本文に重なる固定ヘッダーやチャット入力欄を除いて移動量を計算します。ページ内に独立したスクロール領域がある場合は、画面内に収まる部分だけを使います。本文の外に配置されたバーの高さは二重に引きません。

- ページ送りのたびに表示領域の上下端を調べ、入力欄の高さやズームに追従します。全体設定とサイト別設定の読み重ね幅（dp または %）は、この補正の後に適用します。
- 幅の狭いフローティングボタンや画面全体を覆う要素は判定から外します。JavaScript が使えない場合は従来の WebView の高さを使います。縦書き・2 段組み・EPUB のページ送りは変更していません。

関連ファイル: `assets/fix_scrolling.js`、`view/WebViewNavigationHelper.kt`、`js-tests/tests/page_scroll.test.js`

## 追加された Preference キー一覧

| キー | 型 | デフォルト値 |
| --- | --- | --- |
| `sp_toolbar_icon_spacing` | Int (dp) | `0` |
| `sp_second_toolbar_enabled` | Boolean | `false` |
| `sp_second_toolbar_icons` | String (ordinal 列) | `defaultSecondActions` |
| `sp_second_toolbar_icons_for_large` | String (ordinal 列) | `defaultSecondActions` |
| `sp_content_margin_top` | Int (dp) | `0` |
| `sp_content_margin_bottom` | Int (dp) | `0` |
| `sp_reader_padding_left` | Int (CSS px) | 旧 `sp_reader_padding_horizontal`、未設定時は `10` |
| `sp_reader_padding_right` | Int (CSS px) | 旧 `sp_reader_padding_horizontal`、未設定時は `10` |
| `sp_page_turn_marker` | Boolean | `true` |

追加した文字列リソースは `values/strings.xml`・`values-ja/strings.xml`（および PIN 用の `values/pin.xml`・`values-ja/pin.xml`）に収録しており、他言語はデフォルトリソースへフォールバックします。

## ビルド要件

JDK 17 または 21（AGP 8.13.2 / Gradle 8.14.5）、Android SDK Platform 36、NDK `27.0.12077973`、CMake `3.22.1` が必要です。

```sh
JAVA_HOME=<JDK 17 or 21> ./gradlew assembleDebug
```
