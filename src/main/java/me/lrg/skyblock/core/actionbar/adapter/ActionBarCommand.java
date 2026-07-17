package me.lrg.skyblock.core.actionbar.adapter;

import me.lrg.skyblock.core.actionbar.application.ActionBarPreferences;
import me.lrg.skyblock.core.actionbar.application.ActionBarService;
import me.lrg.skyblock.core.infra.command.CommandUtil;
import me.lrg.skyblock.core.infra.message.Messages;
import net.kyori.adventure.text.Component;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Health・ManaのActionBar表示を切り替える {@code /actionbar} コマンド(旧
 * {@code command.ActionBarCommand}, f1aa796 相当)。
 *
 * <p>使用例:</p>
 * <pre>
 * /actionbar
 * /actionbar on
 * /actionbar off
 * /actionbar toggle
 * /actionbar status
 * </pre>
 *
 * <p>サブコマンド体系・ユーザー向け文字列は旧実装のまま(messages.yml 経由)。
 * <b>意図的な追加(仕様§8-6):</b> 旧実装には無かった
 * {@code lrgskyblock.command.actionbar} 権限チェックを、他コマンドと同様の
 * 慣習({@code common.no-permission} での拒否)で追加する。</p>
 */
public final class ActionBarCommand implements CommandExecutor, TabCompleter {

    private static final String PERMISSION_USE = "lrgskyblock.command.actionbar";

    private static final List<String> SUB_COMMANDS = List.of("on", "off", "toggle", "status");

    private final ActionBarPreferences preferences;
    private final ActionBarService service;
    private final Messages messages;

    /**
     * @param preferences プレイヤーごとのActionBar表示設定
     * @param service     ActionBar送信サービス
     * @param messages    ユーザー向け文字列カタログ
     */
    public ActionBarCommand(ActionBarPreferences preferences, ActionBarService service, Messages messages) {
        this.preferences = Objects.requireNonNull(preferences, "preferences");
        this.service = Objects.requireNonNull(service, "service");
        this.messages = Objects.requireNonNull(messages, "messages");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission(PERMISSION_USE)) {
            sender.sendMessage(messages.get("common.no-permission"));
            return true;
        }

        if (!(sender instanceof Player player)) {
            sender.sendMessage(messages.get("actionbar.players-only"));
            return true;
        }

        if (args.length == 0 || args[0].equalsIgnoreCase("status")) {
            sendStatus(player);
            return true;
        }

        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "on" -> {
                preferences.setEnabled(player, true);
                player.sendMessage(messages.get("actionbar.enabled"));
                service.send(player);
            }
            case "off" -> {
                preferences.setEnabled(player, false);
                player.sendActionBar(Component.empty());
                player.sendMessage(messages.get("actionbar.disabled"));
            }
            case "toggle" -> {
                boolean enabled = !preferences.isEnabled(player);
                preferences.setEnabled(player, enabled);
                player.sendMessage(enabled ? messages.get("actionbar.enabled") : messages.get("actionbar.disabled"));
                if (enabled) {
                    service.send(player);
                } else {
                    player.sendActionBar(Component.empty());
                }
            }
            default -> player.sendMessage(messages.get("actionbar.usage"));
        }

        return true;
    }

    /**
     * 現在の表示設定を送る(旧 {@code sendStatus} 相当)。
     */
    private void sendStatus(Player player) {
        boolean enabled = preferences.isEnabled(player);
        String state = enabled ? messages.get("actionbar.state-on") : messages.get("actionbar.state-off");
        player.sendMessage(messages.format("actionbar.status", Map.of("state", state)));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission(PERMISSION_USE) || args.length != 1) {
            return List.of();
        }

        return CommandUtil.filterStartsWith(SUB_COMMANDS, args[0]);
    }
}
