package me.lrg.skyblock.core.actionbar.adapter;

import me.lrg.skyblock.core.actionbar.application.ActionBarPreferences;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.Objects;

/**
 * {@link ActionBarPreferences} の PersistentDataContainer(PDC)実装。
 *
 * <p>旧 {@code manager.ActionBarSettingsManager}(f1aa796)を逐語移植する。設定は
 * Player の PersistentDataContainer に保存されるため、{@link NamespacedKey} の文字列
 * ({@code "stats_action_bar_enabled"})は旧値のまま維持する(既存プレイヤーが
 * アップグレード後も保存済みの表示設定を引き継げるようにするため)。</p>
 */
public final class PdcActionBarPreferences implements ActionBarPreferences {

    private static final byte ENABLED = 1;
    private static final byte DISABLED = 0;

    private final NamespacedKey enabledKey;

    /**
     * @param plugin PDCキーの名前空間解決に使うプラグインインスタンス
     */
    public PdcActionBarPreferences(Plugin plugin) {
        Objects.requireNonNull(plugin, "plugin");
        this.enabledKey = new NamespacedKey(plugin, "stats_action_bar_enabled");
    }

    /**
     * ActionBar表示が有効かを返す(旧 {@code isEnabled} 相当)。
     *
     * <p>未設定(値が保存されていない)場合は旧実装と同じく有効扱いとする。</p>
     *
     * @param player 対象プレイヤー
     * @return 有効なら true
     */
    @Override
    public boolean isEnabled(Player player) {
        Objects.requireNonNull(player, "player");

        PersistentDataContainer container = player.getPersistentDataContainer();
        Byte value = container.get(enabledKey, PersistentDataType.BYTE);

        return value == null || value == ENABLED;
    }

    /**
     * ActionBar表示の有効/無効を設定する(旧 {@code setEnabled} 相当)。
     *
     * @param player  対象プレイヤー
     * @param enabled 設定したい状態
     */
    @Override
    public void setEnabled(Player player, boolean enabled) {
        Objects.requireNonNull(player, "player");
        player.getPersistentDataContainer().set(
                enabledKey,
                PersistentDataType.BYTE,
                enabled ? ENABLED : DISABLED
        );
    }
}
