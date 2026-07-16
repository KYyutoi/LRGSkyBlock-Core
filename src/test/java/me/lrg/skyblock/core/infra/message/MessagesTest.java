package me.lrg.skyblock.core.infra.message;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class MessagesTest {

    private Messages messages() {
        YamlConfiguration c = new YamlConfiguration();
        c.set("combat.critical", "§6✧ クリティカル!");
        c.set("actionbar.format", "§c❤ {current_health}/{max_health}");
        return Messages.load(c);
    }

    @Test
    void キーから文字列を取得できる() {
        assertEquals("§6✧ クリティカル!", messages().get("combat.critical"));
    }

    @Test
    void プレースホルダが置換される() {
        String s = messages().format("actionbar.format",
                Map.of("current_health", 95, "max_health", 100));
        assertEquals("§c❤ 95/100", s);
    }

    @Test
    void 未定義キーはビックリマーク囲みで返る() {
        assertEquals("!missing.key!", messages().get("missing.key"));
    }

    @Test
    void 未置換プレースホルダはそのまま残る() {
        String s = messages().format("actionbar.format", Map.of("current_health", 1));
        assertEquals("§c❤ 1/{max_health}", s);
    }

    @Test
    void コンポーネント変換でレガシーコードが解釈される() {
        var component = messages().component("combat.critical", Map.of());
        assertNotNull(component);
    }
}
