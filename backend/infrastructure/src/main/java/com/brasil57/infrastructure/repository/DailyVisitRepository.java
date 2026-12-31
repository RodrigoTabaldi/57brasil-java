package com.brasil57.infrastructure.repository;

import com.brasil57.domain.DailyVisit;
import java.time.LocalDate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DailyVisitRepository extends JpaRepository<DailyVisit, LocalDate> {
    @Query(value = """
            SELECT COALESCE(SUM("Count"), 0) FROM "DailyVisits" WHERE "Day" >= :since
            """, nativeQuery = true)
    long sumCountSince(@Param("since") LocalDate since);
}
