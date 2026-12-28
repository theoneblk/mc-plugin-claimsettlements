package dev.example.claimsettlements;

import dev.example.worldcore.api.Box;
import dev.example.worldcore.api.Key;
import dev.example.worldcore.api.Region;
import dev.example.worldcore.api.WorldCore;
import dev.example.worldcore.api.actionbar.ActionBar;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.function.LongFunction;
import java.util.stream.Stream;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.events.ClaimChangeEvent;
import me.ryanhamshire.GriefPrevention.events.ClaimCreatedEvent;
import me.ryanhamshire.GriefPrevention.events.ClaimDeletedEvent;
import me.ryanhamshire.GriefPrevention.events.ClaimResizeEvent;
import me.ryanhamshire.GriefPrevention.events.ClaimTransferEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

/** Keeps player claims out of settlements and other places where nobody may claim, and passes every claim change on to {@link ClaimSettlements}. */
final class ClaimListener implements Listener {

    private static final Key BLOCKED = new Key("claimsettlements", "blocked");
    /** Region tags, set by administrators. */
    static final Key ALLOW_CLAIMS = new Key("claimsettlements", "allow_claims");
    static final Key NO_CLAIMS = new Key("claimsettlements", "no_claims");

    private final WorldCore core;
    private final ClaimSettlements settlements;
    private final LongFunction<Claim> claims;
    private final Executor nextTick;

    /**
     * @param claims finds a claim by id, or null
     * @param nextTick runs a task once GriefPrevention has finished the change it is announcing
     */
    ClaimListener(WorldCore core, ClaimSettlements settlements, LongFunction<Claim> claims, Executor nextTick) {
        this.core = core;
        this.settlements = settlements;
        this.claims = claims;
        this.nextTick = nextTick;
    }

    @EventHandler(ignoreCancelled = true)
    public void blockCreate(ClaimCreatedEvent event) {
        block(event, event.getClaim(), null, event.getCreator());
    }

    @EventHandler(ignoreCancelled = true)
    public void blockResize(ClaimResizeEvent event) {
        block(event, event.getTo(), ClaimSettlements.box(event.getFrom()), event.getModifier());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCreate(ClaimCreatedEvent event) {
        syncLater(event.getClaim());
    }

    /** Resizes, and claims that grow downwards. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChange(ClaimChangeEvent event) {
        syncLater(event.getFrom());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTransfer(ClaimTransferEvent event) {
        syncLater(event.getClaim());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDelete(ClaimDeletedEvent event) {
        syncLater(event.getClaim());
    }

    /** GriefPrevention calls its events before the change, and may still refuse it, so look again afterwards. */
    private void syncLater(Claim changed) {
        // A subdivision can deepen the claim it is in.
        long id = (changed.parent == null ? changed : changed.parent).getID();
        nextTick.execute(() -> settlements.sync(id, claims.apply(id)));
    }

    /** @param before the land already claimed, or null for a new claim */
    private void block(Cancellable event, Claim claim, Box before, CommandSender actor) {
        // A subdivision stays inside its claim. Administrators may use claims to protect a settlement.
        if (claim.parent != null || claim.isAdminClaim()) {
            return;
        }
        UUID world = claim.getLesserBoundaryCorner().getWorld().getUID();
        Box after = ClaimSettlements.box(claim);
        Optional<Region> entered = Stream.concat(
                        core.regionsWithTag(NO_CLAIMS).stream(),
                        core.settlements().stream().filter(region -> !core.tags(region.id()).contains(ALLOW_CLAIMS)))
                .filter(region -> region.world().equals(world) && !settlements.isClaim(region))
                .filter(region -> takesLand(region.bounds(), before, after))
                .filter(region -> region.overlay() || takesColumnOf(region, before, after))
                .findFirst();
        if (entered.isEmpty()) {
            return;
        }
        event.setCancelled(true);
        if (actor instanceof Player player) {
            // One id: GriefPrevention retries a new player's first claim at several sizes.
            core.actionBar().show(BLOCKED, player.getUniqueId(),
                    Component.text("You can't claim land in " + entered.get().name() + ".", NamedTextColor.RED),
                    ActionBar.HIGH);
        }
    }

    /** Looks at each column, as the bounds of a base region reach far into its neighbours. */
    private boolean takesColumnOf(Region base, Box before, Box after) {
        for (int x = after.minX(); x <= after.maxX(); x++) {
            for (int z = after.minZ(); z <= after.maxZ(); z++) {
                boolean had = before != null && x >= before.minX() && x <= before.maxX()
                        && z >= before.minZ() && z <= before.maxZ();
                if (!had && core.baseRegion(base.world(), x, z).filter(at -> at.id().equals(base.id())).isPresent()) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Whether a claim takes land in a place that it did not have before. Height is ignored, because
     * claims reach the sky and grow downwards. A claim older than the place can still shrink.
     */
    private static boolean takesLand(Box place, Box before, Box after) {
        int minX = Math.max(place.minX(), after.minX());
        int minZ = Math.max(place.minZ(), after.minZ());
        int maxX = Math.min(place.maxX(), after.maxX());
        int maxZ = Math.min(place.maxZ(), after.maxZ());
        if (minX > maxX || minZ > maxZ) {
            return false;
        }
        return before == null || minX < before.minX() || minZ < before.minZ()
                || maxX > before.maxX() || maxZ > before.maxZ();
    }
}
