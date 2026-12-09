/* Поиск и сортировка работают внутри текущей таблицы, без перехода на другую вкладку. */
(function () {
    'use strict';
    const collator = new Intl.Collator('ru', {numeric: true, sensitivity: 'base'});
    function value(cell) {
        if (!cell) return '';
        if (cell.dataset.sortValue) return cell.dataset.sortValue;
        const text = cell.textContent.trim();
        const date = text.match(/^(\d{2})\.(\d{2})\.(\d{4}) (\d{2}):(\d{2})$/);
        if (date) return `${date[3]}-${date[2]}-${date[1]}T${date[4]}:${date[5]}`;
        const numeric = text.replace(/\s/g, '').replace(',', '.').replace('−', '-');
        return numeric !== '' && Number.isFinite(Number(numeric)) ? Number(numeric) : text;
    }
    document.querySelectorAll('[data-searchable-table]').forEach(function (section) {
        const table = section.querySelector('table');
        if (!table || !table.tBodies[0] || !table.tBodies[0].rows.length) return;
        const body = table.tBodies[0];
        // Пустая строка с colspan — сообщение, а не данные для поиска.
        const rows = Array.from(body.rows).filter(row => !row.querySelector('[colspan]'));
        if (!rows.length) return;
        const originalOrder = new Map(rows.map((row, index) => [row, index]));
        const tools = document.createElement('div');
        tools.className = 'table-tools';
        const label = document.createElement('label');
        label.textContent = 'Поиск в таблице';
        const input = document.createElement('input');
        input.type = 'search'; input.placeholder = 'Введите часть текста';
        label.append(input);
        const reset = document.createElement('button');
        reset.type = 'button'; reset.className = 'btn-muted'; reset.textContent = 'Сбросить';
        const status = document.createElement('span');
        status.className = 'task-note'; status.setAttribute('role', 'status');
        tools.append(label, reset, status);
        table.before(tools);
        function filter() {
            const query = input.value.trim().toLocaleLowerCase('ru');
            let visible = 0;
            rows.forEach(row => {
                row.hidden = !row.textContent.toLocaleLowerCase('ru').includes(query);
                if (!row.hidden) visible++;
            });
            status.textContent = visible ? `Показано ${visible} из ${rows.length}` : 'Ничего не найдено';
        }
        input.addEventListener('input', filter);
        const headers = Array.from(table.tHead?.rows[0]?.cells || []);
        headers.forEach((header, index) => {
            const button = document.createElement('button');
            button.type = 'button'; button.className = 'table-sort'; button.textContent = header.textContent;
            header.replaceChildren(button);
            button.addEventListener('click', () => {
                const descending = header.getAttribute('aria-sort') === 'ascending';
                headers.forEach(item => item.removeAttribute('aria-sort'));
                header.setAttribute('aria-sort', descending ? 'descending' : 'ascending');
                rows.slice().sort((a, b) => {
                    const left = value(a.cells[index]), right = value(b.cells[index]);
                    const emptyLeft = left === '' || left === '—', emptyRight = right === '' || right === '—';
                    if (emptyLeft !== emptyRight) return emptyLeft ? 1 : -1;
                    const comparison = typeof left === 'number' && typeof right === 'number'
                        ? left - right : collator.compare(String(left), String(right));
                    return comparison ? comparison * (descending ? -1 : 1)
                        : originalOrder.get(a) - originalOrder.get(b);
                }).forEach(row => body.append(row));
            });
        });
        reset.addEventListener('click', () => {
            input.value = ''; headers.forEach(item => item.removeAttribute('aria-sort'));
            rows.forEach(row => body.append(row)); filter(); input.focus();
        });
        filter();
    });
})();
