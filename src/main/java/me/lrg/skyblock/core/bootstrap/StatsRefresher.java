package me.lrg.skyblock.core.bootstrap;

import me.lrg.skyblock.core.actionbar.application.ActionBarService;
import me.lrg.skyblock.core.resource.adapter.VitalsListener;
import me.lrg.skyblock.core.resource.application.ResourceService;
import me.lrg.skyblock.core.stats.adapter.PlayerAttributeApplier;
import me.lrg.skyblock.core.stats.application.StatsService;
import me.lrg.skyblock.core.stats.domain.CalculatedStats;
import org.bukkit.entity.Player;

import java.util.Objects;
import java.util.Optional;

/**
 * ステータス再適用処理(旧 {@code StatsManager#applyStatsToPlayer}、f1aa796 309-323行)を
 * 新アーキテクチャの各サービスへ合成し直したフック。
 *
 * <p>旧 {@code applyStatsToPlayer} は「最終ステータスを1度計算し、それを体力・マナの
 * リスケール適用({@code applyHealth}/{@code applyMana})と Speed 属性適用({@code applySpeed})へ
 * 渡し、最後にアクションバーを送る」という流れだった。本クラスはこれを
 * {@link ResourceService#onMaxStatsChanged}(体力・マナ)→ {@link PlayerAttributeApplier#applySpeed}
 * (Speed 属性)→ {@link ActionBarService#send}(アクションバー)の順に委譲する。</p>
 *
 * <p><b>重要(Task 12 の束縛):</b> {@link ResourceService#onMaxStatsChanged} へ渡す
 * {@link CalculatedStats} は、旧 {@code applyStatsToPlayer} と同じく
 * <em>このメソッド内でその場で取得した最新の {@link StatsService#calculated(java.util.UUID)}</em>
 * とする。これにより体力の視覚上限分岐や null 属性フォールバックが旧挙動から乖離しない。</p>
 *
 * <p>{@link StatsService#calculated(java.util.UUID) calculated} が空(未ロード)のときは
 * 旧実装が {@code false} を返して何もしなかったのと同様、本メソッドも何もしない。</p>
 */
public final class StatsRefresher implements VitalsListener.StatsRefreshHook {

    private final StatsService stats;
    private final ResourceService resources;
    private final PlayerAttributeApplier attributes;
    private final ActionBarService actionBar;

    /**
     * @param stats      最終ステータス計算・キャッシュを保持するサービス
     * @param resources  体力・マナのリスケール適用サービス
     * @param attributes Speed を Bukkit 属性へ反映するアダプタ
     * @param actionBar  アクションバー送信サービス
     */
    public StatsRefresher(
            StatsService stats,
            ResourceService resources,
            PlayerAttributeApplier attributes,
            ActionBarService actionBar
    ) {
        this.stats = Objects.requireNonNull(stats, "stats");
        this.resources = Objects.requireNonNull(resources, "resources");
        this.attributes = Objects.requireNonNull(attributes, "attributes");
        this.actionBar = Objects.requireNonNull(actionBar, "actionBar");
    }

    /**
     * 指定プレイヤーへ最終ステータスを再適用する(旧 {@code applyStatsToPlayer} 相当)。
     *
     * <p>最終ステータスを1度だけ計算し、その同一インスタンスを体力・マナのリスケールと
     * Speed 属性適用へ渡す(旧実装と同じ)。アクションバーは {@link ActionBarService#send}
     * が内部で最新値を読み直して送る。</p>
     *
     * @param player 対象プレイヤー
     */
    @Override
    public void refresh(Player player) {
        Objects.requireNonNull(player, "player");

        Optional<CalculatedStats> calculatedOptional = stats.calculated(player.getUniqueId());
        if (calculatedOptional.isEmpty()) {
            return;
        }

        CalculatedStats calculated = calculatedOptional.get();
        resources.onMaxStatsChanged(player, calculated);
        attributes.applySpeed(player, calculated);
        actionBar.send(player);
    }
}
