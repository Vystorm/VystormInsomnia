package at.vystorm.insomnia.storage;

import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** {@code storage.*} from config.yml. Read once at startup; a change needs a restart. */
public record StorageSettings(Type type, String tablePrefix, String serverId, int claimWaitSeconds) {
    public enum Type { YAML, MYSQL }

    public static final String DEFAULT_PREFIX = "vinsom";
    public static final String DEFAULT_SERVER_ID = "default";
    private static final Pattern PREFIX = Pattern.compile("[a-z][a-z0-9]{1,15}");
    private static final Pattern SERVER_ID = Pattern.compile("[A-Za-z0-9_.-]{1,64}");

    public boolean mysql() { return type == Type.MYSQL; }

    public static StorageSettings from(ConfigurationSection config) { return from(config, sharedStatus()); }

    /**
     * {@code auto} (default) follows Vystorm Core: {@code database.shared} off = YAML (as before), on = MySQL (never a
     * fallback to the file); {@code yaml}/{@code mysql} (also {@code mariadb}) force one of them.
     */
    public static StorageSettings from(ConfigurationSection config, String sharedStatus) {
        return new StorageSettings(java.util.Objects.requireNonNullElse(resolve(config.getString("storage.type", "auto"), sharedStatus), Type.YAML),
                config.getString("storage.table-prefix", DEFAULT_PREFIX).trim(),
                config.getString("storage.server-id", DEFAULT_SERVER_ID).trim(),
                config.getInt("storage.claim-wait-seconds", 10));
    }

    /** {@code storage.type} plus Core's shared database status ({@code SharedDatabase.Status} name) to a type; null = unknown. */
    public static Type resolve(String configured, String sharedStatus) {
        String type = configured == null ? "auto" : configured.trim().toLowerCase(Locale.ROOT);
        return switch (type) {
            case "", "auto" -> "DISABLED".equals(sharedStatus) ? Type.YAML : Type.MYSQL;
            case "yaml", "yml", "file", "local" -> Type.YAML;
            case "mysql", "mariadb", "shared", "network" -> Type.MYSQL;
            default -> null;
        };
    }

    /** Core's shared database status; DISABLED without a Core that has it. */
    static String sharedStatus() {
        try {
            if (!Vystorm.vystorm_core.CoreApi.has(Vystorm.vystorm_core.CoreApi.Capability.SHARED_DATABASE)) return "DISABLED";
            return Vystorm.vystorm_core.database.SharedDatabase.status().name();
        } catch (RuntimeException | LinkageError noCore) { return "DISABLED"; }
    }

    public static List<String> validate(ConfigurationSection config) {
        List<String> errors = new ArrayList<>();
        if (resolve(config.getString("storage.type", "auto"), "DISABLED") == null) errors.add("storage.type must be auto, yaml or mysql");
        if (!PREFIX.matcher(config.getString("storage.table-prefix", DEFAULT_PREFIX).trim()).matches()) {
            errors.add("storage.table-prefix must be 2-16 characters [a-z][a-z0-9]*");
        }
        if (!SERVER_ID.matcher(config.getString("storage.server-id", DEFAULT_SERVER_ID).trim()).matches()) {
            errors.add("storage.server-id must be 1-64 characters A-Z a-z 0-9 _ . -");
        }
        int wait = config.getInt("storage.claim-wait-seconds", 10);
        if (wait < 1 || wait > 120) errors.add("storage.claim-wait-seconds must be between 1 and 120");
        return errors;
    }
}
