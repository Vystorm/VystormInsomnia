package at.vystorm.insomnia.service;


import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;

import java.util.List;
import java.util.UUID;

/** Ends a microsleep and puts the player back: equipment, position and visibility, also after a crash. Server thread (Folia: the player's region thread). */
final class MicrosleepRestore {
    private final MicrosleepService m;

    MicrosleepRestore(MicrosleepService m) { this.m = m; }

    public void end(Player player, boolean restorePosition) {
        MicrosleepService.Session session = m.active.remove(player.getUniqueId());
        if (session == null) return;
        try {
            // Disconnect may already report offline. Keep the recovery snapshot for the next join.
            if (player.isOnline()) {
                boolean restored = restore(player, MicrosleepService.Snapshot.of(session), restorePosition);
                if (restored) player.getPersistentDataContainer().remove(MicrosleepService.SESSION_KEY);
                at.vystorm.insomnia.Threads.eachPlayer(other -> m.visibility.show(other, player)); // each on his own thread (Folia)
            }
        } catch (RuntimeException failure) { m.core.high("Microsleep recovery deferred for " + player.getName() + ": " + failure.getMessage()); }
        finally { removeEntities(session); }
    }

    /** Restoration token remains until game mode, flight and any requested return teleport succeeded. */
    private boolean restore(Player player, MicrosleepService.Snapshot snapshot, boolean position) {
        try { player.setSpectatorTarget(null); } catch (RuntimeException ignored) { }
        player.setGameMode(snapshot.gameMode());
        player.setAllowFlight(snapshot.allowFlight());
        if (snapshot.allowFlight()) player.setFlying(snapshot.flying());
        if (!position) return true;
        World world = Bukkit.getWorld(snapshot.world());
        if (world == null) {
            m.core.high("Microsleep return world unavailable for " + player.getName() + "; recovery snapshot retained");
            return false;
        }
        Location back = new Location(world, snapshot.x(), snapshot.y(), snapshot.z(), snapshot.yaw(), snapshot.pitch());
        if (!at.vystorm.insomnia.Threads.folia()) return player.teleport(back);
        // Folia has no direct teleport: through Core (the body stood where the player dozed off, nearly always in reach)
        m.core.api().compat().platform().teleportAsync(player, back).whenComplete((ok, failure) -> {
            if (failure != null || !Boolean.TRUE.equals(ok)) m.core.high("Microsleep return teleport failed for " + player.getName());
        });
        return true;
    }

    /** Reconnect/crash repair. A cancelled return is retried on the next join, never every tick. */
    public boolean restoreAfterCrash(Player player) {
        if (m.active.containsKey(player.getUniqueId())) return false;
        var pdc = player.getPersistentDataContainer();
        String raw = pdc.get(MicrosleepService.SESSION_KEY, PersistentDataType.STRING);
        m.recoveryGrace(player, raw);
        if (raw == null) return false;
        MicrosleepService.Snapshot snapshot = MicrosleepService.Snapshot.decode(raw);
        try {
            if (snapshot == null) {
                try { player.setSpectatorTarget(null); } catch (RuntimeException ignored) { }
                if (player.getGameMode() == GameMode.SPECTATOR) {
                    player.setGameMode(GameMode.SURVIVAL); player.setAllowFlight(false);
                }
                pdc.remove(MicrosleepService.SESSION_KEY);
                m.core.high("Corrupt microsleep session of " + player.getName() + " reset to survival");
                return true;
            }
            boolean restored = restore(player, snapshot, true);
            for (UUID id : List.of(snapshot.body(), snapshot.camera())) {
                Entity entity = Bukkit.getEntity(id);
                if (entity != null) at.vystorm.insomnia.Threads.on(entity, entity::remove);
            }
            if (restored) {
                pdc.remove(MicrosleepService.SESSION_KEY);
                m.core.mid("Restored " + player.getName() + " from an interrupted microsleep");
            }
        } catch (RuntimeException failure) { m.core.high("Microsleep recovery deferred for " + player.getName() + ": " + failure.getMessage()); }
        return true;
    }

    void removeEntities(MicrosleepService.Session session) {
        // on their own threads (Folia); they stand where the player dozed off
        ArmorStand body = session.body(), camera = session.camera();
        at.vystorm.insomnia.Threads.on(body, () -> { if (body.isValid()) body.remove(); });
        at.vystorm.insomnia.Threads.on(camera, () -> { if (camera.isValid()) camera.remove(); });
        m.bodyOwners.remove(session.body().getUniqueId());
    }
}
