package me.lrg.skyblock.core;

import me.lrg.skyblock.core.bootstrap.PluginBootstrap;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.logging.Level;

/**
 * プラグインのエントリポイント。
 *
 * <p>実際の起動・停止の配線は {@link PluginBootstrap} へ全面委譲する。本体は Bukkit の
 * ライフサイクル({@link #onEnable()}/{@link #onDisable()})を bootstrap の
 * {@link PluginBootstrap#enable()}/{@link PluginBootstrap#disable()} へ橋渡しし、
 * 起動失敗時にプラグインを無効化するだけの薄い層とする(旧 {@code onEnable} 59-62行の方針を維持)。</p>
 */
public final class LRGSkyBlockCore extends JavaPlugin {

    private PluginBootstrap bootstrap;

    @Override
    public void onEnable() {
        this.bootstrap = new PluginBootstrap(this);

        try {
            bootstrap.enable();
        } catch (Exception exception) {
            getLogger().log(Level.SEVERE, "LRG SkyBlock Core の起動に失敗しました。", exception);
            getServer().getPluginManager().disablePlugin(this);
        }
    }

    @Override
    public void onDisable() {
        if (bootstrap != null) {
            bootstrap.disable();
        }
    }
}
