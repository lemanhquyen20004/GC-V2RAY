// The APK bridge reads and writes Android's own saved hotspot configuration.
let hotspotConfigBusy = false;

function onHotspotConfigToggle() {
    const panel = document.getElementById('hotspot-config');
    const form = document.getElementById('hotspot-config-form');
    if (!panel.open) {
        form.reset();
        form.hidden = true;
        updateHotspotPasswordField();
        return;
    }
    if (hotspotConfigBusy) return;
    form.hidden = true;
    hotspotConfigRequest(null, result => {
        if (!result.ok) {
            showHotspotConfigStatus(result.reason);
            return;
        }
        document.getElementById('hotspot-ssid').value = result.ssid || '';
        document.getElementById('hotspot-password').value = result.password || '';
        showHotspotConfigOption('hotspot-security', result.security);
        showHotspotConfigOption('hotspot-band', result.band);
        document.getElementById('hotspot-hidden').checked = result.hidden === true;
        updateHotspotPasswordField();
        showHotspotConfigStatus('');
        form.hidden = false;
    });
}

function showHotspotConfigOption(id, value) {
    const select = document.getElementById(id);
    select.querySelector('[data-current]')?.remove();
    if (!Array.from(select.options).some(option => option.value === String(value))) {
        const option = new Option(t('hotspot_config_current'), String(value));
        option.dataset.current = '';
        select.add(option);
    }
    select.value = String(value);
}

function updateHotspotPasswordField() {
    const security = document.getElementById('hotspot-security').value;
    const password = document.getElementById('hotspot-password');
    document.getElementById('hotspot-password-row').hidden = security === '0' || security === '4' || security === '5';
    password.type = document.getElementById('hotspot-password-visible').checked ? 'text' : 'password';
}

function saveHotspotConfiguration() {
    if (hotspotConfigBusy) return;
    const security = Number(document.getElementById('hotspot-security').value);
    const password = document.getElementById('hotspot-password');
    const changes = {
        ssid: document.getElementById('hotspot-ssid').value,
        password: security === 0 ? '' : password.value,
        security,
        band: Number(document.getElementById('hotspot-band').value),
        hidden: document.getElementById('hotspot-hidden').checked
    };
    const utf8 = new TextEncoder();
    if (!changes.ssid.trim() || utf8.encode(changes.ssid).length > 32) {
        showHotspotConfigStatus('invalid');
        return;
    }
    hotspotConfigRequest(changes, result => {
        if (result.ok) {
            document.getElementById('hotspot-config').open = false;
            showToast(t('toast_settings_saved'), 'success');
        } else {
            showHotspotConfigStatus(result.reason);
        }
    });
}

function hotspotConfigRequest(changes, done) {
    const panel = document.getElementById('hotspot-config');
    const button = document.getElementById('hotspot-config-save');
    const k = window.ksu;
    if (!k || typeof k.hotspotWifiConfiguration !== 'function') {
        done({ ok: false, reason: 'unsupported' });
        return;
    }
    hotspotConfigBusy = button.disabled = true;
    showHotspotConfigStatus('loading');
    const finish = (code, out) => {
        hotspotConfigBusy = button.disabled = false;
        delete window.__hotspotConfigCb;
        if (!panel.open) return;
        let result;
        try { result = code === 0 ? JSON.parse(out) : null; } catch (e) {}
        done(result || { ok: false, reason: 'unsupported' });
    };
    window.__hotspotConfigCb = finish;
    try {
        k.hotspotWifiConfiguration(changes ? JSON.stringify(changes) : '', '__hotspotConfigCb');
    } catch (e) {
        finish(1, '');
    }
}

function showHotspotConfigStatus(reason) {
    const status = document.getElementById('hotspot-config-status');
    const messages = {
        unsupported: 'hotspot_config_unavailable',
        active: 'hotspot_config_active',
        invalid: 'hotspot_config_invalid',
        loading: 'loading_please_wait'
    };
    status.textContent = reason ? t(messages[reason] || messages.unsupported) : '';
    status.hidden = !reason;
}

function openHotspotSystemSettings() {
    if (typeof window.ksu?.hotspotOpenSystemSettings === 'function') {
        window.ksu.hotspotOpenSystemSettings();
    } else {
        showToast(t('hotspot_config_unavailable'), 'error');
    }
}

const trafficDeviceNamesKey = 'gc_hotspot_device_names';
let trafficRenameMac = '';
const trafficDeviceNames = (() => {
    try { return new Map(Object.entries(JSON.parse(localStorage.getItem(trafficDeviceNamesKey) || '{}'))); }
    catch (e) { return new Map(); }
})();

function trafficDeviceName(mac) {
    if (!mac) return '';
    return trafficDeviceNames.get(mac) || _shizukuInfo?.clientNames?.[mac] || '';
}

function openTrafficDeviceName(mac) {
    if (!_TMON_MAC_RE.test(mac)) return;
    trafficRenameMac = mac;
    const field = document.getElementById('traffic-name-value');
    field.value = trafficDeviceName(mac);
    document.getElementById('traffic-name-overlay').style.display = 'flex';
    field.focus();
}

function closeTrafficDeviceName() {
    trafficRenameMac = '';
    document.getElementById('traffic-name-overlay').style.display = 'none';
}

function saveTrafficDeviceName() {
    if (!trafficRenameMac) return;
    const name = document.getElementById('traffic-name-value').value.trim();
    if (name) trafficDeviceNames.set(trafficRenameMac, name);
    else trafficDeviceNames.delete(trafficRenameMac);
    try {
        localStorage.setItem(trafficDeviceNamesKey, JSON.stringify(Object.fromEntries(trafficDeviceNames)));
    } catch (e) {
        showToast(t('hotspot_save_failed'), 'error');
    }
    closeTrafficDeviceName();
    pollTraffic();
}
