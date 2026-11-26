package com.karyakina.domain;
import jakarta.persistence.*;
import java.time.LocalDateTime;
@Entity
public class ProductionCalendarYear {
    @Id private Integer calendarYear;
    private LocalDateTime loadedAt;
    protected ProductionCalendarYear(){}
    public Integer getCalendarYear(){return calendarYear;}
    public LocalDateTime getLoadedAt(){return loadedAt;}
    public void loaded(LocalDateTime now){loadedAt=now;}
}
