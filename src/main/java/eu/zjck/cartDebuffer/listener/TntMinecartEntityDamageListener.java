package eu.zjck.cartDebuffer.listener;

import eu.zjck.cartDebuffer.CartDebuffer;
import eu.zjck.cartDebuffer.config.ConfigManager;
import eu.zjck.cartDebuffer.util.ExplosionMath;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.damage.DamageSource;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.minecart.ExplosiveMinecart;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.entity.EntityDamageEvent.DamageModifier;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.List;
import java.util.Locale;

public class TntMinecartEntityDamageListener implements Listener {

    private static final String MODE_MULTIPLIER = "multiplier";

    private final CartDebuffer plugin;

    public TntMinecartEntityDamageListener(CartDebuffer plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityDamage(EntityDamageEvent event) {
        ConfigManager cfg = plugin.getConfigManager();
        if (!cfg.isEntityDamageEnabled()) {
            return;
        }

        String activeMode = cfg.getEntityActiveMode();
        if (activeMode == null) {
            return;
        }

        if (event.getCause() != DamageCause.ENTITY_EXPLOSION
                && event.getCause() != DamageCause.BLOCK_EXPLOSION) {
            return;
        }

        Entity victim = event.getEntity();

        if (!(victim instanceof LivingEntity livingVictim)) {
            return;
        }

        if (cfg.isOnlyPlayers() && !(victim instanceof Player)) {
            return;
        }

        if (cfg.getDisabledWorlds().contains(victim.getWorld().getName())) {
            return;
        }

        DamageSource damageSource = event.getDamageSource();
        Entity causing = damageSource.getCausingEntity();
        Entity direct = damageSource.getDirectEntity();

        boolean fromMinecart = isExplosiveMinecart(causing) || isExplosiveMinecart(direct);
        if (!fromMinecart) {
            return;
        }

        Entity minecartEntity = isExplosiveMinecart(direct) ? direct : causing;
        Location explosionLocation = minecartEntity != null
                ? minecartEntity.getLocation()
                : damageSource.getDamageLocation();
        if (explosionLocation == null) {
            explosionLocation = victim.getLocation();
        }

        ConfigurationSection modeSection = cfg.getEntityModeSection(activeMode);
        if (modeSection == null) {
            return;
        }

        boolean useFinalDamage = cfg.isUseFinalDamage();
        boolean inputAlreadyProtected = useFinalDamage && MODE_MULTIPLIER.equals(activeMode);

        double incomingDamage = event.getDamage();
        double modeInput = inputAlreadyProtected ? getProtectedDamage(event) : incomingDamage;

        double newDamage = computeDamage(cfg, activeMode, modeSection, modeInput, victim, explosionLocation);

        boolean isBlocking = false;
        if (cfg.isShieldBlockEnabled() && victim instanceof Player player) {
            if (player.isBlocking() && isFacingExplosion(player, explosionLocation, cfg.getShieldBlockMaxAngle())) {
                isBlocking = true;
                double reduction = cfg.getShieldBlockReduction();
                if (reduction > 0.0) {
                    damageShield(player, newDamage);
                }
                newDamage = newDamage * (1.0 - reduction);
            }
        }

        if (!useFinalDamage) {
            PotionEffect resistance = livingVictim.getPotionEffect(PotionEffectType.RESISTANCE);
            if (resistance != null) {
                int level = resistance.getAmplifier() + 1;
                double reduction = Math.min(1.0, 0.2 * level);
                newDamage = newDamage * (1.0 - reduction);
            }
        }

        if (cfg.isDebug()) {
            plugin.getLogger().info(String.format(
                    "[entity-damage] mode=%s finalDamage=%s incoming=%.3f new=%.3f distance=%.2f blocking=%s explosionLoc=%s victimLoc=%s",
                    activeMode, useFinalDamage, incomingDamage, newDamage,
                    victim.getLocation().distance(explosionLocation), isBlocking,
                    formatLoc(explosionLocation), formatLoc(victim.getLocation())));
        }

        if (useFinalDamage && !inputAlreadyProtected) {
            applyWithVanillaProtection(event, livingVictim, newDamage);
        } else {
            applyIgnoringProtection(event, livingVictim, newDamage);
        }

        if (cfg.isNotifyAdminsInChat()) {
            plugin.broadcastToAdmins(cfg.getComponent("admin-notify",
                    "%victim%", MiniMessage.miniMessage().escapeTags(victim.getName()),
                    "%damage%", String.format(Locale.ROOT, "%.2f", newDamage),
                    "%mode%", activeMode,
                    "%shield%", isBlocking ? cfg.getMessage("admin-notify-shield") : ""));
        }
    }

    private void applyIgnoringProtection(EntityDamageEvent event, LivingEntity victim, double desiredFinalDamage) {
        for (DamageModifier modifier : DamageModifier.values()) {
            if (modifier == DamageModifier.BASE) {
                continue;
            }
            if (event.isApplicable(modifier)) {
                event.setDamage(modifier, 0.0);
            }
        }
        event.setDamage(DamageModifier.BASE, desiredFinalDamage);
        syncAbsorption(event, victim);
    }

    private void applyWithVanillaProtection(EntityDamageEvent event, LivingEntity victim, double desiredBaseDamage) {
        event.setDamage(desiredBaseDamage);
        if (event.isApplicable(DamageModifier.BLOCKING)) {
            event.setDamage(DamageModifier.BLOCKING, 0.0);
        }
        syncAbsorption(event, victim);
    }

    private void syncAbsorption(EntityDamageEvent event, LivingEntity victim) {
        if (!event.isApplicable(DamageModifier.ABSORPTION)) {
            return;
        }
        double remaining = 0.0;
        for (DamageModifier modifier : DamageModifier.values()) {
            if (modifier == DamageModifier.ABSORPTION || !event.isApplicable(modifier)) {
                continue;
            }
            remaining += event.getDamage(modifier);
        }
        remaining = Math.max(0.0, remaining);
        double absorbed = Math.min(remaining, victim.getAbsorptionAmount());
        event.setDamage(DamageModifier.ABSORPTION, -absorbed);
    }

    private double getProtectedDamage(EntityDamageEvent event) {
        double sum = 0.0;
        for (DamageModifier modifier : DamageModifier.values()) {
            if (modifier == DamageModifier.BLOCKING
                    || modifier == DamageModifier.ABSORPTION
                    || !event.isApplicable(modifier)) {
                continue;
            }
            sum += event.getDamage(modifier);
        }
        return Math.max(0.0, sum);
    }

    private void damageShield(Player player, double blockedDamage) {
        if (blockedDamage < 3.0) {
            return;
        }
        ItemStack active = player.getActiveItem();
        if (active.getType() != Material.SHIELD) {
            return;
        }
        player.damageItemStack(player.getActiveItemHand(), 1 + (int) Math.floor(blockedDamage));
    }

    private boolean isExplosiveMinecart(Entity entity) {
        return entity instanceof ExplosiveMinecart;
    }

    private static String formatLoc(Location loc) {
        return String.format("(%.1f, %.1f, %.1f)", loc.getX(), loc.getY(), loc.getZ());
    }

    private double obstructionFactor(ConfigManager cfg, ConfigurationSection section,
                                     Entity victim, Location explosionLoc) {
        if (!section.getBoolean("use-obstruction", true)) {
            return 1.0;
        }
        int obstructions = ExplosionMath.countObstructingBlocks(
                explosionLoc, victim.getLocation(), cfg.getObstructionMaxBlocks());
        return Math.max(0.0, 1.0 - (obstructions * cfg.getObstructionReductionPerBlock()));
    }

    private double computeDamage(ConfigManager cfg, String mode, ConfigurationSection section, double incoming,
                                 Entity victim, Location explosionLoc) {
        switch (mode) {
            case "multiplier": {
                double multiplier = section.getDouble("multiplier", 1.0);
                double min = section.getDouble("min-damage", 0.0);
                double max = section.getDouble("max-damage", 20.0);
                double result = incoming * multiplier * obstructionFactor(cfg, section, victim, explosionLoc);
                return clamp(result, min, max);
            }

            case "fixed": {
                double damage = section.getDouble("damage", 6.0);
                return damage * obstructionFactor(cfg, section, victim, explosionLoc);
            }

            case "distance-falloff": {
                double base = section.getDouble("base-damage", 10.0);
                double radius = section.getDouble("falloff-radius", 8.0);
                String curve = section.getString("falloff-curve", "quadratic");
                double minDamage = section.getDouble("min-damage", 0.0);

                double distance = victim.getLocation().distance(explosionLoc);
                double afterDistance = ExplosionMath.applyFalloffCurve(base, distance, radius, curve);

                double result = afterDistance * obstructionFactor(cfg, section, victim, explosionLoc);
                return Math.max(minDamage, result);
            }

            case "stepped-zones": {
                double distance = victim.getLocation().distance(explosionLoc);
                List<?> rawZones = section.getList("zones");
                if (rawZones == null) {
                    return incoming;
                }
                for (Object obj : rawZones) {
                    if (obj instanceof java.util.Map<?, ?> map) {
                        double maxDistance = toDouble(map.get("max-distance"), 999.0);
                        double dmg = toDouble(map.get("damage"), 0.0);
                        if (distance <= maxDistance) {
                            return dmg * obstructionFactor(cfg, section, victim, explosionLoc);
                        }
                    }
                }
                return 0.0;
            }

            default:
                return incoming;
        }
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double toDouble(Object obj, double fallback) {
        if (obj instanceof Number number) {
            return number.doubleValue();
        }
        return fallback;
    }

    private boolean isFacingExplosion(Player player, Location explosionLoc, double maxAngleDegrees) {
        Location playerLoc = player.getLocation();

        Vector toExplosion = explosionLoc.toVector().subtract(playerLoc.toVector());
        toExplosion.setY(0);
        if (toExplosion.lengthSquared() < 0.0001) {
            return true;
        }
        toExplosion.normalize();

        Vector facing = playerLoc.getDirection().clone();
        facing.setY(0);
        if (facing.lengthSquared() < 0.0001) {
            return true;
        }
        facing.normalize();

        double dot = facing.dot(toExplosion);
        dot = Math.max(-1.0, Math.min(1.0, dot));
        double angle = Math.toDegrees(Math.acos(dot));

        return angle <= maxAngleDegrees;
    }
}
