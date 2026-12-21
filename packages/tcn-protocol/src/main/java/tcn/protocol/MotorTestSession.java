package tcn.protocol;

/** One write attempt. A board acknowledgement and an operator observation are independent evidence. */
public final class MotorTestSession {
    public enum MotorState { IDLE, SELECTING, SELECTED, MOTOR_RUNNING, WAITING_RESULT, SUCCESS, FAILED, TIMEOUT, UNKNOWN }
    public enum DropSensorState { UNKNOWN }

    private MotorState state = MotorState.IDLE;
    private long started;
    private int slot;
    private boolean acknowledged;
    private Boolean observation;
    private String fault;

    public MotorState state() { return state; }
    public boolean acknowledged() { return acknowledged; }
    public boolean observationRecorded() { return observation != null; }
    public String fault() { return fault; }
    public DropSensorState dropSensor() { return DropSensorState.UNKNOWN; }

    public Frame prepare(int slot, String firmware, int workStatus) {
        if (state != MotorState.IDLE || workStatus != 0 || !TcnMotorCommand.supportsTest(firmware)) {
            throw new IllegalStateException("Motor test requires an unused session, compatible firmware and a working slot");
        }
        Frame frame = TcnMotorCommand.test(slot);
        this.slot = slot;
        state = MotorState.SELECTED;
        return frame;
    }

    public void begin(long nowMs) {
        if (state != MotorState.SELECTED) throw new IllegalStateException("Motor selection required");
        started = nowMs;
        state = MotorState.MOTOR_RUNNING;
    }

    public void sent() {
        if (state == MotorState.MOTOR_RUNNING) state = MotorState.WAITING_RESULT;
    }

    public void receive(Response response, long nowMs) {
        tick(nowMs);
        if (state != MotorState.WAITING_RESULT) return;
        if (response.kind == Response.Kind.CONFIG_OK && "96".equals(response.field(1))) {
            acknowledged = true;
            resolve();
        }
        if (response.kind == Response.Kind.SLOT_FAULT && response.slot() == slot) fault = response.field(2);
    }

    /** The observer reports physical movement; Common acknowledgement only associates the test. */
    public void observe(boolean moved, long nowMs) {
        tick(nowMs);
        if (state == MotorState.WAITING_RESULT && observation == null) {
            observation = moved;
            resolve();
        }
    }

    private void resolve() {
        if (acknowledged && observation != null) state = observation ? MotorState.SUCCESS : MotorState.FAILED;
    }

    public void tick(long nowMs) {
        if (state == MotorState.WAITING_RESULT && nowMs - started >= 15000) state = MotorState.TIMEOUT;
    }

    public void transportLost() {
        if (state == MotorState.MOTOR_RUNNING || state == MotorState.WAITING_RESULT) state = MotorState.UNKNOWN;
    }
}
