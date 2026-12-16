package com.karyakina.domain;
import jakarta.persistence.*;
import java.time.LocalDateTime;
@Entity
public class PerformanceReset {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    private Long operatorId;
    private LocalDateTime resetAt;
    private LocalDateTime previousResetAt;
    private String administrator;
    protected PerformanceReset(){}
    public PerformanceReset(Long operatorId,LocalDateTime resetAt,LocalDateTime previousResetAt,String administrator){this.operatorId=operatorId;this.resetAt=resetAt;this.previousResetAt=previousResetAt;this.administrator=administrator;}
    public Long getId(){return id;}public Long getOperatorId(){return operatorId;}
    public LocalDateTime getResetAt(){return resetAt;}public LocalDateTime getPreviousResetAt(){return previousResetAt;}
    public String getAdministrator(){return administrator;}
}
