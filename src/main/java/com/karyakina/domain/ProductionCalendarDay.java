package com.karyakina.domain;
import jakarta.persistence.*;
import java.time.*;
@Entity
public class ProductionCalendarDay {
    public enum Kind {
        WORKING("Рабочий день"), SHORTENED("Сокращённый день"), DAY_OFF("Выходной"),
        HOLIDAY("Праздник"), TRANSFERRED_DAY_OFF("Перенесённый выходной");
        private final String label;
        Kind(String label) { this.label=label; }
        public String getLabel() { return label; }
    }
    @Id private LocalDate workDate;
    @Enumerated(EnumType.STRING) private Kind kind;
    private String title;
    @Enumerated(EnumType.STRING) private Kind importedKind;
    private String importedTitle;
    private boolean manualOverride;
    private String changedBy;
    private LocalDateTime changedAt;
    protected ProductionCalendarDay() {}
    public ProductionCalendarDay(LocalDate date) { workDate=date; kind=defaultKind(date); title=kind.getLabel(); }
    public static Kind defaultKind(LocalDate date) { return date.getDayOfWeek().getValue()>=6 ? Kind.DAY_OFF : Kind.WORKING; }
    public void imported(Kind kind,String title) {
        importedKind=kind; importedTitle=title;
        if(!manualOverride) { this.kind=kind; this.title=title; }
    }
    public void override(Kind kind,String title,String actor,LocalDateTime now) {
        this.kind=kind; this.title=title; manualOverride=true; changedBy=actor; changedAt=now;
    }
    public void reset(String actor,LocalDateTime now) {
        manualOverride=false; kind=importedKind!=null ? importedKind : defaultKind(workDate);
        title=importedKind!=null ? importedTitle : kind.getLabel(); changedBy=actor; changedAt=now;
    }
    public LocalDate getWorkDate(){return workDate;}
    public Kind getKind(){return kind;}
    public String getTitle(){return title;}
    @Transient public boolean isImported(){return importedKind!=null;}
    public boolean isManualOverride(){return manualOverride;}
    public String getChangedBy(){return changedBy;}
    public LocalDateTime getChangedAt(){return changedAt;}
    @Transient public boolean isNonWorking(){return kind==Kind.DAY_OFF || kind==Kind.HOLIDAY || kind==Kind.TRANSFERRED_DAY_OFF;}
}
