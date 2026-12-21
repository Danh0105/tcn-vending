#ifndef TCN_COMMON_QUERY_H
#define TCN_COMMON_QUERY_H

#include <stdio.h>

enum {
    TCN_QUERY_SLOTS, TCN_QUERY_TEMPERATURE, TCN_QUERY_PAYMENT, TCN_QUERY_BALANCE,
    TCN_QUERY_ESCROW, TCN_QUERY_LOW_CHANGE, TCN_QUERY_COMMUNICATION_ERROR,
    TCN_QUERY_PAYMENT_ERROR, TCN_QUERY_BILL_TYPES, TCN_QUERY_MAX_MONEY, TCN_QUERY_NON_MDB,
    TCN_QUERY_COUNT
};

static inline int tcn_query_frame(int query, char *wire, size_t capacity) {
    static const char *const payloads[] = {
        "|C|", "|D|", "|B|", "|G|", "|O|3|", "|O|28|", "|O|63|", "|O|64|", "|O|65|", "|O|68|", "|O|69|"
    };
    if (query < 0 || query >= TCN_QUERY_COUNT || !wire || capacity == 0) return 0;
    const char *payload = payloads[query];
    unsigned int checksum = 0;
    for (const unsigned char *byte = (const unsigned char *)payload; *byte; ++byte) checksum += *byte;
    int length = snprintf(wire, capacity, "$$$%s%u%%%%%%", payload, checksum);
    return length > 0 && (size_t)length < capacity ? length : 0;
}

static inline int tcn_query_permitted(int query, int phase) {
    if (query < 0 || query >= TCN_QUERY_COUNT) return 0;
    if (phase == 2) return query <= TCN_QUERY_TEMPERATURE;
    if (phase == 7) return query == TCN_QUERY_PAYMENT || query == TCN_QUERY_BALANCE;
    if (phase != 4 && phase != 5) return 0;
    return query == TCN_QUERY_TEMPERATURE || query == TCN_QUERY_PAYMENT || query == TCN_QUERY_BALANCE
        || (phase == 5 && query >= TCN_QUERY_ESCROW);
}
#endif
