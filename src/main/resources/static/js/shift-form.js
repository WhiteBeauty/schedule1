(function () {
    'use strict';
    const form = document.getElementById('shift-day-form');
    if (!form) return;
    const status = form.elements.status;
    const date = form.elements.workDate;
    const period = form.querySelector('[data-absence-period]');
    const hours = form.querySelector('[data-shift-hours]');

    function updateFields() {
        const absence = ['VACATION', 'SICK'].includes(status.value);
        period.hidden = !absence;
        hours.hidden = status.value !== 'PRESENT';
        form.elements.absenceTo.disabled = !absence;
        form.elements.absenceTo.required = absence;
        form.elements.absenceTo.min = date.value;
        if (form.elements.absenceTo.value < date.value) form.elements.absenceTo.value = date.value;
        form.elements.start.disabled = status.value !== 'PRESENT';
        form.elements.end.disabled = status.value !== 'PRESENT';
    }
    status.addEventListener('change', updateFields);
    date.addEventListener('change', updateFields);
    updateFields();
})();
