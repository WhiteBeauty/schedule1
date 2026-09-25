package com.karyakina.service;

import com.karyakina.dto.ImportRow;
import com.karyakina.dto.ImportRowType;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Файл импорта — 5 колонок: type,title,duration_minutes,date,interval_months.
 * Для FIXED заполнена date (yyyy-MM-dd'T'HH:mm), для RECURRING — interval_months,
 * второе поле в каждом случае пустое.
 */
public final class ImportFileParser {

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");

    private ImportFileParser() {
    }

    public static List<ImportRow> parseCsv(InputStream inputStream) {
        List<ImportRow> rows = new ArrayList<>();

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8))) {
            reader.readLine(); // заголовок
            String line;
            int rowNumber = 1;

            while ((line = reader.readLine()) != null) {
                rowNumber++;
                if (line.isBlank()) {
                    continue;
                }
                rows.add(parseRow(line.split(",", -1), rowNumber));
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("Не удалось прочитать CSV-файл", e);
        }

        return rows;
    }

    public static List<ImportRow> parseExcel(InputStream inputStream) {
        List<ImportRow> rows = new ArrayList<>();

        try (Workbook workbook = WorkbookFactory.create(inputStream)) {
            Sheet sheet = workbook.getSheetAt(0);

            for (int i = 1; i <= sheet.getLastRowNum(); i++) {
                Row row = sheet.getRow(i);
                if (row == null) {
                    continue;
                }

                String[] values = new String[5];
                for (int col = 0; col < 5; col++) {
                    values[col] = cellAsString(row.getCell(col));
                }
                rows.add(parseRow(values, i + 1));
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("Не удалось прочитать Excel-файл", e);
        }

        return rows;
    }

    private static String cellAsString(Cell cell) {
        if (cell == null) {
            return "";
        }
        return switch (cell.getCellType()) {
            case NUMERIC -> String.valueOf((long) cell.getNumericCellValue());
            case STRING -> cell.getStringCellValue().trim();
            case BLANK -> "";
            default -> cell.toString().trim();
        };
    }

    private static ImportRow parseRow(String[] columns, int rowNumber) {
        if (columns.length < 5) {
            throw new IllegalArgumentException(
                    "Строка " + rowNumber + ": ожидается 5 колонок (type,title,duration_minutes,date,interval_months)");
        }

        try {
            ImportRowType type = ImportRowType.valueOf(columns[0].trim().toUpperCase());
            String title = columns[1].trim();
            int durationMinutes = Integer.parseInt(columns[2].trim());
            LocalDateTime startTime = columns[3].isBlank() ? null : LocalDateTime.parse(columns[3].trim(), DATE_FORMAT);
            Integer intervalMonths = columns[4].isBlank() ? null : Integer.parseInt(columns[4].trim());

            return new ImportRow(type, title, durationMinutes, startTime, intervalMonths);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Строка " + rowNumber + ": " + e.getMessage(), e);
        }
    }
}
