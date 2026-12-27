package org.by1337.bauction.util.config;

import org.by1337.blib.configuration.YamlContext;

import java.util.Locale;
import java.util.Objects;

public class DbCfg {
    private DbType dbType;
    private String serverId;
    private int lastSeed;
    private boolean isHead;
    private final YamlContext context;

    public DbCfg(YamlContext context) {
        this.context = context;
        load();
    }

    private void load() {
        String rawType = context.getAsString("db-type", "connectionsource").toLowerCase(Locale.ENGLISH);
        dbType = rawType.equals("file") ? DbType.FILE : DbType.CONNECTION_SOURCE;
        serverId = context.getAsString("server-id", "Lite");
        lastSeed = context.getAsInteger("name-generator.last-seed", 0);
        // Support both root-level is-head and legacy mysql-settings.is-head
        if (context.getHandle().contains("is-head")) {
            isHead = context.getAsBoolean("is-head", true);
        } else {
            isHead = context.getAsBoolean("mysql-settings.is-head", true);
        }
    }

    public void validate() {
        Objects.requireNonNull(serverId, "missing server-id!");
    }

    public DbType getDbType() {
        return dbType;
    }

    public String getServerId() {
        return serverId;
    }

    public int getLastSeed() {
        return lastSeed;
    }

    public boolean isHead() {
        return isHead;
    }

    public enum DbType {
        CONNECTION_SOURCE,
        FILE
    }

    public YamlContext getContext() {
        return context;
    }
}
