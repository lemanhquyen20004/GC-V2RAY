/* Model the kernel dropping hotspot routes but retaining the rules and subnet. */
#include <assert.h>
#ifdef TEST_TPROXY
#include "../jni/service/tproxy.c"
#define TABLE TP_REPLY_TABLE
#else
#include "../jni/service/tether.c"
#define TABLE REPLY_TABLE
#endif

static int v4, v6, flushes, rules;

void log_msg(const char *fmt, ...) {}
int nl_route_flush_table(int family, uint32_t table) {
    assert(table == TABLE);
    flushes++;
    return 0;
}
int nl_route_add_net(int family, uint32_t table, const char *dev, const void *dst, int plen) {
    assert(table == TABLE && !strcmp(dev, "ap0"));
    if (family == AF_INET) { assert(plen == 24); v4++; }
    else { assert(family == AF_INET6 && plen == 64); v6++; }
    return 0;
}

#ifdef TEST_TPROXY
int nl_rule_add(const nl_rule *r) { rules++; return 0; }
int nl_rule_del_all(const nl_rule *r) { rules++; return 0; }
static void sync_routes(bool changed) {
    tp_dyn_t d = { .nrt = 2, .rt = {
        { .fam = AF_INET, .plen = 24, .dev = "ap0" },
        { .fam = AF_INET6, .plen = 64, .dev = "ap0" },
    }};
    g_tp_have6 = true; /* IPv6 DNS intercepted while ordinary IPv6 is off. */
    tp_reply_sync(&d, changed);
}
#else
char *nl_addr_show(const char *dev) {
    return strdup("inet 192.168.43.1/24 scope global\ninet6 fd00::1/64 scope global\n");
}
static void sync_routes(bool changed) {
    g_natt = 1;
    strcpy(g_att[0].name, "ap0");
    routes_sync();
}
#endif

int main(void) {
    sync_routes(true);
    assert(v4 == 1 && v6 == 1 && flushes == 2);
    v4 = v6 = flushes = rules = 0;
    sync_routes(false);
    assert(v4 == 1 && v6 == 1 && !flushes && !rules);
    return 0;
}
