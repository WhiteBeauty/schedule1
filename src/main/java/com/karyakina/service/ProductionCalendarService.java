package com.karyakina.service;
import com.karyakina.domain.*;
import com.karyakina.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;
@Service
public class ProductionCalendarService {
    private final ProductionCalendarDayRepository days;
    private final ProductionCalendarYearRepository years;
    private final RussianCalendarClient source;
    private final TransactionTemplate transactions;
    private final Clock clock;
    public ProductionCalendarService(ProductionCalendarDayRepository days,ProductionCalendarYearRepository years,
                                    RussianCalendarClient source,PlatformTransactionManager manager,Clock clock){
        this.days=days;this.years=years;this.source=source;this.transactions=new TransactionTemplate(manager);this.clock=clock;
    }
    public void validateYear(int year){if(year<1900 || year>2100) throw new IllegalArgumentException("Год должен быть от 1900 до 2100");}
    private void requireAdmin(User user){if(user.getRole()!=User.Role.ADMIN) throw new IllegalArgumentException("Календарь меняет администратор");}
    public int importYear(int year,User admin){
        requireAdmin(admin);validateYear(year);
        var loaded=source.fetch(year); // сеть вне транзакции: ошибка загрузки не меняет базу
        if(loaded.size()!=Year.of(year).length() || loaded.keySet().stream().anyMatch(day->day.getYear()!=year))
            throw new IllegalArgumentException("Получен неполный календарь");
        return transactions.execute(tx->{
            years.ensureYear(year); var metadata=years.lockYear(year);
            var existing=range(LocalDate.of(year,1,1),LocalDate.of(year,12,31));
            loaded.forEach((date,day)->{
                var entity=existing.getOrDefault(date,new ProductionCalendarDay(date)); entity.imported(day.kind(),day.title()); days.save(entity);
            });
            metadata.loaded(LocalDateTime.now(clock));return loaded.size();
        });
    }
    @Transactional public void correct(LocalDate date,ProductionCalendarDay.Kind kind,String title,User admin){
        requireAdmin(admin); if(date==null || kind==null) throw new IllegalArgumentException("Укажите дату и вид дня");
        validateYear(date.getYear());
        if(title==null || title.isBlank() || title.trim().length()>200) throw new IllegalArgumentException("Название: от 1 до 200 символов");
        years.ensureYear(date.getYear());years.lockYear(date.getYear());
        var day=days.findById(date).orElseGet(()->new ProductionCalendarDay(date));
        day.override(kind,title.trim(),admin.getUsername(),LocalDateTime.now(clock));days.save(day);
    }
    @Transactional public void reset(LocalDate date,User admin){
        requireAdmin(admin);if(date==null) throw new IllegalArgumentException("Укажите дату");validateYear(date.getYear());
        years.ensureYear(date.getYear());years.lockYear(date.getYear());
        var day=days.findById(date).orElseThrow(()->new IllegalArgumentException("Дата не найдена"));
        day.reset(admin.getUsername(),LocalDateTime.now(clock));
    }
    public Map<LocalDate,ProductionCalendarDay> range(LocalDate from,LocalDate to){
        return days.findAllByWorkDateBetweenOrderByWorkDateAsc(from,to).stream().collect(Collectors.toMap(ProductionCalendarDay::getWorkDate,d->d));
    }
    public ProductionCalendarYear metadata(int year){return years.findById(year).orElse(null);}
    public Set<Integer> missingYears(List<LocalDate> dates){
        return dates.stream().map(LocalDate::getYear).distinct().filter(year->{var data=metadata(year);return data==null || data.getLoadedAt()==null;})
                .collect(Collectors.toCollection(java.util.TreeSet::new));
    }
}
