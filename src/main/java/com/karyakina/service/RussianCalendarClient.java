package com.karyakina.service;
import com.karyakina.domain.ProductionCalendarDay;
import org.springframework.stereotype.Component;
import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.util.*;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.XMLConstants;
import org.w3c.dom.Element;
@Component
public class RussianCalendarClient {
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    public record Day(ProductionCalendarDay.Kind kind,String title){}
    public Map<LocalDate,Day> fetch(int year) {
        try {
            var request=HttpRequest.newBuilder(URI.create("https://xmlcalendar.ru/data/ru/"+year+"/calendar.xml"))
                    .timeout(Duration.ofSeconds(20)).header("User-Agent","TechSupportCalendar/1.0").GET().build();
            var response=http.send(request,HttpResponse.BodyHandlers.ofByteArray());
            if(response.statusCode()!=200) throw new IllegalArgumentException("Источник не предоставил календарь за "+year+" год");
            return parse(year,response.body());
        } catch(InterruptedException e) {
            Thread.currentThread().interrupt(); throw new IllegalArgumentException("Загрузка календаря прервана",e);
        } catch(java.io.IOException e) { throw new IllegalArgumentException("Не удалось загрузить календарь. Сохранённые данные не изменены",e); }
    }
    public Map<LocalDate,Day> parse(int year,byte[] bytes) {
        if(bytes.length>1_000_000) throw new IllegalArgumentException("Слишком большой ответ календаря");
        try {
            var factory=DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD,""); factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA,"");
            var doc=factory.newDocumentBuilder().parse(new java.io.ByteArrayInputStream(bytes));
            var root=doc.getDocumentElement();
            if(!root.getTagName().equals("calendar") || !root.getAttribute("year").equals(String.valueOf(year))
                    || !root.getAttribute("country").equals("ru")) throw new IllegalArgumentException("Источник вернул другой календарь");
            Map<String,String> names=new HashMap<>();
            var holidays=doc.getElementsByTagName("holiday");
            for(int i=0;i<holidays.getLength();i++){var h=(Element)holidays.item(i); names.put(h.getAttribute("id"),h.getAttribute("title"));}
            Map<LocalDate,Day> result=new LinkedHashMap<>();
            for(LocalDate day=LocalDate.of(year,1,1); day.getYear()==year; day=day.plusDays(1)) {
                var kind=ProductionCalendarDay.defaultKind(day); result.put(day,new Day(kind,kind.getLabel()));
            }
            var nodes=doc.getElementsByTagName("day"); Set<LocalDate> seen=new HashSet<>();
            for(int i=0;i<nodes.getLength();i++){
                var node=(Element)nodes.item(i); String[] md=node.getAttribute("d").split("[.]");
                if(md.length!=2) throw new IllegalArgumentException("Неверная дата календаря");
                var day=LocalDate.of(year,Integer.parseInt(md[0]),Integer.parseInt(md[1]));
                if(!seen.add(day)) throw new IllegalArgumentException("Повторяющаяся дата в календаре");
                var kind=switch(node.getAttribute("t")) {
                    case "1" -> !node.getAttribute("h").isBlank() ? ProductionCalendarDay.Kind.HOLIDAY
                            : !node.getAttribute("f").isBlank() ? ProductionCalendarDay.Kind.TRANSFERRED_DAY_OFF : ProductionCalendarDay.Kind.DAY_OFF;
                    case "2" -> ProductionCalendarDay.Kind.SHORTENED;
                    case "3" -> ProductionCalendarDay.Kind.WORKING;
                    default -> throw new IllegalArgumentException("Неизвестный тип дня");
                };
                String title=names.getOrDefault(node.getAttribute("h"),kind.getLabel());
                if(title.isBlank() || title.length()>200) throw new IllegalArgumentException("Неверное название дня");
                result.put(day,new Day(kind,title));
            }
            if(nodes.getLength()==0) throw new IllegalArgumentException("Источник вернул пустой календарь");
            return Map.copyOf(result);
        } catch(IllegalArgumentException e) { throw e; }
        catch(Exception e) { throw new IllegalArgumentException("Некорректный формат календаря",e); }
    }
}
