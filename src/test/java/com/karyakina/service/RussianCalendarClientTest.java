package com.karyakina.service;
import org.junit.jupiter.api.Test;
import com.karyakina.domain.ProductionCalendarDay;
import java.time.*;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;
class RussianCalendarClientTest {
    final RussianCalendarClient client=new RussianCalendarClient();
    String xml(int year,String days){return "<calendar year=\""+year+"\" country=\"ru\"><holidays><holiday id=\"1\" title=\"\u041f\u0440\u0430\u0437\u0434\u043d\u0438\u043a\"/></holidays><days>"+days+"</days></calendar>";}
    byte[] bytes(String xml){return xml.getBytes(StandardCharsets.UTF_8);}
    @Test void parsesHolidaysTransfersShortenedAndWorkingWeekend(){
        var map=client.parse(2026,bytes(xml(2026,"<day d=\"01.01\" t=\"1\" h=\"1\"/><day d=\"01.09\" t=\"1\" f=\"01.03\"/><day d=\"04.30\" t=\"2\"/><day d=\"11.28\" t=\"3\"/>")));
        assertEquals(365,map.size());assertEquals("\u041f\u0440\u0430\u0437\u0434\u043d\u0438\u043a",map.get(LocalDate.of(2026,1,1)).title());
        assertEquals(ProductionCalendarDay.Kind.TRANSFERRED_DAY_OFF,map.get(LocalDate.of(2026,1,9)).kind());
        assertEquals(ProductionCalendarDay.Kind.SHORTENED,map.get(LocalDate.of(2026,4,30)).kind());
        assertEquals(ProductionCalendarDay.Kind.WORKING,map.get(LocalDate.of(2026,11,28)).kind());
    }
    @Test void leapYearAndInvalidDates(){
        assertEquals(366,client.parse(2024,bytes(xml(2024,"<day d=\"02.29\" t=\"1\"/>"))).size());
        assertThrows(IllegalArgumentException.class,()->client.parse(2026,bytes(xml(2026,"<day d=\"02.29\" t=\"1\"/>"))));
        assertThrows(IllegalArgumentException.class,()->client.parse(2026,bytes(xml(2025,"<day d=\"01.01\" t=\"1\"/>"))));
    }
    @Test void rejectsDuplicateUnknownAndExternalEntities(){
        assertThrows(IllegalArgumentException.class,()->client.parse(2026,bytes(xml(2026,"<day d=\"01.01\" t=\"1\"/><day d=\"01.01\" t=\"1\"/>"))));
        assertThrows(IllegalArgumentException.class,()->client.parse(2026,bytes(xml(2026,"<day d=\"01.01\" t=\"9\"/>"))));
        assertThrows(IllegalArgumentException.class,()->client.parse(2026,bytes("<!DOCTYPE calendar [<!ENTITY x SYSTEM 'file:///test'>]>"+xml(2026,"<day d=\"01.01\" t=\"1\"/>"))));
    }
}
