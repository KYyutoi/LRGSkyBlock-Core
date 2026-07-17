package me.lrg.skyblock.core.stats.adapter;

import me.lrg.skyblock.core.infra.command.CommandUtil;
import me.lrg.skyblock.core.infra.message.Messages;
import me.lrg.skyblock.core.resource.adapter.VitalsListener;
import me.lrg.skyblock.core.stats.application.StatsService;
import me.lrg.skyblock.core.stats.domain.BaseStatsType;
import me.lrg.skyblock.core.stats.domain.CalculatedStats;
import me.lrg.skyblock.core.stats.domain.StatModifiers;
import me.lrg.skyblock.core.stats.domain.StatsDefaults;
import me.lrg.skyblock.core.stats.domain.StatsLayer;
import me.lrg.skyblock.core.stats.domain.StatsProfile;
import me.lrg.skyblock.core.stats.domain.StatsType;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * 管理者向けステータス操作コマンド {@code /lrg}(旧 {@code me.lrg.skyblock.core.command.StatsDebugCommand}
 * (391行)+ {@code StatsCacheCommand} 相当)。
 *
 * <p>2系統のサブコマンドを扱う:</p>
 * <pre>
 * /lrg stats view &lt;player&gt; [stat]          ステータス内訳を表示
 * /lrg stats set &lt;player&gt; &lt;stat&gt; &lt;value&gt;    ステータスを設定
 * /lrg stats add &lt;player&gt; &lt;stat&gt; &lt;value&gt;    ステータスを加算
 * /lrg stats reset &lt;player&gt; [stat|all]      ステータスを初期値へ戻す
 * /lrg stats recalculate &lt;player&gt;           最終ステータスを再計算・再適用
 * /lrg cache [status]                        キャッシュ状態を表示(旧 /statscache)
 * /lrg cache save                            変更済みステータスを非同期保存
 * </pre>
 *
 * <p>権限ノードは旧値を維持する: {@code stats} 系は {@code lrgskyblock.command.lrg.stats}、
 * {@code cache} 系は {@code lrgskyblock.command.stats.admin}。</p>
 *
 * <p>旧実装からの必須修正:</p>
 * <ul>
 *     <li>キー文字列に対する4連 {@code switch}(get/getCalculated/getModifier/setValue)を
 *         {@link BaseStatsType#fromKey} + {@link StatsProfile}/{@link CalculatedStats}/{@link StatModifiers}
 *         の enum 駆動アクセサへ集約。</li>
 *     <li>ターゲット解決は旧 {@code StatsDebugCommand.resolveTarget} 相当:オンラインかつロード済みは
 *         実パイプライン(ライブキャッシュ)を再利用し(仕様 §3)、オフライン(過去にプレイ済み)は
 *         {@link StatsService#loadOfflineProfile}/{@link StatsService#saveOfflineProfile} による
 *         デバッグ専用DB経路で view/set/add/reset を扱う(spec §11 裁定4)。オンラインだが未ロードは
 *         {@code admin.target-not-loaded}、いずれにも該当しなければ {@code admin.player-not-found} で拒否する。</li>
 * </ul>
 */
public final class StatsAdminCommand implements CommandExecutor, TabCompleter {

    private static final String PERMISSION_STATS = "lrgskyblock.command.lrg.stats";
    private static final String PERMISSION_CACHE = "lrgskyblock.command.stats.admin";

    private static final List<String> ACTIONS = List.of("view", "set", "add", "reset", "recalculate");
    private static final List<String> CACHE_ACTIONS = List.of("status", "save");

    /** 基本ステータスのキー({@link BaseStatsType} 宣言順が単一ソース)。 */
    private static final List<String> BASE_KEYS =
            Arrays.stream(BaseStatsType.values()).map(BaseStatsType::key).toList();

    /** {@code set}/{@code add} の value 補完候補(旧値のまま)。 */
    private static final List<String> SET_VALUE_SUGGESTIONS = List.of(
            "0", "10", "30", "50", "100", "250", "500"
    );

    private final StatsService stats;
    private final Messages messages;
    private final VitalsListener.StatsRefreshHook refresh;

    /**
     * @param stats    ステータス参照・変更・診断サービス
     * @param messages ユーザー向け文字列カタログ
     * @param refresh  ステータス再適用フック(set/add/reset/recalculate 後の反映に使う)
     */
    public StatsAdminCommand(StatsService stats, Messages messages, VitalsListener.StatsRefreshHook refresh) {
        this.stats = Objects.requireNonNull(stats, "stats");
        this.messages = Objects.requireNonNull(messages, "messages");
        this.refresh = Objects.requireNonNull(refresh, "refresh");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length >= 1 && args[0].equalsIgnoreCase("cache")) {
            return handleCache(sender, args);
        }
        return handleStats(sender, args);
    }

    // --- /lrg stats ---

    private boolean handleStats(CommandSender sender, String[] args) {
        if (!sender.hasPermission(PERMISSION_STATS)) {
            sender.sendMessage(messages.get("common.no-permission"));
            return true;
        }

        if (args.length < 3 || !args[0].equalsIgnoreCase("stats")) {
            sendStatsUsage(sender);
            return true;
        }

        String action = args[1].toLowerCase(Locale.ROOT);

        // ターゲット解決(旧 StatsDebugCommand.resolveTarget 相当)。
        Optional<Player> onlineOptional = CommandUtil.resolveOnlinePlayer(args[2]);
        if (onlineOptional.isPresent()) {
            Player target = onlineOptional.get();
            if (!stats.isLoaded(target.getUniqueId())) {
                // オンラインだが未ロード: 実パイプラインを再利用できないため拒否する(現行分岐を維持)。
                sender.sendMessage(messages.get("admin.target-not-loaded"));
                return true;
            }
            return handleOnlineStats(sender, target, action, args);
        }

        OfflinePlayer offline = Bukkit.getOfflinePlayer(args[2]);
        if (!offline.hasPlayedBefore()) {
            sender.sendMessage(messages.get("admin.player-not-found"));
            return true;
        }
        return handleOfflineStats(sender, offline, action, args);
    }

    /** オンラインかつロード済みプレイヤーへの処理(ライブキャッシュ経由の実パイプライン再利用)。 */
    private boolean handleOnlineStats(CommandSender sender, Player target, String action, String[] args) {
        return switch (action) {
            case "view" -> handleView(sender, target, args);
            case "set" -> handleSet(sender, target, args, false);
            case "add" -> handleSet(sender, target, args, true);
            case "reset" -> handleReset(sender, target, args);
            case "recalculate" -> handleRecalculate(sender, target);
            default -> {
                sendStatsUsage(sender);
                yield true;
            }
        };
    }

    private boolean handleView(CommandSender sender, Player target, String[] args) {
        String statKey = args.length >= 4 ? args[3].toLowerCase(Locale.ROOT) : null;

        Optional<StatsProfile> profileOptional = stats.profile(target.getUniqueId());
        Optional<CalculatedStats> calculatedOptional = stats.calculated(target.getUniqueId());
        if (profileOptional.isEmpty() || calculatedOptional.isEmpty()) {
            sender.sendMessage(messages.get("admin.calculate-failed"));
            return true;
        }

        StatsProfile profile = profileOptional.get();
        CalculatedStats calculated = calculatedOptional.get();
        Map<StatsLayer, StatModifiers> layers = stats.layerSnapshot(target.getUniqueId());

        sender.sendMessage(messages.format("admin.breakdown-header", Map.of("player", target.getName())));

        if (statKey != null) {
            showSingleBreakdown(sender, profile, calculated, layers, statKey);
            return true;
        }

        for (BaseStatsType type : BaseStatsType.values()) {
            showSingleBreakdown(sender, profile, calculated, layers, type.key());
        }
        for (StatsType type : StatsType.values()) {
            showSingleBreakdown(sender, profile, calculated, layers, type.getKey());
        }
        return true;
    }

    private void showSingleBreakdown(
            CommandSender sender,
            StatsProfile profile,
            CalculatedStats calculated,
            Map<StatsLayer, StatModifiers> layers,
            String key
    ) {
        Optional<Double> baseValue = profileValue(profile, key);
        Optional<Double> finalValue = calculatedValue(calculated, key);
        if (baseValue.isEmpty() || finalValue.isEmpty()) {
            sender.sendMessage(messages.format("admin.invalid-stat", Map.of("key", key)));
            return;
        }

        sender.sendMessage(messages.format("admin.breakdown-line", Map.of(
                "key", key,
                "base", CommandUtil.formatNumber(baseValue.get()),
                "final", CommandUtil.formatNumber(finalValue.get())
        )));

        for (StatsLayer layer : StatsLayer.values()) {
            StatModifiers modifier = layers.get(layer);
            if (modifier == null) {
                continue;
            }
            double value = modifierValue(modifier, key);
            if (Double.compare(value, 0.0) != 0) {
                sender.sendMessage(messages.format("admin.breakdown-layer-line", Map.of(
                        "layer", layer.name(),
                        "value", signed(value)
                )));
            }
        }
    }

    private boolean handleSet(CommandSender sender, Player target, String[] args, boolean add) {
        if (args.length < 5) {
            sender.sendMessage(messages.format("admin.set-usage", Map.of("action", add ? "add" : "set")));
            return true;
        }

        String key = args[3].toLowerCase(Locale.ROOT);
        Double parsed = parseNonNegative(sender, args[4]);
        if (parsed == null) {
            return true;
        }

        Optional<StatsProfile> profileOptional = stats.profile(target.getUniqueId());
        if (profileOptional.isEmpty()) {
            sender.sendMessage(messages.get("admin.target-not-loaded"));
            return true;
        }
        StatsProfile profile = profileOptional.get();

        double newValue = add ? profileValue(profile, key).orElse(Double.NaN) + parsed : parsed;
        if (!Double.isFinite(newValue) || !applyValue(profile, key, newValue)) {
            sender.sendMessage(messages.format("admin.invalid-stat", Map.of("key", key)));
            return true;
        }

        refresh.refresh(target);
        sender.sendMessage(messages.format("admin.set-success", Map.of(
                "player", target.getName(),
                "key", key,
                "value", CommandUtil.formatNumber(newValue)
        )));
        return true;
    }

    private boolean handleReset(CommandSender sender, Player target, String[] args) {
        String key = args.length >= 4 ? args[3].toLowerCase(Locale.ROOT) : "all";

        Optional<StatsProfile> profileOptional = stats.profile(target.getUniqueId());
        if (profileOptional.isEmpty()) {
            sender.sendMessage(messages.get("admin.target-not-loaded"));
            return true;
        }
        StatsProfile profile = profileOptional.get();
        StatsProfile defaults = StatsDefaults.newDefaultProfile(target.getUniqueId());

        boolean success;
        if (key.equals("all")) {
            for (BaseStatsType type : BaseStatsType.values()) {
                profile.setBase(type, defaults.getBase(type));
            }
            for (StatsType type : StatsType.values()) {
                profile.setExtra(type, defaults.getExtra(type));
            }
            success = true;
        } else {
            success = resetSingle(profile, defaults, key);
        }

        if (!success) {
            sender.sendMessage(messages.format("admin.invalid-stat", Map.of("key", key)));
            return true;
        }

        refresh.refresh(target);
        sender.sendMessage(messages.get("admin.reset-success"));
        return true;
    }

    private boolean resetSingle(StatsProfile profile, StatsProfile defaults, String key) {
        Optional<BaseStatsType> base = BaseStatsType.fromKey(key);
        if (base.isPresent()) {
            profile.setBase(base.get(), defaults.getBase(base.get()));
            return true;
        }
        Optional<StatsType> extra = StatsType.fromKey(key);
        if (extra.isPresent()) {
            profile.setExtra(extra.get(), defaults.getExtra(extra.get()));
            return true;
        }
        return false;
    }

    private boolean handleRecalculate(CommandSender sender, Player target) {
        // 最終ステータスは都度計算方式のため「再計算」は再適用と等価。ロード済みは入口で保証済み。
        refresh.refresh(target);
        sender.sendMessage(messages.get("admin.recalculate-success"));
        return true;
    }

    // --- /lrg stats(オフライン対象・デバッグ専用DB経路。spec §11 裁定4)---

    /** オフライン(過去にプレイ済み)プレイヤーへの処理(デバッグ専用DB経路)。 */
    private boolean handleOfflineStats(CommandSender sender, OfflinePlayer target, String action, String[] args) {
        return switch (action) {
            case "view" -> handleOfflineView(sender, target, args);
            case "set" -> handleOfflineSet(sender, target, args, false);
            case "add" -> handleOfflineSet(sender, target, args, true);
            case "reset" -> handleOfflineReset(sender, target, args);
            case "recalculate" -> handleOfflineRecalculate(sender);
            default -> {
                sendStatsUsage(sender);
                yield true;
            }
        };
    }

    private boolean handleOfflineView(CommandSender sender, OfflinePlayer target, String[] args) {
        String statKey = args.length >= 4 ? args[3].toLowerCase(Locale.ROOT) : null;
        withOfflineProfile(sender, target, profile -> showOfflineBase(sender, target, profile, statKey));
        return true;
    }

    private void showOfflineBase(CommandSender sender, OfflinePlayer target, StatsProfile profile, String statKey) {
        sender.sendMessage(messages.format(
                "admin.offline-view-header", Map.of("name", String.valueOf(target.getName()))));

        if (statKey != null) {
            Optional<Double> value = profileValue(profile, statKey);
            if (value.isPresent()) {
                sender.sendMessage("§e" + statKey + ": §f" + CommandUtil.formatNumber(value.get()));
            } else {
                sender.sendMessage(messages.format("admin.invalid-stat", Map.of("key", statKey)));
            }
            return;
        }

        for (BaseStatsType type : BaseStatsType.values()) {
            sender.sendMessage("§e" + type.key() + ": §f" + CommandUtil.formatNumber(profile.getBase(type)));
        }
        for (StatsType type : StatsType.values()) {
            sender.sendMessage("§e" + type.getKey() + ": §f" + CommandUtil.formatNumber(profile.getExtra(type)));
        }
    }

    private boolean handleOfflineSet(CommandSender sender, OfflinePlayer target, String[] args, boolean add) {
        if (args.length < 5) {
            sender.sendMessage(messages.format("admin.set-usage", Map.of("action", add ? "add" : "set")));
            return true;
        }

        String key = args[3].toLowerCase(Locale.ROOT);
        Double parsed = parseNonNegative(sender, args[4]);
        if (parsed == null) {
            return true;
        }

        withOfflineProfile(sender, target, profile -> {
            double newValue = add ? profileValue(profile, key).orElse(Double.NaN) + parsed : parsed;
            if (!Double.isFinite(newValue) || !applyValue(profile, key, newValue)) {
                sender.sendMessage(messages.format("admin.invalid-stat", Map.of("key", key)));
                return;
            }

            stats.saveOfflineProfile(profile, success -> {
                if (!success) {
                    sender.sendMessage(messages.get("admin.save-failed"));
                    return;
                }
                sender.sendMessage(messages.format("admin.set-success", Map.of(
                        "player", String.valueOf(target.getName()),
                        "key", key,
                        "value", CommandUtil.formatNumber(newValue)
                )));
            });
        });
        return true;
    }

    private boolean handleOfflineReset(CommandSender sender, OfflinePlayer target, String[] args) {
        String key = args.length >= 4 ? args[3].toLowerCase(Locale.ROOT) : "all";

        withOfflineProfile(sender, target, profile -> {
            StatsProfile defaults = StatsDefaults.newDefaultProfile(target.getUniqueId());

            boolean success;
            if (key.equals("all")) {
                for (BaseStatsType type : BaseStatsType.values()) {
                    profile.setBase(type, defaults.getBase(type));
                }
                for (StatsType type : StatsType.values()) {
                    profile.setExtra(type, defaults.getExtra(type));
                }
                success = true;
            } else {
                success = resetSingle(profile, defaults, key);
            }

            if (!success) {
                sender.sendMessage(messages.format("admin.invalid-stat", Map.of("key", key)));
                return;
            }

            stats.saveOfflineProfile(profile, saved -> sender.sendMessage(
                    saved ? messages.get("admin.reset-success") : messages.get("admin.save-failed")
            ));
        });
        return true;
    }

    private boolean handleOfflineRecalculate(CommandSender sender) {
        // オフラインプレイヤーは Base Stats のみ保存されており、再計算はログイン後に行われる(ベースライン準拠)。
        sender.sendMessage(messages.get("admin.offline-recalculate"));
        return true;
    }

    /**
     * オフライン対象のプロファイルを読み込み、成功時のみ consumer を呼ぶ(旧 {@code withStats} 相当)。
     * 「読み込み中」通知を先に送り、{@link StatsService#loadOfflineProfile} がメインスレッドで結果を渡す。
     */
    private void withOfflineProfile(CommandSender sender, OfflinePlayer target, Consumer<StatsProfile> consumer) {
        sender.sendMessage(messages.get("admin.loading"));
        stats.loadOfflineProfile(target.getUniqueId(), optional -> {
            if (optional.isEmpty()) {
                sender.sendMessage(messages.get("admin.load-failed"));
                return;
            }
            consumer.accept(optional.get());
        });
    }

    // --- /lrg cache(旧 StatsCacheCommand)---

    private boolean handleCache(CommandSender sender, String[] args) {
        if (!sender.hasPermission(PERMISSION_CACHE)) {
            sender.sendMessage(messages.get("admin.cache-no-permission"));
            return true;
        }

        if (args.length >= 2 && args[1].equalsIgnoreCase("save")) {
            stats.saveDirtyAsync();
            sender.sendMessage(messages.get("admin.cache-save-started"));
            return true;
        }

        StatsService.CacheDiagnostics diagnostics = stats.diagnostics();
        sender.sendMessage(messages.get("admin.cache-header"));
        sender.sendMessage(messages.format("admin.cache-count-cached", Map.of("count", diagnostics.cached())));
        sender.sendMessage(messages.format("admin.cache-count-dirty", Map.of("count", diagnostics.dirty())));
        sender.sendMessage(messages.format("admin.cache-count-loading", Map.of("count", diagnostics.loading())));
        sender.sendMessage(messages.format("admin.cache-count-saving", Map.of("count", diagnostics.saving())));
        sender.sendMessage(messages.format("admin.cache-count-failed", Map.of("count", diagnostics.failed())));
        sender.sendMessage(messages.get("admin.cache-manual-save-hint"));
        return true;
    }

    // --- enum 駆動アクセサ(旧4連 switch の統合)---

    private Optional<Double> profileValue(StatsProfile profile, String key) {
        Optional<BaseStatsType> base = BaseStatsType.fromKey(key);
        if (base.isPresent()) {
            return Optional.of(profile.getBase(base.get()));
        }
        return StatsType.fromKey(key).map(profile::getExtra);
    }

    private Optional<Double> calculatedValue(CalculatedStats calculated, String key) {
        Optional<BaseStatsType> base = BaseStatsType.fromKey(key);
        if (base.isPresent()) {
            return Optional.of(calculated.getBase(base.get()));
        }
        return StatsType.fromKey(key).map(calculated::getExtraStat);
    }

    private double modifierValue(StatModifiers modifier, String key) {
        Optional<BaseStatsType> base = BaseStatsType.fromKey(key);
        if (base.isPresent()) {
            return modifier.getBase(base.get());
        }
        return StatsType.fromKey(key).map(modifier::getExtra).orElse(0.0);
    }

    private boolean applyValue(StatsProfile profile, String key, double value) {
        Optional<BaseStatsType> base = BaseStatsType.fromKey(key);
        if (base.isPresent()) {
            // 旧StatsDebugCommand.setValue と同じく格納値のみ100へクランプする(表示値はクランプしない)
            double stored = base.get() == BaseStatsType.CRITICAL_CHANCE ? Math.min(100.0, value) : value;
            profile.setBase(base.get(), stored);
            return true;
        }
        Optional<StatsType> extra = StatsType.fromKey(key);
        if (extra.isPresent()) {
            profile.setExtra(extra.get(), value);
            return true;
        }
        return false;
    }

    // --- 補助 ---

    private Double parseNonNegative(CommandSender sender, String text) {
        try {
            double value = Double.parseDouble(text);
            if (!Double.isFinite(value) || value < 0.0) {
                sender.sendMessage(messages.get("admin.invalid-non-negative"));
                return null;
            }
            return value;
        } catch (NumberFormatException exception) {
            sender.sendMessage(messages.get("admin.invalid-number"));
            return null;
        }
    }

    private String signed(double value) {
        return (value > 0.0 ? "+" : "") + CommandUtil.formatNumber(value);
    }

    private void sendStatsUsage(CommandSender sender) {
        sender.sendMessage(messages.get("admin.usage.view"));
        sender.sendMessage(messages.get("admin.usage.set"));
        sender.sendMessage(messages.get("admin.usage.add"));
        sender.sendMessage(messages.get("admin.usage.reset"));
        sender.sendMessage(messages.get("admin.usage.recalculate"));
    }

    // --- タブ補完 ---

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            List<String> subs = new ArrayList<>();
            if (sender.hasPermission(PERMISSION_STATS)) {
                subs.add("stats");
            }
            if (sender.hasPermission(PERMISSION_CACHE)) {
                subs.add("cache");
            }
            return CommandUtil.filterStartsWith(subs, args[0]);
        }

        if (args[0].equalsIgnoreCase("cache")) {
            if (!sender.hasPermission(PERMISSION_CACHE) || args.length != 2) {
                return Collections.emptyList();
            }
            return CommandUtil.filterStartsWith(CACHE_ACTIONS, args[1]);
        }

        if (!args[0].equalsIgnoreCase("stats") || !sender.hasPermission(PERMISSION_STATS)) {
            return Collections.emptyList();
        }

        return statsTabComplete(args);
    }

    private List<String> statsTabComplete(String[] args) {
        if (args.length == 2) {
            return CommandUtil.filterStartsWith(ACTIONS, args[1]);
        }
        if (args.length == 3) {
            return CommandUtil.filterStartsWith(onlinePlayerNames(), args[2]);
        }
        if (args.length == 4) {
            if (args[1].equalsIgnoreCase("recalculate")) {
                return Collections.emptyList();
            }
            List<String> keys = new ArrayList<>(BASE_KEYS);
            for (StatsType type : StatsType.values()) {
                keys.add(type.getKey());
            }
            if (args[1].equalsIgnoreCase("reset")) {
                keys.add("all");
            }
            return CommandUtil.filterStartsWith(keys, args[3]);
        }
        if (args.length == 5 && (args[1].equalsIgnoreCase("set") || args[1].equalsIgnoreCase("add"))) {
            return CommandUtil.filterStartsWith(SET_VALUE_SUGGESTIONS, args[4]);
        }
        return Collections.emptyList();
    }

    private List<String> onlinePlayerNames() {
        return Bukkit.getOnlinePlayers().stream().map(Player::getName).toList();
    }
}
