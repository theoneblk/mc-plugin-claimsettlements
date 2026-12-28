package dev.example.claimsettlements;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.example.worldcore.api.Box;
import dev.example.worldcore.api.Key;
import dev.example.worldcore.api.Namespace;
import dev.example.worldcore.api.Region;
import dev.example.worldcore.api.SettlementSpec;
import dev.example.worldcore.api.SettlementType;
import dev.example.worldcore.api.WorldCore;
import dev.example.worldcore.testing.FakeWorldCore;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.UUID;
import java.util.logging.Logger;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.events.ClaimCreatedEvent;
import me.ryanhamshire.GriefPrevention.events.ClaimDeletedEvent;
import me.ryanhamshire.GriefPrevention.events.ClaimModifiedEvent;
import me.ryanhamshire.GriefPrevention.events.ClaimTransferEvent;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ClaimSettlementsTest {

    private static final UUID STEVE = UUID.randomUUID();
    private static final UUID ALEX = UUID.randomUUID();

    private final FakeWorldCore core = new FakeWorldCore();
    private final World world = mock(World.class);
    private final Player player = mock(Player.class);
    private final Logger logger = mock(Logger.class);
    private final Map<Long, Claim> claims = new HashMap<>();
    private final Queue<Runnable> nextTick = new ArrayDeque<>();
    private Namespace namespace;
    private ClaimSettlements settlements;
    private ClaimListener listener;

    @BeforeEach
    void setUp() {
        when(world.getUID()).thenReturn(UUID.randomUUID());
        when(world.getMaxHeight()).thenReturn(320);
        when(player.getUniqueId()).thenReturn(STEVE);
        Plugin plugin = mock(Plugin.class);
        when(plugin.getName()).thenReturn("ClaimSettlements");
        when(plugin.isEnabled()).thenReturn(true);
        namespace = core.claim(plugin);
        start();
        // A village at 0..99, from y 60 to 80.
        core.putRegion(new Region(UUID.randomUUID(), world.getUID(), true, "Oakville", WorldCore.SETTLEMENT,
                Region.OWNER_WORLDCORE, new Box(0, 60, 0, 99, 80, 99), 0, 0L));
    }

    private void start() {
        settlements = new ClaimSettlements(core, namespace, logger);
        listener = new ClaimListener(core, settlements, claims::get, nextTick::add);
    }

    private Claim claim(long id, UUID owner, int minX, int maxX) {
        Claim claim = mock(Claim.class);
        when(claim.getID()).thenReturn(id);
        when(claim.getOwnerID()).thenReturn(owner);
        when(claim.isAdminClaim()).thenReturn(owner == null);
        when(claim.getOwnerName()).thenReturn(STEVE.equals(owner) ? "Steve" : "Alex");
        when(claim.getLesserBoundaryCorner()).thenReturn(new Location(world, minX, 50, 0));
        when(claim.getGreaterBoundaryCorner()).thenReturn(new Location(world, maxX, 64, 20));
        return claim;
    }

    private boolean createBlocked(Claim claim) {
        ClaimCreatedEvent event = new ClaimCreatedEvent(claim, player);
        listener.blockCreate(event);
        return event.isCancelled();
    }

    private boolean resizeBlocked(Claim from, Claim to) {
        ClaimModifiedEvent event = new ClaimModifiedEvent(from, to, player);
        listener.blockResize(event);
        return event.isCancelled();
    }

    private void add(Claim claim) {
        listener.onCreate(new ClaimCreatedEvent(claim, player));
        claims.put(claim.getID(), claim);
        tick();
    }

    private void tick() {
        while (!nextTick.isEmpty()) {
            nextTick.remove().run();
        }
    }

    private List<Region> claimed() {
        return core.settlements().stream().filter(settlements::isClaim).toList();
    }

    @Test
    void blocksANewClaimThatTouchesASettlementAndSaysWhy() {
        assertTrue(createBlocked(claim(1, STEVE, 99, 120)));
        assertTrue(core.actionBar().shown().getFirst().text().toString().contains("Oakville"));
        assertFalse(createBlocked(claim(2, STEVE, 100, 120)));
    }

    @Test
    void blocksAClaimAboveOrBelowTheSettlement() {
        Claim above = claim(1, STEVE, 10, 20);
        when(above.getLesserBoundaryCorner()).thenReturn(new Location(world, 10, 200, 0));

        assertTrue(createBlocked(above));
    }

    @Test
    void ignoresSettlementsInOtherWorlds() {
        World nether = mock(World.class);
        when(nether.getUID()).thenReturn(UUID.randomUUID());
        when(nether.getMaxHeight()).thenReturn(256);
        Claim claim = claim(1, STEVE, 10, 20);
        when(claim.getLesserBoundaryCorner()).thenReturn(new Location(nether, 10, 50, 0));

        assertFalse(createBlocked(claim));
    }

    @Test
    void allowsAdministrativeClaimsAndSubdivisions() {
        Claim subdivision = claim(2, STEVE, 10, 20);
        subdivision.parent = claim(1, STEVE, 0, 50);

        assertFalse(createBlocked(claim(3, null, 10, 20)));
        assertFalse(createBlocked(subdivision));
    }

    @Test
    void blocksGrowingIntoASettlementButNotShrinkingOutOfOne() {
        assertTrue(resizeBlocked(claim(1, STEVE, 110, 120), claim(1, STEVE, 95, 120)));
        // Corners the wrong way round, as when a player drags one past the other.
        assertTrue(resizeBlocked(claim(1, STEVE, 110, 120), claim(1, STEVE, 120, 95)));
        assertTrue(resizeBlocked(claim(1, STEVE, 90, 120), claim(1, STEVE, 85, 120)));
        assertFalse(resizeBlocked(claim(1, STEVE, 90, 120), claim(1, STEVE, 95, 120)));
        assertFalse(resizeBlocked(claim(1, STEVE, 90, 120), claim(1, STEVE, 90, 150)));
    }

    @Test
    void aSettlementCanAllowClaims() {
        core.setTag(core.settlements().iterator().next().id(), ClaimListener.ALLOW_CLAIMS, true);

        assertFalse(createBlocked(claim(1, STEVE, 10, 20)));
    }

    @Test
    void placesTaggedNoClaimsAreClosedEvenWhereASettlementAllowsClaims() {
        core.setTag(core.settlements().iterator().next().id(), ClaimListener.ALLOW_CLAIMS, true);
        // Smaller than the claims around it, and below them.
        Region arena = new Region(UUID.randomUUID(), world.getUID(), true, "Arena", new Key("test", "arena"),
                Region.OWNER_ADMIN, new Box(50, 0, 5, 52, 5, 7), 0, 0L);
        core.putRegion(arena);
        core.setTag(arena.id(), ClaimListener.NO_CLAIMS, true);

        assertTrue(createBlocked(claim(1, STEVE, 40, 60)));
        assertTrue(core.actionBar().shown().getFirst().text().toString().contains("Arena"));
        assertFalse(createBlocked(claim(2, STEVE, 53, 60)));
        assertFalse(createBlocked(claim(3, null, 40, 60)));
        assertFalse(resizeBlocked(claim(4, STEVE, 40, 60), claim(4, STEVE, 45, 70)));
        assertTrue(resizeBlocked(claim(5, STEVE, 53, 60), claim(5, STEVE, 45, 60)));
    }

    @Test
    void aTaggedBaseRegionCountsByItsShapeNotItsBounds() {
        Region neighbour = base("Neighbour", 300, 400);
        Region closed = base("Closed", 200, 400);
        FakeWorldCore shaped = spy(core);
        doAnswer(call -> Optional.of(call.<Integer>getArgument(1) < 300 ? closed : neighbour))
                .when(shaped).baseRegion(any(), anyInt(), anyInt());
        shaped.setTag(closed.id(), ClaimListener.NO_CLAIMS, true);
        listener = new ClaimListener(shaped, settlements, claims::get, nextTick::add);

        assertFalse(createBlocked(claim(1, STEVE, 300, 320)));
        assertTrue(createBlocked(claim(2, STEVE, 299, 320)));
        assertFalse(resizeBlocked(claim(3, STEVE, 299, 320), claim(3, STEVE, 299, 330)));
    }

    private Region base(String name, int minX, int maxX) {
        Region region = new Region(UUID.randomUUID(), world.getUID(), false, name, new Key("worldcore", "wild"),
                Region.OWNER_WORLDCORE, new Box(minX, 0, 0, maxX, 255, 99), 0, 0L);
        core.putRegion(region);
        return region;
    }

    @Test
    void aClaimIsNotBlockedByItsOwnSettlement() {
        Claim claim = claim(1, STEVE, 200, 220);
        add(claim);

        assertFalse(resizeBlocked(claim, claim(1, STEVE, 195, 230)));
    }

    @Test
    void aClaimBecomesASettlementThatFollowsIt() {
        add(claim(1, STEVE, 200, 220));
        Region created = claimed().getFirst();
        assertEquals("Steve's Claim", created.name());
        assertEquals(SettlementType.PLAYER_CLAIM, core.settlementType(created));
        assertEquals(Optional.of(STEVE), core.landowner(created));
        assertEquals(new Box(200, 50, 0, 220, 319, 20), created.bounds());

        Claim resized = claim(1, STEVE, 200, 240);
        listener.onChange(new ClaimModifiedEvent(claims.get(1L), resized, player));
        claims.put(1L, resized);
        tick();
        assertEquals(created.id(), claimed().getFirst().id());
        assertEquals(240, claimed().getFirst().bounds().maxX());

        listener.onDelete(new ClaimDeletedEvent(resized));
        claims.clear();
        tick();
        assertEquals(List.of(), claimed());
    }

    @Test
    void aRefusedClaimGetsNoSettlement() {
        listener.onCreate(new ClaimCreatedEvent(claim(1, STEVE, 200, 220), player));
        tick();

        assertEquals(List.of(), claimed());
    }

    @Test
    void administrativeClaimsGetNoSettlement() {
        add(claim(1, null, 200, 220));

        assertEquals(List.of(), claimed());
    }

    @Test
    void keepsAnAdministratorsNameUntilTheClaimChangesHands() {
        Claim claim = claim(1, STEVE, 200, 220);
        add(claim);
        Region region = claimed().getFirst();
        namespace.saveSettlement(new SettlementSpec(region.id(), region.world(), "Port Steve", region.bounds(),
                SettlementType.PLAYER_CLAIM, STEVE));
        settlements.sync(1, claim);
        assertEquals("Port Steve", claimed().getFirst().name());

        listener.onTransfer(new ClaimTransferEvent(claim, ALEX));
        claims.put(1L, claim(1, ALEX, 200, 220));
        tick();
        assertEquals("Alex's Claim", claimed().getFirst().name());
        assertEquals(Optional.of(ALEX), core.landowner(claimed().getFirst()));
        assertEquals(region.id(), claimed().getFirst().id());
    }

    @Test
    void startupKeepsIdsAndCatchesUpWithMissedChanges() {
        add(claim(1, STEVE, 200, 220));
        UUID kept = claimed().getFirst().id(); // before the second, as equal names are listed by random id
        add(claim(2, STEVE, 300, 320));
        // Left by a server that stopped before the link was saved.
        namespace.saveSettlement(new SettlementSpec(null, world.getUID(), "Orphan", new Box(0, 0, 0, 1, 1, 1)));

        start();
        settlements.syncAll(List.of(claim(1, STEVE, 200, 220), claim(3, ALEX, 400, 420)), id -> true);

        assertEquals(List.of("Alex's Claim", "Steve's Claim"),
                claimed().stream().map(Region::name).sorted().toList());
        assertTrue(claimed().stream().anyMatch(region -> region.id().equals(kept)));
    }

    @Test
    void startupKeepsSettlementsInWorldsThatAreNotLoaded() {
        add(claim(1, STEVE, 200, 220));

        start();
        settlements.syncAll(List.of(), id -> false);

        assertEquals(1, claimed().size());
    }

    @Test
    void warnsAboutAClaimTooLargeForASettlement() {
        add(claim(1, STEVE, 200, 10_000));

        assertEquals(List.of(), claimed());
        verify(logger).warning(contains("Claim 1"));
    }
}
