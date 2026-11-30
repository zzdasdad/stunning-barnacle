package fun.applecube.roulette.economy;

import java.util.UUID;
import org.black_ixx.playerpoints.PlayerPoints;
import org.black_ixx.playerpoints.PlayerPointsAPI;

/** Only loaded when PlayerPoints is installed. */
final class PointsBridge {

    private final PlayerPointsAPI api;

    private PointsBridge(PlayerPointsAPI api) {
        this.api = api;
    }

    static PointsBridge hook() {
        PlayerPoints plugin = PlayerPoints.getInstance();
        return plugin == null || plugin.getAPI() == null ? null : new PointsBridge(plugin.getAPI());
    }

    double balance(UUID player) {
        return api.look(player);
    }

    boolean take(UUID player, int amount) {
        return api.take(player, amount);
    }

    boolean give(UUID player, int amount) {
        return api.give(player, amount);
    }
}
