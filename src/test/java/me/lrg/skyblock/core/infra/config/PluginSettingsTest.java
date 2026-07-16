package me.lrg.skyblock.core.infra.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PluginSettingsTest {

    private YamlConfiguration valid() {
        YamlConfiguration c = new YamlConfiguration();
        c.set("database.host", "db.example.com");
        c.set("database.port", 3307);
        c.set("database.name", "sky");
        c.set("database.username", "user");
        c.set("database.password", "secret");
        c.set("player.default-coins", 100L);
        c.set("action-bar.update-interval-ticks", 40L);
        return c;
    }

    @Test
    void 正常な設定を読み込める() {
        PluginSettings s = PluginSettings.load(valid());
        assertEquals("db.example.com", s.database().host());
        assertEquals(3307, s.database().port());
        assertEquals("sky", s.database().database());
        assertEquals("user", s.database().username());
        assertEquals("secret", s.database().password());
        assertEquals(100L, s.defaultCoins());
        assertEquals(40L, s.actionBarIntervalTicks());
    }

    @Test
    void パスワードが空なら検証エラー() {
        YamlConfiguration c = valid();
        c.set("database.password", "");
        SettingsValidationException e =
                assertThrows(SettingsValidationException.class, () -> PluginSettings.load(c));
        assertTrue(e.problems().stream().anyMatch(p -> p.contains("database.password")));
    }

    @Test
    void ポートが範囲外なら検証エラー() {
        YamlConfiguration c = valid();
        c.set("database.port", 70000);
        assertThrows(SettingsValidationException.class, () -> PluginSettings.load(c));
    }

    @Test
    void 負のデフォルトコインは検証エラー() {
        YamlConfiguration c = valid();
        c.set("player.default-coins", -1L);
        assertThrows(SettingsValidationException.class, () -> PluginSettings.load(c));
    }

    @Test
    void アクションバー間隔は5未満なら5にクランプ() {
        YamlConfiguration c = valid();
        c.set("action-bar.update-interval-ticks", 1L);
        assertEquals(5L, PluginSettings.load(c).actionBarIntervalTicks());
    }

    @Test
    void 複数の問題は全て列挙される() {
        YamlConfiguration c = valid();
        c.set("database.host", "");
        c.set("database.password", "");
        SettingsValidationException e =
                assertThrows(SettingsValidationException.class, () -> PluginSettings.load(c));
        assertEquals(2, e.problems().size());
    }
}
