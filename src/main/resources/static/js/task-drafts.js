/* Черновики текущей вкладки: отдельно для пользователя и каждого типа заявки. */
(function() {
'use strict';
const forms = document.querySelectorAll('form[data-task-draft]');
let opened = false;
forms.forEach(function(form) {
    const kind = form.dataset.taskDraft;
    const key = 'task-draft:v1:' + form.dataset.owner + ':' + kind;
    const status = form.querySelector('[data-draft-status]');
    // Пароли и CSRF сюда не попадают. UUID — только ключ повторной отправки этой формы.
    const names = [
        'title', 'department', 'description', 'durationMinutes', 'durationUnit', 'startTime', 'completedAt',
        'backdateComment', 'priority', 'addressedToId', 'recurring', 'intervalAmount', 'recurrenceUnit',
        'estimatedWorkMinutes', 'completionDueAt', 'requestId'
    ];
    const serverDraft = form.dataset.serverDraft === 'true';
    const created = form.dataset.createdKind === kind;
    let saved = null;
    try {
        if (created)
            sessionStorage.removeItem(key);
        else
            saved = JSON.parse(sessionStorage.getItem(key) || 'null');
    } catch (_) {
        status.textContent = 'Автосохранение в этой вкладке недоступно. Не закрывайте заполненную форму.';
    }
    if (saved && typeof saved === 'object') {
        names.forEach(function(name) {
            const field = form.elements.namedItem(name);
            if (!field || !(name in saved)) return;
            if (name === 'requestId' && form.dataset.renewKind === kind) return;
            // Серверная ошибка содержит более свежие поля; сохраняем только исходный ключ отправки.
            if (serverDraft && name !== 'requestId') return;
            if (field.type === 'checkbox')
                field.checked = saved[name] === true;
            else if (typeof saved[name] === 'string')
                field.value = saved[name];
        });
    }
    if (!serverDraft && !created && Array.isArray(saved?.attachmentIds)) {
        saved.attachmentIds.forEach(id => {
            const input = document.createElement('input');
            input.type = 'hidden';
            input.name = 'attachmentIds';
            input.value = id;
            form.append(input);
        });
    }
    const draftCount = form.querySelector('[data-attachment-draft-count]');
    if (draftCount)
        draftCount.textContent =
            'Сохранено вложений черновика: ' + form.querySelectorAll('[name="attachmentIds"]').length;
    const draftFiles = Array.from(form.querySelectorAll('[name="attachmentIds"]'));
    const clearFiles = form.querySelector('[data-clear-attachment-drafts]');
    const draftList = form.querySelector('[data-attachment-draft-list]');
    if (clearFiles) {
        clearFiles.hidden = !draftFiles.length;
        clearFiles.addEventListener('click', () => {
            form.querySelectorAll('[name="attachmentIds"]').forEach(field => field.remove());
            draftList.replaceChildren();
            draftCount.textContent = 'Сохранено вложений черновика: 0';
            clearFiles.hidden = true;
            save();
        });
    }
    if (draftFiles.length) {
        const params = new URLSearchParams();
        draftFiles.forEach(field => params.append('ids', field.value));
        fetch('/my-tasks/attachment-drafts?' + params)
            .then(async response => {
                const result = await response.json();
                if (!response.ok) throw new Error(result.message || 'Не удалось прочитать черновик вложений');
                result.forEach(file => {
                    const item = document.createElement('li');
                    item.textContent = file.filename;
                    draftList.append(item);
                });
            })
            .catch(error => {
                draftCount.textContent =
                    error.message + '. Можно убрать сохранённые вложения и выбрать заново.';
            });
    }
    const recurring = form.elements.namedItem('recurring');
    if (recurring) toggleRecurringFields(recurring.checked);
    const start = form.elements.namedItem('startTime');
    if (start) toggleBackdateComment(start, kind + 'BackdateFields');
    if (serverDraft || saved) {
        status.textContent = 'Черновик восстановлен. Проверьте поля и повторите отправку.';
        if (!opened || serverDraft) {
            showAddKind(kind);
            opened = true;
        }
    }
    form.addEventListener('submit', event => {
        const files = Array.from(form.querySelector('[type="file"][name="attachments"]')?.files || []);
        const error = form.querySelector('[data-attachment-error]');
        const invalid = files.length + form.querySelectorAll('[name="attachmentIds"]').length > 10 ||
            files.some(file => file.size > 10 * 1024 * 1024) ||
            files.reduce((total, file) => total + file.size, 0) > 20 * 1024 * 1024;
        if (invalid) {
            event.preventDefault();
            error.hidden = false;
            error.textContent = 'До 10 файлов, каждый до 10 МБ, вместе до 20 МБ. Поля сохранены.';
            error.scrollIntoView({block: 'center'});
        }
    });
    function save() {
        const values = {
            attachmentIds:
                Array.from(form.querySelectorAll('[name="attachmentIds"]')).map(field => field.value)
        };
        names.forEach(function(name) {
            const field = form.elements.namedItem(name);
            if (field) values[name] = field.type === 'checkbox' ? field.checked : field.value;
        });
        try {
            sessionStorage.setItem(key, JSON.stringify(values));
            status.textContent = 'Черновик сохранён в этой вкладке.';
        } catch (_) {
            status.textContent = 'Автосохранение недоступно. Не закрывайте заполненную форму.';
        }
    }
    form.addEventListener('input', save);
    form.addEventListener('change', save);
    form.addEventListener('submit', save);
    if (serverDraft) {
        save();
        form.scrollIntoView({block: 'start'});
    }
});
})();
