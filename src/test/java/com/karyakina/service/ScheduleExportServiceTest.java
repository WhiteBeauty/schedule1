package com.karyakina.service;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Проверяет день 31: экспорт списка задач в .xlsx — читаем сгенерированный файл обратно через POI. */
class ScheduleExportServiceTest {

    private final ScheduleExportService service = new ScheduleExportService();

    @Test
    void exportsHeaderAndTaskRows() throws IOException {
        SupportTask task = new SupportTask("Заявка на экспорт", TaskType.URGENT,
                LocalDateTime.of(2026, 10, 22, 9, 0), 15);
        task.setDepartment("IT");
        task.setPriority(4);

        byte[] xlsx = service.exportToExcel(List.of(task));

        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(xlsx))) {
            Sheet sheet = workbook.getSheetAt(0);

            Row header = sheet.getRow(0);
            assertEquals("№", header.getCell(0).getStringCellValue());
            assertEquals("Задача", header.getCell(2).getStringCellValue());

            Row dataRow = sheet.getRow(1);
            assertEquals(1.0, dataRow.getCell(0).getNumericCellValue());
            assertEquals("Срочная", dataRow.getCell(1).getStringCellValue());
            assertEquals("Заявка на экспорт", dataRow.getCell(2).getStringCellValue());
            assertEquals("IT", dataRow.getCell(3).getStringCellValue());
            assertEquals(4.0, dataRow.getCell(4).getNumericCellValue());
        }
    }

    @Test
    void emptyListProducesOnlyHeaderRow() throws IOException {
        byte[] xlsx = service.exportToExcel(List.of());

        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(xlsx))) {
            Sheet sheet = workbook.getSheetAt(0);
            assertEquals(0, sheet.getLastRowNum());
            assertTrue(sheet.getRow(1) == null || sheet.getRow(1).getCell(0) == null);
        }
    }

    @Test
    void exportsMonthAsGridNotFlatList() throws IOException {
        LocalDate monday = LocalDate.of(2026, 11, 2);
        List<LocalDate> week = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            week.add(monday.plusDays(i));
        }

        SupportTask task = new SupportTask("Заявка в сетке", TaskType.PLANNED,
                LocalDateTime.of(2026, 11, 3, 10, 0), 15);

        byte[] xlsx = service.exportMonthGrid("Ноябрь 2026", List.of(week), Map.of(monday.plusDays(1), List.of(task)));

        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(xlsx))) {
            Sheet sheet = workbook.getSheetAt(0);

            assertEquals("Ноябрь 2026", sheet.getRow(0).getCell(0).getStringCellValue());
            assertEquals("Пн", sheet.getRow(1).getCell(0).getStringCellValue());
            assertEquals("Вс", sheet.getRow(1).getCell(6).getStringCellValue());

            String tuesdayCell = sheet.getRow(2).getCell(1).getStringCellValue();
            assertTrue(tuesdayCell.contains("03.11"));
            assertTrue(tuesdayCell.contains("10:00 Заявка в сетке"));

            String emptyCell = sheet.getRow(2).getCell(0).getStringCellValue();
            assertEquals("02.11", emptyCell);
        }
    }
}
