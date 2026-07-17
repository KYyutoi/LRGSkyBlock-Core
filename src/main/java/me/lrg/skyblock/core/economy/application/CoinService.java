package me.lrg.skyblock.core.economy.application;

import me.lrg.skyblock.core.economy.domain.CoinMath;
import me.lrg.skyblock.core.player.application.PlayerSessionService;
import me.lrg.skyblock.core.player.domain.PlayerProfile;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;

/**
 * Coins(所持金)の取得・増減・設定を行うアプリケーションサービス(旧 {@code CoinManager} 相当)。
 *
 * <p>Coinsの実体は {@link PlayerSessionService} がキャッシュする {@link PlayerProfile} であり、
 * 本クラスはそこへの読み書きに {@link CoinMath} の防御的検査(負数拒否・オーバーフロー検査・
 * 残高不足検査)を組み合わせる薄い層である。SQLは書かず、永続化は
 * {@link PlayerSessionService} に任せる。</p>
 *
 * <p><b>旧 {@code addCoins}/{@code removeCoins} との整合:</b> 旧 {@code CoinManager} は
 * {@code amount <= 0} を拒否していたが、{@link CoinMath#add}/{@link CoinMath#subtract} は
 * {@code amount < 0} のみを拒否する(Task 9)。旧コマンドの挙動(0以下の増減は失敗)を
 * 維持するため、{@link #addCoins(UUID, long)}/{@link #removeCoins(UUID, long)} は
 * {@code CoinMath} を呼ぶ前に {@code amount <= 0} を明示的に拒否する。
 * {@link #setCoins(UUID, long)} は旧 {@code setCoins} と同じく {@code amount < 0} のみを拒否する
 * (0への設定は許可)。</p>
 */
public final class CoinService {

    private final PlayerSessionService sessions;

    /**
     * @param sessions プレイヤーデータのセッションサービス
     */
    public CoinService(PlayerSessionService sessions) {
        this.sessions = Objects.requireNonNull(sessions, "sessions");
    }

    /**
     * プレイヤーのCoinsを取得する。
     *
     * @param uuid プレイヤーUUID
     * @return Coins。未ロードなら空
     */
    public OptionalLong getCoins(UUID uuid) {
        Objects.requireNonNull(uuid, "uuid");

        Optional<PlayerProfile> profile = sessions.profile(uuid);
        if (profile.isEmpty()) {
            return OptionalLong.empty();
        }

        return OptionalLong.of(profile.get().coins());
    }

    /**
     * プレイヤーのCoinsを増やす。
     *
     * <p>{@code amount <= 0} は失敗として拒否する(旧 {@code CoinManager#addCoins} の挙動)。</p>
     *
     * @param uuid   プレイヤーUUID
     * @param amount 増やすCoins
     * @return 成功したらtrue
     */
    public boolean addCoins(UUID uuid, long amount) {
        Objects.requireNonNull(uuid, "uuid");

        if (amount <= 0L) {
            return false;
        }

        Optional<PlayerProfile> profileOptional = sessions.profile(uuid);
        if (profileOptional.isEmpty()) {
            return false;
        }

        PlayerProfile profile = profileOptional.get();
        OptionalLong result = CoinMath.add(profile.coins(), amount);
        if (result.isEmpty()) {
            return false;
        }

        profile.setCoins(result.getAsLong());
        return true;
    }

    /**
     * プレイヤーのCoinsを減らす。
     *
     * <p>{@code amount <= 0} は失敗として拒否する(旧 {@code CoinManager#removeCoins} の挙動)。</p>
     *
     * @param uuid   プレイヤーUUID
     * @param amount 減らすCoins
     * @return 成功したらtrue
     */
    public boolean removeCoins(UUID uuid, long amount) {
        Objects.requireNonNull(uuid, "uuid");

        if (amount <= 0L) {
            return false;
        }

        Optional<PlayerProfile> profileOptional = sessions.profile(uuid);
        if (profileOptional.isEmpty()) {
            return false;
        }

        PlayerProfile profile = profileOptional.get();
        OptionalLong result = CoinMath.subtract(profile.coins(), amount);
        if (result.isEmpty()) {
            return false;
        }

        profile.setCoins(result.getAsLong());
        return true;
    }

    /**
     * プレイヤーのCoinsを指定値にする。
     *
     * <p>{@code amount < 0} のみを拒否する(旧 {@code CoinManager#setCoins} の挙動。0への設定は許可)。</p>
     *
     * @param uuid   プレイヤーUUID
     * @param amount 設定するCoins
     * @return 成功したらtrue
     */
    public boolean setCoins(UUID uuid, long amount) {
        Objects.requireNonNull(uuid, "uuid");

        if (!CoinMath.isValidBalance(amount)) {
            return false;
        }

        Optional<PlayerProfile> profileOptional = sessions.profile(uuid);
        if (profileOptional.isEmpty()) {
            return false;
        }

        profileOptional.get().setCoins(amount);
        return true;
    }

    /**
     * 指定Coins以上持っているか確認する。
     *
     * @param uuid   プレイヤーUUID
     * @param amount 必要Coins
     * @return 足りていればtrue(未ロード、または負数のamount指定はfalse)
     */
    public boolean hasEnough(UUID uuid, long amount) {
        Objects.requireNonNull(uuid, "uuid");

        if (amount < 0L) {
            return false;
        }

        return sessions.profile(uuid)
                .map(profile -> profile.coins() >= amount)
                .orElse(false);
    }
}
