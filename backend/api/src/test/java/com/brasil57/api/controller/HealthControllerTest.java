package com.brasil57.api.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationInfoService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class HealthControllerTest {

    @Test
    void readyReturns503WhenPendingMigrationsAndCachesOnceUpToDate() throws Exception {
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.isValid(2)).thenReturn(true);

        Flyway flyway = mock(Flyway.class);
        MigrationInfoService infoService = mock(MigrationInfoService.class);
        when(flyway.info()).thenReturn(infoService);
        when(infoService.pending()).thenReturn(
                new MigrationInfo[] { mock(MigrationInfo.class) },
                new MigrationInfo[0]
        );

        HealthController controller = new HealthController(dataSource, flyway);

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, controller.ready().getStatusCode());
        assertEquals(HttpStatus.OK, controller.ready().getStatusCode());
        assertEquals(HttpStatus.OK, controller.ready().getStatusCode());

        verify(flyway, times(2)).info();
    }

    @Test
    void readyReturns503WhenConnectionIsInvalid() throws Exception {
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.isValid(2)).thenReturn(false);

        Flyway flyway = mock(Flyway.class);
        HealthController controller = new HealthController(dataSource, flyway);

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, controller.ready().getStatusCode());
    }
}
