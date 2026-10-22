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
import java.time.LocalDateTime;
import java.util.List;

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
}
