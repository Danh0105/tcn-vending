package tcn.protocol;

/** Routes Common RX 20 and 38 independently of any in-flight command. */
public final class BoardEventDispatcher {
    public interface Listener {
        void onBoardEvent(Response event);
    }

    private final Listener listener;

    public BoardEventDispatcher(Listener listener) {
        this.listener = listener;
    }

    /** Returns true when the frame belongs to the board-event path. */
    public boolean dispatch(Response response) {
        switch (response.kind) {
            case KEY:
            case MACHINE_STATE:
                listener.onBoardEvent(response);
                return true;
            default:
                return false;
        }
    }
}
