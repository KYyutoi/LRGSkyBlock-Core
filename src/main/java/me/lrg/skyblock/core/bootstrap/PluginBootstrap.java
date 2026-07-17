package me.lrg.skyblock.core.bootstrap;

import me.lrg.skyblock.core.actionbar.adapter.ActionBarCommand;
import me.lrg.skyblock.core.actionbar.adapter.PdcActionBarPreferences;
import me.lrg.skyblock.core.actionbar.application.ActionBarPreferences;
import me.lrg.skyblock.core.actionbar.application.ActionBarService;
import me.lrg.skyblock.core.combat.adapter.CombatListener;
import me.lrg.skyblock.core.combat.domain.DamageCalculator;
import me.lrg.skyblock.core.common.RandomSource;
import me.lrg.skyblock.core.economy.adapter.CoinCommand;
import me.lrg.skyblock.core.economy.application.CoinService;
import me.lrg.skyblock.core.fortune.adapter.FortuneBlockBreakListener;
import me.lrg.skyblock.core.fortune.adapter.FortuneTargetsLoader;
import me.lrg.skyblock.core.fortune.application.FortuneService;
import me.lrg.skyblock.core.fortune.domain.FortuneCalculator;
import me.lrg.skyblock.core.fortune.domain.FortuneRuleSet;
import me.lrg.skyblock.core.infra.config.PluginSettings;
import me.lrg.skyblock.core.infra.config.SettingsValidationException;
import me.lrg.skyblock.core.infra.db.Database;
import me.lrg.skyblock.core.infra.db.SchemaMigrator;
import me.lrg.skyblock.core.infra.message.Messages;
import me.lrg.skyblock.core.infra.scheduling.GameScheduler;
import me.lrg.skyblock.core.player.adapter.PlayerConnectionListener;
import me.lrg.skyblock.core.player.adapter.PlayerRepository;
import me.lrg.skyblock.core.player.application.PlayerSessionService;
import me.lrg.skyblock.core.resource.adapter.BukkitHealthDisplay;
import me.lrg.skyblock.core.resource.adapter.VitalsListener;
import me.lrg.skyblock.core.resource.application.ResourceService;
import me.lrg.skyblock.core.stats.adapter.PlayerAttributeApplier;
import me.lrg.skyblock.core.stats.adapter.StatsAdminCommand;
import me.lrg.skyblock.core.stats.adapter.StatsCommand;
import me.lrg.skyblock.core.stats.adapter.StatsConnectionListener;
import me.lrg.skyblock.core.stats.adapter.StatsRepository;
import me.lrg.skyblock.core.stats.application.StatsService;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.logging.Logger;

/**
 * プラグインの起動・停止の配線を一手に担う組み立て役。
 *
 * <p>旧 {@code LRGSkyBlockCore} の {@code onEnable}/{@code onDisable}(f1aa796 44-227行)が
 * 直接持っていた「設定検証 → DB → マイグレーション → サービス群 → リスナー → コマンド →
 * 定期タスク」の生成・配線と、その逆順の後始末を、機能別パッケージの公開型を組み合わせて
 * 再現する。{@code LRGSkyBlockCore} 本体は本クラスへの委譲のみへ薄くする。</p>
 *
 * <p>配線順・後始末順は旧 {@code onEnable}/{@code onDisable} を唯一の真実源として維持する。
 * とくに参加処理は旧 {@code PlayerListener} 1本の {@code player → stats} 順を、
 * {@link PlayerConnectionListener} → {@link StatsConnectionListener} のリスナー登録順として保つ。</p>
 */
public final class PluginBootstrap {

    /** マナ自動回復タスクの実行間隔(tick)。旧 {@code MANA_REGEN_INTERVAL_TICKS}(f1aa796)を維持。 */
    private static final long MANA_REGEN_INTERVAL_TICKS = 20L;

    /** オートセーブタスクの実行間隔(tick)。旧 {@code AUTO_SAVE_INTERVAL_TICKS}(20*60*5=6000)を維持。 */
    private static final long AUTO_SAVE_INTERVAL_TICKS = 20L * 60L * 5L;

    private final JavaPlugin plugin;

    /** 停止時に逆順で cancel する定期タスクのハンドル(起動順に追加する)。 */
    private final List<GameScheduler.TaskHandle> taskHandles = new ArrayList<>();

    private Database database;
    private PlayerSessionService sessionService;
    private StatsService statsService;
    private ResourceService resourceService;

    /**
     * @param plugin 配線対象のプラグイン本体
     */
    public PluginBootstrap(JavaPlugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
    }

    /**
     * プラグインを起動する(旧 {@code onEnable} の配線順を維持)。
     *
     * <p>設定検証({@link SettingsValidationException})に失敗した場合は、集めた全問題を
     * {@code SEVERE} で記録した上でプラグインを無効化し、以降の配線を行わずに戻る
     * (この場合 {@link #disable()} は全 null ガードにより安全に空回りする)。</p>
     */
    public void enable() {
        Logger logger = plugin.getLogger();

        // 1. 既定リソースの配備(存在しない場合のみ)。
        plugin.saveDefaultConfig();
        saveResourceIfMissing("messages.yml");
        saveResourceIfMissing("fortune-targets.yml");

        // 2. 設定読み込み・起動時検証(検証失敗なら全問題を SEVERE ログ → 無効化)。
        PluginSettings settings;
        try {
            settings = PluginSettings.load(plugin.getConfig());
        } catch (SettingsValidationException exception) {
            for (String problem : exception.problems()) {
                logger.severe(problem);
            }
            plugin.getServer().getPluginManager().disablePlugin(plugin);
            return;
        }

        // 3. DB 構築 → スキーマ・マイグレーション。
        //    マイグレーションは onEnable のメインスレッドで同期実行するのが正当なため、
        //    その区間だけメインスレッドアクセスを許可し、正当なブロッキング操作の WARNING を抑制する
        //    (区間終了時に false へ戻す)。
        this.database = new Database(settings.database(), logger);
        database.setMainThreadAccessAllowed(true);
        try {
            new SchemaMigrator(database, logger).migrate();
        } finally {
            database.setMainThreadAccessAllowed(false);
        }

        // 4. メッセージカタログ(データフォルダの messages.yml。手順1で配備済み)。
        Messages messages = Messages.load(loadYaml("messages.yml"));

        // 5. Fortune 対象ルール。
        FortuneRuleSet fortuneRules = new FortuneTargetsLoader(logger).load(loadYaml("fortune-targets.yml"));

        // 6. サービス群の構築(旧 setupRepositories + setupManagers 相当)。
        GameScheduler scheduler = new GameScheduler(plugin);

        PlayerRepository playerRepository = new PlayerRepository(database, logger);
        this.sessionService = new PlayerSessionService(
                scheduler, playerRepository, settings.defaultCoins(), messages, logger);

        StatsRepository statsRepository = new StatsRepository(database, logger);
        this.statsService = new StatsService(scheduler, statsRepository, messages, logger);

        this.resourceService = new ResourceService(statsService, new BukkitHealthDisplay(logger));

        CoinService coinService = new CoinService(sessionService);

        FortuneService fortuneService = new FortuneService(
                statsService, fortuneRules, new FortuneCalculator(RandomSource.threadLocal()));

        ActionBarPreferences actionBarPreferences = new PdcActionBarPreferences(plugin);
        ActionBarService actionBarService = new ActionBarService(
                statsService, resourceService, actionBarPreferences, messages);

        DamageCalculator damageCalculator = new DamageCalculator(RandomSource.threadLocal());

        // 7. ステータス再適用フックを構築し、変化通知コールバックへ配線する
        //    (オンラインのプレイヤーへのみ再適用する)。
        StatsRefresher refresher = new StatsRefresher(
                statsService, resourceService, new PlayerAttributeApplier(logger), actionBarService);
        statsService.setStatsChangedCallback(uuid -> {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null && player.isOnline()) {
                refresher.refresh(player);
            }
        });

        // 8. リスナー登録(旧 PlayerListener 1本の player → stats 順をリスナー登録順として維持)。
        PluginManager pluginManager = plugin.getServer().getPluginManager();
        pluginManager.registerEvents(new PlayerConnectionListener(sessionService), plugin);
        pluginManager.registerEvents(new StatsConnectionListener(statsService), plugin);
        pluginManager.registerEvents(new VitalsListener(plugin, resourceService, refresher), plugin);
        pluginManager.registerEvents(new CombatListener(statsService, damageCalculator, messages), plugin);
        pluginManager.registerEvents(new FortuneBlockBreakListener(fortuneService), plugin);

        // 9. コマンド登録(旧 registerCommands の null ガード + 警告ログ方式を維持)。
        registerCommand("coins", new CoinCommand(coinService, messages));
        registerCommand("stats", new StatsCommand(statsService, fortuneService, messages, refresher));
        registerCommand("actionbar", new ActionBarCommand(actionBarPreferences, actionBarService, messages));
        registerCommand("lrg", new StatsAdminCommand(statsService, messages, refresher));

        // 10. 定期タスク起動(旧 startTasks の ActionBar → マナ回復 → オートセーブ 順)。
        //     ログ文言・間隔・実行内容は旧 StatsManager の各 start タスクを踏襲する。
        taskHandles.add(scheduler.repeatSync(
                "Stats ActionBar", settings.actionBarIntervalTicks(), actionBarService::broadcastTick));
        taskHandles.add(scheduler.repeatSync(
                "Mana regeneration", MANA_REGEN_INTERVAL_TICKS,
                () -> resourceService.regenTick(Bukkit.getOnlinePlayers())));
        taskHandles.add(scheduler.repeatSync(
                "Stats auto-save", AUTO_SAVE_INTERVAL_TICKS, statsService::saveDirtyAsync));

        logger.info("LRG SkyBlock Core を起動しました。");
    }

    /**
     * プラグインを停止する(旧 {@code onDisable} の後始末順を維持)。
     *
     * <p>順序: 定期タスク停止 →
     * {@link Database#setMainThreadAccessAllowed(boolean) メインスレッドアクセス許可} 有効化 →
     * 最終保存(プレイヤー → ステータスの順、旧 {@code onDisable} と同じ)→ キャッシュクリア
     * (プレイヤー → ステータス+リソース。旧 {@code clearStatsCache} は体力・マナも含んでいたため
     * {@link ResourceService#clearAll()} も呼ぶ)→ DB クローズ。</p>
     *
     * <p>起動が設定検証で早期終了した場合など、未構築のフィールドは全て null ガードで読み飛ばす。</p>
     */
    public void disable() {
        // 1. 定期タスク停止(起動順 [ActionBar, マナ回復, オートセーブ] の逆順で cancel し、
        //    旧 stopTasks の [オートセーブ, マナ回復, ActionBar] 停止順に合わせる)。
        for (int index = taskHandles.size() - 1; index >= 0; index--) {
            taskHandles.get(index).cancel();
        }
        taskHandles.clear();

        // 2. メインスレッドアクセス許可(以降のメインスレッド同期保存の WARNING を抑制。
        //    true のまま接続クローズへ進む)。
        if (database != null) {
            database.setMainThreadAccessAllowed(true);
        }

        // 3. 最終保存(旧 onDisable: プレイヤー → ステータス の順)。
        if (sessionService != null) {
            sessionService.saveAllBlocking();
        }
        if (statsService != null) {
            statsService.saveAllBlocking();
        }

        // 4. キャッシュクリア(旧 clearPlayerCache → clearStatsCache。stats 側は体力・マナも含む)。
        if (sessionService != null) {
            sessionService.clearCache();
        }
        if (statsService != null) {
            statsService.clearCache();
        }
        if (resourceService != null) {
            resourceService.clearAll();
        }

        // 5. DB クローズ。
        if (database != null) {
            database.close();
        }

        plugin.getLogger().info("LRG SkyBlock Core を停止しました。");
    }

    /**
     * 既定リソースをデータフォルダへ配備する(存在しない場合のみ)。
     *
     * @param fileName jar 内リソース名(= データフォルダ内ファイル名)
     */
    private void saveResourceIfMissing(String fileName) {
        File file = new File(plugin.getDataFolder(), fileName);
        if (!file.exists()) {
            plugin.saveResource(fileName, false);
        }
    }

    /**
     * データフォルダ内の YAML ファイルを読み込む。
     *
     * @param fileName データフォルダ内ファイル名
     * @return 読み込んだ {@link FileConfiguration}
     */
    private FileConfiguration loadYaml(String fileName) {
        return YamlConfiguration.loadConfiguration(new File(plugin.getDataFolder(), fileName));
    }

    /**
     * コマンドの executor(および {@link TabCompleter} を実装していれば tab-completer)を登録する。
     *
     * <p>旧 {@code registerCommands} と同じく、{@code plugin.yml} に該当コマンドが無ければ
     * 警告ログを出して読み飛ばす(起動は継続する)。</p>
     *
     * @param name     plugin.yml 上のコマンド名
     * @param executor 登録する executor(4コマンドとも {@link TabCompleter} も実装している)
     */
    private void registerCommand(String name, CommandExecutor executor) {
        PluginCommand command = plugin.getCommand(name);
        if (command == null) {
            plugin.getLogger().warning("plugin.yml に " + name + " コマンドが登録されていません。");
            return;
        }

        command.setExecutor(executor);
        if (executor instanceof TabCompleter tabCompleter) {
            command.setTabCompleter(tabCompleter);
        }
    }
}
