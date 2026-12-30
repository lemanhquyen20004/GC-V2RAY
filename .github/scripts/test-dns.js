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

vm.runInContext(`
    const configFor = (opts, vpn = false) => JSON.parse(convert_uri_to_xray_json(
        hops[0], {...advSettings, ...opts}, vpn));
    const inbound = cfg => cfg.inbounds.find(i => i.tag === 'tun-in');
    assert.equal(inbound(single).protocol, 'tun');
    assert.equal(inbound(configFor({rootEngine:'tproxy'}, true)).protocol, 'tun');
    const tp = configFor({rootEngine:'tproxy', localDns:true, fakeDnsLocal:true,
        sniffing:false, dnsPreset:'custom', foreignDns:'tls://dns.example', tcpFastOpen:true,
        fragment:true, fragment_maxsplit:'4'});
    assert.equal(inbound(tp).protocol, 'dokodemo-door');
    assert.equal(inbound(tp).streamSettings.sockopt.tproxy, 'tproxy');
    assert.equal(inbound(tp).settings.followRedirect, true);
    assert.equal(inbound(tp).sniffing.enabled, true);
    assert.deepEqual(inbound(tp).sniffing.destOverride, ['fakedns']);
    assert.ok(tp.dns.servers.some(s => (s.address || s) === 'tls://dns.example'));
    const splitDns = configFor({localDns:true, dnsPreset:'custom', directDns:'9.9.9.9',
        directDnsDomains:'domain:example.net', foreignDns:'tls://dns.example', dnsSystemResolveOutbound:true});
    for (const address of ['9.9.9.9', 'tls://dns.example']) {
        const server = splitDns.dns.servers.find(s => s.address === address);
        assert.deepEqual(server.purpose, ['hijack', 'routing']);
    }
    assert.ok(splitDns.dns.servers.some(s => s.address === 'localdns' && s.purpose?.join() === 'outbound'));
    window.MV_REMOTE = {info:{platform:'pc', os:'windows'}};
    assert.equal(sanitizeUpstreamIface('Ethernet 2'), 'Ethernet 2');
    delete window.MV_REMOTE;
    assert.equal(sanitizeUpstreamIface('Ethernet 2'), 'auto');
    assert.equal(options(tp.outbounds[0]).tcpFastOpen, true);
    assert.equal(tp.outbounds[0].streamSettings.finalmask.tcp[0].settings.maxSplit, '4');
    const block = tp.outbounds.find(o => o.tag === 'block');
    assert.equal(block.protocol, 'freedom');
    assert.equal(block.settings.firewall[0].action, 'block');
    assert.equal(block.settings.firewall[0].reply.type, 'http');
    const dropRule = {outboundTag:'drop', port:'8888'};
    assert.equal(_ruleOutboundType(dropRule), 'builtin');
    assert.equal(_buildCustomRoutingRules([dropRule])[0].outboundTag, 'drop');
    for (const cfg of [tp, single, chain, JSON.parse(customConfigTemplate()), configFor({}, true)]) {
        const drops = cfg.outbounds.filter(o => o.tag === 'drop');
        assert.deepEqual(drops, [{protocol:'freedom', tag:'drop',
            settings:{firewall:[{action:'block', delay:0, logLevel:'none'}]}}]);
    }
    for (const rootEngine of ['bpf2socks', 'tproxy']) {
        const opts = {rootEngine, bpfToken:'0'.repeat(32)};
        const ipv6 = enabled => configFor({...opts, enableIPv6:enabled}).routing.rules
            .filter(r => r.ip?.includes('::/0') && r.inboundTag?.includes('tun-in'));
        assert.deepEqual(ipv6(false).map(r => r.outboundTag), ['drop']);
        assert.deepEqual(ipv6(true), []);
    }

    for (const [tz, preset] of [['Asia/Tehran','iranian'], ['Asia/Shanghai','chinese'],
            ['Europe/Moscow','russian'], ['Asia/Ho_Chi_Minh','global']]) {
        assert.equal(resolveDnsPresetName('auto', tz), preset);
        const stored = {dnsPreset:preset, directDns:'1.2.3.4'};
        assert.equal(applyDnsPreset(stored).directDns, DNS_PRESETS[preset].directDns);
        assert.equal(stored.directDns, '1.2.3.4');
        assert.ok(buildRoutingPreset('auto', tz).length);
    }

    const group = _buildPolicyGroupOutbounds({...advSettings,
        policyGroupsResolved:[{id:'test', type:'failover', uris:hops}]});
    assert.deepEqual(group.balancers.map(b => b.selector[0]), ['pg-test-0-', 'pg-test-1-', 'pg-test-2-']);
    assert.equal(group.rules[0].balancerTag, group.balancers[1].tag);
    assert.equal(group.rules[1].balancerTag, group.balancers[2].tag);
    const [a, b, c] = hops.map((rawUri,i) => ({id:String(i), name:'Shared', rawUri}));
    assert.deepEqual(_keepNodeOrder([b,a], [c,a,b]), [b,a,c]);
    profiles = {'sub.example':{id:'left',nodes:[a]}, 'sub.example (2)':{id:'right',nodes:[b]}};
    assert.equal(_freeSubscriptionName('sub.example'), 'sub.example (3)');
    assert.equal(_resolveRouteNode({subscriptionId:'right',nodeId:b.id}).node, b);
    assert.equal(_resolveRouteNode({subscriptionId:'left',nodeId:b.id}), null);
`, ui);
vm.runInContext(`
    const outboundFor = uri => JSON.parse(convert_uri_to_xray_json(uri,
        {...advSettings, mux:true, mux_connections:5})).outbounds[0];
    const hyLink = 'hy2://user:p%40ss@host.example:4443';
    const hyDetails = getFullNodeDetails(parseProxyUri(hyLink));
    assert.equal(hyDetails.uuid, 'user:p@ss');
    for (const uri of [hyLink, serializeNodeDetailsToUri(hyDetails, 'hysteria2'),
                       convert_outbound_to_uri(outboundFor(hyLink))]) {
        assert.equal(outboundFor(uri).streamSettings.hysteriaSettings.auth, 'user:p@ss');
    }
    for (const uri of ['socks://user:pass@host.example:1080', 'http://user:pass@host.example:1080',
                       'ss://' + btoa('aes-128-gcm:pass') + '@host.example:1080']) {
        const out = outboundFor(uri);
        assert.equal(out.settings.address, 'host.example');
        assert.equal(out.settings.port, 1080);
        assert.equal(out.settings.servers, undefined);
        assert.equal(out.settings.multiplex, undefined);
        assert.equal(out.mux, undefined);
        assert.deepEqual(outboundFor(convert_outbound_to_uri(out)).settings, out.settings);
    }
    const id = '00000000-0000-4000-8000-000000000001';
    const vl = 'vless://' + id + '@host.example:443?security=tls';
    const vmLink = 'vmess://' + btoa(JSON.stringify({id,add:'host.example',port:443,net:'tcp'}));
    for (const uri of [vl, vmLink]) {
        const out = outboundFor(uri);
        assert.equal(out.mux, undefined);
        assert.equal(out.settings.multiplex.maxInnerConns, 5);
    }
    const vision = outboundFor(vl + '&flow=xtls-rprx-vision').settings.multiplex;
    assert.equal(vision.maxInnerConns, undefined);
    assert.equal(vision.xudpMaxInnerConns, 5);
`, ui);
