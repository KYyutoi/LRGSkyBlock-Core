package me.lrg.skyblock.core.actionbar.application;

import org.bukkit.entity.Player;

/**
 * プレイヤーごとのActionBar表示設定への読み書きを司るポート。
 *
 * <p>旧 {@code manager.ActionBarSettingsManager}(f1aa796)が Player の
 * PersistentDataContainer へ直接読み書きしていた責務を抽象化したもの。実装は
 * {@link me.lrg.skyblock.core.actionbar.adapter.PdcActionBarPreferences} を参照。</p>
 */
public interface ActionBarPreferences {

    /**
     * ActionBar表示が有効かを返す。
     *
     * @param player 対象プレイヤー
     * @return 有効なら true(未設定時は旧実装同様デフォルトで true)
     */
    boolean isEnabled(Player player);

    /**
     * ActionBar表示の有効/無効を設定する。
     *
     * @param player  対象プレイヤー
     * @param enabled 設定したい状態
     */
    void setEnabled(Player player, boolean enabled);
}
