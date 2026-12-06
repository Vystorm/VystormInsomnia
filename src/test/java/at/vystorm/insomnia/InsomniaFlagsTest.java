package at.vystorm.insomnia;

import Vystorm.vystorm_core.CoreApi;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class InsomniaFlagsTest {
    @Test void registeredHandlesUseTheCorrectLocationAndNoticeMode() {
        var api = mock(Vystorm.vystorm_core.API.class, RETURNS_DEEP_STUBS);
        var registry = api.area().flags();
        var plugin = mock(org.bukkit.plugin.Plugin.class);
        var lang = mock(Vystorm.vystorm_core.lang.Lang.class);
        when(lang.ref(anyString())).thenAnswer(i -> i.getArgument(0));
        var player = mock(org.bukkit.entity.Player.class);
        var at = new org.bukkit.Location(null, 2, 66, 8);
        try (var core = mockStatic(CoreApi.class)) {
            core.when(() -> CoreApi.has("area-flags")).thenReturn(true);
            var flags = InsomniaFlags.register(api, plugin, lang);
            for (var key : InsomniaFlags.Key.values()) {
                boolean world = key == InsomniaFlags.Key.INSOMNIA_MOBS;
                var kind = world ? Vystorm.vystorm_core.region.AreaFlag.Kind.WORLD : Vystorm.vystorm_core.region.AreaFlag.Kind.PLAYER;
                String label = "area-flag." + key.id();
                verify(registry).register(plugin, key.id(), kind, label, label + "-desc");
                var handle = registry.register(plugin, key.id(), kind, label, label + "-desc");
                assertTrue(flags.denied(key, player, at, false));
                if (world) {
                    verify(handle).allowed(at);
                } else {
                    verify(handle).allowed(player, at);
                    when(handle.allowedOrTell(player, at)).thenReturn(true);
                    assertFalse(flags.denied(key, player, at, true));
                    verify(handle).allowedOrTell(player, at);
                }
            }
        }
    }

    @Test void missingCapabilityNeedsNoAreaService() {
        try (var core = mockStatic(CoreApi.class)) {
            var flags = InsomniaFlags.register(null, null, null);
            core.verify(() -> CoreApi.has("area-flags"));
            assertSame(InsomniaFlags.NONE, flags);
            for (var key : InsomniaFlags.Key.values()) {
                assertFalse(flags.denied(key, null, null, false));
                assertFalse(flags.denied(key, null, null, true));
            }
        }
    }

    @Test void everyLanguageLabelsAndDescribesExactlyTheRegisteredFlags() throws Exception {
        var keys = new HashSet<String>();
        for (var flag : InsomniaFlags.Key.values()) {
            keys.add(flag.id());
            keys.add(flag.id() + "-desc");
        }
        try (var files = Files.list(Path.of("src/main/resources/lang"))) {
            for (var file : files.toList()) {
                var section = YamlConfiguration.loadConfiguration(file.toFile()).getConfigurationSection("area-flag");
                assertNotNull(section, file.toString());
                assertEquals(keys, section.getKeys(false), file.toString());
                for (String key : keys) assertFalse(section.getString(key, "").isBlank(), file + " " + key);
            }
        }
    }
}
