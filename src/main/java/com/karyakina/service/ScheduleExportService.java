package com.karyakina.service;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskType;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.format.DateTimeFormatter;
import java.util.List;

/** Экспорт (отфильтрованного) списка задач в .xlsx — кнопка рядом с фильтром на общем списке (день 31). */
@Service
public class ScheduleExportService {

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    public byte[] exportToExcel(List<SupportTask> tasks) {
        try (Workbook workbook = new XSSFWorkbook()) {
            var sheet = workbook.createSheet("Заявки");
            CellStyle headerStyle = headerStyle(workbook);

            String[] headers = {"№", "Тип", "Задача", "Отдел", "Приоритет", "Создал", "Начало", "Конец", "Длительность, мин"};
            Row headerRow = sheet.createRow(0);
            for (int i = 0; i < headers.length; i++) {
                Cell cell = headerRow.createCell(i);
                cell.setCellValue(headers[i]);
                cell.setCellStyle(headerStyle);
            }

            int rowNum = 1;
            for (SupportTask task : tasks) {
                Row row = sheet.createRow(rowNum);
                row.createCell(0).setCellValue(rowNum);
                row.createCell(1).setCellValue(task.getType() == TaskType.URGENT ? "Срочная" : "Плановая");
                row.createCell(2).setCellValue(task.getTitle());
                row.createCell(3).setCellValue(task.getDepartment() != null ? task.getDepartment() : "");
                row.createCell(4).setCellValue(task.getPriority());
                row.createCell(5).setCellValue(task.getCreatedByUsername() != null ? task.getCreatedByUsername() : "");
                row.createCell(6).setCellValue(task.getStartTime().format(DATE_FORMAT));
                row.createCell(7).setCellValue(task.getEndTime().format(DATE_FORMAT));
                row.createCell(8).setCellValue(task.getDurationMinutes());
                rowNum++;
            }

            for (int i = 0; i < headers.length; i++) {
                sheet.autoSizeColumn(i);
            }

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            workbook.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Не удалось сформировать Excel-файл", e);
        }
    }

    private CellStyle headerStyle(Workbook workbook) {
        CellStyle style = workbook.createCellStyle();
        var font = workbook.createFont();
        font.setBold(true);
        style.setFont(font);
        return style;
    }
}
