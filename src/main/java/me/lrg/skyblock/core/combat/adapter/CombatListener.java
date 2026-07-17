package me.lrg.skyblock.core.combat.adapter;

import me.lrg.skyblock.core.combat.domain.DamageCalculator;
import me.lrg.skyblock.core.infra.message.Messages;
import me.lrg.skyblock.core.stats.application.StatsService;
import me.lrg.skyblock.core.stats.domain.CalculatedStats;
import me.lrg.skyblock.core.stats.domain.StatsType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;

import java.util.Objects;
import java.util.Optional;

/**
 * プレイヤーの戦闘処理を扱う Listener(旧 {@code PlayerCombatListener} 相当)。
 *
 * <p>このクラスの役割:</p>
 * <ul>
 *     <li>攻撃者の Strength / Critical Chance / Crit Damage をダメージへ反映する</li>
 *     <li>防御者の Defense を被ダメージ軽減へ反映する</li>
 * </ul>
 *
 * <p>ダメージ計算式そのものは {@link DamageCalculator}(Task 7、Bukkit非依存の純粋関数)へ
 * 完全に委譲し、本クラスは「{@link StatsService} から最終ステータスを取得し、
 * イベントへ適用する」配線のみを担う。</p>
 *
 * <p><b>意図的な変更(仕様 §8-7):</b> 旧 {@code PlayerCombatListener} は
 * {@code @EventHandler}(既定優先度 {@code NORMAL}、{@code ignoreCancelled} 指定なし)だったが、
 * 本実装は {@code @EventHandler(priority = HIGH, ignoreCancelled = true)} を用いる。
 * 他プラグイン(護身/PvP無効化領域等)によるキャンセルを尊重し、より遅い優先度で
 * 最終ダメージへ反映するための意図的な変更である。</p>
 *
 * <p><b>未ロード時の挙動(旧挙動を維持):</b> {@link StatsService#calculated(java.util.UUID)}
 * が空(未ロード)の場合、攻撃側はダメージを一切変更せず素通しし、防御側も軽減を行わず
 * 素通しする(旧 {@code calculateAttackDamage}/{@code calculateDefenseDamage} の
 * {@code Optional} 空時のフォールバックと同値)。</p>
 */
public final class CombatListener implements Listener {

    private final StatsService stats;
    private final DamageCalculator calculator;
    private final Messages messages;

    /**
     * @param stats      ステータス取得サービス
     * @param calculator ダメージ計算(純粋関数)
     * @param messages   ユーザー向け文字列カタログ
     */
    public CombatListener(StatsService stats, DamageCalculator calculator, Messages messages) {
        this.stats = Objects.requireNonNull(stats, "stats");
        this.calculator = Objects.requireNonNull(calculator, "calculator");
        this.messages = Objects.requireNonNull(messages, "messages");
    }

    /**
     * エンティティ間ダメージイベントを処理する(旧 {@code onEntityDamageByEntity} 相当)。
     *
     * <p>攻撃者・防御者いずれもプレイヤーである場合はそれぞれの補正を同一イベント内で
     * 順に適用する(旧実装の攻守両処理を維持)。</p>
     *
     * @param event ダメージイベント
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityDamageByEntity(EntityDamageByEntityEvent event) {
        double damage = event.getDamage();

        if (event.getDamager() instanceof Player attacker) {
            damage = applyAttack(attacker, damage);
        }

        if (event.getEntity() instanceof Player defender) {
            damage = applyDefense(defender, damage);
        }

        event.setDamage(damage);
    }

    /**
     * 攻撃者の Strength / Critical Chance / Crit Damage をダメージへ反映する
     * (旧 {@code StatsManager#calculateAttackDamage} 相当)。
     *
     * <p>クリティカル発動時は攻撃者へ {@code combat.critical} メッセージを送る。</p>
     */
    private double applyAttack(Player attacker, double baseDamage) {
        Optional<CalculatedStats> statsOptional = stats.calculated(attacker.getUniqueId());
        if (statsOptional.isEmpty()) {
            return baseDamage;
        }

        CalculatedStats calculatedStats = statsOptional.get();
        DamageCalculator.AttackResult result = calculator.calculateAttack(
                baseDamage,
                calculatedStats.getStrength(),
                calculatedStats.getCriticalChance(),
                calculatedStats.getExtraStat(StatsType.CRIT_DAMAGE)
        );

        if (result.critical()) {
            attacker.sendMessage(messages.get("combat.critical"));
        }

        return result.damage();
    }

    /**
     * 防御者の Defense による被ダメージ軽減を反映する
     * (旧 {@code StatsManager#calculateDefenseDamage} 相当)。
     */
    private double applyDefense(Player defender, double incomingDamage) {
        return stats.calculated(defender.getUniqueId())
                .map(calculatedStats -> DamageCalculator.applyDefense(incomingDamage, calculatedStats.getDefense()))
                .orElse(incomingDamage);
    }
}
