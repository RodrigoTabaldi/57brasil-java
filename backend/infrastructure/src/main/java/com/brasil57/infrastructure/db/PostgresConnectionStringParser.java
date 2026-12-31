package com.brasil57.infrastructure.db;

import com.zaxxer.hikari.HikariConfig;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public final class PostgresConnectionStringParser {
    private PostgresConnectionStringParser() {}

    public static HikariConfig toHikariConfig(String connectionString, String poolName, int defaultMaxPoolSize, int defaultTimeoutSeconds) {
        if (connectionString == null || connectionString.isBlank()) {
            throw new IllegalArgumentException("Connection string cannot be empty");
        }
        HikariConfig config = new HikariConfig();
        config.setPoolName(poolName);
        config.setDriverClassName("org.postgresql.Driver");
        config.setMaximumPoolSize(defaultMaxPoolSize);
        config.setConnectionTimeout(defaultTimeoutSeconds * 1000L);

        String trimmed = connectionString.trim();
        if (trimmed.startsWith("jdbc:")) {
            config.setJdbcUrl(trimmed);
            return config;
        }

        Map<String, String> params = new HashMap<>();
        for (String part : trimmed.split(";")) {
            if (part.isBlank()) continue;
            int idx = part.indexOf('=');
            if (idx <= 0) continue;
            String key = part.substring(0, idx).trim().toLowerCase(Locale.ROOT);
            String val = part.substring(idx + 1).trim();
            params.put(key, val);
        }

        String host = params.getOrDefault("host", params.getOrDefault("server", "localhost"));
        String port = params.getOrDefault("port", "5432");
        String database = params.getOrDefault("database", "brasil57");
        String username = params.getOrDefault("username", params.getOrDefault("user id", params.getOrDefault("user", "brasil57")));
        String password = params.getOrDefault("password", "");
        String sslMode = params.get("ssl mode");
        if (sslMode == null) sslMode = params.get("sslmode");

        StringBuilder jdbcUrl = new StringBuilder("jdbc:postgresql://")
                .append(host).append(":").append(port).append("/").append(database);
        if (sslMode != null && !sslMode.isBlank()) {
            jdbcUrl.append("?sslmode=").append(sslMode.toLowerCase(Locale.ROOT));
        }

        config.setJdbcUrl(jdbcUrl.toString());
        config.setUsername(username);
        config.setPassword(password);

        if (params.containsKey("maximum pool size")) {
            config.setMaximumPoolSize(Integer.parseInt(params.get("maximum pool size")));
        }
        if (params.containsKey("timeout")) {
            int timeoutSec = Math.max(1, Integer.parseInt(params.get("timeout")));
            config.setConnectionTimeout(timeoutSec * 1000L);
            config.addDataSourceProperty("connectTimeout", String.valueOf(timeoutSec));
            config.addDataSourceProperty("socketTimeout", String.valueOf(Math.max(timeoutSec, 5)));
        }
        return config;
    }
}
