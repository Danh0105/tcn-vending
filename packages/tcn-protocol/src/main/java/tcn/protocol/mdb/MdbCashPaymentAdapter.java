package tcn.protocol.mdb;

import java.math.BigDecimal;
import tcn.protocol.mdb.TcnMdbBridgeCodec.Frame;

/** Presents observations for reconciliation. Bridge frames cannot authorize a credit. */
public final class MdbCashPaymentAdapter {
    public enum State { DISABLED }

    private MdbCashEvent lastObservation;

    public State state() { return State.DISABLED; }
    public BigDecimal creditedTotal() { return BigDecimal.ZERO; }
    public MdbCashEvent lastObservation() { return lastObservation; }

    public MdbCashEvent observe(Frame frame) {
        MdbCashEvent observation = MdbCashEvent.decode(frame);
        if (observation != null) lastObservation = observation;
        return observation;
    }
}
