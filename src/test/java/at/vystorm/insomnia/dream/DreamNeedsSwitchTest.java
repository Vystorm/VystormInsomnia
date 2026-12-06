package at.vystorm.insomnia.dream;

import at.vystorm.insomnia.InsomniaFlags.Key;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import at.vystorm.insomnia.SwitchDefaults;
import at.vystorm.insomnia.command.InsomniaCommand;
import at.vystorm.insomnia.config.InsomniaConfig;
import at.vystorm.insomnia.service.FatigueService;
import java.util.HashMap;
import java.util.UUID;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 0.31.1: a dream command whose own switch is on but whose base switch is off names that base switch. */
class DreamNeedsSwitchTest {
    @Test void deniedDayNapLeavesVanillaBedResult() throws Exception {
        var api = mock(Vystorm.vystorm_core.API.class, RETURNS_DEEP_STUBS);
        field("api", api);
        var bed = mock(org.bukkit.block.Block.class);
        var at = new org.bukkit.Location(null, 3, 65, 4);
        var world = mock(org.bukkit.World.class);
        when(world.getEnvironment()).thenReturn(org.bukkit.World.Environment.NORMAL);
        when(bed.getWorld()).thenReturn(world);
        when(bed.getLocation()).thenReturn(at);
        doReturn(true).when(service).safeDayBed(bed);
        when(api.area().regions().flag(at, "interact", true)).thenReturn(true);
        when(config.daytimeBedSleepEnabled()).thenReturn(true);
        when(config.deniedOrTell(Key.DAY_NAPS, player, at)).thenReturn(true);
        var event = mock(org.bukkit.event.player.PlayerBedEnterEvent.class);
        when(event.getPlayer()).thenReturn(player);
        when(event.getBed()).thenReturn(bed);
        when(event.getBedEnterResult()).thenReturn(org.bukkit.event.player.PlayerBedEnterEvent.BedEnterResult.NOT_POSSIBLE_NOW);
        service.onBedEnter(event);
        verify(config).deniedOrTell(Key.DAY_NAPS, player, at);
        verify(event, never()).setUseBed(any());
        assertFalse(service.napping(player.getUniqueId()));
    }

    @Test void deniedDreamLeavesSleeperAndVisitUntouched() throws Exception {
        var api = mock(Vystorm.vystorm_core.API.class, RETURNS_DEEP_STUBS);
        field("api", api);
        field("activity", mock(at.vystorm.insomnia.service.ActivityService.class));
        var world = mock(org.bukkit.World.class);
        when(player.getWorld()).thenReturn(world);
        when(world.getEnvironment()).thenReturn(org.bukkit.World.Environment.NORMAL);
        when(player.getGameMode()).thenReturn(org.bukkit.GameMode.SURVIVAL);
        var bed = new org.bukkit.Location(world, 15.5, 64, 5.5);
        doReturn(bed.clone().add(0, 1, 0)).when(service).nearbySafeBed(player);
        when(config.deniedOrTell(Key.DREAM_WORLD, player, bed)).thenReturn(true);
        service.enter(player);
        verify(config).deniedOrTell(Key.DREAM_WORLD, player, bed);
        verify(player, never()).wakeup(false);
        verify(api.worldGenerator().worlds().visits(), never()).enter(any(), anyString(), any());
    }

    private DreamService service;
    private InsomniaConfig config;
    private Player player;
    private FatigueService fatigue;

    @BeforeEach
    void setUp() throws Exception {
        service = mock(DreamService.class, CALLS_REAL_METHODS);
        config = SwitchDefaults.on(mock(InsomniaConfig.class));
        when(config.fatigueEnabled()).thenReturn(true);
        when(config.dreamEnabled()).thenReturn(true);
        when(config.dreamQuestsEnabled()).thenReturn(true);
        when(config.dreamWeeklyEnabled()).thenReturn(true);
        when(config.message(any(), anyString(), any(Object[].class))).thenAnswer(i -> i.getArgument(1));
        when(config.needs(any(), anyString())).thenAnswer(i -> "needs " + i.getArgument(1));
        fatigue = mock(FatigueService.class);
        Plugin plugin = mock(Plugin.class);
        when(plugin.getConfig()).thenReturn(new YamlConfiguration());
        player = mock(Player.class);
        UUID id = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(id);
        when(fatigue.ready(id)).thenReturn(true);
        field("config", config);
        field("fatigue", fatigue);
        field("plugin", plugin);
        field("active", new HashMap<>());
        field("naps", new HashMap<>());
        field("enabled", true);
    }

    @Test void companionListsRespectVisibilityMembershipAndInvitationExpiry() throws Exception {
        var server = at.vystorm.insomnia.testutil.TestServer.fresh();
        var group = new DreamCompanions();
        field("companions", group);
        var active = new HashMap<UUID, Object>();
        active.put(player.getUniqueId(), null);
        long now = System.currentTimeMillis();
        for (String name : java.util.List.of("Visible", "Hidden", "Busy", "Expired")) {
            Player other = mock(Player.class);
            UUID id = UUID.randomUUID();
            when(other.getName()).thenReturn(name);
            when(server.getPlayer(id)).thenReturn(other);
            when(player.canSee(other)).thenReturn(!name.equals("Hidden"));
            active.put(id, null);
            if (name.equals("Busy")) {
                var host = UUID.randomUUID();
                group.invite(host, id, now, 100000, 3);
                group.accept(id, host, now, 3);
            } else group.invite(id, player.getUniqueId(), name.equals("Expired") ? 0 : now, 100000, 3);
        }
        field("active", active);
        assertEquals(java.util.List.of("Expired", "Visible"), service.companionNames(player, false));
        assertEquals(java.util.List.of("Visible"), service.companionNames(player, true));
    }

    @Test void missingDungeonsCannotStartCampaign() throws Exception {
        when(player.hasPermission("insomnia.dream.quest")).thenReturn(true);
        var quests = new DreamQuestStoreTest.Memory().open();
        field("quests", quests);
        field("generator", new at.vystorm.insomnia.dream.world.DreamWorldGenerator(42, 0, false, 0, 0, 0, false));
        assertEquals(java.util.List.of("status"), service.questActions(player));
        assertEquals(java.util.List.of("site_absent"), service.questLines(player));
        org.junit.jupiter.api.Assertions.assertFalse(service.hasKeep());
    }

    @Test void branchIsOnlySavedAfterConfirmationAndRevalidatedAtClickTime() throws Exception {
        var api = mock(Vystorm.vystorm_core.API.class, RETURNS_DEEP_STUBS);
        var texts = mock(at.vystorm.insomnia.ui.Messages.class);
        when(config.messages()).thenReturn(texts);
        when(texts.plain(any(), anyString(), any(Object[].class))).thenAnswer(i -> i.getArgument(1));
        when(player.hasPermission("insomnia.dream.quest")).thenReturn(true);
        when(player.hasPermission("insomnia.dream")).thenReturn(true);
        when(player.isOnline()).thenReturn(true);
        var quests = new DreamQuestStoreTest.Memory().open();
        UUID id = player.getUniqueId();
        quests.setActive(id, true);
        quests.complete(id, at.vystorm.insomnia.dream.world.DreamLayout.DungeonType.CRYSTAL_VAULT);
        field("api", api);
        field("quests", quests);
        field("generator", new at.vystorm.insomnia.dream.world.DreamWorldGenerator(42));
        service.quest(player, "restore");
        verify(player).sendMessage("qol.quest_invalid");
        service.quest(player, "mercy");
        assertEquals(1, quests.progress(id).stage());
        var confirm = org.mockito.ArgumentCaptor.forClass(Runnable.class);
        var cancel = org.mockito.ArgumentCaptor.forClass(Runnable.class);
        verify(api.dialogs()).confirm(any(), eq(player), any(), any(), confirm.capture(), cancel.capture(), any());
        cancel.getValue().run();
        assertEquals(1, quests.progress(id).stage());
        quests.setActive(id, false);
        confirm.getValue().run();
        assertEquals(1, quests.progress(id).stage());
        quests.setActive(id, true);
        confirm.getValue().run();
        assertEquals(DreamQuestStore.Path.MERCY, quests.progress(id).path());
    }

    private void field(String name, Object value) throws Exception {
        var field = DreamService.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(service, value);
    }

    @Test void givenDreamOff_whenQuestWeeklyInviteOrJoin_thenTheAnswerNamesTheDreamSwitch() {
        when(config.dreamEnabled()).thenReturn(false);
        service.quest(player, "status");
        service.weekly(player);
        service.invite(player, "Alex");
        service.join(player, "Alex");
        verify(player, times(4)).sendMessage("needs dream.enabled");
        verify(player, never()).sendMessage(InsomniaCommand.OFF);
    }

    @Test void givenTheirOwnSwitchOff_whenQuestOrWeekly_thenThePlainOffMessageStays() {
        when(config.dreamEnabled()).thenReturn(false);
        when(config.dreamQuestsEnabled()).thenReturn(false);
        when(config.dreamWeeklyEnabled()).thenReturn(false);
        service.quest(player, "status");
        service.weekly(player);
        verify(player, times(2)).sendMessage(InsomniaCommand.OFF);
    }

    @Test void givenFatigueOff_whenTooAwakeToDream_thenTheAnswerNamesTheFatigueSwitch() {
        when(config.fatigueEnabled()).thenReturn(false);
        when(config.dreamMinimumFatigue()).thenReturn(40.0);
        when(fatigue.fatigue(player.getUniqueId())).thenReturn(10.0);
        service.enter(player);
        verify(player).sendMessage("needs fatigue.enabled");
    }
}
