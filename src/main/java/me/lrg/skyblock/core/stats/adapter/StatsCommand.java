package me.lrg.skyblock.core.stats.adapter;

import me.lrg.skyblock.core.fortune.application.FortuneService;
import me.lrg.skyblock.core.fortune.domain.VanillaFortuneTable;
import me.lrg.skyblock.core.infra.command.CommandUtil;
import me.lrg.skyblock.core.infra.message.Messages;
import me.lrg.skyblock.core.resource.adapter.VitalsListener;
import me.lrg.skyblock.core.stats.application.StatsService;
import me.lrg.skyblock.core.stats.domain.BaseStatsType;
import me.lrg.skyblock.core.stats.domain.CalculatedStats;
import me.lrg.skyblock.core.stats.domain.StatsCategory;
import me.lrg.skyblock.core.stats.domain.StatsProfile;
import me.lrg.skyblock.core.stats.domain.StatsType;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * ステータス確認・変更用コマンド {@code /stats}(旧 {@code me.lrg.skyblock.core.command.StatsCommand},
 * f1aa796 573行 相当)。
 *
 * <p>使用例:</p>
 * <pre>
 * /stats                        自分の基本ステータス
 * /stats all                    自分の全ステータス
 * /stats &lt;カテゴリ&gt;               自分のカテゴリ別ステータス
 * /stats &lt;player&gt;               指定プレイヤーの基本ステータス
 * /stats &lt;player&gt; &lt;カテゴリ&gt;      指定プレイヤーのカテゴリ別ステータス
 * /stats set &lt;player&gt; &lt;stat&gt; &lt;value&gt;   ステータスを変更(admin)
 * </pre>
 *
 * <p>権限ノード・サブコマンド体系・ユーザー向け文字列は旧実装のまま(全文言 messages.yml 経由)。
 * 現段階ではオンラインかつロード済みのプレイヤーのみ操作対象(旧実装の制約を維持)。</p>
 *
 * <p>旧実装からの必須修正:</p>
 * <ul>
 *     <li>採掘フォーチュンの表示行は {@link FortuneService#displayMiningFortune} を使う
 *         (バグ6修正: 表示値と実効値の一致)。内訳(基本値行・エンチャボーナス行)は旧表示を逐語再現する。</li>
 *     <li>「未ロード」ガードの3連コピペを {@link #requireCalculated} の単一ヘルパーへ集約。</li>
 *     <li>基本ステータス表示名の3重複マップを、{@code stats.base-name.*}(messages)を単一ソースとする
 *         {@link #baseDisplayName} へ集約(エクストラは {@link StatsType#getDisplayName()} が単一ソース)。</li>
 *     <li>{@code set} 後の反映は {@code refresh.refresh(player)}(旧 {@code applyStatsToPlayer} 相当)。</li>
 * </ul>
 */
public final class StatsCommand implements CommandExecutor, TabCompleter {

    private static final String PERMISSION_USE = "lrgskyblock.command.stats";
    private static final String PERMISSION_ADMIN = "lrgskyblock.command.stats.admin";

    /** {@code /stats <mode>} で受け付ける表示モード。 */
    private static final List<String> DISPLAY_MODES = List.of(
            "all", "combat", "mining", "farming", "foraging", "fishing", "wisdom", "luck"
    );

    /** 基本ステータスのキー(タブ補完・{@code set} 対象。{@link BaseStatsType} 宣言順が単一ソース)。 */
    private static final List<String> BASE_STAT_KEYS =
            Arrays.stream(BaseStatsType.values()).map(BaseStatsType::key).toList();

    /** 戦闘カテゴリで先頭表示する基本戦闘ステータス(旧表示順を維持)。 */
    private static final List<BaseStatsType> COMBAT_BASE_STATS = List.of(
            BaseStatsType.HEALTH,
            BaseStatsType.MANA,
            BaseStatsType.STRENGTH,
            BaseStatsType.DEFENSE,
            BaseStatsType.CRITICAL_CHANCE
    );

    /** 運カテゴリで先頭表示する基本運ステータス(旧表示順を維持)。 */
    private static final List<BaseStatsType> LUCK_BASE_STATS = List.of(BaseStatsType.MAGIC_FIND);

    /** {@code /stats set} の value 補完候補(旧値のまま)。 */
    private static final List<String> SET_VALUE_SUGGESTIONS = List.of(
            "0", "10", "30", "50", "100", "200", "500", "1000"
    );

    private final StatsService stats;
    private final FortuneService fortune;
    private final Messages messages;
    private final VitalsListener.StatsRefreshHook refresh;

    /**
     * @param stats    ステータス参照・変更サービス
     * @param fortune  採掘フォーチュン表示値の算出サービス
     * @param messages ユーザー向け文字列カタログ
     * @param refresh  ステータス再適用フック({@code set} 後の反映に使う)
     */
    public StatsCommand(
            StatsService stats,
            FortuneService fortune,
            Messages messages,
            VitalsListener.StatsRefreshHook refresh
    ) {
        this.stats = Objects.requireNonNull(stats, "stats");
        this.fortune = Objects.requireNonNull(fortune, "fortune");
        this.messages = Objects.requireNonNull(messages, "messages");
        this.refresh = Objects.requireNonNull(refresh, "refresh");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission(PERMISSION_USE)) {
            sender.sendMessage(messages.get("common.no-permission"));
            return true;
        }

        if (args.length == 0) {
            showOwnBaseStats(sender);
            return true;
        }

        if (args[0].equalsIgnoreCase("help")) {
            sendUsage(sender);
            return true;
        }

        if (args[0].equalsIgnoreCase("set")) {
            setStats(sender, args);
            return true;
        }

        if (isDisplayMode(args[0])) {
            showOwnStatsByMode(sender, args[0]);
            return true;
        }

        if (args.length >= 2 && isDisplayMode(args[1])) {
            showTargetStatsByMode(sender, args[0], args[1]);
            return true;
        }

        showTargetBaseStats(sender, args[0]);
        return true;
    }

    // --- 表示ルーティング ---

    private void showOwnBaseStats(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(messages.get("stats.console-usage-base"));
            return;
        }
        showBaseStats(sender, player);
    }

    private void showOwnStatsByMode(CommandSender sender, String mode) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(messages.get("stats.console-usage-mode"));
            return;
        }
        showStatsByMode(sender, player, mode);
    }

    private void showTargetBaseStats(CommandSender sender, String targetName) {
        Optional<Player> target = CommandUtil.resolveOnlinePlayer(targetName);
        if (target.isEmpty()) {
            sender.sendMessage(messages.get("common.player-not-online"));
            return;
        }
        showBaseStats(sender, target.get());
    }

    private void showTargetStatsByMode(CommandSender sender, String targetName, String mode) {
        Optional<Player> target = CommandUtil.resolveOnlinePlayer(targetName);
        if (target.isEmpty()) {
            sender.sendMessage(messages.get("common.player-not-online"));
            return;
        }
        showStatsByMode(sender, target.get(), mode);
    }

    private void showStatsByMode(CommandSender sender, Player target, String mode) {
        if (mode.equalsIgnoreCase("all")) {
            showAllStats(sender, target);
            return;
        }

        Optional<StatsCategory> category = StatsCategory.fromKey(mode);
        if (category.isEmpty()) {
            sender.sendMessage(messages.get("stats.invalid-category"));
            sendUsage(sender);
            return;
        }

        showCategoryStats(sender, target, category.get());
    }

    // --- 表示本体 ---

    private void showBaseStats(CommandSender sender, Player target) {
        Optional<CalculatedStats> calculated = requireCalculated(sender, target);
        if (calculated.isEmpty()) {
            return;
        }

        CalculatedStats statsData = calculated.get();
        sender.sendMessage(messages.format("stats.base-header", Map.of("player", target.getName())));
        sendBaseStats(sender, statsData);
        sender.sendMessage(messages.get("stats.base-footer-categories"));
        sender.sendMessage(messages.get("stats.base-footer-all"));
    }

    private void showAllStats(CommandSender sender, Player target) {
        Optional<CalculatedStats> calculated = requireCalculated(sender, target);
        if (calculated.isEmpty()) {
            return;
        }

        CalculatedStats statsData = calculated.get();
        sender.sendMessage(messages.format("stats.all-header", Map.of("player", target.getName())));
        sender.sendMessage(messages.get("stats.section-base-stats"));
        sendBaseStats(sender, statsData);

        for (StatsCategory category : StatsCategory.values()) {
            sender.sendMessage(messages.format("stats.section-category", Map.of("category", category.getDisplayName())));
            sendCategoryLines(sender, target, statsData, category);
        }

        sender.sendMessage(messages.get("stats.not-implemented-note"));
    }

    private void showCategoryStats(CommandSender sender, Player target, StatsCategory category) {
        Optional<CalculatedStats> calculated = requireCalculated(sender, target);
        if (calculated.isEmpty()) {
            return;
        }

        CalculatedStats statsData = calculated.get();
        sender.sendMessage(messages.format(
                "stats.category-header",
                Map.of("player", target.getName(), "category", category.getDisplayName())
        ));

        if (category == StatsCategory.COMBAT) {
            sender.sendMessage(messages.get("stats.section-combat-base"));
            for (BaseStatsType type : COMBAT_BASE_STATS) {
                sendBaseStatLine(sender, type, statsData.getBase(type));
            }
        }

        if (category == StatsCategory.LUCK) {
            sender.sendMessage(messages.get("stats.section-luck-base"));
            for (BaseStatsType type : LUCK_BASE_STATS) {
                sendBaseStatLine(sender, type, statsData.getBase(type));
            }
        }

        sendCategoryLines(sender, target, statsData, category);
        sender.sendMessage(messages.get("stats.not-implemented-note"));
    }

    /**
     * 最終ステータスを取得する。未ロードなら {@code stats.not-loaded} を送って空を返す
     * (旧実装で3か所へコピペされていた未ロードガードの単一ソース)。
     */
    private Optional<CalculatedStats> requireCalculated(CommandSender sender, Player target) {
        Optional<CalculatedStats> calculated = stats.calculated(target.getUniqueId());
        if (calculated.isEmpty()) {
            sender.sendMessage(messages.get("stats.not-loaded"));
        }
        return calculated;
    }

    private void sendBaseStats(CommandSender sender, CalculatedStats statsData) {
        for (BaseStatsType type : BaseStatsType.values()) {
            sendBaseStatLine(sender, type, statsData.getBase(type));
        }
    }

    private void sendCategoryLines(
            CommandSender sender,
            Player target,
            CalculatedStats statsData,
            StatsCategory category
    ) {
        boolean hasAny = false;

        for (StatsType statsType : StatsType.values()) {
            if (statsType.getCategory() != category) {
                continue;
            }

            hasAny = true;

            if (statsType == StatsType.MINING_FORTUNE) {
                sendMiningFortuneLine(sender, target, statsData);
                continue;
            }

            sender.sendMessage(formatExtraStatLine(statsType, statsData.getExtraStat(statsType)));
        }

        if (!hasAny) {
            sender.sendMessage(messages.get("stats.category-empty"));
        }
    }

    /**
     * 採掘フォーチュン行を表示する。表示値は {@link FortuneService#displayMiningFortune}
     * (エンチャ換算込み・クランプ済み)を使い、実効値との乖離を無くす(バグ6修正)。
     * 内訳(基本値行・装備中の幸運行)は旧表示を逐語再現し、値の算出方法も旧コードに一致させる:
     * 基本値=採掘フォーチュンstat、エンチャボーナス={@link VanillaFortuneTable} 換算値、
     * 表示はエンチャボーナス &gt; 0(=有効な幸運レベル &gt; 0)のときのみ。
     */
    private void sendMiningFortuneLine(CommandSender sender, Player target, CalculatedStats statsData) {
        double baseValue = statsData.getExtraStat(StatsType.MINING_FORTUNE);
        ItemStack tool = target.getInventory().getItemInMainHand();

        double displayValue = fortune.displayMiningFortune(target, tool);
        sender.sendMessage(formatExtraStatLine(StatsType.MINING_FORTUNE, displayValue));

        int enchantLevel = vanillaFortuneLevel(tool);
        double enchantBonus = VanillaFortuneTable.miningFortuneFor(enchantLevel);
        if (enchantBonus <= 0.0) {
            return;
        }

        sender.sendMessage(messages.format(
                "stats.mining-fortune-base-value",
                Map.of("value", CommandUtil.formatNumber(baseValue))
        ));
        sender.sendMessage(messages.format(
                "stats.mining-fortune-enchant-bonus",
                Map.of("enchant_level", toRomanNumeral(enchantLevel), "value", CommandUtil.formatNumber(enchantBonus))
        ));
    }

    /**
     * 基本ステータス1行を表示する。表示名は {@code stats.base-name.*}(単一ソース)、
     * 実装状況は {@code stats.implemented}/{@code stats.not-implemented}、
     * クリティカル率のみパーセント書式。
     */
    private void sendBaseStatLine(CommandSender sender, BaseStatsType type, double value) {
        String formatKey = type == BaseStatsType.CRITICAL_CHANCE
                ? "stats.stat-line-percent-format"
                : "stats.stat-line-format";

        sender.sendMessage(messages.format(formatKey, Map.of(
                "name", baseDisplayName(type),
                "value", CommandUtil.formatNumber(value),
                "status", implementationStatus(type != BaseStatsType.MAGIC_FIND)
        )));
    }

    private String formatExtraStatLine(StatsType statsType, double value) {
        return messages.format("stats.stat-line-format", Map.of(
                "name", statsType.getDisplayName(),
                "value", CommandUtil.formatNumber(value),
                "status", implementationStatus(statsType.isImplemented())
        ));
    }

    private String baseDisplayName(BaseStatsType type) {
        return messages.get("stats.base-name." + type.key());
    }

    private String implementationStatus(boolean implemented) {
        return messages.get(implemented ? "stats.implemented" : "stats.not-implemented");
    }

    // --- 変更(admin)---

    private void setStats(CommandSender sender, String[] args) {
        if (!sender.hasPermission(PERMISSION_ADMIN)) {
            sender.sendMessage(messages.get("stats.set-no-permission"));
            return;
        }

        if (args.length < 4) {
            sender.sendMessage(messages.get("stats.set-usage"));
            sendUsage(sender);
            return;
        }

        Optional<Player> targetOptional = CommandUtil.resolveOnlinePlayer(args[1]);
        if (targetOptional.isEmpty()) {
            sender.sendMessage(messages.get("common.player-not-online"));
            return;
        }
        Player target = targetOptional.get();

        String statName = args[2].toLowerCase(Locale.ROOT);
        Double value = parseValue(sender, args[3]);
        if (value == null) {
            return;
        }

        if (!applyStat(target, statName, value)) {
            sender.sendMessage(messages.get("stats.set-invalid-stat"));
            sender.sendMessage(messages.get("stats.set-invalid-stat-hint"));
            return;
        }

        refresh.refresh(target);

        sender.sendMessage(messages.format("stats.set-success", Map.of(
                "player", target.getName(),
                "stat", displayNameForKey(statName),
                "value", CommandUtil.formatNumber(value)
        )));
        showBaseStats(sender, target);
    }

    /**
     * ロード済みプロファイルへ値を設定する。ベース/エクストラは {@link BaseStatsType#fromKey}/
     * {@link StatsType#fromKey} の enum 駆動で解決する。未ロードまたは未知キーなら {@code false}。
     */
    private boolean applyStat(Player target, String statName, double value) {
        Optional<StatsProfile> profileOptional = stats.profile(target.getUniqueId());
        if (profileOptional.isEmpty()) {
            return false;
        }
        StatsProfile profile = profileOptional.get();

        Optional<BaseStatsType> baseType = BaseStatsType.fromKey(statName);
        if (baseType.isPresent()) {
            profile.setBase(baseType.get(), value);
            return true;
        }

        Optional<StatsType> extraType = StatsType.fromKey(statName);
        if (extraType.isPresent()) {
            profile.setExtra(extraType.get(), value);
            return true;
        }

        return false;
    }

    private String displayNameForKey(String statName) {
        Optional<BaseStatsType> baseType = BaseStatsType.fromKey(statName);
        if (baseType.isPresent()) {
            return baseDisplayName(baseType.get());
        }
        return StatsType.fromKey(statName).map(StatsType::getDisplayName).orElse(statName);
    }

    private Double parseValue(CommandSender sender, String text) {
        try {
            double value = Double.parseDouble(text);
            if (value < 0.0) {
                sender.sendMessage(messages.get("stats.set-negative-value"));
                return null;
            }
            return value;
        } catch (NumberFormatException exception) {
            sender.sendMessage(messages.get("stats.set-invalid-number"));
            return null;
        }
    }

    private void sendUsage(CommandSender sender) {
        sender.sendMessage(messages.get("stats.usage.header"));
        sender.sendMessage(messages.get("stats.usage.line1"));
        sender.sendMessage(messages.get("stats.usage.line2"));
        sender.sendMessage(messages.get("stats.usage.line3"));
        sender.sendMessage(messages.get("stats.usage.line4"));
        sender.sendMessage(messages.get("stats.usage.line5"));
        sender.sendMessage(messages.get("stats.usage.line6"));
        sender.sendMessage(messages.get("stats.usage.categories-header"));
        sender.sendMessage(messages.get("stats.usage.categories-list"));
        sender.sendMessage(messages.get("stats.usage.base-stats-header"));
        sender.sendMessage(messages.get("stats.usage.base-stats-list"));
        sender.sendMessage(messages.get("stats.usage.extra-stats-header"));
        sender.sendMessage(messages.format(
                "stats.usage.extra-stats-list",
                Map.of("keys", String.join(", ", extraStatKeys()))
        ));
        sender.sendMessage(messages.get("stats.usage.implemented-note"));
        sender.sendMessage(messages.get("stats.usage.not-implemented-note"));
    }

    // --- タブ補完 ---

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission(PERMISSION_USE)) {
            return Collections.emptyList();
        }

        if (args.length == 1) {
            List<String> completions = new ArrayList<>();
            completions.add("help");
            completions.addAll(DISPLAY_MODES);
            completions.addAll(onlinePlayerNames());
            if (sender.hasPermission(PERMISSION_ADMIN)) {
                completions.add("set");
            }
            return CommandUtil.filterStartsWith(completions, args[0]);
        }

        if (args.length == 2) {
            if (args[0].equalsIgnoreCase("set")) {
                if (!sender.hasPermission(PERMISSION_ADMIN)) {
                    return Collections.emptyList();
                }
                return CommandUtil.filterStartsWith(onlinePlayerNames(), args[1]);
            }

            if (onlinePlayerNames().stream().anyMatch(name -> name.equalsIgnoreCase(args[0]))) {
                return CommandUtil.filterStartsWith(DISPLAY_MODES, args[1]);
            }
            return Collections.emptyList();
        }

        if (args.length == 3) {
            if (!args[0].equalsIgnoreCase("set") || !sender.hasPermission(PERMISSION_ADMIN)) {
                return Collections.emptyList();
            }
            return CommandUtil.filterStartsWith(allStatKeys(), args[2]);
        }

        if (args.length == 4) {
            if (!args[0].equalsIgnoreCase("set") || !sender.hasPermission(PERMISSION_ADMIN)) {
                return Collections.emptyList();
            }
            return CommandUtil.filterStartsWith(SET_VALUE_SUGGESTIONS, args[3]);
        }

        return Collections.emptyList();
    }

    private List<String> allStatKeys() {
        List<String> keys = new ArrayList<>(BASE_STAT_KEYS);
        keys.addAll(extraStatKeys());
        return keys;
    }

    private List<String> extraStatKeys() {
        List<String> keys = new ArrayList<>();
        for (StatsType statsType : StatsType.values()) {
            keys.add(statsType.getKey());
        }
        return keys;
    }

    private List<String> onlinePlayerNames() {
        return Bukkit.getOnlinePlayers().stream().map(Player::getName).toList();
    }

    // --- 採掘フォーチュン内訳のツール判定(旧 FortuneToolUtil / FortuneService 私有ロジックと同値)---

    private int vanillaFortuneLevel(ItemStack tool) {
        if (!isMiningTool(tool) || hasSilkTouch(tool)) {
            return 0;
        }
        return Math.max(0, tool.getEnchantmentLevel(Enchantment.FORTUNE));
    }

    private boolean isMiningTool(ItemStack tool) {
        if (tool == null || tool.getType() == Material.AIR) {
            return false;
        }
        return switch (tool.getType()) {
            case WOODEN_PICKAXE,
                 STONE_PICKAXE,
                 IRON_PICKAXE,
                 GOLDEN_PICKAXE,
                 DIAMOND_PICKAXE,
                 NETHERITE_PICKAXE -> true;
            default -> false;
        };
    }

    private boolean hasSilkTouch(ItemStack tool) {
        return tool != null
                && tool.getType() != Material.AIR
                && tool.getEnchantmentLevel(Enchantment.SILK_TOUCH) > 0;
    }

    private boolean isDisplayMode(String input) {
        return DISPLAY_MODES.stream().anyMatch(mode -> mode.equalsIgnoreCase(input));
    }

    private String toRomanNumeral(int level) {
        return switch (level) {
            case 1 -> "I";
            case 2 -> "II";
            case 3 -> "III";
            case 4 -> "IV";
            case 5 -> "V";
            case 6 -> "VI";
            case 7 -> "VII";
            case 8 -> "VIII";
            case 9 -> "IX";
            case 10 -> "X";
            default -> String.valueOf(level);
        };
    }
}
