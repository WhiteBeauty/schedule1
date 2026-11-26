package com.karyakina.service;
import com.karyakina.domain.OperatorShift;
import org.springframework.stereotype.Service;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
@Service
public class ShiftQueryService {
    private final PerformanceEvidenceService evidence;
    public ShiftQueryService(PerformanceEvidenceService evidence){this.evidence=evidence;}
    public record Result(List<OperatorShift> rows,int total,String error){}
    public Result search(Long operatorId,String q,OperatorShift.Status status,LocalDate from,LocalDate to,String order){
        var all=operatorId==null?List.<OperatorShift>of():evidence.shiftsFor(operatorId);
        if(from!=null&&to!=null&&from.isAfter(to)) return new Result(List.of(),all.size(),"Начальная дата не должна быть позже конечной");
        String text=q==null?"":q.trim().toLowerCase(Locale.ROOT);
        var compare=Comparator.comparing(OperatorShift::getWorkDate);
        if(!"asc".equals(order)) compare=compare.reversed();
        return new Result(all.stream().filter(s->status==null||s.getStatus()==status)
                .filter(s->from==null||!s.getWorkDate().isBefore(from)).filter(s->to==null||!s.getWorkDate().isAfter(to))
                .filter(s->(s.getWorkDate()+" "+s.getWorkDate().format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))+" "
                        +s.getStatus().getLabel()+" "+s.getStartsAt()+" "+s.getEndsAt()).toLowerCase(Locale.ROOT).contains(text))
                .sorted(compare).toList(),all.size(),null);
    }
}
