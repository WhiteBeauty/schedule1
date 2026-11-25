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
    private final com.karyakina.repository.ImportedTaskDraftRepository drafts;

    public ScheduleImportService(ScheduleService scheduleService, RecurringTaskDefinitionRepository recurringRepository,
                                 com.karyakina.repository.ImportedTaskDraftRepository drafts) {
        this.scheduleService = scheduleService;
        this.recurringRepository = recurringRepository;
        this.drafts = drafts;
    }

    @org.springframework.transaction.annotation.Transactional
    public ImportSummary importFile(MultipartFile file, com.karyakina.domain.User owner) {
        String filename = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(java.util.Locale.ROOT);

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

        for (ImportRow row : rows) {
            scheduleService.validateTitle(row.title());
            scheduleService.validateDuration(row.durationMinutes());
            if (row.type() == ImportRowType.RECURRING && (row.intervalMonths() == null || row.intervalMonths() < 1)) {
                throw new IllegalArgumentException("Строка «" + row.title()
                        + "»: периодичность (interval_months) должна быть указана и быть не меньше 1");
            }
            if (row.type() == ImportRowType.FIXED && row.startTime() == null) {
                throw new IllegalArgumentException("Строка «" + row.title() + "»: укажите дату плановой работы");
            }
        }

        int fixedCount = 0;
        int recurringCount = 0;

        for (ImportRow row : rows) {
            if (row.type() == ImportRowType.FIXED) {
                drafts.save(new com.karyakina.domain.ImportedTaskDraft(owner.getId(),
                        row.title(), row.durationMinutes(), row.startTime()));
                fixedCount++;
            } else {
                // Без этой проверки пустая/нулевая interval_months роняла бы весь
                // импорт NPE (unboxing null в int) или навсегда "зависала" бы
                // в RecurringPlacementService (окно [X, X) — ни одного дня внутри),
                // см. фидбэк Елизаветы "циклические из импорта не распределяются" (день 46).
                if (row.intervalMonths() == null || row.intervalMonths() < 1) {
                    throw new IllegalArgumentException("Строка «" + row.title()
                            + "»: периодичность (interval_months) должна быть указана и быть не меньше 1");
                }
                var definition = new RecurringTaskDefinition(
                        row.title(), row.durationMinutes(), row.intervalMonths(), RecurrenceUnit.MONTH);
                definition.setCreatedBy(owner);
                recurringRepository.save(definition);
                recurringCount++;
            }
        }

        return new ImportSummary(fixedCount, recurringCount);
    }

    public List<com.karyakina.domain.ImportedTaskDraft> pending(Long ownerId) {
        return drafts.findAllByOwnerIdAndPublishedTaskIdIsNullOrderByIdAsc(ownerId);
    }

    @org.springframework.transaction.annotation.Transactional
    public int distributeFixed(com.karyakina.domain.User owner) {
        int placed = 0;
        for (var draft : drafts.pendingForUpdate(owner.getId())) {
            var task = new SupportTask(draft.getTitle(), TaskType.PLANNED, draft.getStartTime(), draft.getDurationMinutes());
            task.setCreatedBy(owner);
            scheduleService.addImportedTaskToPool(task);
            draft.publishedAs(task.getId());
            placed++;
        }
        return placed;
    }
}
