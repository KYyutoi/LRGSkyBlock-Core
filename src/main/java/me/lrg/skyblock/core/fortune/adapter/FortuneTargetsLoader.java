package me.lrg.skyblock.core.fortune.adapter;

import me.lrg.skyblock.core.fortune.domain.FortuneCategory;
import me.lrg.skyblock.core.fortune.domain.FortuneRule;
import me.lrg.skyblock.core.fortune.domain.FortuneRuleSet;
import me.lrg.skyblock.core.stats.domain.StatsType;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.logging.Logger;

/**
 * {@code fortune-targets.yml} を {@link FortuneRuleSet} へ読み込むアダプタ。
 *
 * <p>旧 {@code me.lrg.skyblock.core.config.FortuneTargetSettings.load}(f1aa796)の
 * ルール読み込み・検証・スキップ方針を、新しい YAML 書式(唯一の真実源)へ合わせて移植する。
 * 不正な Material / category / stat は警告してそのルールをスキップし(旧方針維持)、
 * 不正なドロップ Material は警告してそのドロップだけを除外する。</p>
 *
 * <p>{@code base-drop-amount} は旧 {@code FortuneTargetRule} コンストラクタと同じく
 * {@code Math.max(1, ...)} の下限を適用する({@link FortuneRule} は素のデータキャリアのため
 * 下限適用はこのローダーの責務)。</p>
 */
public final class FortuneTargetsLoader {

    private final Logger logger;

    /**
     * @param logger 警告・情報ログの出力先
     */
    public FortuneTargetsLoader(Logger logger) {
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /**
     * 設定を {@link FortuneRuleSet} へ読み込む。
     *
     * <p>{@code targets} セクション配下の各ブロックキーを走査し、有効なものだけをルール化する。
     * {@code maximum-fortune}(0 以下は無制限)は {@link FortuneRuleSet} 側でクランプ上限として扱う。</p>
     *
     * @param config 読み込む設定
     * @return 構築した {@link FortuneRuleSet}
     */
    public FortuneRuleSet load(FileConfiguration config) {
        Objects.requireNonNull(config, "config");

        Map<Material, FortuneRule> rules = new EnumMap<>(Material.class);
        ConfigurationSection targetsSection = config.getConfigurationSection("targets");

        if (targetsSection != null) {
            for (String blockName : targetsSection.getKeys(false)) {
                loadRule(targetsSection, blockName, rules);
            }
        }

        double maximumFortune = config.getDouble("maximum-fortune", 0.0);

        logger.info("Fortune対象設定を " + rules.size() + " 件読み込みました。");
        return new FortuneRuleSet(rules, maximumFortune);
    }

    /**
     * 単一ブロックのルールを読み込み、有効なら {@code rules} へ追加する。
     *
     * <p>旧 {@code FortuneTargetSettings.loadRule} のスキップ方針を踏襲する:
     * 未知/非ブロックの Material、未知の category、未知の stat はいずれも警告して当該ルールを丸ごとスキップする。</p>
     */
    private void loadRule(ConfigurationSection targetsSection, String blockName, Map<Material, FortuneRule> rules) {
        Material blockMaterial = Material.matchMaterial(blockName);

        if (blockMaterial == null || !blockMaterial.isBlock()) {
            logger.warning("fortune-targets.yml の無効なブロックを無視しました: " + blockName);
            return;
        }

        ConfigurationSection section = targetsSection.getConfigurationSection(blockName);
        if (section == null) {
            logger.warning("fortune-targets.yml のルール定義が不正なため無視しました: " + blockName);
            return;
        }

        Optional<FortuneCategory> category = FortuneCategory.fromString(section.getString("category"));
        if (category.isEmpty()) {
            logger.warning("Fortuneカテゴリが不正なため無視しました: " + blockName);
            return;
        }

        Optional<StatsType> materialStat = Optional.empty();
        String statName = section.getString("stat");
        if (statName != null && !statName.isBlank()) {
            Optional<StatsType> parsed = StatsType.fromKey(statName.trim());
            if (parsed.isEmpty()) {
                logger.warning("Fortune stat が不正なため無視しました: " + blockName + " (" + statName + ")");
                return;
            }
            materialStat = parsed;
        }

        Set<Material> drops = new LinkedHashSet<>();
        for (String dropName : section.getStringList("drops")) {
            Material dropMaterial = Material.matchMaterial(dropName);
            if (dropMaterial == null || dropMaterial == Material.AIR) {
                logger.warning("無効なFortuneドロップMaterialを無視しました: " + dropName);
                continue;
            }
            drops.add(dropMaterial);
        }

        int baseDropAmount = Math.max(1, section.getInt("base-drop-amount", 1));
        boolean vertical = section.getBoolean("vertical", false);
        boolean applyEnchantFortune = section.getBoolean("apply-enchant-fortune", false);
        boolean fortuneEnabled = section.getBoolean("fortune-enabled", true);

        FortuneRule rule = new FortuneRule(
                blockMaterial,
                category.get(),
                materialStat,
                baseDropAmount,
                drops,
                vertical,
                applyEnchantFortune,
                fortuneEnabled
        );

        rules.put(blockMaterial, rule);
    }
}
