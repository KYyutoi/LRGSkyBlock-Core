package me.lrg.skyblock.core.economy.adapter;

import me.lrg.skyblock.core.economy.application.CoinService;
import me.lrg.skyblock.core.infra.command.CommandUtil;
import me.lrg.skyblock.core.infra.message.Messages;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.function.BiPredicate;

/**
 * Coins確認・操作用コマンド(旧 {@code CoinCommand}, f1aa796 306行 相当)。
 *
 * <p>使用例:</p>
 * <pre>
 * /coins
 * /coins help
 * /coins add &lt;player&gt; &lt;amount&gt;
 * /coins remove &lt;player&gt; &lt;amount&gt;
 * /coins set &lt;player&gt; &lt;amount&gt;
 * </pre>
 *
 * <p>権限ノード・サブコマンド体系・ユーザー向け文字列は旧実装のまま(messages.yml 経由)。
 * 現段階ではオンラインプレイヤーのみ操作対象(旧実装の制約を維持)。</p>
 *
 * <p><b>共通ハンドラへの統合:</b> 旧実装で {@code addCoins}/{@code removeCoins}/{@code setCoins}
 * の3メソッドに重複していた「権限確認 → 入力解析 → 操作実行 → 成否メッセージ →
 * 対象者Coins表示」という制御フローを {@link #handleAdminOperation} へ集約する。
 * 操作本体は {@link CoinService} の対応メソッド({@code UUID, long -> boolean})への
 * メソッド参照として渡し、成否メッセージのキーは {@code verb} から
 * {@code coins.<verb>-failed} / {@code coins.<verb>-success} を機械的に導出する。</p>
 */
public final class CoinCommand implements CommandExecutor, TabCompleter {

    private static final String PERMISSION_USE = "lrgskyblock.command.coins";
    private static final String PERMISSION_ADMIN = "lrgskyblock.command.coins.admin";

    private static final List<String> AMOUNT_SUGGESTIONS = List.of(
            "1", "10", "100", "1000", "10000", "100000"
    );

    private final CoinService coins;
    private final Messages messages;

    /**
     * @param coins    Coins操作サービス
     * @param messages ユーザー向け文字列カタログ
     */
    public CoinCommand(CoinService coins, Messages messages) {
        this.coins = Objects.requireNonNull(coins, "coins");
        this.messages = Objects.requireNonNull(messages, "messages");
    }

    @Override
    public boolean onCommand(
            CommandSender sender,
            Command command,
            String label,
            String[] args
    ) {
        if (!sender.hasPermission(PERMISSION_USE)) {
            sender.sendMessage(messages.get("common.no-permission"));
            return true;
        }

        if (args.length == 0) {
            showOwnCoins(sender);
            return true;
        }

        switch (args[0].toLowerCase()) {
            case "help" -> sendUsage(sender);
            case "add" -> handleAdminOperation(sender, args, "add", coins::addCoins);
            case "remove" -> handleAdminOperation(sender, args, "remove", coins::removeCoins);
            case "set" -> handleAdminOperation(sender, args, "set", coins::setCoins);
            default -> sendUsage(sender);
        }

        return true;
    }

    /**
     * 自分自身のCoinsを表示する(旧 {@code showOwnCoins} 相当)。
     */
    private void showOwnCoins(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(messages.get("coins.console-usage"));
            return;
        }

        OptionalLong coinsOptional = coins.getCoins(player.getUniqueId());

        if (coinsOptional.isEmpty()) {
            player.sendMessage(messages.get("coins.data-not-loaded"));
            return;
        }

        player.sendMessage(messages.format("coins.current", Map.of("coins", coinsOptional.getAsLong())));
    }

    /**
     * add/remove/set 共通の管理操作ハンドラ(旧 {@code addCoins}/{@code removeCoins}/{@code setCoins}
     * の3連重複を統合)。
     *
     * @param sender    コマンド送信者
     * @param args      コマンド引数
     * @param verb      サブコマンド名。{@code coins.<verb>-failed}/{@code coins.<verb>-success}
     *                  メッセージキーの導出に使う
     * @param operation 対象UUIDと金額を受け取り、成否を返す操作本体
     *                  ({@link CoinService#addCoins}/{@link CoinService#removeCoins}/
     *                  {@link CoinService#setCoins} への直接のメソッド参照を想定)
     */
    private void handleAdminOperation(
            CommandSender sender,
            String[] args,
            String verb,
            BiPredicate<UUID, Long> operation
    ) {
        if (!hasAdminPermission(sender)) {
            return;
        }

        CommandInput input = parseAdminInput(sender, args);

        if (input == null) {
            return;
        }

        boolean success = operation.test(input.target().getUniqueId(), input.amount());

        if (!success) {
            sender.sendMessage(messages.get("coins." + verb + "-failed"));
            return;
        }

        sender.sendMessage(messages.format(
                "coins." + verb + "-success",
                Map.of("player", input.target().getName(), "amount", input.amount())
        ));
        sendTargetCoins(sender, input.target());
    }

    private boolean hasAdminPermission(CommandSender sender) {
        if (sender.hasPermission(PERMISSION_ADMIN)) {
            return true;
        }

        sender.sendMessage(messages.get("coins.no-permission"));
        return false;
    }

    private CommandInput parseAdminInput(CommandSender sender, String[] args) {
        if (args.length < 3) {
            sender.sendMessage(messages.get("coins.missing-args"));
            sendUsage(sender);
            return null;
        }

        Optional<Player> targetOptional = CommandUtil.resolveOnlinePlayer(args[1]);

        if (targetOptional.isEmpty()) {
            sender.sendMessage(messages.get("common.player-not-online"));
            return null;
        }

        Long amount = parseAmount(sender, args[2]);

        if (amount == null) {
            return null;
        }

        return new CommandInput(targetOptional.get(), amount);
    }

    private Long parseAmount(CommandSender sender, String text) {
        try {
            long amount = Long.parseLong(text);

            if (amount < 0L) {
                sender.sendMessage(messages.get("coins.negative-amount"));
                return null;
            }

            return amount;
        } catch (NumberFormatException exception) {
            sender.sendMessage(messages.get("coins.invalid-amount"));
            return null;
        }
    }

    private void sendTargetCoins(CommandSender sender, Player target) {
        UUID uuid = target.getUniqueId();

        OptionalLong coinsOptional = coins.getCoins(uuid);

        if (coinsOptional.isEmpty()) {
            sender.sendMessage(messages.get("coins.target-not-loaded"));
            return;
        }

        sender.sendMessage(messages.format(
                "coins.target-current",
                Map.of("player", target.getName(), "coins", coinsOptional.getAsLong())
        ));
    }

    private void sendUsage(CommandSender sender) {
        sender.sendMessage(messages.get("coins.usage.header"));
        sender.sendMessage(messages.get("coins.usage.line1"));
        sender.sendMessage(messages.get("coins.usage.line2"));
        sender.sendMessage(messages.get("coins.usage.line3"));
        sender.sendMessage(messages.get("coins.usage.line4"));
        sender.sendMessage(messages.get("coins.usage.line5"));
    }

    private record CommandInput(Player target, long amount) {
    }

    @Override
    public List<String> onTabComplete(
            CommandSender sender,
            Command command,
            String alias,
            String[] args
    ) {
        if (!sender.hasPermission(PERMISSION_USE)) {
            return Collections.emptyList();
        }

        if (args.length == 1) {
            List<String> completions = new ArrayList<>();

            completions.add("help");

            if (sender.hasPermission(PERMISSION_ADMIN)) {
                completions.add("add");
                completions.add("remove");
                completions.add("set");
            }

            return CommandUtil.filterStartsWith(completions, args[0]);
        }

        if (args.length == 2) {
            if (!sender.hasPermission(PERMISSION_ADMIN)) {
                return Collections.emptyList();
            }

            if (!isAdminSubCommand(args[0])) {
                return Collections.emptyList();
            }

            List<String> playerNames = Bukkit.getOnlinePlayers()
                    .stream()
                    .map(Player::getName)
                    .toList();

            return CommandUtil.filterStartsWith(playerNames, args[1]);
        }

        if (args.length == 3) {
            if (!sender.hasPermission(PERMISSION_ADMIN)) {
                return Collections.emptyList();
            }

            if (!isAdminSubCommand(args[0])) {
                return Collections.emptyList();
            }

            return CommandUtil.filterStartsWith(AMOUNT_SUGGESTIONS, args[2]);
        }

        return Collections.emptyList();
    }

    private boolean isAdminSubCommand(String text) {
        String lowerText = text.toLowerCase();

        return lowerText.equals("add")
                || lowerText.equals("remove")
                || lowerText.equals("set");
    }
}
