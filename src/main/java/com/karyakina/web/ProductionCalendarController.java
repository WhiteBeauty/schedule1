package com.karyakina.web;
import com.karyakina.domain.*;
import com.karyakina.repository.UserRepository;
import com.karyakina.service.ProductionCalendarService;
import org.springframework.stereotype.Controller;
import org.springframework.security.core.Authentication;
import org.springframework.ui.Model;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import java.time.*;
@Controller @RequestMapping("/admin/calendar")
public class ProductionCalendarController {
    private final ProductionCalendarService calendar;
    private final UserRepository users;
    private final Clock clock;
    public ProductionCalendarController(ProductionCalendarService calendar,UserRepository users,Clock clock){this.calendar=calendar;this.users=users;this.clock=clock;}
    @GetMapping public String page(@RequestParam(required=false) Integer year,@RequestParam(required=false) Integer month,
                                   @RequestParam(required=false) String q,Model model){
        int selected=year!=null?year:LocalDate.now(clock).getYear();
        if(selected<1900 || selected>2100)
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,"Неверный год");
        model.addAttribute("year",selected);
        model.addAttribute("metadata",calendar.metadata(selected));
        if(month!=null&&(month<1||month>12))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,"Неверный месяц");
        var all=calendar.range(LocalDate.of(selected,1,1),LocalDate.of(selected,12,31)).values();
        String query=q==null?"":q.trim().toLowerCase(java.util.Locale.ROOT);
        model.addAttribute("days",all.stream().filter(day->month==null||day.getWorkDate().getMonthValue()==month)
                .filter(day->(day.getTitle()+" "+day.getKind().getLabel()+" "+day.getWorkDate()+" "
                        +day.getWorkDate().format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy")))
                        .toLowerCase(java.util.Locale.ROOT).contains(query))
                .sorted(java.util.Comparator.comparing(ProductionCalendarDay::getWorkDate)).toList());
        model.addAttribute("calendarDayCount",all.size());model.addAttribute("filterMonth",month);model.addAttribute("calendarQ",q);
        model.addAttribute("kinds",ProductionCalendarDay.Kind.values());model.addAttribute("today",LocalDate.now(clock));
        return "admin-calendar";
    }
    @PostMapping("/import") public String load(@RequestParam int year,Authentication auth,RedirectAttributes flash){
        try {int count=calendar.importYear(year,actor(auth));
            flash.addFlashAttribute("importMessage","Календарь загружен: "+count+" дней. Ручные исправления сохранены");}
        catch(IllegalArgumentException e){flash.addFlashAttribute("importError",e.getMessage());}
        flash.addAttribute("year",year>=1900&&year<=2100?year:LocalDate.now(clock).getYear());
        return "redirect:/admin/calendar";
    }
    @PostMapping("/correct") public String correct(@RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate date,
             @RequestParam ProductionCalendarDay.Kind kind,@RequestParam String title,Authentication auth,RedirectAttributes flash){
        try {calendar.correct(date,kind,title,actor(auth));
            flash.addFlashAttribute("importMessage","Исправление сохранено");}
        catch(IllegalArgumentException e)
        {flash.addFlashAttribute("importError",e.getMessage());}
        flash.addAttribute("year",date.getYear()>=1900&&date.getYear()<=2100?date.getYear():LocalDate.now(clock).getYear());
        return "redirect:/admin/calendar";
    }
    @PostMapping("/reset") public String reset(@RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate date,
                                             Authentication auth,RedirectAttributes flash){
        try {calendar.reset(date,actor(auth));flash.addFlashAttribute("importMessage","Ручное исправление сброшено");}
        catch(IllegalArgumentException e){flash.addFlashAttribute("importError",e.getMessage());}
        flash.addAttribute("year",date.getYear()>=1900&&date.getYear()<=2100?date.getYear():LocalDate.now(clock).getYear());
        return "redirect:/admin/calendar";
    }
    private User actor(Authentication auth){return users.findByUsername(auth.getName()).orElseThrow();}
}
