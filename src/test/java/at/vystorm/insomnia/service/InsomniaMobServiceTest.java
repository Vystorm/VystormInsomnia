package at.vystorm.insomnia.service;

import at.vystorm.insomnia.InsomniaFlags.Key;

import at.vystorm.insomnia.config.InsomniaConfig;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class InsomniaMobServiceTest {
    @Test void spawnDenialUsesTheCandidateLocation() {
        var config = mock(InsomniaConfig.class);
        var tiers = new YamlConfiguration();
        tiers.set("tiers.1.entities", List.of("ZOMBIE"));
        when(config.mobTiers()).thenReturn(tiers.getConfigurationSection("tiers"));
        when(config.maxMobsGlobal()).thenReturn(5);
        when(config.maxMobsPerPlayer()).thenReturn(1);
        var service = org.mockito.Mockito.spy(new InsomniaMobService(null, config,
                at.vystorm.insomnia.testutil.TestCore.bridge(), null, null, null));
        var owner = mock(org.bukkit.entity.Player.class);
        var spot = new org.bukkit.Location(null, 20, 64, 20);
        org.mockito.Mockito.doReturn(spot).when(service).spawnLocation(owner);
        when(config.deniedAt(Key.INSOMNIA_MOBS, spot)).thenReturn(true);
        org.junit.jupiter.api.Assertions.assertFalse(service.spawn(owner, 1, 0L));
        org.mockito.Mockito.verify(config).deniedAt(Key.INSOMNIA_MOBS, spot);
        org.mockito.Mockito.verify(owner, org.mockito.Mockito.never()).getWorld();
    }

    @Test void pluginMobReferencesAreKeptPerTier() throws Exception {
        YamlConfiguration tiers = new YamlConfiguration();
        tiers.set("tiers.1.entities", List.of("ZOMBIE", "mythic:NightStalker", " MythicMobs:Dreadling ", "vystorm:SHADE"));
        tiers.set("tiers.2.min_fatigue", 90.0);
        tiers.set("tiers.2.entities", List.of("mythic:SleepWraith"));
        tiers.set("tiers.2.mob_level", 7);
        tiers.set("tiers.3.min_fatigue", 99.0);
        tiers.set("tiers.3.entities", List.of("othermod:Thing", "mythic:"));
        InsomniaConfig config = mock(InsomniaConfig.class);
        when(config.mobTiers()).thenReturn(tiers.getConfigurationSection("tiers"));
        InsomniaMobService service = new InsomniaMobService(null, config, at.vystorm.insomnia.testutil.TestCore.bridge(), null, null, null);

        // tier 3 has only unknown entries and is skipped; a tier with only plugin mobs is kept
        assertEquals(List.of(1, 2), service.tierIds());
        InsomniaMobService.Tier first = tierFor(service, 75.0);
        assertEquals(List.of(org.bukkit.entity.EntityType.ZOMBIE), first.types());
        assertEquals(List.of("mythic:NightStalker", "MythicMobs:Dreadling", "vystorm:SHADE"), first.customMobs());
        assertEquals(1, first.mobLevel());
        InsomniaMobService.Tier second = tierFor(service, 95.0);
        assertEquals(List.of(), second.types());
        assertEquals(7, second.mobLevel());
        org.junit.jupiter.api.Assertions.assertTrue(service.warnings().stream().anyMatch(w -> w.contains("othermod:Thing")));
    }

    @Test void pluginMobPrefixes() {
        org.junit.jupiter.api.Assertions.assertTrue(InsomniaMobService.customMobRef("mythic:A"));
        org.junit.jupiter.api.Assertions.assertTrue(InsomniaMobService.customMobRef("MYTHICMOBS:A"));
        org.junit.jupiter.api.Assertions.assertTrue(InsomniaMobService.customMobRef("vystorm:a_b"));
        org.junit.jupiter.api.Assertions.assertFalse(InsomniaMobService.customMobRef("ZOMBIE"));
        org.junit.jupiter.api.Assertions.assertFalse(InsomniaMobService.customMobRef("minecraft:zombie"));
        org.junit.jupiter.api.Assertions.assertFalse(InsomniaMobService.customMobRef("mythic:"));
        org.junit.jupiter.api.Assertions.assertFalse(InsomniaMobService.customMobRef(null));
    }

    @Test void missingMythicMobsSkipsAPluginOnlyTier() {
        var config = mock(InsomniaConfig.class);
        var tiers = new YamlConfiguration();
        tiers.set("tiers.1.entities", List.of("mythic:NightStalker"));
        when(config.mobTiers()).thenReturn(tiers.getConfigurationSection("tiers"));
        when(config.maxMobsGlobal()).thenReturn(5);
        when(config.maxMobsPerPlayer()).thenReturn(1);
        var service = org.mockito.Mockito.spy(new InsomniaMobService(null, config,
                at.vystorm.insomnia.testutil.TestCore.bridge(), null, null, null));
        var owner = mock(org.bukkit.entity.Player.class);
        when(owner.getUniqueId()).thenReturn(java.util.UUID.randomUUID());
        var spot = new org.bukkit.Location(null, 20, 64, 20);
        org.mockito.Mockito.doReturn(spot).when(service).spawnLocation(owner);
        // neither MythicMobs nor Vystorm Mobs is installed: nothing spawns, and no vanilla mob takes its place
        org.junit.jupiter.api.Assertions.assertFalse(service.spawn(owner, 1, 0L));
        org.mockito.Mockito.verify(owner, org.mockito.Mockito.never()).getWorld();
        assertEquals(MobSpawning.Custom.NONE, service.spawning().spawnCustom("mythic:NightStalker", spot, 1));
    }

    @Test
    void reloadSortsTiersAndNormalizesConfiguredDropBounds() throws Exception {
        YamlConfiguration tiers = new YamlConfiguration();
        tiers.set("tiers.1.enabled", false);
        tiers.set("tiers.1.entities", List.of("ZOMBIE"));
        tiers.set("tiers.10.min_fatigue", 90.0);
        tiers.set("tiers.10.entities", List.of("ZOMBIE"));
        tiers.set("tiers.10.drops.invalid.chance", 5.0);
        tiers.set("tiers.10.drops.invalid.material", "IRON_INGOT");
        tiers.set("tiers.10.drops.invalid.min", -4);
        tiers.set("tiers.10.drops.invalid.max", 0);
        tiers.set("tiers.2.min_fatigue", 70.0);
        tiers.set("tiers.2.entities", List.of("SKELETON"));
        InsomniaConfig config = mock(InsomniaConfig.class);
        when(config.mobTiers()).thenReturn(tiers.getConfigurationSection("tiers"));
        InsomniaMobService service = new InsomniaMobService(null, config, at.vystorm.insomnia.testutil.TestCore.bridge(), null, null, null);

        assertEquals(List.of(2, 10), service.tierIds());
        InsomniaMobService.Tier highest = tierFor(service, 95.0);
        InsomniaMobService.DropDefinition drop = highest.drops().getFirst();
        assertEquals(10, highest.id());
        assertEquals(1.0, drop.chance());
        assertEquals(1, drop.min());
        assertEquals(1, drop.max());
        org.junit.jupiter.api.Assertions.assertNull(tierFor(service, -1.0));
        assertEquals(2, tierFor(service, 89.9).id());
    }

    @Test
    void skippedMobEntriesAreReportedAsWarnings() {
        YamlConfiguration tiers = new YamlConfiguration();
        tiers.set("tiers.1.entities", List.of("ZOMBIE", "NOT_A_MOB"));
        tiers.set("tiers.1.drops.bad.material", "NOPE");
        tiers.set("tiers.x.entities", List.of("ZOMBIE"));
        tiers.set("tiers.2.entities", List.of("UNKNOWN"));
        InsomniaConfig config = mock(InsomniaConfig.class);
        when(config.mobTiers()).thenReturn(tiers.getConfigurationSection("tiers"));
        InsomniaMobService service = new InsomniaMobService(null, config, at.vystorm.insomnia.testutil.TestCore.bridge(), null, null, null);

        assertEquals(List.of(1), service.tierIds());
        String warnings = String.join("\n", service.warnings());
        org.junit.jupiter.api.Assertions.assertTrue(warnings.contains("NOT_A_MOB"), warnings);
        org.junit.jupiter.api.Assertions.assertTrue(warnings.contains("NOPE"), warnings);
        org.junit.jupiter.api.Assertions.assertTrue(warnings.contains("'x'"), warnings);
        org.junit.jupiter.api.Assertions.assertTrue(warnings.contains("tier 2 has no valid entities"), warnings);
    }

    @Test
    void taggedButUntrackedMobsAreOrphans() {
        InsomniaConfig config = mock(InsomniaConfig.class);
        at.vystorm.insomnia.core.CoreBridge core = mock(at.vystorm.insomnia.core.CoreBridge.class);
        InsomniaMobService service = new InsomniaMobService(null, config, core, null, null, null);
        org.bukkit.entity.Zombie tagged = mock(org.bukkit.entity.Zombie.class);
        when(tagged.getUniqueId()).thenReturn(java.util.UUID.randomUUID());
        when(core.getNbt(tagged, "insomnia_mob")).thenReturn("true");
        org.bukkit.entity.Zombie plain = mock(org.bukkit.entity.Zombie.class);
        when(plain.getUniqueId()).thenReturn(java.util.UUID.randomUUID());

        org.junit.jupiter.api.Assertions.assertTrue(service.isOrphan(tagged));
        org.junit.jupiter.api.Assertions.assertFalse(service.isOrphan(plain));
    }

    private static InsomniaMobService.Tier tierFor(InsomniaMobService service, double fatigue) throws Exception {
        Method method = InsomniaMobService.class.getDeclaredMethod("tierFor", double.class);
        method.setAccessible(true);
        return (InsomniaMobService.Tier) method.invoke(service, fatigue);
    }
}
