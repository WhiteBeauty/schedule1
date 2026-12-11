package com.karyakina.service;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskStatus;
import com.karyakina.domain.TaskType;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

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

    private static final String[] WEEKDAY_SHORT = {"Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс"};
    private static final DateTimeFormatter DAY_FORMAT = DateTimeFormatter.ofPattern("dd.MM");
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm");

    /**
     * Экспорт месяца именно календарной сеткой (день 52, по её просьбе —
     * "в экспорте месяца надо как месяц экспортировать"), а не плоским
     * списком, как {@link #exportToExcel}. Неделя — строка, день — ячейка;
     * задачи дня складываются в одну ячейку через перенос строки, как карточки
     * в {@code calendar-month.html}.
     */
    public byte[] exportMonthGrid(String monthLabel, List<List<LocalDate>> weeks,
                                   Map<LocalDate, List<SupportTask>> tasksByDay) {
        return exportMonthGrid(monthLabel,weeks,tasksByDay,Map.of());
    }
    public byte[] exportMonthGrid(String monthLabel,List<List<LocalDate>> weeks,
                                  Map<LocalDate,List<SupportTask>> tasksByDay,Map<LocalDate,String> dayLabels) {
        return exportMonthGridInternal(monthLabel,weeks,tasksByDay,dayLabels,Map.of());
    }
    public byte[] exportCalendarEntries(String monthLabel,List<List<LocalDate>> weeks,Map<LocalDate,List<com.karyakina.dto.CalendarEntry>> entries,Map<LocalDate,String> labels){
        var rows=new java.util.LinkedHashMap<LocalDate,List<String>>();
        entries.forEach((day,list)->rows.put(day,list.stream().map(entry->entry.getTimeLabel()+" "+entry.title()+(entry.history()?" (история начала)":"")).toList()));
        return exportMonthGridInternal(monthLabel,weeks,Map.of(),labels,rows);
    }
    private byte[] exportMonthGridInternal(String monthLabel,List<List<LocalDate>> weeks,Map<LocalDate,List<SupportTask>> tasksByDay,Map<LocalDate,String> dayLabels,Map<LocalDate,List<String>> entryLines){

        try (Workbook workbook = new XSSFWorkbook()) {
            var sheet = workbook.createSheet("Месяц");
            CellStyle headerStyle = headerStyle(workbook);
            CellStyle dayStyle = workbook.createCellStyle();
            dayStyle.setWrapText(true);
            dayStyle.setVerticalAlignment(VerticalAlignment.TOP);

            Row titleRow = sheet.createRow(0);
            Cell titleCell = titleRow.createCell(0);
            titleCell.setCellValue(monthLabel);
            titleCell.setCellStyle(headerStyle);
            sheet.addMergedRegion(new CellRangeAddress(0, 0, 0, 6));

            Row headerRow = sheet.createRow(1);
            for (int i = 0; i < 7; i++) {
                Cell cell = headerRow.createCell(i);
                cell.setCellValue(WEEKDAY_SHORT[i]);
                cell.setCellStyle(headerStyle);
            }

            int rowNum = 2;
            for (List<LocalDate> week : weeks) {
                Row row = sheet.createRow(rowNum++);
                int maxLines = 1;
                for (int i = 0; i < 7; i++) {
                    LocalDate day = week.get(i);
                    List<SupportTask> dayTasks = tasksByDay.getOrDefault(day, List.of());

                    StringBuilder text = new StringBuilder(day.format(DAY_FORMAT));
                    if(dayLabels.containsKey(day)) text.append('\n').append(dayLabels.get(day));
                    if(entryLines.containsKey(day))entryLines.get(day).forEach(line->text.append('\n').append(line));
                    for (SupportTask task : dayTasks) {
                        text.append('\n').append(task.getStartTime().format(TIME_FORMAT)).append(' ').append(task.getTitle());
                        if (task.getStatus() == TaskStatus.DONE) {
                            text.append(" (завершена)");
                        }
                    }

                    Cell cell = row.createCell(i);
                    cell.setCellValue(text.toString());
                    cell.setCellStyle(dayStyle);
                    maxLines = Math.max(maxLines, (entryLines.containsKey(day)?entryLines.get(day).size():dayTasks.size()) + 1 + (dayLabels.containsKey(day)?2:0));
                }
                row.setHeightInPoints(Math.max(20f, maxLines * 15f));
            }

            for (int i = 0; i < 7; i++) {
                sheet.setColumnWidth(i, 20 * 256);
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
