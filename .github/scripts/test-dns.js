// Run with node .github/scripts/test-dns.js from the repository root.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const events = { addEventListener() {} };
const ui = vm.createContext({ window: events, document: events, setTimeout() {}, console, assert });
for (const name of ['helper', 'vars', 'main']) {
    const file = 'app/src/main/assets/webroot/' + name + '.js';
    vm.runInContext(fs.readFileSync(file, 'utf8'), ui, { filename: file });
}
vm.runInContext(`
    const saved = { ...advSettings, localDns: true, dnsOutboundDomain: '9.9.9.9' };
    const servers = () => _buildOutboundDnsServers(dnsSettingsFor(saved)).map(s => s.address);
    assert.deepEqual(servers(), ['localdns']);
    saved.dnsSystemResolveOutbound = false;
    assert.deepEqual(servers(), ['9.9.9.9']);
    saved.localDns = false;
    const effective = dnsSettingsFor(saved);
    for (const key of DNS_SETTING_KEYS) assert.equal(effective[key], DNS_SETTINGS_DEFAULTS[key]);
    assert.deepEqual(servers(), ['localdns']);
    saved.localDns = true;
    assert.deepEqual(servers(), ['9.9.9.9']);
    let pins = 0;
    resolveOutboundViaSystemDns = config => { pins++; return config; };
    getLocalAddresses = async () => [{addr: '192.168.1.5'}];
    const config = JSON.stringify({dns: {hosts: {}}, outbounds: []});
    finalizeConfigDns(config).then(result => {
        const cfg = JSON.parse(result);
        assert.equal(pins, 0);
        assert.deepEqual(cfg.dns.hosts, {'gateway.local': ['192.168.1.5']});
        assert.equal(cfg._mv2r_dyn.resolve, undefined);
    });
`, ui);
