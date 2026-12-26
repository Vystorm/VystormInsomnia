package at.vystorm.insomnia.dream;

import Vystorm.vystorm_core.item.RewardPouch;
import at.vystorm.insomnia.config.InsomniaConfig;
import at.vystorm.insomnia.dream.world.DreamLayout;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Dream payouts: a reward is credited under one receipt, survives failures and is never handed out twice by this plugin. */
class DreamRewardsTest {
    private final DreamService service = mock(DreamService.class, CALLS_REAL_METHODS);
    private final RewardPouch pouch = mock(RewardPouch.class);
    private final InsomniaConfig config = mock(InsomniaConfig.class);
    private final DreamQuestStoreTest.Memory disk = new DreamQuestStoreTest.Memory();
    private final Player player = mock(Player.class);
    private final UUID id = UUID.randomUUID();

    DreamRewardsTest() throws Exception {
        Plugin plugin = mock(Plugin.class);
        when(plugin.getLogger()).thenReturn(java.util.logging.Logger.getAnonymousLogger());
        when(config.message(any(), anyString(), any(Object[].class))).thenAnswer(call -> call.getArgument(1));
        when(config.dreamQuestsEnabled()).thenReturn(true);
        when(player.getUniqueId()).thenReturn(id);
        when(player.isOnline()).thenReturn(true);
        set("config", config);
        set("api", at.vystorm.insomnia.testutil.TestCore.api());
        set("plugin", plugin);
        set("pouch", pouch);
        set("quests", disk.open());
        set("active", new HashMap<>());
        set("pendingEntries", new HashMap<>());
        set("naps", new HashMap<>());
        set("pendingRewards", java.util.Collections.synchronizedMap(new LinkedHashMap<>()));
        set("warnedClaims", ConcurrentHashMap.newKeySet());
    }

    private void set(String name, Object value) throws Exception {
        var field = DreamService.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(service, value);
    }

    private static ItemStack diamonds(int amount) {
        ItemStack item = mock(ItemStack.class);
        when(item.getType()).thenReturn(Material.DIAMOND);
        when(item.getAmount()).thenReturn(amount);
        return item;
    }

    private DreamQuestStore quests() throws Exception {
        var field = DreamService.class.getDeclaredField("quests");
        field.setAccessible(true);
        return (DreamQuestStore) field.get(service);
    }

    @Test void failedCreditStaysPendingAndIsPaidOnceOnRetryEvenWhenQueuedAgain() throws Exception {
        ItemStack[] items = {diamonds(2)};
        when(pouch.credit(eq(id), anyString(), any(ItemStack[].class))).thenThrow(new IllegalStateException("database down")).thenReturn(true);
        try (var bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getPlayer(id)).thenReturn(player);
            service.rewards().queueReward(player, "session-1:crystal-vault", "crystal-vault", DreamLayout.DungeonType.CRYSTAL_VAULT, -1, items);
            assertEquals(1, service.pendingRewards.size(), "a failed credit is kept for the retry");
            assertEquals(1, quests().pending().size(), "and written to the quest ledger, so a restart keeps it too");
            // the same dungeon finish reported again (double click, second kill event) must not queue a second payout
            service.rewards().queueReward(player, "session-1:crystal-vault", "crystal-vault", DreamLayout.DungeonType.CRYSTAL_VAULT, -1, items);
            verify(pouch, times(1)).credit(eq(id), anyString(), any(ItemStack[].class));
            service.tick(10_000L);
            service.tick(20_000L);
        }
        verify(pouch, times(2)).credit(id, "session-1:crystal-vault", items);
        assertTrue(service.pendingRewards.isEmpty());
        assertTrue(service.warnedClaims.isEmpty());
        assertTrue(disk.open().pending().isEmpty());
        verify(player).sendMessage("dream.loot_pouched");
    }

    @Test void restartAfterPouchCreditButBeforeLedgerUpdateRetriesTheSameReceipt() throws Exception {
        ItemStack[] items = {diamonds(1)};
        quests().setActive(id, true);
        when(pouch.credit(eq(id), anyString(), any(ItemStack[].class))).thenAnswer(call -> {
            disk.fail = true; // the pouch committed, then the quest ledger cannot be written
            return true;
        }).thenReturn(true);
        try (var bukkit = mockStatic(Bukkit.class)) {
            service.rewards().queueReward(player, "session-2:crystal-vault", "crystal-vault", DreamLayout.DungeonType.CRYSTAL_VAULT, 0, items);
        }
        assertEquals(0, disk.open().progress(id).stage(), "the chapter only advances with the ledger write");
        assertEquals(1, disk.open().pending().size());
        disk.fail = false;
        try (var bukkit = mockStatic(Bukkit.class)) { service.tick(10_000L); }
        // the second credit carries the first receipt: the pouch ignores a receipt it already holds
        verify(pouch, times(2)).credit(id, "session-2:crystal-vault", items);
        assertEquals(1, disk.open().progress(id).stage());
        assertTrue(disk.open().pending().isEmpty());
        assertTrue(service.pendingRewards.isEmpty());
    }

    @Test void claimTakesAtMostWhatWasPendingWhenItStarted() {
        when(pouch.pending(id)).thenReturn(2, 0);
        when(pouch.claim(player)).thenReturn(RewardPouch.ClaimResult.DELIVERED);
        assertEquals(RewardPouch.ClaimResult.DELIVERED, service.claim(player));
        verify(pouch, times(2)).claim(player);
        verify(player).sendMessage("banked");
        verify(player, never()).sendMessage("dream.loot_delivered");
    }

    @Test void brokenPouchReportsRecoveryAndDisabledRewardsReportOff() throws Exception {
        when(pouch.pending(id)).thenReturn(1);
        when(pouch.claim(player)).thenThrow(new IllegalStateException("ledger locked"));
        assertEquals(RewardPouch.ClaimResult.RECOVERY_REQUIRED, service.claim(player));
        verify(player).sendMessage("dream.loot_recovery");
        set("pouch", null);
        assertEquals(RewardPouch.ClaimResult.BUSY, service.claim(player));
        verify(player).sendMessage("dream.disabled");
    }

    @Test void brokenEndingRewardConfigNeverBlocksClaimingQueuedRewards() throws Exception {
        when(player.hasPermission("insomnia.dream.quest")).thenReturn(true);
        DreamQuestStore store = quests();
        store.setActive(id, true);
        assertTrue(store.complete(id, DreamLayout.DungeonType.CRYSTAL_VAULT));
        store.choose(id, "mercy");
        assertTrue(store.complete(id, DreamLayout.DungeonType.CLOUD_RUINS));
        store.choose(id, "restore");
        assertTrue(store.complete(id, DreamLayout.DungeonType.NIGHTMARE_KEEP));
        assertTrue(store.progress(id).finished());
        String ending = store.progress(id).ending();
        when(pouch.pending(id)).thenReturn(0);
        when(pouch.claim(player)).thenReturn(RewardPouch.ClaimResult.EMPTY);

        when(config.dreamQuestRewards(ending)).thenReturn(List.of("no_such_item:3"));
        assertEquals(RewardPouch.ClaimResult.EMPTY, service.claim(player), "a typo in the ending reward leaves normal claiming working");
        verify(pouch, never()).credit(any(), anyString(), any(ItemStack[].class));

        when(config.dreamQuestRewards(ending)).thenReturn(List.of());
        service.claim(player);
        verify(pouch, never()).credit(any(), anyString(), any(ItemStack[].class));
        verify(player, times(2)).sendMessage("dream.loot_empty");
    }
}
