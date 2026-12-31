package com.brasil57.infrastructure.db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

@Component
public class CatalogReadRouter {
    private static final Logger log = LoggerFactory.getLogger(CatalogReadRouter.class);
    private static final String HEALTH_QUERY = """
            SELECT pg_is_in_recovery() AND (
                COALESCE(EXTRACT(EPOCH FROM now() - pg_last_xact_replay_timestamp()) <= ?, false)
                OR CASE
                    WHEN pg_has_role(current_user, 'pg_read_all_stats', 'MEMBER') THEN EXISTS (
                        SELECT 1 FROM pg_stat_wal_receiver
                        WHERE status = 'streaming'
                          AND last_msg_receipt_time >= now() - make_interval(secs => ?)
                          AND latest_end_lsn IS NOT NULL
                          AND pg_last_wal_replay_lsn() >= latest_end_lsn
                    )
                    ELSE pg_last_wal_receive_lsn() IS NOT NULL
                      AND pg_last_wal_replay_lsn() >= pg_last_wal_receive_lsn()
                END
            )
            """;

    private final DataSource replicaDataSource;
    private final CatalogReplicaBackoff backoff;
    private final int maxLagSeconds;

    public CatalogReadRouter(
            @Nullable @Qualifier("replicaDataSource") DataSource replicaDataSource,
            CatalogReplicaBackoff backoff,
            @Value("${catalog.replica-max-lag-seconds:30}") int maxLagSeconds) {
        this.replicaDataSource = replicaDataSource;
        this.backoff = backoff;
        this.maxLagSeconds = Math.clamp(maxLagSeconds, 1, 300);
    }

    public <T> T read(Supplier<T> operation) {
        if (replicaDataSource == null || !backoff.canAttempt()) {
            return readPrimary(operation);
        }
        try {
            if (!backoff.isRecentlyHealthy()) {
                if (!checkReplicaHealthy()) {
                    backoff.markUnavailable();
                    log.warn("Réplica do catálogo fora do limite de lag; leitura no primary.");
                    return readPrimary(operation);
                }
                backoff.markHealthy();
            }
            DataSourceContextHolder.set(DataSourceType.REPLICA);
            try {
                return operation.get();
            } finally {
                DataSourceContextHolder.clear();
            }
        } catch (Exception ex) {
            backoff.markUnavailable();
            log.warn("Réplica do catálogo indisponível ({}); leitura no primary.", ex.getMessage());
            return readPrimary(operation);
        }
    }

    private <T> T readPrimary(Supplier<T> operation) {
        DataSourceContextHolder.set(DataSourceType.PRIMARY);
        try {
            return operation.get();
        } finally {
            DataSourceContextHolder.clear();
        }
    }

    private boolean checkReplicaHealthy() throws Exception {
        try (Connection conn = replicaDataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(HEALTH_QUERY)) {
            ps.setQueryTimeout(5);
            ps.setInt(1, maxLagSeconds);
            ps.setInt(2, maxLagSeconds);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && Boolean.TRUE.equals(rs.getObject(1));
            }
        }
    }
}
