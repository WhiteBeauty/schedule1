/* Делегирование сохраняет открытие строк после обновления общего списка. */
(function () {
    'use strict';

    function taskUrl(link) {
        const url = new URL(link.href, location.origin);
        if (url.origin === location.origin && /^\/schedule\/\d+\/edit$/.test(url.pathname)) {
            url.searchParams.set('from', location.pathname + location.search);
        }
        return url.href;
    }

    document.addEventListener('click', function (event) {
        const link = event.target.closest('a[href]');
        if (link) link.href = taskUrl(link);
    }, true);

    function openRow(event) {
        const row = event.target.closest('.task-row');
        if (!row || event.defaultPrevented) return;
        if (event.target.closest('a, button, input, select, textarea, form')) return;
        const link = row.querySelector('.task-open-link');
        if (!link) return;
        if (event.type === 'keydown') {
            if (event.target !== row || !['Enter', ' '].includes(event.key)) return;
            event.preventDefault();
        } else {
            if (event.button !== 0 || window.getSelection()?.toString()) return;
        }
        if (event.ctrlKey || event.metaKey) {
            window.open(taskUrl(link), '_blank', 'noopener');
        } else {
            window.location.assign(taskUrl(link));
        }
    }

    document.addEventListener('click', openRow);
    document.addEventListener('keydown', openRow);

    document.querySelectorAll('.task-autosave').forEach(function (form) {
        const select = form.querySelector('select');
        const status = form.querySelector('[data-save-status]');
        const button = form.querySelector('[data-save-button]');
        let saving = false;
        button.hidden = true;
        status.textContent = 'Сохраняется автоматически при выборе';

        select.addEventListener('change', function () { form.requestSubmit(); });
        form.addEventListener('submit', async function (event) {
            event.preventDefault();
            if (saving || !form.reportValidity()) return;
            saving = true;
            const body = new FormData(form); // CSRF и значение собираем до disabled.
            const controller = new AbortController();
            const timeout = setTimeout(function () { controller.abort(); }, 15000);
            select.disabled = true;
            button.hidden = true;
            status.textContent = 'Сохранение…';
            status.dataset.state = 'saving';
            try {
                const response = await fetch(form.dataset.autosaveUrl, {
                    method: 'POST', body: body, headers: {Accept: 'application/json'},
                    signal: controller.signal
                });
                if (response.redirected || !response.headers.get('content-type')?.includes('application/json')) {
                    throw new Error('Не удалось сохранить. Обновите страницу и проверьте вход в систему.');
                }
                const result = await response.json();
                if (!response.ok) throw new Error(result.message || 'Не удалось сохранить');
                status.textContent = 'Сохранено';
                status.dataset.state = 'saved';
                document.querySelectorAll('[data-current-complexity]').forEach(function (field) {
                    field.textContent = result.value + ' из 7';
                });
            } catch (error) {
                status.textContent = 'Не сохранено. ' + (error.name === 'AbortError' ? 'Сервер не ответил вовремя.' : error.message);
                status.dataset.state = 'error';
                button.textContent = 'Повторить сохранение';
                button.hidden = false;
            } finally {
                clearTimeout(timeout);
                select.disabled = false;
                saving = false;
            }
        });
    });
})();

// A template changes only the current form and never overwrites a filled description silently.
document.querySelectorAll('.problem-template-select').forEach(function (select) {
    select.addEventListener('change', function () {
        var option=select.options[select.selectedIndex], form=select.form;
        if(!option.value || !form) return;
        var description=form.querySelector('[name=description]'), title=form.querySelector('[name=title]');
        if(description.value && !window.confirm('Заменить заполненное описание выбранным шаблоном?')) return;
        description.value=option.getAttribute('data-description');
        if(!title.value) title.value=option.getAttribute('data-title');
        description.dispatchEvent(new Event('input',{bubbles:true}));
        title.dispatchEvent(new Event('input',{bubbles:true}));
    });
});
