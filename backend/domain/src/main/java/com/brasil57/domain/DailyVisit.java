package com.brasil57.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;

@Entity
@Table(name = "DailyVisits")
public class DailyVisit {
    @Id
    @Column(name = "Day", nullable = false)
    private LocalDate day;

    @Column(name = "Count", nullable = false)
    private long count;

    public LocalDate getDay() { return day; }
    public void setDay(LocalDate day) { this.day = day; }
    public long getCount() { return count; }
    public void setCount(long count) { this.count = count; }
}
