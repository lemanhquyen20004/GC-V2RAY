/* UI adapter only. The engine and run-mode selection remain controlled by the original code. */
(function () {
    'use strict';
    const power = document.getElementById('gc-power');
    const elapsed = document.getElementById('gc-elapsed');
    const label = document.getElementById('gc-timer-label');
    const badge = document.getElementById('service-status');
    const tabMenu = document.getElementById('tab-menu');
    const tabMenuButton = document.getElementById('tab-menu-btn');
    let running = null, started = 0, pending = false, probeBusy = false, pendingAt = 0;
    const language = () => document.documentElement.lang || 'en';
    const labels = {en:'Connection time',vi:'Thời gian kết nối','zh-CN':'连接时长','zh-TW':'連線時間',ru:'Время подключения'};
    function draw() {
        const sec = running ? Math.max(0, Math.floor((Date.now() - started) / 1000)) : 0;
        elapsed.textContent = [Math.floor(sec/3600),Math.floor(sec/60)%60,sec%60].map(n=>String(n).padStart(2,'0')).join(':');
        label.textContent = labels[language()] || labels.en;
        power.setAttribute('aria-label', t(running ? 'btn_stop' : 'btn_start'));
    }
    window.gcEngineStatus = function (active) {
        if (active && running !== true) started = Date.now();
        if (!active) started = 0;
        if (pending && (running !== active || Date.now() - pendingAt >= 10000)) pending = false;
        running = active;
        document.body.classList.toggle('gc-running', active);
        power.setAttribute('aria-pressed', String(active));
        power.disabled = pending;
        draw();
    };
    document.getElementById('gc-mode').textContent = MV_NONROOT ? 'NON-ROOT · VPN' : 'ROOT';
    power.addEventListener('click', function () {
        if (running === null || pending) return;
        pending = true; pendingAt = Date.now(); power.disabled = true;
        // Use exactly the same entry point as the two original buttons.
        Promise.resolve(toggleService(running ? 'stop' : 'start')).catch(()=>{pending=false;power.disabled=false;});
    });
    function probe() {
        if (document.hidden || probeBusy || typeof ksu !== 'object' || typeof ksu.exec !== 'function') return;
        probeBusy = true;
        execShell(`${MODDIR}/bin/xhuskydg_helper proxy_control status`, (status, stderr, errno) => {
            probeBusy = false;
            const active = errno === 0;
            const changed = running !== active;
            window.gcEngineStatus(active);
            if (changed || badge.classList.contains('active') !== active) updateStatusDisplay();
        });
    }
    function syncNav() {
        const activeId = document.querySelector('.tab-content.active')?.id;
        const navId = activeId === 'tab-proxyinfo' ? 'tab-dashboard' : activeId;
        document.querySelectorAll('[data-gc-tab]').forEach(button => {
            const current = button.dataset.gcTab === navId;
            button.classList.toggle('gc-current', current);
            if (current) button.setAttribute('aria-current', 'page');
            else button.removeAttribute('aria-current');
        });
        tabMenuButton.classList.toggle('gc-current', !!tabMenu.querySelector('.tab-menu-item.active'));
    }

    tabMenu.addEventListener('cancel', event => {
        event.preventDefault();
        closeTabMenu();
    });
    tabMenu.addEventListener('click', event => {
        event.stopPropagation();
        if (event.target !== tabMenu) return;
        const bounds = tabMenu.getBoundingClientRect();
        if (event.clientY < bounds.top || event.clientX < bounds.left || event.clientX > bounds.right) {
            closeTabMenu();
        }
    });

    const ob = new MutationObserver(syncNav);
    document.querySelectorAll('.tab-content').forEach(el=>ob.observe(el,{attributes:true,attributeFilter:['class']}));
    syncNav();
    setInterval(draw, 1000);
    setInterval(probe, 3000);
    document.addEventListener('visibilitychange',()=>{if(!document.hidden){draw();probe();}});
})();
