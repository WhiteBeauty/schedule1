/* Время отсчитывается от ответа сервера, независимо от часового пояса браузера. */
(function () {
    'use strict';
    const loadedAt = performance.now();
    function label(seconds) {
        const prefix = seconds < 0 ? 'Просрочка: ' : 'До срока: ';
        const minutes = Math.floor(Math.abs(seconds) / 60);
        if (!minutes) return prefix + 'менее 1 мин';
        return prefix + (minutes >= 1440 ? Math.floor(minutes / 1440) + ' дн. ' : '')
            + (minutes >= 60 ? Math.floor(minutes / 60) % 24 + ' ч ' : '') + minutes % 60 + ' мин';
    }
    function update() {
        const elapsed = Math.floor((performance.now() - loadedAt) / 1000);
        document.querySelectorAll('[data-deadline-running="true"]').forEach(node => {
            if (!node.dataset.deadlineSeconds) return;
            const seconds = Number(node.dataset.deadlineSeconds) - elapsed;
            node.textContent = label(seconds);
            node.dataset.state = seconds < 0 ? 'overdue' : seconds <= 86400 ? 'due-soon' : 'within';
        });
    }
    update();
    setInterval(update, 1000);
    document.addEventListener('visibilitychange', update);
})();
