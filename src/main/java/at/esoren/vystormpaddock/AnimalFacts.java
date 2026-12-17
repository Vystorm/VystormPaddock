package at.esoren.vystormpaddock;

import java.util.Locale;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;

import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;

/** Facts about an animal entity for Paddock texts: its type and name, block coordinates, and attribute values. Read on the animal's thread. */
final class AnimalFacts {
    private AnimalFacts() {}

    /** Block coordinates "x y z" for death notices. */
    static String coords(Location at) { return at.getBlockX() + " " + at.getBlockY() + " " + at.getBlockZ(); }

    static String type(Entity entity) {
        String raw = entity.getType().name().toLowerCase(Locale.ROOT).replace('_', ' ');
        return Character.toUpperCase(raw.charAt(0)) + raw.substring(1);
    }

    static String name(Entity entity) {
        String custom = entity.getCustomName() == null ? null : net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(Vystorm.vystorm_core.compat.PlatformCompat.customName(entity));
        return custom != null && !custom.isBlank() ? custom : type(entity);
    }

    static double attribute(LivingEntity entity, Attribute attribute) {
        AttributeInstance instance = entity.getAttribute(attribute);
        return instance == null ? 0 : instance.getValue();
    }

    static double baseAttribute(LivingEntity entity, Attribute attribute) {
        AttributeInstance instance = entity.getAttribute(attribute);
        return instance == null ? 0 : instance.getBaseValue();
    }
}
