package at.esoren.vystormpaddock;

import java.util.EnumMap;
import java.util.Locale;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.lang.Lang;
import Vystorm.vystorm_core.region.AreaFlag;
import org.bukkit.plugin.Plugin;

interface PaddockFlags {
    enum Key {
        ANIMAL_PROTECTION, ENVIRONMENT_PROTECTION, AUTO_CLAIM, CLAIM_FOALS, STABLE_STORE,
        STABLE_SUMMON, CALL_ANIMAL, HORSE_RACES, HORSE_TRAINING, RACE_BETTING;

        String id() { return name().toLowerCase(Locale.ROOT).replace('_', '-'); }
    }

    PaddockFlags NONE = new PaddockFlags() {};
    default boolean allowed(Key key, Location at) { return true; }
    default boolean allowed(Key key, Player player, Location at) { return true; }
    default boolean allowedOrTell(Key key, Player player, Location at) { return true; }

    static PaddockFlags create(boolean available, Plugin plugin, API core, Lang lang) {
        return available ? new Registered(plugin, core, lang) : NONE;
    }

    final class Registered implements PaddockFlags {
        private final EnumMap<Key, AreaFlag> flags = new EnumMap<>(Key.class);

        private Registered(Plugin plugin, API core, Lang lang) {
            var registry = core.area().flags();
            for (Key key : Key.values()) {
                var kind = switch (key) {
                    case ENVIRONMENT_PROTECTION, CLAIM_FOALS -> AreaFlag.Kind.WORLD;
                    default -> AreaFlag.Kind.PLAYER;
                };
                String label = "area-flag." + key.id();
                flags.put(key, registry.register(plugin, key.id(), kind, lang.ref(label), lang.ref(label + "-desc")));
            }
        }

        @Override public boolean allowed(Key key, Location at) { return flags.get(key).allowed(at); }
        @Override public boolean allowed(Key key, Player player, Location at) { return flags.get(key).allowed(player, at); }
        @Override public boolean allowedOrTell(Key key, Player player, Location at) { return flags.get(key).allowedOrTell(player, at); }
    }
}
