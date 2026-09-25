package com.karyakina.service;

import com.karyakina.dto.ImportRow;
import com.karyakina.dto.ImportRowType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ImportFileParserTest {

    @Test
    void parsesFixedAndRecurringRowsFromCsv() {
        String csv = """
                type,title,duration_minutes,date,interval_months
                FIXED,Обновление антивируса,60,2026-10-05T09:00,
                RECURRING,Аудит систем безопасности,90,,2
                """;

        List<ImportRow> rows = ImportFileParser.parseCsv(toStream(csv));

        assertEquals(2, rows.size());

        ImportRow fixed = rows.get(0);
        assertEquals(ImportRowType.FIXED, fixed.type());
        assertEquals("Обновление антивируса", fixed.title());
        assertEquals(60, fixed.durationMinutes());
        assertEquals(LocalDateTime.of(2026, 10, 5, 9, 0), fixed.startTime());
        assertNull(fixed.intervalMonths());

        ImportRow recurring = rows.get(1);
        assertEquals(ImportRowType.RECURRING, recurring.type());
        assertNull(recurring.startTime());
        assertEquals(2, recurring.intervalMonths());
    }

    @Test
    void blankLinesAreSkipped() {
        String csv = """
                type,title,duration_minutes,date,interval_months
                FIXED,A,30,2026-10-05T09:00,

                RECURRING,B,15,,1
                """;

        List<ImportRow> rows = ImportFileParser.parseCsv(toStream(csv));

        assertEquals(2, rows.size());
    }

    @Test
    void malformedRowReportsRowNumber() {
        String csv = """
                type,title,duration_minutes,date,interval_months
                FIXED,A,30,2026-10-05T09:00,
                NOT_A_TYPE,B,15,,1
                """;

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> ImportFileParser.parseCsv(toStream(csv)));

        assertEquals(true, exception.getMessage().contains("Строка 3"));
    }

    @Test
    void parsesRowsFromExcel() throws IOException {
        byte[] excelBytes = buildExcelWithOneFixedRow();

        List<ImportRow> rows = ImportFileParser.parseExcel(new ByteArrayInputStream(excelBytes));

        assertEquals(1, rows.size());
        assertEquals("Профилактика сети", rows.get(0).title());
        assertEquals(45, rows.get(0).durationMinutes());
    }

    private InputStream toStream(String content) {
        return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
    }

    private byte[] buildExcelWithOneFixedRow() throws IOException {
        try (Workbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet();

            Row header = sheet.createRow(0);
            String[] headers = {"type", "title", "duration_minutes", "date", "interval_months"};
            for (int i = 0; i < headers.length; i++) {
                header.createCell(i).setCellValue(headers[i]);
            }

            Row data = sheet.createRow(1);
            data.createCell(0).setCellValue("FIXED");
            data.createCell(1).setCellValue("Профилактика сети");
            data.createCell(2).setCellValue(45);
            data.createCell(3).setCellValue("2026-10-05T11:00");
            data.createCell(4).setCellValue("");

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            workbook.write(out);
            return out.toByteArray();
        }
    }
}
