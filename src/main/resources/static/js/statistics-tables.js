/* Общие таблицы: поиск, стабильная сортировка, состояние в текущей вкладке браузера. */
(function() {
'use strict';
const collator = new Intl.Collator('ru', {numeric: true, sensitivity: 'base'});
function text(cell) {
    const copy = cell.cloneNode(true);
    const selects = cell.querySelectorAll('select');
    copy.querySelectorAll('select').forEach(
        (select, index) => select.replaceWith(selects[index].selectedOptions[0]?.textContent || ''));
    const fields = cell.querySelectorAll('input,textarea');
    copy.querySelectorAll('input,textarea')
        .forEach(
            (field, index) => field.replaceWith(
                ['password', 'hidden', 'file'].includes(field.type) ? '' :
                    field.type === 'checkbox' ? (fields[index].checked ? 'Да' : 'Нет') :
                                                fields[index].value));
    copy.querySelectorAll('button').forEach(button => button.remove());
    return copy.textContent.trim();
}
function value(cell) {
    if (!cell) return '';
    if (cell.dataset.sortValue) {
        const number = Number(cell.dataset.sortValue);
        return Number.isFinite(number) ? number : cell.dataset.sortValue;
    }
    const result = text(cell), date = result.match(/^(\d{2})\.(\d{2})\.(\d{4})(?: (\d{2}):(\d{2}))?/);
    if (date) return `${date[3]}-${date[2]}-${date[1]}T${date[4] || '00'}:${date[5] || '00'}`;
    const number = result.replace(/\s/g, '').replace(',', '.').replace('−', '-');
    return number !== '' && Number.isFinite(Number(number)) ? Number(number) : result;
}
document.querySelectorAll('.app-content table').forEach((table, index) => {
    if (table.matches('.month-table') || table.closest('[aria-label="План и факт завершения"]') ||
        /\/schedule\/calendar\//.test(location.pathname) || !table.tHead || !table.tBodies[0])
        return;
    const body = table.tBodies[0], headers = Array.from(table.tHead.rows[0].cells);
    const key = 'table:v2:' + document.body.dataset.uiOwner + ':' + location.pathname + location.search +
        ':' + (table.id || index);
    let state = {query: '', column: null, descending: false};
    try {
        state = {...state, ...JSON.parse(sessionStorage.getItem(key) || '{}')};
    } catch (_) {
    }
    const original = new Map();
    let sequence = 0;
    function rows() {
        return Array.from(body.rows).filter(row => !row.querySelector('[colspan]'));
    }
    function rowKey(row) {
        const link = row.querySelector('a[href*="/schedule/"]');
        return row.dataset.rowKey || link?.getAttribute('href')?.match(/\/schedule\/(\d+)\/edit/)?.[1] ||
            String(original.get(row));
    }
    const tools = document.createElement('div');
    tools.className = 'table-tools';
    const label = document.createElement('label');
    label.textContent = 'Поиск в таблице';
    const input = document.createElement('input');
    input.type = 'search';
    input.placeholder = 'Введите часть текста';
    input.value = state.query;
    label.append(input);
    const reset = document.createElement('button');
    reset.type = 'button';
    reset.className = 'btn-muted';
    reset.textContent = 'Сбросить';
    const status = document.createElement('span');
    status.className = 'task-note';
    status.setAttribute('role', 'status');
    tools.append(label, reset, status);
    table.before(tools);
    function save() {
        try {
            sessionStorage.setItem(key, JSON.stringify(state));
        } catch (_) {
        }
    }
    let observer;
    function render() {
        observer?.disconnect();
        const list = rows();
        const current = new Set(list);
        original.forEach((value, row) => {
            if (!current.has(row)) original.delete(row);
        });
        list.forEach(row => {
            if (!original.has(row)) original.set(row, sequence++);
        });
        if (Number.isInteger(state.column) && state.column >= 0 && state.column < headers.length) {
            list.sort((a, b) => {
                    const left = value(a.cells[state.column]), right = value(b.cells[state.column]);
                    const emptyLeft = left === '' || left === '—', emptyRight = right === '' || right === '—';
                    if (emptyLeft !== emptyRight) return emptyLeft ? 1 : -1;
                    const result = typeof left === 'number' && typeof right === 'number' ?
                        left - right :
                        collator.compare(String(left), String(right));
                    return result ? (state.descending ? -result : result) :
                                    collator.compare(rowKey(a), rowKey(b));
                })
                .forEach(row => body.append(row));
        }
        let visible = 0;
        const query = state.query.toLocaleLowerCase('ru').trim();
        list.forEach(row => {
            row.hidden = !Array.from(row.cells).map(text).join(' ').toLocaleLowerCase('ru').includes(query);
            if (!row.hidden) {
                visible++;
                const number = row.querySelector('.task-number');
                if (number) number.textContent = String(visible);
            }
        });
        // Сообщение сервера «Пусто» остаётся видимым; оно не является строкой данных.
        status.textContent = visible ? `Показано ${visible} из ${list.length}` :
            query ? 'Ничего не найдено' :
                    'Нет строк';
        headers.forEach((header, i) => {
            header.removeAttribute('aria-sort');
            if (i === state.column)
                header.setAttribute('aria-sort', state.descending ? 'descending' : 'ascending');
        });
        observer?.observe(body, {childList: true});
    }
    headers.forEach((header, column) => {
        if (header.textContent.trim() === "№" || /действия|карточка|сообщение|пароль/i.test(header.textContent))
            return;
        const button = document.createElement('button');
        button.type = 'button';
        button.className = 'table-sort';
        button.textContent = header.textContent;
        header.replaceChildren(button);
        button.addEventListener('click', () => {
            state.descending = state.column === column ? !state.descending : false;
            state.column = column;
            save();
            render();
        });
    });
    input.addEventListener('input', () => {
        state.query = input.value;
        save();
        render();
    });
    reset.addEventListener('click', () => {
        state = {query: '', column: null, descending: false};
        input.value = '';
        observer.disconnect();
        rows().sort((a, b) => original.get(a) - original.get(b)).forEach(row => body.append(row));
        save();
        render();
        input.focus();
    });
    // Наблюдаем замену строк при автообновлении общего пула, не заменяем формы и обработчики.
    observer = new MutationObserver(render);
    render();
});
})();
