package eu.zjck.cartDebuffer.config;

import eu.zjck.cartDebuffer.CartDebuffer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class ConfigManager {

    public static final String DEFAULT_MODE = "distance-falloff";
    private static final Set<String> KNOWN_MODES = Set.of("multiplier", "fixed", "distance-falloff", "stepped-zones");
    private static final String[] LEGACY_OBSTRUCTION_KEYS = {"damage-reduction-per-block", "max-blocks-checked"};

    private final CartDebuffer plugin;
    private final MiniMessage miniMessage = MiniMessage.miniMessage();

    private boolean debug;
    private boolean notifyAdminsInChat;
    private boolean onlyPlayers;
    private final Set<String> disabledWorlds = new HashSet<>();

    private boolean entityDamageEnabled;
    private String entityActiveMode;
    private boolean useFinalDamage;

    private double obstructionReductionPerBlock = 0.15;
    private int obstructionMaxBlocks = 12;

    private boolean shieldBlockEnabled;
    private double shieldBlockReduction;
    private double shieldBlockMaxAngle;

    private FileConfiguration cfg;

    public ConfigManager(CartDebuffer plugin) {
        this.plugin = plugin;
    }

    public void load() {
        plugin.reloadConfig();
        this.cfg = plugin.getConfig();

        migrateLegacyKeys();

        ConfigurationSection settings = cfg.getConfigurationSection("settings");
        if (settings != null) {
            debug = settings.getBoolean("debug", false);
            notifyAdminsInChat = settings.getBoolean("notify-admins-in-chat", false);
            onlyPlayers = settings.getBoolean("only-players", true);
            disabledWorlds.clear();
            disabledWorlds.addAll(settings.getStringList("disabled-worlds"));

            ConfigurationSection shieldSection = settings.getConfigurationSection("shield-block");
            if (shieldSection != null) {
                shieldBlockEnabled = shieldSection.getBoolean("enabled", true);
                shieldBlockReduction = clamp(shieldSection.getDouble("damage-reduction", 1.0), 0.0, 1.0);
                shieldBlockMaxAngle = clamp(shieldSection.getDouble("max-angle-degrees", 90.0), 0.0, 180.0);
            } else {
                shieldBlockEnabled = false;
                shieldBlockReduction = 0.0;
                shieldBlockMaxAngle = 90.0;
            }
        }

        ConfigurationSection entitySection = cfg.getConfigurationSection("entity-damage");
        if (entitySection != null) {
            entityDamageEnabled = entitySection.getBoolean("enabled", true);
            useFinalDamage = entitySection.getBoolean("use-final-damage", false);
            entityActiveMode = resolveActiveMode(entitySection.getString("active-mode", DEFAULT_MODE));
        }

        obstructionReductionPerBlock = clamp(
                cfg.getDouble("entity-damage.obstruction.damage-reduction-per-block", 0.15), 0.0, 1.0);
        obstructionMaxBlocks = Math.max(0, cfg.getInt("entity-damage.obstruction.max-blocks-checked", 12));
    }

    private void migrateLegacyKeys() {
        ConfigurationSection falloff = cfg.getConfigurationSection("entity-damage.modes.distance-falloff");
        if (falloff == null) {
            return;
        }

        boolean changed = false;
        for (String key : LEGACY_OBSTRUCTION_KEYS) {
            if (!falloff.contains(key, true)) {
                continue;
            }
            String newPath = "entity-damage.obstruction." + key;
            if (!cfg.contains(newPath, true)) {
                cfg.set(newPath, falloff.get(key));
            }
            falloff.set(key, null);
            changed = true;
        }

        if (changed) {
            plugin.saveConfig();
            plugin.getLogger().info("Migrated legacy obstruction settings from entity-damage.modes.distance-falloff to entity-damage.obstruction.");
        }
    }

    private String resolveActiveMode(String requested) {
        if (isValidMode(requested)) {
            return requested;
        }
        if (isValidMode(DEFAULT_MODE)) {
            plugin.getLogger().severe("Unknown or incomplete mode '" + requested
                    + "' in entity-damage.active-mode. Falling back to '" + DEFAULT_MODE + "' (not saved to config).");
            return DEFAULT_MODE;
        }
        plugin.getLogger().severe("Unknown or incomplete mode '" + requested
                + "' in entity-damage.active-mode and the fallback '" + DEFAULT_MODE
                + "' is unavailable. Vanilla damage will be used.");
        return null;
    }

    public boolean isValidMode(String modeName) {
        return modeName != null
                && KNOWN_MODES.contains(modeName)
                && cfg.getConfigurationSection("entity-damage.modes." + modeName) != null;
    }

    public FileConfiguration raw() {
        return cfg;
    }

    public ConfigurationSection getEntityModeSection(String modeName) {
        return cfg.getConfigurationSection("entity-damage.modes." + modeName);
    }

    public List<String> getEntityModeNames() {
        ConfigurationSection sec = cfg.getConfigurationSection("entity-damage.modes");
        List<String> names = new ArrayList<>();
        if (sec != null) {
            for (String key : sec.getKeys(false)) {
                if (isValidMode(key)) {
                    names.add(key);
                }
            }
        }
        return names;
    }

    public String getMessage(String key) {
        String msg = cfg.getString("messages." + key);
        return msg == null ? "" : msg;
    }

    public Component getComponent(String key, String... replacements) {
        String msg = getMessage(key);
        for (int i = 0; i + 1 < replacements.length; i += 2) {
            msg = msg.replace(replacements[i], replacements[i + 1]);
        }
        return miniMessage.deserialize(msg);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    public boolean isDebug() {
        return debug;
    }

    public boolean isNotifyAdminsInChat() {
        return notifyAdminsInChat;
    }

    public boolean isOnlyPlayers() {
        return onlyPlayers;
    }

    public Set<String> getDisabledWorlds() {
        return disabledWorlds;
    }

    public boolean isEntityDamageEnabled() {
        return entityDamageEnabled;
    }

    public void setEntityDamageEnabled(boolean enabled) {
        this.entityDamageEnabled = enabled;
    }

    public String getEntityActiveMode() {
        return entityActiveMode;
    }

    public void setEntityActiveMode(String mode) {
        this.entityActiveMode = mode;
    }

    public boolean isUseFinalDamage() {
        return useFinalDamage;
    }

    public double getObstructionReductionPerBlock() {
        return obstructionReductionPerBlock;
    }

    public int getObstructionMaxBlocks() {
        return obstructionMaxBlocks;
    }

    public boolean isShieldBlockEnabled() {
        return shieldBlockEnabled;
    }

    public double getShieldBlockReduction() {
        return shieldBlockReduction;
    }

    public double getShieldBlockMaxAngle() {
        return shieldBlockMaxAngle;
    }
}
