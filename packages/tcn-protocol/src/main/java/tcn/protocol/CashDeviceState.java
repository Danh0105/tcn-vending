package tcn.protocol;

/** Physical states are promoted only by evidence appropriate to the installed validator. */
public enum CashDeviceState {
    DISABLED, READY, ACCEPTING, ESCROW, STACKED, REJECTED, CREDIT_AVAILABLE, FAULT, UNKNOWN
}
