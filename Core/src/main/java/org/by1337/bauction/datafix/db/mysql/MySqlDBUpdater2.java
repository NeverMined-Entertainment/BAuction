package org.by1337.bauction.datafix.db.mysql;

import me.wyne.connection.api.ConnectionProvider;
import org.by1337.bauction.Main;
import org.by1337.bauction.util.config.ConfigUtil;
import org.by1337.blib.configuration.YamlConfig;

import java.sql.Connection;
import java.sql.Statement;

public class MySqlDBUpdater2 {
    public void update() {
        YamlConfig cfg = ConfigUtil.load("dbCfg.yml");
        if (cfg.getAsString("db-type", "connectionsource").equalsIgnoreCase("file")) return;

        ConnectionProvider provider = Main.resolveConnectionProvider();
        if (provider == null || !provider.isActive()) return;

        Main.getMessage().log("detected deprecated sql db schema (v2), migrating via ConnectionSource");

        try (Connection connection = provider.getConnectionPool().getConnection();
             Statement statement = connection.createStatement()) {
            try {
                statement.executeUpdate("ALTER TABLE sell_items ADD COLUMN compressed BOOLEAN DEFAULT false");
            } catch (Throwable ignore) {
            }
            try {
                statement.executeUpdate("ALTER TABLE unsold_items ADD COLUMN compressed BOOLEAN DEFAULT false");
            } catch (Throwable ignore) {
            }
            if (!connection.getAutoCommit()) {
                connection.commit();
            }
        } catch (Exception e) {
            Main.getMessage().error("failed to update sql db via ConnectionSource", e);
        }
    }
}
