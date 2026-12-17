package at.vystorm.insomnia.dream;


import Vystorm.vystorm_core.item.RewardPouch;
import Vystorm.vystorm_core.worlds.*;
import at.vystorm.insomnia.dream.world.DreamLayout;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;

import java.util.*;

/** Dream rewards and quests: queued and claimed rewards, quest offers, progress and endings. Server thread only. */
final class DreamRewards {
    private final DreamService s;

    DreamRewards(DreamService s) { this.s = s; }

    public RewardPouch.ClaimResult claim(Player player) {
        if (s.pouch == null) { s.tell(player, "dream.disabled"); return RewardPouch.ClaimResult.BUSY; }
        try {
            try { creditQuestEnding(player); }
            catch (RuntimeException failure) { s.plugin.getLogger().warning("Ending reward pending for " + player.getUniqueId() + ": " + failure.getMessage()); }
            int available = s.pouch.pending(player.getUniqueId());
            int delivered = 0;
            RewardPouch.ClaimResult result;
            do {
                result = s.pouch.claim(player);
                if (result != RewardPouch.ClaimResult.DELIVERED) break;
                delivered++;
            } while (delivered < available);
            if (delivered > 0) s.tell(player, "banked", "count", delivered, "left", s.pouch.pending(player.getUniqueId()));
            if (delivered == 0 || result != RewardPouch.ClaimResult.DELIVERED) s.tell(player, claimMessage(result));
            return result;
        } catch (RuntimeException failure) {
            s.plugin.getLogger().warning("Dream reward claim failed for " + player.getUniqueId() + ": " + failure.getMessage());
            s.tell(player, "dream.loot_recovery"); return RewardPouch.ClaimResult.RECOVERY_REQUIRED;
        }
    }

    public static String claimMessage(RewardPouch.ClaimResult result) {
        return switch (result) {
            case DELIVERED -> "dream.loot_delivered";
            case EMPTY -> "dream.loot_empty";
            case FULL -> "dream.loot_full";
            case BUSY -> "dream.loot_busy";
            case RECOVERY_REQUIRED -> "dream.loot_recovery";
        };
    }

    void queueReward(Player player, String claimId, String dungeon, DreamLayout.DungeonType type, int chapter, ItemStack[] items) {
        var materials = Arrays.stream(items).map(i -> new DreamQuestStore.Stack(i.getType().name(), i.getAmount())).toList();
        var earned = new DreamQuestStore.Earned(player.getUniqueId(), claimId, dungeon, type, chapter, materials);
        DreamService.PendingReward pending = new DreamService.PendingReward(player.getUniqueId(), claimId, dungeon, items, earned);
        DreamService.PendingReward queued = s.pendingRewards.putIfAbsent(claimId, pending);
        if (queued == null) credit(pending);
    }

    ItemStack[] parseRewards(String dungeon) {
        List<ItemStack> items = new ArrayList<>();
        for (String spec : s.config.dreamRewards(dungeon)) {
            String[] parts = spec.split(":", 2);
            Material material = Material.matchMaterial(parts[0].trim());
            int amount = parts.length == 2 ? parsePositive(parts[1], 1) : 1;
            if (material == null || material.isAir() || amount > material.getMaxStackSize()) continue;
            items.add(new ItemStack(material, amount));
        }
        return items.toArray(ItemStack[]::new);
    }

    void credit(DreamService.PendingReward reward) {
        try {
            if (reward.earned() != null) s.quests.enqueue(reward.earned());
            s.pouch.credit(reward.player(), reward.claimId(), reward.items());
            if (reward.earned() != null) s.quests.delivered(reward.earned());
            s.pendingRewards.remove(reward.claimId());
            s.warnedClaims.remove(reward.claimId());
            DreamService.DreamVisit visit = s.active.get(reward.player());
            if (visit != null && visit.sessionId.equals(reward.sessionId())) visit.claimed.add(reward.dungeon());
            Player questPlayer = Bukkit.getPlayer(reward.player());
            if (questPlayer != null && questPlayer.isOnline() && questAvailable(questPlayer)) {
                if (reward.earned() != null && reward.earned().chapter() >= 0) showQuest(questPlayer);
                try { creditQuestEnding(questPlayer); }
                catch (RuntimeException failure) { s.plugin.getLogger().warning("Ending reward awaiting retry for " + reward.player()); }
            }
            Player player = Bukkit.getPlayer(reward.player());
            if (player != null && player.isOnline()) {
                if (reward.dungeon().equals("weekly")) s.tell(player, "weekly.reward");
                else {
                    String name = s.config.message(player, "dream.name_" + reward.dungeon().replace('-', '_'));
                    String items = java.util.Arrays.stream(reward.items()).map(i -> i.getAmount() + "× " + i.getType().name())
                            .collect(java.util.stream.Collectors.joining(", "));
                    s.tell(player, "dream.loot_pouched", "dungeon", name + " (" + items + ")");
                }
            }
        } catch (RuntimeException failure) {
            if (s.warnedClaims.add(reward.claimId())) s.plugin.getLogger().warning("Dream reward credit will retry for " + reward.player() + " (" + reward.claimId() + "): " + failure.getMessage());
        }
    }

    static int parsePositive(String raw, int fallback) { try { return Math.max(1, Integer.parseInt(raw)); } catch (NumberFormatException ignored) { return fallback; } }

    boolean questAvailable(Player player) {
        return s.quests != null && s.config.dreamQuestsEnabled() && player.hasPermission("insomnia.dream.quest");
    }

    public List<String> questActions(Player player) {
        if (!s.config.dreamEnabled() || !questAvailable(player)) return List.of();
        var state = s.quests.progress(player.getUniqueId());
        return state.actions().stream().filter(action -> {
            DreamLayout.DungeonType needed = switch (action) {
                case "start" -> state.required();
                case "mercy" -> DreamLayout.DungeonType.CLOUD_RUINS;
                case "courage" -> DreamLayout.DungeonType.NIGHTMARE_KEEP;
                case "restore", "master" -> state.path() == DreamQuestStore.Path.MERCY
                        ? DreamLayout.DungeonType.NIGHTMARE_KEEP : DreamLayout.DungeonType.CLOUD_RUINS;
                default -> null;
            };
            return needed == null || s.generator.layout().dungeons().stream().anyMatch(d -> d.type() == needed);
        }).toList();
    }

    public List<String> questLines(Player player) {
        var state = s.quests.progress(player.getUniqueId());
        if (state.finished()) return List.of(s.config.message(player, "quest.ending_" + state.ending()), s.config.message(player, "quest.reward"));
        if (state.required() != null && s.generator.layout().dungeons().stream().noneMatch(d -> d.type() == state.required()))
            return List.of(s.config.message(player, "site_absent"));
        if (!state.active()) return List.of(s.config.message(player, "quest.paused"));
        String chapter = s.config.message(player, "quest.chapter_" + state.stage());
        if (state.required() == null) return List.of(chapter);
        String dungeon = s.config.messages().text(player, "dream.name_" + state.required().name().toLowerCase(Locale.ROOT));
        return List.of(chapter, s.config.message(player, "quest.objective", "dungeon", dungeon));
    }

    /** Choices change only the persisted campaign, never inventory or the active visit snapshot. */
    public void quest(Player player, String action) {
        if (!s.config.dreamQuestsEnabled()) { s.tell(player, at.vystorm.insomnia.command.InsomniaCommand.OFF); return; }
        if (!s.config.dreamEnabled()) { s.needs(player, "dream.enabled"); return; }
        if (!questAvailable(player)) { s.tell(player, "quest.unavailable"); return; }
        try {
            String selected=action==null?"status":action.toLowerCase(Locale.ROOT);
            if (!s.questActions(player).contains(selected)) {
                s.tell(player, "qol.quest_invalid", "actions", String.join(", ", s.questActions(player).stream()
                        .map(id -> s.config.messages().plain(player, "commands.dream.values." + id)).toList()));
                showQuest(player);
                return;
            }
            switch(selected) {
                case "start" -> s.quests.setActive(player.getUniqueId(),true);
                case "pause" -> s.quests.setActive(player.getUniqueId(),false);
                case "mercy", "courage", "restore", "master" -> {
                    var texts = s.config.messages();
                    at.vystorm.insomnia.ui.Confirmation.open(s.plugin, s.api, texts, player,
                            texts.plain(player, "qol.quest_confirm", "branch", texts.plain(player, "commands.dream.values." + selected)),
                            p -> p.isOnline() && p.hasPermission("insomnia.dream") && s.questActions(p).contains(selected),
                            p -> {
                                try {
                                    s.quests.choose(p.getUniqueId(), selected);
                                    showQuest(p);
                                } catch (RuntimeException failure) {
                                    s.tell(p, "dream.storage_unavailable");
                                }
                            }, this::showQuest);
                    return;
                }
                case "status" -> { }
                default -> { s.tell(player,"quest.usage"); return; }
            }
            creditQuestEnding(player);
            showQuest(player);
        } catch(RuntimeException failure) {
            s.plugin.getLogger().warning("Dream quest storage unavailable: "+failure.getMessage());
            s.tell(player,"dream.storage_unavailable");
        }
    }

    void showQuest(Player player) {
        s.questLines(player).forEach(player::sendMessage);
    }

    private void creditQuestEnding(Player player) {
        if(!questAvailable(player) || s.pouch==null)return;
        var state=s.quests.progress(player.getUniqueId());
        if(!state.finished())return;
        List<ItemStack> rewards=new ArrayList<>();
        for(String spec:s.config.dreamQuestRewards(state.ending())) {
            String[] parts=spec.split(":",2);Material material=Material.matchMaterial(parts[0].trim());
            int amount=parts.length==2?parsePositive(parts[1],1):1;
            if(material==null || material.isAir() || !material.isItem() || amount>material.getMaxStackSize())
                throw new IllegalArgumentException("Invalid dream quest reward: "+spec);
            rewards.add(new ItemStack(material,amount));
        }
        if(rewards.isEmpty() || rewards.size()>36)throw new IllegalArgumentException("Dream quest reward count must be 1..36");
        s.pouch.credit(player.getUniqueId(),DreamQuestStore.rewardId(player.getUniqueId()),rewards.toArray(ItemStack[]::new));
    }
}
