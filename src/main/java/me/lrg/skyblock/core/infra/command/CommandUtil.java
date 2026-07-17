package me.lrg.skyblock.core.infra.command;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * 複数コマンドで重複していたユーティリティ処理を集約したクラス。
 *
 * <p>旧 {@code StatsCommand} / {@code StatsDebugCommand} / {@code CoinCommand} /
 * {@code ActionBarCommand}(いずれも f1aa796)にそれぞれ個別実装されていた
 * タブ補完の絞り込み・数値の表示整形・オンラインプレイヤー解決の重複コードを、
 * 唯一の実装として統一する。</p>
 */
public final class CommandUtil {

    private CommandUtil() {
    }

    /**
     * 入力文字列で始まる候補のみへ絞り込む(大文字小文字は無視)。
     *
     * <p>旧 {@code StatsCommand#filterStartsWith} / {@code StatsDebugCommand#filter} /
     * {@code CoinCommand#filterStartsWith}(いずれも f1aa796)の重複実装を統一する。</p>
     *
     * @param candidates 絞り込み対象の候補一覧
     * @param input      入力文字列
     * @return 入力文字列で始まる候補のみのリスト
     */
    public static List<String> filterStartsWith(List<String> candidates, String input) {
        Objects.requireNonNull(candidates, "candidates");
        Objects.requireNonNull(input, "input");

        String lowerInput = input.toLowerCase(Locale.ROOT);

        return candidates.stream()
                .filter(candidate -> candidate.toLowerCase(Locale.ROOT).startsWith(lowerInput))
                .toList();
    }

    /**
     * 数値を表示用文字列へ整形する。
     *
     * <p>整数値(小数部が無い値)は整数表記、それ以外は {@link Locale#US} の {@code %.2f} 表記にする。
     * 旧 {@code StatsCommand#format}(Locale未指定)と旧 {@code StatsDebugCommand#format}
     * (f1aa796。{@link Locale#US} 指定)という2つの重複かつ微妙に異なる実装を、
     * {@link Locale#US} 指定へ統一する。</p>
     *
     * @param value 整形対象の値
     * @return 整形後の文字列
     */
    public static String formatNumber(double value) {
        if (value == Math.floor(value)) {
            return String.valueOf((long) value);
        }

        return String.format(Locale.US, "%.2f", value);
    }

    /**
     * 名前からオンラインプレイヤーを解決する。
     *
     * <p>旧 {@code CoinCommand} / {@code StatsCommand} / {@code StatsDebugCommand}(いずれも f1aa796)
     * に重複していた {@code Bukkit.getPlayerExact} + オンライン確認の組を統一する。</p>
     *
     * @param name プレイヤー名(完全一致)
     * @return オンラインであればプレイヤー、そうでなければ空
     */
    public static Optional<Player> resolveOnlinePlayer(String name) {
        Objects.requireNonNull(name, "name");

        Player player = Bukkit.getPlayerExact(name);
        if (player == null || !player.isOnline()) {
            return Optional.empty();
        }

        return Optional.of(player);
    }
}
