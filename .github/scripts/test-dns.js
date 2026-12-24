// Run with node .github/scripts/test-dns.js from the repository root.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const events = { addEventListener() {} };
const ui = vm.createContext({ window: events, document: events, setTimeout() {}, console, assert, URL, URLSearchParams, atob, btoa });
for (const name of ['helper', 'vars', 'main']) {
    const file = 'app/src/main/assets/webroot/' + name + '.js';
    vm.runInContext(fs.readFileSync(file, 'utf8'), ui, { filename: file });
}
vm.runInContext(`
    const saved = { ...advSettings, localDns: true, dnsPreset: 'custom', dnsOutboundDomain: '9.9.9.9' };
    const servers = () => _buildOutboundDnsServers(dnsSettingsFor(saved)).map(s => s.address);
    assert.deepEqual(servers(), ['localdns']);
    saved.dnsSystemResolveOutbound = false;
    assert.deepEqual(servers(), ['9.9.9.9']);
    saved.localDns = false;
    const effective = dnsSettingsFor(saved);
    const defaults = applyDnsPreset(DNS_SETTINGS_DEFAULTS);
    for (const key of DNS_SETTING_KEYS) assert.equal(effective[key], defaults[key]);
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

vm.runInContext(`
    const hops = ['a', 'b', 'c'].map(name => 'https://' + name + '.example:443');
    const single = JSON.parse(convert_uri_to_xray_json(hops[0], advSettings));
    assert.equal(single.error, undefined);
    assert.equal(sanitizeUpstreamIface("auto_workaround"), "auto");
    assert.equal(sanitizeUpstreamIface("wlan0"), "wlan0");
    const gateway = "gateway.magicv2ray.huskydg.internal";
    assert.equal(single.dns.hosts["gateway.local"], gateway);
    finalizeConfigDns(JSON.stringify(single)).then(text => {
        const cfg = JSON.parse(text);
        assert.equal(cfg.dns.hosts["gateway.local"], gateway);
        assert.equal(cfg._mv2r_dyn, undefined);
    });
    const options = o => o.streamSettings.sockopt;
    const direct = options(single.outbounds.find(o => o.tag === 'direct'));
    assert.equal(direct.domainStrategy, 'UseIP');
    assert.ok(direct.happyEyeballs);
    assert.equal(direct.dialerProxy, undefined);
    assert.deepEqual(options(single.outbounds[0]), direct);
    const chain = JSON.parse(convert_chain_hops_to_xray_json(hops, advSettings));
    const tagged = _chainTaggedOutbounds(buildChainUri(hops), 'group', i => 'hop-' + i, advSettings);
    for (const [exit, middle, entry] of [chain.outbounds, tagged]) {
        assert.deepEqual(options(entry), direct);
        assert.deepEqual(options(middle), {dialerProxy: entry.tag});
        assert.deepEqual(options(exit), {dialerProxy: middle.tag});
    }
`, ui);
