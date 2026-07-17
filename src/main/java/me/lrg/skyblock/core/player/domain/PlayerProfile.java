package me.lrg.skyblock.core.player.domain;

import java.util.Objects;
import java.util.UUID;

/**
 * プレイヤーの基本データを保持するクラス(旧 {@code model/PlayerData} 相当)。
 *
 * <p>UUID・プレイヤー名・Coins を保持するだけの純粋なデータキャリアであり、
 * SQL・ゲームロジック・イベント処理は一切書かない(ドメイン層は Bukkit API 禁止)。</p>
 *
 * <p><b>スレッド安全性の規約:</b> このクラスの状態(名前・Coins)は、常にメインスレッドから
 * のみ変更すること。{@link me.lrg.skyblock.core.player.application.PlayerSessionService
 * PlayerSessionService} はロード完了処理をメインスレッドへ戻してからキャッシュへ反映するため、
 * この規約を守れば追加の同期は不要。非同期スレッド(DB読み書き中)からは変更しない。</p>
 */
public final class PlayerProfile {

    private final UUID uuid;
    private String name;
    private long coins;

    /**
     * @param uuid  プレイヤーUUID
     * @param name  プレイヤー名
     * @param coins 所持Coins
     */
    public PlayerProfile(UUID uuid, String name, long coins) {
        this.uuid = Objects.requireNonNull(uuid, "uuid");
        this.name = Objects.requireNonNull(name, "name");
        this.coins = coins;
    }

    /**
     * プレイヤーUUIDを返す。
     *
     * @return プレイヤーUUID
     */
    public UUID uuid() {
        return uuid;
    }

    /**
     * プレイヤー名を返す。
     *
     * @return プレイヤー名
     */
    public String name() {
        return name;
    }

    /**
     * プレイヤー名を変更する(メインスレッド専用)。
     *
     * <p>プレイヤー名は変更される可能性があるため、更新できるようにする。</p>
     *
     * @param name 新しいプレイヤー名
     */
    public void setName(String name) {
        this.name = Objects.requireNonNull(name, "name");
    }

    /**
     * 所持Coinsを返す。
     *
     * @return 所持Coins
     */
    public long coins() {
        return coins;
    }

    /**
     * 所持Coinsを変更する(メインスレッド専用)。
     *
     * @param coins 新しい所持Coins
     */
    public void setCoins(long coins) {
        this.coins = coins;
    }
}
