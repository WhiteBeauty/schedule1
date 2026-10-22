package com.karyakina.service;

import com.karyakina.domain.RecurrenceUnit;
import com.karyakina.domain.RecurringTaskDefinition;
import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskType;
import com.karyakina.dto.ImportRow;
import com.karyakina.dto.ImportRowType;
import com.karyakina.dto.ImportSummary;
import com.karyakina.repository.RecurringTaskDefinitionRepository;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

@Service
public class ScheduleImportService {

    private final ScheduleService scheduleService;
    private final RecurringTaskDefinitionRepository recurringRepository;

    public ScheduleImportService(ScheduleService scheduleService, RecurringTaskDefinitionRepository recurringRepository) {
        this.scheduleService = scheduleService;
        this.recurringRepository = recurringRepository;
    }

    public ImportSummary importFile(MultipartFile file) {
        String filename = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase();

        List<ImportRow> rows;
        try (InputStream inputStream = file.getInputStream()) {
            if (filename.endsWith(".xlsx")) {
                rows = ImportFileParser.parseExcel(inputStream);
            } else if (filename.endsWith(".csv")) {
                rows = ImportFileParser.parseCsv(inputStream);
            } else {
                throw new IllegalArgumentException("Поддерживаются только файлы .csv и .xlsx");
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("Не удалось прочитать файл", e);
        }

        int fixedCount = 0;
        int recurringCount = 0;

        for (ImportRow row : rows) {
            if (row.type() == ImportRowType.FIXED) {
                scheduleService.addPlannedTask(new SupportTask(row.title(), TaskType.PLANNED, row.startTime(), row.durationMinutes()));
                fixedCount++;
            } else {
                recurringRepository.save(new RecurringTaskDefinition(
                        row.title(), row.durationMinutes(), row.intervalMonths(), RecurrenceUnit.MONTH));
                recurringCount++;
            }
        }

        return new ImportSummary(fixedCount, recurringCount);
    }
}
