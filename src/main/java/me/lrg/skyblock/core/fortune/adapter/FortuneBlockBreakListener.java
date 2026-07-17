package me.lrg.skyblock.core.fortune.adapter;

import me.lrg.skyblock.core.fortune.application.FortuneService;
import me.lrg.skyblock.core.fortune.domain.FortuneCategory;
import me.lrg.skyblock.core.fortune.domain.FortuneRule;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.Ageable;
import org.bukkit.block.data.BlockData;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.inventory.ItemStack;

import java.util.Collection;
import java.util.Objects;
import java.util.Optional;

/**
 * YAML 駆動で Fortune を通常破壊ドロップへ反映する統合 Listener。
 *
 * <p>旧 {@code MiningFortuneListener}(266行)/ {@code FarmingFortuneListener}(177行)/
 * {@code ForagingFortuneListener}(104行)(f1aa796)の 3 リスナーを、
 * {@link FortuneService} と {@code fortune-targets.yml} を唯一の真実源とする 1 本のハンドラへ統合する。</p>
 *
 * <p>制約(旧 {@code MiningFortuneListener} の Javadoc を移植):</p>
 * <ul>
 *     <li>イベントをキャンセルしない / ブロックを AIR にしない(LRGMine 互換)。</li>
 *     <li>クリエイティブモードは対象外(旧 3 リスナー共通の方針。計画の束縛制約)。</li>
 *     <li>ルールが無ければ何もしない(バニラ挙動のまま)。</li>
 * </ul>
 */
public final class FortuneBlockBreakListener implements Listener {

    private final FortuneService fortune;

    /**
     * @param fortune Fortune 計算サービス
     */
    public FortuneBlockBreakListener(FortuneService fortune) {
        this.fortune = Objects.requireNonNull(fortune, "fortune");
    }

    /**
     * ブロック破壊時に Fortune を適用する。
     *
     * <p>処理の流れ(旧 3 リスナーの制御フローを統合):</p>
     * <ol>
     *     <li>クリエイティブは対象外。</li>
     *     <li>ルールが無ければ何もしない(バニラ挙動)。</li>
     *     <li>通常作物(FARMING 非 vertical)は完全成長時のみ対象(旧 handleNormalCrop)。</li>
     *     <li>実効フォーチュンが 0 以下 かつ 幸運エンチャ換算も無いなら何もしない(旧 short-circuit)。</li>
     *     <li>vertical ルールは縦積みをまとめて計算、それ以外は各ドロップを個別に倍化する。</li>
     * </ol>
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();

        if (player.getGameMode() == GameMode.CREATIVE) {
            return;
        }

        Block block = event.getBlock();
        Material blockType = block.getType();

        Optional<FortuneRule> ruleOptional = fortune.ruleFor(blockType);
        if (ruleOptional.isEmpty()) {
            return;
        }

        FortuneRule rule = ruleOptional.get();

        // 通常作物(FARMING 非 vertical)は完全成長時のみ対象(旧 FarmingFortuneListener.handleNormalCrop)。
        if (rule.category() == FortuneCategory.FARMING && !rule.vertical() && !isFullyGrown(block)) {
            return;
        }

        ItemStack tool = player.getInventory().getItemInMainHand();
        double effectiveFortune = fortune.effectiveFortune(player, blockType, tool);

        // 旧 short-circuit の統合:
        //  - 採掘系: 旧 totalFortune(stat+エンチャ)<= 0 と等価(effectiveFortune がエンチャ換算を含むため)。
        //  - 農業/伐採: 旧 (fortune <= 0 && !hasVanillaFortune) と等価。
        if (effectiveFortune <= 0.0 && !hasVanillaFortune(tool)) {
            return;
        }

        if (rule.vertical()) {
            handleVerticalCrop(event, block, rule, effectiveFortune);
        } else {
            handleNormalBreak(event, player, block, rule, tool, effectiveFortune);
        }
    }

    /**
     * 通常破壊(採掘 / 伐採 / 通常作物)の Fortune 適用。
     *
     * <p>旧 {@code MiningFortuneListener.onBlockBreak} /
     * {@code FarmingFortuneListener.handleNormalCrop} / {@code ForagingFortuneListener.onBlockBreak}
     * の共通ドロップ処理を移植する。幸運エンチャントを剥がしたツールで基礎ドロップを求め、
     * {@code acceptsDrop} が真のドロップだけを {@code rollDropAmount} で倍化して自前でドロップする。</p>
     *
     * <p>{@code rollDropAmount(amount, 0)} は {@code amount} を返すため、実効フォーチュンが 0
     * (幸運エンチャ剥がしのため処理へ進んだ農業/伐採ケース)のときはドロップ個数が変わらず、
     * 旧実装の {@code fortune > 0.0} ガードと等価になる。</p>
     */
    private void handleNormalBreak(BlockBreakEvent event, Player player, Block block,
                                   FortuneRule rule, ItemStack tool, double effectiveFortune) {
        ItemStack toolWithoutFortune = createWithoutVanillaFortune(tool);
        Collection<ItemStack> originalDrops = block.getDrops(toolWithoutFortune, player);

        if (originalDrops.isEmpty()) {
            return;
        }

        event.setDropItems(false);
        World world = block.getWorld();

        for (ItemStack originalDrop : originalDrops) {
            ItemStack finalDrop = originalDrop.clone();

            if (rule.acceptsDrop(finalDrop.getType())) {
                int finalAmount = fortune.rollDropAmount(finalDrop.getAmount(), effectiveFortune);
                finalDrop.setAmount(finalAmount);
            }

            world.dropItemNaturally(block.getLocation(), finalDrop);
        }
    }

    /**
     * 縦積み作物(サトウキビ等)の Fortune 適用。
     *
     * <p>旧 {@code FarmingFortuneListener.handleVerticalCrop} を移植する。上へ連なる同種ブロックを数え、
     * ルールのドロップ Material をまとめて 1 スタックとして計算し、ブロック中心へ自前でドロップする。</p>
     */
    private void handleVerticalCrop(BlockBreakEvent event, Block block, FortuneRule rule, double effectiveFortune) {
        Material blockType = block.getType();
        int brokenAmount = countVerticalCropBlocks(block, blockType);
        if (brokenAmount <= 0) {
            return;
        }

        event.setDropItems(false);

        Material dropMaterial = verticalDropMaterial(rule);
        if (dropMaterial == Material.AIR) {
            return;
        }

        int finalAmount = fortune.rollDropAmount(brokenAmount, effectiveFortune);
        if (finalAmount <= 0) {
            return;
        }

        ItemStack dropItem = new ItemStack(dropMaterial, finalAmount);
        Location dropLocation = block.getLocation().add(0.5, 0.5, 0.5);
        block.getWorld().dropItemNaturally(dropLocation, dropItem);
    }

    /**
     * 起点ブロックから上方向へ連なる同種ブロックの数を数える。
     *
     * <p>旧 {@code FarmingFortuneListener.countVerticalCropBlocks}(f1aa796)を逐語移植。</p>
     */
    private int countVerticalCropBlocks(Block startBlock, Material material) {
        int count = 0;
        Block currentBlock = startBlock;

        while (currentBlock.getType() == material) {
            count++;
            currentBlock = currentBlock.getRelative(0, 1, 0);
        }

        return count;
    }

    /**
     * 縦積み作物のドロップ Material を返す。
     *
     * <p>ルールの {@code drops} 先頭を用いる(旧 {@code getVerticalCropDropMaterial} 相当:
     * SUGAR_CANE→SUGAR_CANE, BAMBOO/BAMBOO_SAPLING→BAMBOO, CACTUS→CACTUS)。
     * {@code drops} が空の場合はブロック自身を用いる。vertical ルールの {@code drops} は
     * ドロップ物 1 種のみを想定する。</p>
     */
    private Material verticalDropMaterial(FortuneRule rule) {
        return rule.allowedDrops().stream().findFirst().orElse(rule.material());
    }

    /**
     * ブロックが完全成長しているかどうか。
     *
     * <p>旧 {@code FarmingFortuneListener.isFullyGrown}(f1aa796)を逐語移植。
     * {@link Ageable} でないブロックは常に true。</p>
     */
    private boolean isFullyGrown(Block block) {
        BlockData blockData = block.getBlockData();
        if (!(blockData instanceof Ageable ageable)) {
            return true;
        }
        return ageable.getAge() >= ageable.getMaximumAge();
    }

    /**
     * 幸運エンチャントを剥がしたツールのコピーを返す。
     *
     * <p>旧 {@code FortuneToolUtil.createWithoutVanillaFortune}(f1aa796)を移植。
     * 幸運の重複適用(バニラ幸運 + Skyblock フォーチュン)を避けるため、基礎ドロップ算出用に用いる。</p>
     */
    private ItemStack createWithoutVanillaFortune(ItemStack originalTool) {
        if (originalTool == null || originalTool.getType() == Material.AIR) {
            return new ItemStack(Material.AIR);
        }

        ItemStack copiedTool = originalTool.clone();
        copiedTool.removeEnchantment(Enchantment.FORTUNE);
        return copiedTool;
    }

    /**
     * ツールが換算対象の幸運エンチャントを持つかどうか(short-circuit 判定用)。
     *
     * <p>旧 {@code FortuneToolUtil.hasVanillaFortune}(f1aa796)と同値:
     * 採掘ツールであり、シルクタッチが付いておらず、幸運レベルが 1 以上のとき true。</p>
     */
    private boolean hasVanillaFortune(ItemStack tool) {
        if (!isMiningTool(tool) || hasSilkTouch(tool)) {
            return false;
        }
        return tool.getEnchantmentLevel(Enchantment.FORTUNE) > 0;
    }

    /**
     * 採掘ツール(ツルハシ)かどうか。
     *
     * <p>旧 {@code FortuneToolUtil.isMiningTool}(f1aa796 58-72行)を fortune/adapter の私的ヘルパーとして移植。</p>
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
     * <p>旧 {@code FortuneToolUtil.hasSilkTouch}(f1aa796 52-56行)を fortune/adapter の私的ヘルパーとして移植。</p>
     */
    private boolean hasSilkTouch(ItemStack tool) {
        return tool != null
                && tool.getType() != Material.AIR
                && tool.getEnchantmentLevel(Enchantment.SILK_TOUCH) > 0;
    }
}
