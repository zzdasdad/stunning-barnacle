package fun.applecube.roulette.model;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import kr.toxicity.model.api.animation.AnimationIterator;
import kr.toxicity.model.api.animation.AnimationModifier;
import kr.toxicity.model.api.bukkit.platform.BukkitAdapter;
import kr.toxicity.model.api.data.renderer.ModelRenderer;
import kr.toxicity.model.api.tracker.DummyTracker;
import kr.toxicity.model.api.tracker.ModelScaler;
import kr.toxicity.model.api.tracker.TrackerModifier;
import org.bukkit.Location;
import org.bukkit.entity.Player;

/**
 * One table model in the world. BetterModel does not show entity-less models to anybody on its own,
 * so this class also decides who sees the table.
 */
public final class TableView {

    // Spins sit above the idle rotation, otherwise the idle loop (which also claims the wheel's
    // child bones) could take the wheel back to its rest pose.
    private static final AnimationModifier SPIN = AnimationModifier.builder()
        .start(2).end(0).priority(1).type(AnimationIterator.Type.HOLD_ON_LAST).build();
    private static final AnimationModifier TURN = AnimationModifier.builder()
        .start(0).end(0).priority(0).type(AnimationIterator.Type.LOOP).build();

    private final DummyTracker tracker;
    private final Location centre;
    private final Layout layout;
    private final Set<UUID> viewers = new HashSet<>();
    private String heldSpin;

    public TableView(ModelRenderer renderer, Location base, float yaw, float scale, Layout layout, boolean idleRotation) {
        this.layout = layout;
        this.centre = base.clone();
        Location at = base.clone();
        at.setYaw(yaw);
        at.setPitch(0.0f);
        TrackerModifier modifier = TrackerModifier.builder()
            .sightTrace(false).damageAnimation(false).damageTint(false).build();
        tracker = renderer.create(BukkitAdapter.adapt(at), modifier);
        tracker.scaler(ModelScaler.value(scale));
        if (idleRotation) {
            tracker.animate(layout.turnAnimation(), TURN);
        }
    }

    /** Shows the table to players in range and takes it away from those who left. */
    public void updateViewers(Collection<? extends Player> players, double distance) {
        double show = distance * distance;
        double hide = (distance + 8.0) * (distance + 8.0);
        Set<UUID> present = new HashSet<>();
        for (Player player : players) {
            UUID id = player.getUniqueId();
            present.add(id);
            double far = player.getLocation().distanceSquared(centre);
            if (viewers.contains(id)) {
                if (far > hide) {
                    tracker.remove(BukkitAdapter.adapt(player));
                    viewers.remove(id);
                }
            } else if (far <= show) {
                tracker.spawn(BukkitAdapter.adapt(player));
                if (tracker.isSpawned(id)) {
                    viewers.add(id);
                }
            }
        }
        viewers.retainAll(present);
    }

    /** Forgets a player whose client dropped the table: logging out, changing world, respawning. */
    public void forget(Player player) {
        if (viewers.remove(player.getUniqueId())) {
            tracker.remove(BukkitAdapter.adapt(player));
        }
    }

    public boolean hasViewers() {
        return !viewers.isEmpty();
    }

    /** Starts the spin whose last frame leaves the ball in the pocket of the given number. */
    public boolean spin(int number) {
        String name = layout.spinAnimation(number);
        boolean played = tracker.animate(name, SPIN);
        if (heldSpin != null && !heldSpin.equals(name)) {
            tracker.stopAnimation(heldSpin);
        }
        heldSpin = name;
        return played;
    }

    public void close() {
        viewers.clear();
        if (!tracker.isClosed()) {
            tracker.close();
        }
    }
}
