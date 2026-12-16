/* New notifications use the same session and protected POST as the notification page. */
(function () {
    'use strict';
    var cursor = Number(document.body.getAttribute('data-notification-cursor') || 0);
    var stack = document.getElementById('notificationToasts');
    var busy = false;
    function show(item) {
        var card = document.createElement('section');
        card.className = 'notification-toast';
        var title = document.createElement('strong');
        title.textContent = 'Новое уведомление';
        var message = document.createElement('p');
        message.textContent = item.message;
        var form = document.createElement('form');
        form.method = 'post';
        form.action = '/notifications/' + item.id + '/open';
        var token = document.createElement('input');
        token.type = 'hidden';
        token.name = document.querySelector('meta[name=csrf-name]').content;
        token.value = document.querySelector('meta[name=csrf-token]').content;
        var open = document.createElement('button');
        open.textContent = 'Открыть';
        var close = document.createElement('button');
        close.type = 'button';
        close.className = 'btn-muted';
        close.textContent = 'Скрыть';
        close.onclick = function () { card.remove(); };
        form.append(token, open, close);
        card.append(title, message, form);
        stack.append(card);
        while (stack.children.length > 3) stack.firstElementChild.remove();
    }
    function poll() {
        if (busy || document.hidden || !window.fetch) return;
        busy = true;
        fetch('/notifications/feed?after=' + cursor, {credentials: 'same-origin', cache: 'no-store', headers: {'Accept': 'application/json'}})
            .then(function (response) {
                if (!response.ok || response.redirected) throw new Error('Session unavailable');
                return response.json();
            }).then(function (feed) {
                var badge = document.getElementById('notificationBadge');
                if (badge) { badge.textContent = String(feed.unread); badge.hidden = feed.unread === 0; }
                feed.items.forEach(function (item) { show(item); cursor = Math.max(cursor, item.id); });
            }).catch(function () { /* Keep the page usable during a network interruption. */ })
            .then(function () { busy = false; });
    }
    setInterval(poll, 3000);
    document.addEventListener('visibilitychange', poll);
    window.addEventListener('focus', poll);
    poll();
}());
