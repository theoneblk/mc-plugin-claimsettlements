package dev.example.claimsettlements;

import dev.example.worldcore.api.Box;
import dev.example.worldcore.api.Key;
import dev.example.worldcore.api.Namespace;
import dev.example.worldcore.api.PropertyKey;
import dev.example.worldcore.api.Region;
import dev.example.worldcore.api.SettlementSpec;
import dev.example.worldcore.api.SettlementType;
import dev.example.worldcore.api.Stamped;
import dev.example.worldcore.api.WorldCore;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.logging.Logger;
import me.ryanhamshire.GriefPrevention.Claim;
import org.bukkit.Location;
import org.bukkit.World;

/**
 * Gives each player's claim a WorldCore settlement. The settlement stores the claim's id as a
 * property, so WorldCore's database is the only place the link is kept. Administrative claims and
 * subdivisions get no settlement. Main thread only.
 */
final class ClaimSettlements {

    private final WorldCore core;
    private final Namespace namespace;
    private final Logger logger;
    private final PropertyKey<String> claimKey;
    private final Map<Long, UUID> settlementByClaim = new HashMap<>();

    ClaimSettlements(WorldCore core, Namespace namespace, Logger logger) {
        this.core = core;
        this.namespace = namespace;
        this.logger = logger;
        this.claimKey = new PropertyKey<>(new Key(namespace.name(), "claim"), String.class);
    }

    /**
     * Brings the settlements in line with all claims, including changes made while this plugin was off.
     *
     * @param worldLoaded settlements in other worlds are kept, as GriefPrevention may not know their claims
     */
    void syncAll(Collection<Claim> claims, Predicate<UUID> worldLoaded) {
        Map<Long, Claim> byId = new HashMap<>();
        claims.forEach(claim -> byId.put(claim.getID(), claim));

        for (Region settlement : List.copyOf(core.settlements())) {
            if (!isClaim(settlement)) {
                continue;
            }
            Optional<Long> id = core.property(settlement.id(), claimKey).map(Stamped::value)
                    .map(Long::valueOf);
            boolean linked = id.isPresent() && settlementByClaim.putIfAbsent(id.get(), settlement.id()) == null;
            if (!linked) {
                namespace.removeSettlement(settlement.id()); // the server stopped before the link was saved
            } else if (!byId.containsKey(id.get()) && worldLoaded.test(settlement.world())) {
                sync(id.get(), null);
            }
        }
        byId.forEach(this::sync);
    }

    /** Creates, updates or removes the settlement of a claim. @param claim null if it no longer exists */
    void sync(long id, Claim claim) {
        UUID known = settlementByClaim.get(id);
        if (claim == null || claim.parent != null || claim.isAdminClaim()) {
            if (known != null) {
                namespace.removeSettlement(known);
                settlementByClaim.remove(id);
            }
            return;
        }

        // Empty if an administrator deleted it; then it is made again.
        Optional<Region> existing = known == null ? Optional.empty() : core.region(known);
        UUID owner = claim.getOwnerID();
        // An administrator's name for the settlement lasts until the claim changes hands.
        String name = existing.filter(region -> core.landowner(region).equals(Optional.of(owner)))
                .map(Region::name).orElseGet(() -> claim.getOwnerName() + "'s Claim");
        SettlementSpec spec;
        try {
            spec = new SettlementSpec(existing.map(Region::id).orElse(null),
                    claim.getLesserBoundaryCorner().getWorld().getUID(), name, box(claim),
                    SettlementType.PLAYER_CLAIM, owner);
        } catch (IllegalArgumentException e) {
            logger.warning("Claim " + id + " cannot be saved as a settlement: " + e.getMessage());
            return;
        }
        UUID settlement = namespace.saveSettlement(spec).id();
        namespace.setProperty(settlement, claimKey, Long.toString(id));
        settlementByClaim.put(id, settlement);
    }

    /** Whether a settlement stands for a claim, so GriefPrevention already keeps other claims out of it. */
    boolean isClaim(Region settlement) {
        return settlement.owner().equals(namespace.name());
    }

    /** The blocks a claim protects: everything above its floor, as in GriefPrevention. */
    static Box box(Claim claim) {
        Location a = claim.getLesserBoundaryCorner();
        Location b = claim.getGreaterBoundaryCorner();
        World world = a.getWorld();
        // A claim that is being resized may have its corners the wrong way round.
        return Box.between(a.getBlockX(), Math.min(a.getBlockY(), b.getBlockY()), a.getBlockZ(),
                b.getBlockX(), world.getMaxHeight() - 1, b.getBlockZ());
    }
}
