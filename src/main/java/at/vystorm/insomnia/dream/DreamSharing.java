package at.vystorm.insomnia.dream;


import Vystorm.vystorm_core.worlds.*;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;

import java.util.*;

/** Shared dreams: invitations, joining a companion's dream and the bonds that end with it. Server thread only. */
final class DreamSharing {
    private final DreamService s;

    DreamSharing(DreamService s) { this.s = s; }

    /** The host or one of their companions (null-safe for services built without the constructor in tests). */
    boolean shares(UUID host, UUID player) {
        DreamCompanions c = s.companions;
        return c == null ? host != null && host.equals(player) : c.shares(host, player);
    }

    private boolean companionsEnabled() { return s.plugin.getConfig().getBoolean("dream.companions.enabled", true); }

    private int maxCompanions() { return Math.clamp(s.plugin.getConfig().getInt("dream.companions.max", 3), 1, 8); }

    public List<String> companionNames(Player viewer, boolean joining) {
        UUID id = viewer.getUniqueId();
        if (!s.config.dreamEnabled() || !companionsEnabled() || !s.active.containsKey(id)) return List.of();
        var candidates = joining ? s.companions.invitesFor(id, System.currentTimeMillis()) : s.active.keySet();
        return candidates.stream().filter(s.active::containsKey)
                .filter(other -> (joining ? s.companions.eligibility(other, id, maxCompanions())
                        : s.companions.eligibility(id, other, maxCompanions())).equals("ok"))
                .map(Bukkit::getPlayer).filter(java.util.Objects::nonNull).filter(viewer::canSee)
                .map(Player::getName).sorted(String.CASE_INSENSITIVE_ORDER).toList();
    }

    /** {@code /dream invite <player>}: the inviter and the target must both be in the dream. */
    public void invite(Player host, String name) {
        if (!companionsEnabled()) { s.tell(host, at.vystorm.insomnia.command.InsomniaCommand.OFF); return; }
        if (!s.config.dreamEnabled()) { s.needs(host, "dream.enabled"); return; }
        if (!s.active.containsKey(host.getUniqueId())) { s.tell(host, "companion.not-dreaming"); return; }
        Player target = name == null ? null : Bukkit.getPlayerExact(name);
        if (target == null || !s.active.containsKey(target.getUniqueId()) || !host.canSee(target)) { s.tell(host, "companion.target-not-dreaming", "player", name == null ? "?" : name); return; }
        if (!s.api.settings().prefs().bool(s.plugin, target, "dream_invites", true)) { s.tell(host, "invite_muted"); return; }
        String result = s.companions.invite(host.getUniqueId(), target.getUniqueId(), System.currentTimeMillis(), 60_000L, maxCompanions());
        if (result.equals("pending")) { s.tell(host, "companion.invited", "player", target.getName()); return; }
        if (!result.equals("ok")) { s.tell(host, "companion.error-" + result, "player", target.getName(), "max", maxCompanions()); return; }
        s.tell(host, "companion.invited", "player", target.getName());
        s.api.compat().platform().sendMessage(target, net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.legacySection()
                .deserialize(s.config.message(target, "companion.invitation", "player", host.getName()))
                .clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/dream join " + host.getName())));
    }

    /** {@code /dream join [player]}: accepts an invitation (the newest one without a name). */
    public void join(Player player, String name) {
        if (!companionsEnabled()) { s.tell(player, at.vystorm.insomnia.command.InsomniaCommand.OFF); return; }
        if (!s.config.dreamEnabled()) { s.needs(player, "dream.enabled"); return; }
        long now = System.currentTimeMillis();
        UUID host;
        if (name == null || name.isBlank()) {
            List<UUID> open = s.companions.invitesFor(player.getUniqueId(), now);
            host = open.isEmpty() ? null : open.getFirst();
        } else {
            Player p = Bukkit.getPlayerExact(name);
            host = p == null ? null : p.getUniqueId();
        }
        if (host == null || !s.active.containsKey(host)) { s.tell(player, "companion.error-no-invite"); return; }
        String result = s.companions.accept(player.getUniqueId(), host, now, maxCompanions());
        Player hostPlayer = Bukkit.getPlayer(host);
        if (!result.equals("ok")) { s.tell(player, "companion.error-" + result, "player", hostPlayer == null ? "?" : hostPlayer.getName(), "max", maxCompanions()); return; }
        DreamService.DreamVisit personal = s.active.get(player.getUniqueId());
        if (personal != null && personal.nightmareStarted && !personal.nightmareDone) {
            for (UUID mobId : List.copyOf(personal.mobs)) {
                Entity mob = Bukkit.getEntity(mobId);
                if (mob != null) s.removeMob(mob);
            }
            personal.mobs.clear();
            personal.nightmareStarted = false;
        }
        DreamService.DreamVisit visit = s.active.get(host);
        if (visit != null) for (UUID mob : visit.mobs) { Entity e = Bukkit.getEntity(mob); if (e != null) player.showEntity(s.plugin, e); }
        s.tell(player, "companion.joined", "player", hostPlayer == null ? "?" : hostPlayer.getName());
        if (hostPlayer != null) s.tell(hostPlayer, "companion.joined-host", "player", player.getName());
    }

    /** {@code /dream leave}: ends your shared dream (as companion or host); your own dream goes on. */
    public void leaveShared(Player player) {
        if (s.companions.hostOf(player.getUniqueId()).isEmpty() && s.companions.companionsOf(player.getUniqueId()).isEmpty()) { s.tell(player, s.companions.decline(player.getUniqueId()) ? "declined" : "companion.none"); return; }
        endBonds(player.getUniqueId());
    }

    /** Hides the host's wardens from former companions and tells both sides. */
    void endBonds(UUID id) {
        if (s.companions == null) return;
        for (Map.Entry<UUID, UUID> bond : s.companions.leave(id)) {
            UUID host = bond.getKey(), companion = bond.getValue();
            Player c = Bukkit.getPlayer(companion), h = Bukkit.getPlayer(host);
            DreamService.DreamVisit visit = s.active.get(host);
            if (visit != null && c != null) for (UUID mob : visit.mobs) { Entity e = Bukkit.getEntity(mob); if (e != null) c.hideEntity(s.plugin, e); }
            if (c != null) s.tell(c, "companion.ended", "player", h == null ? "?" : h.getName());
            if (h != null) s.tell(h, "companion.ended", "player", c == null ? "?" : c.getName());
        }
    }

    /** Names of the players sharing the viewer's dream, for {@code /dream} (empty when none). */
    public List<String> sharedWith(UUID id) {
        List<String> out = new ArrayList<>();
        s.companions.hostOf(id).map(Bukkit::getPlayer).ifPresent(p -> out.add(p.getName()));
        for (UUID c : s.companions.companionsOf(id)) { Player p = Bukkit.getPlayer(c); if (p != null) out.add(p.getName()); }
        return out;
    }
}
