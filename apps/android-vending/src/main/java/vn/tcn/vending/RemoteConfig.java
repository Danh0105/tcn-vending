package vn.tcn.vending;

/** VPS remote-control endpoint for this machine: isolated service, its own port.
 *  Migrated off the old VPS (160.250.132.49); TOKEN is blank until an operator provisions a
 *  fresh per-device credential for the new VPS — the old token is never reused. Remote vending
 *  stays locked by LOCAL_ONLY regardless of whether this is provisioned. */
final class RemoteConfig {
    static final String BASE_URL = "https://160.250.132.143:8097";
    static final String DEVICE_ID = "inbox310-1";
    static final String TOKEN = "";

    private RemoteConfig() {}
}
