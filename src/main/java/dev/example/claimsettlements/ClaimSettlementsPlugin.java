package dev.example.claimsettlements;

import dev.example.worldcore.api.ApiVersion;
import dev.example.worldcore.api.WorldCore;
import me.ryanhamshire.GriefPrevention.DataStore;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import org.bukkit.plugin.java.JavaPlugin;

/** Connects GriefPrevention's claims with WorldCore's settlements. */
public final class ClaimSettlementsPlugin extends JavaPlugin {

    @Override
    public void onEnable() {
        WorldCore core = WorldCore.connectOrDisable(this, () -> WorldCore.connect(this, ApiVersion.CURRENT));
        if (core == null) {
            return;
        }
        // Another plugin may hold the namespace.
        ClaimSettlements settlements = WorldCore.connectOrDisable(this,
                () -> new ClaimSettlements(core, core.claim(this), getLogger()));
        if (settlements == null) {
            return;
        }

        DataStore claims = GriefPrevention.instance.dataStore;
        settlements.syncAll(claims.getClaims(), world -> getServer().getWorld(world) != null);
        getServer().getPluginManager().registerEvents(
                new ClaimListener(core, settlements, claims::getClaim,
                        task -> getServer().getScheduler().runTask(this, task)),
                this);
    }
}
