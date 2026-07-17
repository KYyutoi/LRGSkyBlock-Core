# LRGSkyBlock-Core v0.5.0 全面リビルド設計書

日付: 2026-07-17
ブランチ: `refactor/main`(ベースライン: コミット f1aa796 = master v0.4.17 の取り込み)
対象: Paper 1.20.6 / Java 21 / Maven / MySQL + HikariCP

## 1. 背景と目的

現行コード(約5,800行・40クラス)には構造的問題と実バグが混在している。本リビルドは
**機能別モジュールアーキテクチャへの全面再構成**を行い、その過程で判明済みのバグを修正する。
ゲームプレイ上の挙動(計算式・表示・コマンド体系)は「8. 挙動変更一覧」に明記したもの以外すべて維持する。

### 決定事項(ユーザー承認済み)

| 項目 | 決定 |
|---|---|
| 作業ブランチ | `refactor/main`(masterのコードをベースラインとして取り込み済み) |
| 範囲 | 全面的な作り直し(API・設定・DBスキーマの変更を許容) |
| テスト | 純粋ロジックのみ JUnit 5(MockBukkitは使わない) |
| パッケージ構成 | 機能別モジュール + 各機能内で domain / application / adapter 分離 |
| DB互換性 | 既存データ(player_stats / player_extra_stats / player_data)を引き継ぐ |

## 2. 修正対象として確認済みのバグ

1. **`player_data` テーブルが自動作成されない**: 作成SQLを持つ `DatabaseSetup` はどこからも呼ばれない死にクラス。新規DBでは初ログイン時にSQLエラー。
2. **config.yml の構造とコードの不一致**: `player:` と `messages:` が `database:` 配下に誤ってネストされており、`PlayerDefaultSettings` が読む `player.default-coins` / `messages.data-load-failed-kick` は常に存在せずフォールバック値が使われる。`DatabaseManager` が読む `database.name` も実キーは `database.database`。値が偶然一致しているため無症状。
3. **DBパスワード `peka2305` がハードコード**: `DatabaseManager.java` のフォールバックと `config.yml` の両方に実在風パスワードがコミットされている。
4. **Fortune対象判定がYAMLを無視**: 3つのFortuneリスナーは `fortune-targets.yml` を対象判定に使わず約50種のMaterialを独自ハードコード。同梱YAMLは DIAMOND_ORE 1件のみで、DIAMOND_ORE以外はルール未定義のためFortune値0になる経路がある。
5. **MiningFortuneListener のエンチャント処理バグ**: `FortuneToolUtil` を使わず独自実装しており、ツール種別判定・シルクタッチ除外が欠落。シルクタッチ付きピッケルでもFortuneボーナスが乗る。
6. **`/stats` と `/lrg stats` の採掘Fortune表示乖離**: `/stats` のみ手持ちツールのエンチャント換算を加算して表示する。
7. **`loadStats()` のTOCTOU競合**: check-then-put が非原子的で、同時呼び出しで二重ロード→ `createStats` の重複INSERTが起き得る。
8. **quit時保存とオートセーブの二重保存競合**: `saveAndRemoveStats` が `savingUuids` ガードを通らない。
9. **`/actionbar` の権限が未強制**: コード側チェックなし、plugin.yml のコマンド定義にも `permission:` キーなし。
10. **`me/lrg/Main.java`**: IDE雛形の死にクラスがjarに混入。
11. **PlayerCombatListener の優先度問題**: NORMAL優先度・`isCancelled()` 未チェックで、後段でキャンセルされるイベントにもダメージを書き込む。
12. **PlaceholderAPI が未使用**: pom依存と softdepend のみでコード参照ゼロ。

## 3. 新パッケージ構成

```
me.lrg.skyblock.core/
├── LRGSkyBlockCore.java          薄いJavaPluginエントリ(onEnable/onDisableでbootstrapに委譲)
├── bootstrap/
│   └── PluginBootstrap           composition root: 構築順序・リスナー/コマンド登録・タスク起動・シャットダウン
├── infra/
│   ├── db/
│   │   ├── Database              HikariDataSource保持。withConnection(fn) / inTransaction(fn) ヘルパー
│   │   ├── SchemaMigrator        schema_versionsによるバージョン管理マイグレーション(全テーブル)
│   │   └── RepositoryException   SQLState/errorCode保持のまま引き継ぎ
│   ├── config/
│   │   └── PluginSettings        config.ymlの型付き読み込み+起動時検証(record群)
│   ├── message/
│   │   └── Messages              messages.ymlカタログ。key→文字列、{placeholder}置換、Component変換
│   └── scheduling/
│       └── GameScheduler         Bukkitスケジューラの薄いラッパー(runSync/runAsync/repeatSync)。タスクハンドル管理
├── player/
│   ├── domain/PlayerProfile      uuid・name・coins(可変・dirty追跡なし※コインはCoinServiceが管理)
│   ├── application/PlayerSessionService  join時ロード状態機械・quit時保存・ロード失敗時キックポリシー
│   └── adapter/
│       ├── PlayerRepository      player_data CRUD(既存スキーマ維持)
│       └── PlayerConnectionListener  join/quit → PlayerSessionServiceのみ(stats側は stats/adapter/StatsConnectionListener が担当。
│                                 機能間の依存ルールを守るため、join/quitはリスナーを機能ごとに分ける)
├── stats/
│   ├── domain/
│   │   ├── BaseStatsType / StatsType / StatsCategory / StatsLayer  現行enum維持(表示色文字列はMessages側へ)
│   │   ├── StatsProfile          旧StatsData: 永続ベースステータス(dirty追跡付き、setterはenum駆動で共通化)
│   │   ├── StatModifiers         旧StatsModifierData: レイヤー1枚分の修飾値
│   │   ├── CalculatedStats       不変の計算結果スナップショット(維持)
│   │   └── StatsCalculator       旧StatsCalculationManagerの計算部分: (StatsProfile, レイヤーMap) → CalculatedStats。純粋関数
│   ├── application/
│   │   └── StatsService          キャッシュ+状態機械。UUID→StatsEntry{state, profile, layers}を単一ConcurrentMapでcompute()原子操作
│   │                             非同期ロード/保存(リトライ維持)、全保存経路共通の保存中ガード、オートセーブ、レイヤー操作API
│   └── adapter/
│       ├── StatsRepository       既存スキーマのCRUD(Database.inTransaction利用)
│       ├── StatsConnectionListener  join/quit → StatsServiceのロード/保存(リソースのクリーンアップはVitalsListener側)
│       ├── PlayerAttributeApplier  視覚体力スケーリング・移動速度属性の適用(旧applyVisualHealth/applySpeed)
│       ├── StatsCommand          /stats(現行UX維持。採掘Fortune表示は統一パイプライン値に)
│       └── StatsAdminCommand     /lrg(旧StatsDebugCommand + 旧StatsCacheCommandを /lrg cache として統合)
├── resource/
│   ├── domain/
│   │   ├── ResourcePool          汎用の現在値/最大値プール: 比率保存リスケール・クランプ(体力/マナ重複の解消先)
│   │   └── ManaRegenPolicy       回復量計算(max*2%/秒, 最低1.0)の純粋関数
│   ├── application/ResourceService  プレイヤー別の体力/マナ現在値管理(旧currentHealth/Mana/appliedMaxManaマップ)
│   │                             マナ自動回復タスクのロジック。consume/restore/reset/syncFromBukkit API
│   └── adapter/VitalsListener    旧HealthListener+ManaListener統合: ダメージ/回復/死亡/リスポーン/退室のイベント橋渡し
├── combat/
│   ├── domain/DamageCalculator   攻撃補正(strength, crit)・防御軽減の純粋関数。RandomSourceを注入(テスト用固定可)
│   └── adapter/CombatListener    EntityDamageByEntityEvent(HIGH, ignoreCancelled=true)。クリティカル通知はMessages経由
├── fortune/
│   ├── domain/
│   │   ├── FortuneCategory       維持(ORE/BLOCK/GEMSTONE/DWARVEN_METAL/FARMING/FORAGING)
│   │   ├── FortuneRule           1ブロック分のルール: category, 対象ドロップ判定, baseDropAmount, verticalCropフラグ,
│   │   │                         perMaterialStat(作物別StatsType等), バニラFortune適用可否
│   │   ├── FortuneRuleSet        Material→FortuneRuleの不変マップ+最大Fortuneクランプ
│   │   ├── VanillaFortuneTable   エンチャレベル→Fortune値換算(1→10, 2→20, 3→30, 4→45, +15/lv)の唯一の定義
│   │   └── FortuneCalculator     ドロップ数計算(保証分+端数確率roll)。RandomSource注入
│   ├── application/FortuneService  プレイヤー×ブロック→実効Fortune値(カテゴリstat+個別stat+許可時エンチャ換算)
│   └── adapter/
│       ├── FortuneTargetsLoader  fortune-targets.yml → FortuneRuleSet(不正エントリは警告してスキップ、現行方針維持)
│       └── FortuneBlockBreakListener  統合リスナー1枚。イベント不キャンセル・ブロック不改変のLRGMine互換制約維持
├── economy/
│   ├── domain/CoinMath           加減算のオーバーフロー/負数検査(現行CoinManagerの防御的検査を維持)
│   ├── application/CoinService   PlayerSessionServiceのキャッシュ上でコイン操作
│   └── adapter/CoinCommand       /coins(現行UX維持。add/remove/setの制御フロー共通化)
└── actionbar/
    ├── application/ActionBarService  表示文字列生成(現行フォーマット維持)+定期送信タスク。Stats/Resourceから読むだけ(双方向依存解消)
    └── adapter/
        ├── ActionBarPreferenceStore  PDC(PersistentDataContainer)による個人設定(現行方式維持)
        └── ActionBarCommand      /actionbar on|off|toggle|status(権限 lrgskyblock.command.actionbar を強制)
```

### 依存ルール

- `domain` はBukkit API・JDBC・他機能に依存しない純粋Java(例外: Material等の値enumは可。ただしStatsCalculator/DamageCalculator/FortuneCalculator/ResourcePool/CoinMathはBukkit型を一切参照しない)
- `application` は自機能のdomain + infra + 他機能のapplication公開APIに依存可。Bukkitイベント/コマンドには触れない(Player型の使用は最小限に;可能ならUUIDで受ける)
- `adapter` のみBukkitイベント・コマンド・JDBC・YAMLに触れる
- 機能間依存は一方向: actionbar→(stats, resource), combat→stats, fortune→stats, resource→stats, economy→player。stats と player は他機能に依存しない
- 双方向依存の禁止(旧 StatsManager↔ActionBarSettingsManager を解消)

## 4. 並行性設計(旧バグ7・8の修正)

- `StatsService` は `ConcurrentHashMap<UUID, StatsEntry>` 1本に統一。`StatsEntry` は state(LOADING/LOADED/FAILED)とデータを持つ不変レコードとし、遷移は `map.compute()` で原子的に行う。「未ロードなら LOADING を置いて非同期ロード開始」が単一の原子操作になり、二重ロードは構造的に不可能
- 保存は全経路(quit時・オートセーブ・手動 `/lrg cache save`・シャットダウン)が同じ `saveDispatcher` を通り、UUID単位のin-flightガードで直列化
- シャットダウン時は同期保存(現行同様)だが、メソッド名で同期であることを明示(`saveAllBlocking`)
- リポジトリは呼び出しスレッドを検査し、メインスレッドからの呼び出し時は警告ログ(シャットダウン経路のみ明示的に許可)
- `PlayerData`(PlayerProfile)のcoins可変性: 現行同様メインスレッドからのみ変更する規約とし、クラスJavadocに明記

## 5. DB・マイグレーション

- 既存テーブル構造を維持: `player_data`(uuid, name, coins), `player_stats`(7カラム), `player_extra_stats`(key-value), `schema_versions`
- `SchemaMigrator` を汎用化し、バージョン付きステップのリストとして実装:
  - v1: 現行StatsSchemaMigratorと同一内容(既存DBではschema_versions記録済みのためスキップされる)
  - v2: `player_data` の CREATE TABLE IF NOT EXISTS(新規DB即死バグの修正。既存DBでは無害)
- カラム定義の二重管理(CREATE文とALTER用マップ)を単一定義から両方生成する形に統一
- `Database.withConnection(SQLFunction)` / `Database.inTransaction(SQLConsumer)` でJDBC定型文・トランザクション処理を一元化
- パスワードのフォールバック値は空文字。空のまま起動した場合は明確なエラーメッセージで起動失敗(プラグインdisable)

## 6. 設定ファイル

### config.yml(構造修正)

```yaml
database:
  host: localhost
  port: 3306
  name: lrgskyblock
  username: root
  password: ""        # 必須。空なら起動エラー

player:
  default-coins: 0

action-bar:
  update-interval-ticks: 20
```

- `PluginSettings` が起動時に全キーを検証し、不正値は具体的なエラーメッセージで報告
- キック文言等のメッセージ類は messages.yml へ移動

### messages.yml(新規)

全ユーザー向け文字列(日本語)を外部化。`§`カラーコードはそのまま許容(現行表示互換)。
クリティカル通知・ロード失敗・権限エラー・コマンドusage・アクションバーのフォーマット文字列
(`§c❤ {current_health}/{max_health} §8| §b✎ {current_mana}/{max_mana}`)等を収録。

### fortune-targets.yml(全面拡充 — 唯一の真実源化)

現在3リスナーにハードコードされている全Materialをルール化して同梱する。
実装時にベースライン(コミット f1aa796)の各リスナーから正確に抽出すること:

- **鉱石(ORE)**: MiningFortuneListener.isOre / isOreDrop に列挙されたMaterial
- **石系ブロック(BLOCK)**: 同 isBlockFortuneTarget の13種(STONE, COBBLESTONE, DEEPSLATE, COBBLED_DEEPSLATE, ANDESITE, DIORITE, GRANITE, TUFF, CALCITE, BASALT, BLACKSTONE, NETHERRACK, END_STONE)。ドロップ許可は自身のドロップ品
- **宝石(GEMSTONE)/ドワーフ金属(DWARVEN_METAL)**: 同 isGemstone / isDwarvenMetal の列挙
- **作物(FARMING)**: FarmingFortuneListenerの約11種+縦積み作物(サトウキビ・サボテン等)は `vertical: true` フラグ。作物別StatsType(WHEAT_FORTUNE等)は `stat:` キーで指定
- **原木(FORAGING)**: ForagingFortuneListenerの10ペア(原木+その樹皮剥ぎ変種をドロップ許可に含む)

ルール書式:
```yaml
maximum-fortune: 0          # 0以下=無制限(現行仕様維持)
targets:
  WHEAT:
    category: FARMING
    stat: WHEAT_FORTUNE     # 省略時はカテゴリ標準stat
    base-drop-amount: 1
    drops: [WHEAT]          # 省略時は自身と同種のドロップ
    vertical: false
    apply-enchant-fortune: false   # 作物はエンチャ換算なし(現行仕様)
  DIAMOND_ORE:
    category: ORE
    drops: [DIAMOND]
    apply-enchant-fortune: true
```

## 7. コマンド・権限

| コマンド | 変更 |
|---|---|
| `/coins` | UX維持。add/remove/setの重複制御フローを共通ヘルパー化 |
| `/stats` | UX維持。採掘Fortune表示をFortuneService経由の統一値に(乖離解消) |
| `/actionbar` | UX維持。`lrgskyblock.command.actionbar` をコードとplugin.ymlの両方で強制 |
| `/lrg` | 旧StatsDebugCommandに加え `/lrg cache status\|save` を統合 |
| `/statscache` | **廃止**(/lrg cache へ) |

- 権限ノード文字列は各コマンドクラスの定数として一元定義し、plugin.yml と一致させる
- タブ補完のprefixフィルタ・数値フォーマット・対象プレイヤー解決は共通ユーティリティへ

## 8. 挙動変更一覧(意図的変更。これ以外の挙動は維持)

1. 新規DBで `player_data` が自動作成される(修正)
2. config.yml の値が実際に反映される(修正)+ config.yml の構造変更(§6)
3. パスワード未設定時は起動エラー(旧: ハードコード値で接続試行)
4. シルクタッチ付き/非対応ツールのエンチャントFortuneが無効化される(Mining系、修正)
5. `/stats` の採掘Fortune表示が `/lrg stats` と一致する(修正)
6. `/actionbar` に権限チェックが効く(修正)
7. 戦闘ダメージ計算リスナーが HIGH + ignoreCancelled=true で動作(修正)
8. `/statscache` 廃止 → `/lrg cache`
9. fortune-targets.yml が対象判定の唯一の真実源になる(同梱YAMLに現行ハードコード全対象を収録するため、デフォルト挙動は不変。サーバー管理者が上書きしている場合は要マージ)
10. クリティカル通知等のメッセージが messages.yml で変更可能になる(デフォルト文言は不変)
11. PlaceholderAPI の依存宣言を削除(未使用)
12. プラグインバージョンを 0.5.0 に

### 維持する挙動(明示)

- ステータス計算式(ベース+全レイヤー合算)、ダメージ式(`base*(1+str/100)`、クリティカル`*(1+critDmg/100)`、防御`*(100/(100+def))`)
- Fortuneドロップ数式(保証分+端数確率)、エンチャ換算テーブル(10/20/30/45,+15)
- 視覚体力スケーリング(最大40ハート表示)、移動速度換算(speed*0.001)、マナ回復(max2%/秒・最低1)
- アクションバー表示フォーマット、各コマンドの入出力(上記変更点以外)、権限ノード名
- DBスキーマとデータ、オートセーブ間隔(5分)、保存リトライ(2回)
- LRGMine互換制約: FortuneリスナーはイベントをキャンセルしないこととブロックをAIRにしないこと

## 9. テスト計画(JUnit 5)

pom.xml に JUnit 5(junit-jupiter)+ maven-surefire-plugin を追加。対象は全てBukkit非依存のdomain:

| テスト対象 | 主なケース |
|---|---|
| StatsCalculator | ベースのみ/複数レイヤー合算/ゼロ値レイヤーの剪定/extra stat合算 |
| DamageCalculator | strength補正・crit発動/非発動(固定Random)・防御軽減式・境界値(0, 負値クランプ) |
| FortuneCalculator | fortune=0/100/250での保証分+端数roll(固定Random)・上限クランプ |
| VanillaFortuneTable | レベル1-4テーブル値・5以上の+15/lv・レベル0 |
| FortuneRuleSet/Loader解析 | 正常ルール・不正Material/categoryのスキップ・maximum-fortune 0=無制限 |
| ResourcePool | 比率保存リスケール・クランプ・max=0エッジ・consume/restore |
| ManaRegenPolicy | 2%計算・最低1.0保証・満タン時 |
| CoinMath | 加算オーバーフロー・負数拒否・残高不足 |
| PluginSettings検証 | 必須キー欠落・不正値のエラーメッセージ |

FortuneRuleSetのYAML解析テストはBukkitの `YamlConfiguration` を使う(paper-apiはtestスコープで利用可、サーバー起動不要)。
※ Material enum等の値型はBukkit依存だがサーバー不要のため、domainテストで使用可。

## 10. 実装順序(モジュール間依存順)

1. **土台**: pom.xml刷新(JUnit5/surefire追加・PlaceholderAPI削除・整形)、旧コード削除は最後にまとめて実施、`Main.java`/`.idea` 除去、.gitignore整備
2. **infra**: db(Database/SchemaMigrator)、config(PluginSettings)、message(Messages)、scheduling(GameScheduler)
3. **domain一式**(並列可): stats/domain、resource/domain、combat/domain、fortune/domain、economy/domain + 各JUnitテスト
4. **application層**(並列可): StatsService、ResourceService、FortuneService、CoinService、PlayerSessionService、ActionBarService
5. **adapter層**(並列可): 各リポジトリ、リスナー、コマンド、FortuneTargetsLoader + fortune-targets.yml全量作成
6. **bootstrap + リソース**: PluginBootstrap、plugin.yml、config.yml、messages.yml、旧コード削除
7. **検証**: `mvn verify`(コンパイル+全テスト)、マルチエージェントコードレビュー、挙動維持チェックリスト照合

各ステップ完了ごとにコミット。実装はsonnet/opusサブエージェントに委譲し、設計者(Fable)が統合・レビューする。

## 11. 検証フェーズでの裁定記録(2026-07-17 Task 18)

マルチエージェントレビュー(10系統探索+指摘ごと3レンズ敵対的検証)の結果に基づく裁定:

1. **§8-5 の解釈確定**: 旧バグ6の乖離は「実効Fortuneパイプラインの一本化」で解消した。`/stats` は
   FortuneService の統一値(実ドロップと同一条件のエンチャント換算込み)を表示する。`/lrg stats view` は
   **保存済みベース値**を表示するデバッグビューであり、エンチャント付きツール所持中に両者の数値が
   異なるのは意図された仕様(表示対象が異なる)。
2. **Fortuneリスナーの優先度**: 統合リスナーはハンドラを2分割し、ベースラインの優先度
   (FARMING=NORMAL、その他=HIGH、いずれも ignoreCancelled=true)を維持する。
3. **クリエイティブ除外は行わない**: ベースラインに存在しないため撤去(挙動維持の原則)。
4. **`/lrg stats` のオフライン対象サポートは維持**(§7 の「旧StatsDebugCommandに加え」の解釈)。
   view はDB保存値の閲覧、set/add/reset はDB直接書き込み(保存失敗フィードバック付き)。
   オフライン・デバッグ保存はキャッシュ外のプロファイルインスタンスを扱うため §4 の saving ガードの
   対象外(ベースライン同等。対象がロード済みならキャッシュ経由で操作する)。
5. **シャットダウン保存の強化**: `saveAllBlocking` は進行中(in-flight)保存を期限付きで待ち合わせ、
   期限超過時はガードを無視して強制保存する(ベースラインの「dirty は必ず保存」保証を回復)。
6. **LOADING エントリは quit で除去しない**: 進行中ロードの completeLoad がオフライン時除去を担うため、
   マーカー残置で §4 の「二重ロード構造的不可能」を quit→即再ログイン窓でも保証する。
7. **起動時マイグレーションのメインスレッドDB操作は正当**: Database の警告抑制フラグを
   「正当なブロッキング局面」(起動時マイグレーション+シャットダウン同期保存)へ一般化する。

## 12. 完了条件

- `mvn verify` が成功(コンパイル+全JUnitテスト通過)
- 旧パッケージ(manager/listener/command/model/repository/database/config/util直下)のクラスが全て新構成へ移行・削除済み
- §2 の全バグに対応するコード上の修正が確認できる
- §8「維持する挙動」の計算式が新domainクラスに逐語的に反映されている(レビューで照合)
- fortune-targets.yml がベースラインの全ハードコードMaterialを網羅している(リスナーとのdiffで照合)
