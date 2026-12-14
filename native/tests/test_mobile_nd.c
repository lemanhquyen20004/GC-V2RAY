/* Host test: capture emitted rules without touching netfilter. */
#include <assert.h>
#include "../jni/service/routing.c"

static bool incoming;
static unsigned count;
int ipt_append(ipt_tx *t, const char *chain, const ipt_spec *s)
{
    (void)t;
    assert(count < 12);
    assert(!strcmp(chain, incoming ? "HOTSPOT_PREROUTING" : "XRAY_MARK"));
    assert(!(incoming ? s->out_if : s->in_if));
    assert(!strcmp(incoming ? s->in_if : s->out_if, MOBILE_IF[count / 3]));
    assert(s->target == MVT_RETURN && s->proto == IPPROTO_ICMPV6 && s->icmp);
    unsigned expected[] = { incoming ? 134 : 133, 135, 136 };
    assert(s->icmp_type == expected[count % 3]);
    count++;
    return 0;
}

int main(void)
{
    for (int direction = 0; direction < 2; direction++) {
        incoming = direction;
        count = 0;
        mobile_nd(NULL, incoming);
        assert(count == 12);
    }
    puts("mobile ND rules OK");
}
