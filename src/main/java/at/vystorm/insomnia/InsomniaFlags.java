package at.vystorm.insomnia;

import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.CoreApi;
import Vystorm.vystorm_core.lang.Lang;
import Vystorm.vystorm_core.region.AreaFlag;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.EnumMap;
import java.util.Locale;

public interface InsomniaFlags {
    enum Key {
        FATIGUE, HALLUCINATIONS, INSOMNIA_MOBS, MICROSLEEP, DAY_NAPS, DREAM_WORLD, REST_BONUS;

        public String id() { return name().toLowerCase(Locale.ROOT).replace('_', '-'); }
    }

    InsomniaFlags NONE = (key, player, at, tell) -> false;

    boolean denied(Key key, Player player, Location at, boolean tell);

    static InsomniaFlags register(API api, Plugin plugin, Lang lang) {
        if (!CoreApi.has(CoreApi.Capability.AREA_FLAGS)) return NONE;
        return Registered.create(api, plugin, lang);
    }

    final class Registered {
        private Registered() {}

        private static InsomniaFlags create(API api, Plugin plugin, Lang lang) {
            var registry = api.area().flags();
            var handles = new EnumMap<Key, AreaFlag>(Key.class);
            for (Key key : Key.values()) {
                String label = "area-flag." + key.id();
                var kind = key == Key.INSOMNIA_MOBS ? AreaFlag.Kind.WORLD : AreaFlag.Kind.PLAYER;
                handles.put(key, registry.register(plugin, key.id(), kind, lang.ref(label), lang.ref(label + "-desc")));
            }
            return (key, player, at, tell) -> {
                AreaFlag flag = handles.get(key);
                if (key == Key.INSOMNIA_MOBS) return !flag.allowed(at);
                return tell ? !flag.allowedOrTell(player, at) : !flag.allowed(player, at);
            };
        }
    }
}
