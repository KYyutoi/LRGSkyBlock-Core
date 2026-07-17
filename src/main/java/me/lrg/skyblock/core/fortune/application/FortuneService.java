package me.lrg.skyblock.core.fortune.application;

import me.lrg.skyblock.core.fortune.domain.FortuneCalculator;
import me.lrg.skyblock.core.fortune.domain.FortuneRule;
import me.lrg.skyblock.core.fortune.domain.FortuneRuleSet;
import me.lrg.skyblock.core.fortune.domain.VanillaFortuneTable;
import me.lrg.skyblock.core.stats.application.StatsService;
import me.lrg.skyblock.core.stats.domain.StatsType;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Fortune 計算のアプリケーションサービス。
 *
 * <p>旧 {@code me.lrg.skyblock.core.manager.FortuneManager}(f1aa796)の
 * {@code getMiningFortune}/{@code getFarmingFortune}/{@code getForagingFortune}(43-122行)の
 * ステータス合成を逐語的に統合し、YAML 駆動の {@link FortuneRuleSet} に基づいて
 * ブロック×プレイヤー×ツールの実効フォーチュン値を求める。</p>
 *
 * <p>計画で指定された 2 つの修正を織り込む:</p>
 * <ul>
 *     <li><b>バグ5(シルクタッチ判定)</b>: 幸運エンチャント換算の加算は
 *         「採掘ツールであり かつ シルクタッチが付いていない」ときのみ行う。</li>
 *     <li><b>バグ6(表示と実効の乖離)</b>: {@link #displayMiningFortune} も実効値と同じく
 *         幸運エンチャント換算を含めて算出し、{@code /stats} 表示と実際の採掘挙動を一致させる。</li>
 * </ul>
 */
public final class FortuneService {

    private final StatsService stats;
    private final FortuneRuleSet rules;
    private final FortuneCalculator calculator;

    /**
     * @param stats      ステータス参照サービス
     * @param rules      YAML から構築した Fortune ルール一式
     * @param calculator ドロップ個数計算器
     */
    public FortuneService(StatsService stats, FortuneRuleSet rules, FortuneCalculator calculator) {
        this.stats = Objects.requireNonNull(stats, "stats");
        this.rules = Objects.requireNonNull(rules, "rules");
        this.calculator = Objects.requireNonNull(calculator, "calculator");
    }

    /**
     * ブロック×プレイヤー×ツールの実効フォーチュン値を返す。
     *
     * <p>旧 {@code getMiningFortune}/{@code getFarmingFortune}/{@code getForagingFortune}
     * (f1aa796 FortuneManager 43-122行)のステータス合成を逐語維持する:</p>
     * <ul>
     *     <li><b>採掘系(ORE/BLOCK/GEMSTONE/DWARVEN_METAL)</b>:
     *         {@code MINING_FORTUNE + カテゴリstat}。さらに {@code applyEnchantFortune} かつ
     *         ツール適格(採掘ツール かつ 非シルクタッチ — バグ5修正)なら
     *         {@link VanillaFortuneTable} の換算値を加算する。</li>
     *     <li><b>FARMING</b>: {@code FARMING_FORTUNE + 作物別 materialStat}。</li>
     *     <li><b>FORAGING</b>: {@code FORAGING_FORTUNE} のみ。</li>
     * </ul>
     *
     * <p>ルールなし、または {@code fortuneEnabled=false} は 0 を返す。結果は
     * {@link FortuneRuleSet#clampFortune} でクランプする。</p>
     *
     * @param player    対象プレイヤー
     * @param blockType 破壊対象ブロックの {@link Material}
     * @param tool      使用中のツール
     * @return クランプ済みの実効フォーチュン値
     */
    public double effectiveFortune(Player player, Material blockType, ItemStack tool) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(blockType, "blockType");

        Optional<FortuneRule> ruleOptional = rules.ruleFor(blockType);
        if (ruleOptional.isEmpty() || !ruleOptional.get().fortuneEnabled()) {
            return 0.0;
        }

        FortuneRule rule = ruleOptional.get();
        UUID uuid = player.getUniqueId();
        double fortune;

        if (rule.category().isMiningFamily()) {
            fortune = stats.extraStat(uuid, StatsType.MINING_FORTUNE)
                    + stats.extraStat(uuid, rule.category().categoryStat());
            if (rule.applyEnchantFortune()) {
                fortune += vanillaEnchantFortune(tool);
            }
        } else {
            // FARMING / FORAGING: カテゴリ標準stat(FARMING_FORTUNE / FORAGING_FORTUNE)を基礎とし、
            // 作物別 stat があれば加算する(FORAGING は materialStat を持たない)。
            fortune = stats.extraStat(uuid, rule.category().categoryStat());
            if (rule.materialStat().isPresent()) {
                fortune += stats.extraStat(uuid, rule.materialStat().get());
            }
        }

        return rules.clampFortune(fortune);
    }

    /**
     * 指定ブロックのルールを返す。
     *
     * @param material 対象ブロックの {@link Material}
     * @return 対応するルール。なければ空
     */
    public Optional<FortuneRule> ruleFor(Material material) {
        return rules.ruleFor(material);
    }

    /**
     * フォーチュン値からドロップ個数を計算する({@link FortuneCalculator} へ委譲)。
     *
     * <p>フォーチュン値は {@link #effectiveFortune} で既にクランプ済みを想定する。</p>
     *
     * @param baseAmount 基礎ドロップ個数
     * @param fortune    クランプ済みフォーチュン値
     * @return 計算後のドロップ個数
     */
    public int rollDropAmount(int baseAmount, double fortune) {
        return calculator.calculateDropAmount(baseAmount, fortune);
    }

    /**
     * {@code /stats} 表示用の採掘フォーチュン値を返す(バグ6修正)。
     *
     * <p>{@code MINING_FORTUNE + 幸運エンチャント換算}(ツール適格時)を {@link FortuneRuleSet#clampFortune}
     * でクランプして返す。実効値と同じ換算を含めることで、表示と実際の採掘挙動の乖離を無くす。
     * ブロック別カテゴリ stat は含めない(表示は特定ブロックに紐づかないため)。</p>
     *
     * @param player 対象プレイヤー
     * @param tool   使用中のツール
     * @return クランプ済みの表示用採掘フォーチュン値
     */
    public double displayMiningFortune(Player player, ItemStack tool) {
        Objects.requireNonNull(player, "player");

        double fortune = stats.extraStat(player.getUniqueId(), StatsType.MINING_FORTUNE);
        fortune += vanillaEnchantFortune(tool);
        return rules.clampFortune(fortune);
    }

    /**
     * ツールの幸運エンチャントを Mining Fortune 値へ換算する。
     *
     * <p>旧 {@code FortuneToolUtil.getMiningFortuneFromEnchant}(f1aa796)と同値。
     * ツール適格(採掘ツール かつ 非シルクタッチ — バグ5修正)でなければ 0 を返す。</p>
     */
    private double vanillaEnchantFortune(ItemStack tool) {
        int level = vanillaFortuneLevel(tool);
        return VanillaFortuneTable.miningFortuneFor(level);
    }

    /**
     * 換算に用いる有効な幸運レベルを返す。
     *
     * <p>旧 {@code FortuneToolUtil.getVanillaFortuneLevel}(f1aa796)と同値:
     * 採掘ツールでない、またはシルクタッチ付きなら 0。それ以外は {@code max(0, 幸運レベル)}。</p>
     */
    private int vanillaFortuneLevel(ItemStack tool) {
        if (!isMiningTool(tool) || hasSilkTouch(tool)) {
            return 0;
        }
        return Math.max(0, tool.getEnchantmentLevel(Enchantment.FORTUNE));
    }

    /**
     * 採掘ツール(ツルハシ)かどうか。
     *
     * <p>旧 {@code FortuneToolUtil.isMiningTool}(f1aa796 58-72行)と同値。</p>
     */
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

    /**
     * シルクタッチが付いているかどうか。
     *
     * <p>旧 {@code FortuneToolUtil.hasSilkTouch}(f1aa796 52-56行)と同値。</p>
     */
    private boolean hasSilkTouch(ItemStack tool) {
        return tool != null
                && tool.getType() != Material.AIR
                && tool.getEnchantmentLevel(Enchantment.SILK_TOUCH) > 0;
    }
}
