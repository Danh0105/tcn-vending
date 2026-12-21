package tcn.simulator;

import java.nio.charset.Charset;
import java.util.Locale;
import tcn.mock.MockSerialTransport;
import tcn.protocol.Commands;
import tcn.protocol.Frame;
import tcn.protocol.Response;
import tcn.protocol.StreamingParser;
import tcn.protocol.VendSession;

public final class Main {
    public static final boolean simulationMode = true;
    public static final boolean enableHardwareCommands = false;
    private static final Charset ASCII = Charset.forName("US-ASCII");
    private static final long SELECT_MS = 3000;
    private static final long VEND_MS = 15000;

    private final MockSerialTransport transport;
    private final StreamingParser parser = new StreamingParser();
    private final VendSession session = new VendSession(SELECT_MS, VEND_MS);
    private Commands.SelectionFormat selectionFormat;

    private Main(MockSerialTransport.Scenario scenario, boolean legacy) {
        transport = new MockSerialTransport(scenario, legacy);
    }

    public static void main(String[] args) {
        if (args.length > 2 || (args.length == 2 && !"legacy".equals(args[1]) && !"modern".equals(args[1]))) {
            usage();
            System.exit(2);
            return;
        }
        MockSerialTransport.Scenario scenario = MockSerialTransport.Scenario.SUCCESS_10;
        if (args.length > 0) {
            try {
                scenario = MockSerialTransport.Scenario.valueOf(args[0].toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException invalid) {
                usage();
                System.exit(2);
                return;
            }
        }
        boolean legacy = args.length == 2 && "legacy".equals(args[1]);
        System.out.println("TCN Simulator [MOCK]  simulationMode=" + simulationMode
                + "  enableHardwareCommands=" + enableHardwareCommands);
        new Main(scenario, legacy).run();
    }

    private static void usage() {
        System.err.println("Usage: java -jar build/tcn-simulator.jar"
                + " [SUCCESS_10|SUCCESS_16|FAILURE_16|SELECT_TIMEOUT|VEND_TIMEOUT|MALFORMED_16]"
                + " [legacy|modern]");
    }

    private void run() {
        exchange(Commands.query(Commands.Query.MACHINE_INFO), 0);
        exchange(Commands.query(Commands.Query.SLOTS), 0);
        exchange(Commands.query(Commands.Query.TEMPERATURE), 0);
        exchange(Commands.query(Commands.Query.PAYMENT), 0);
        exchange(Commands.query(Commands.Query.BALANCE), 0);
        exchange(Commands.query(Commands.Query.KEYS), 0);
        exchange(session.begin("MOCK-ORDER-1", 11, "12.50", selectionFormat, 0), 1);
        if (session.state() == VendSession.State.SELECTED) {
            exchange(session.vendSelected(2), 3);
        }
        session.tick(SELECT_MS + VEND_MS);
        System.out.println("[MOCK] Final state=" + session.state()
                + ", vend frames sent=" + transport.vendRequests()
                + ", rejected RX frames=" + parser.rejectedFrames());
    }

    private void exchange(Frame request, long now) {
        System.out.println("[MOCK TX] " + request.wire);
        transport.write(request.bytes());
        byte[] chunk;
        while ((chunk = transport.poll()) != null) {
            System.out.println("[MOCK RX chunk] " + new String(chunk, ASCII));
            for (Frame frame : parser.feed(chunk)) {
                Response response = Response.decode(frame);
                if (response.kind == Response.Kind.MACHINE_INFO) {
                    selectionFormat = Commands.stockSelectionFormat(response.field(2));
                }
                VendSession.State before = session.state();
                session.receive(response, now);
                System.out.println("[MOCK decoded] " + response.kind + " " + frame.fields);
                if (before != session.state()) {
                    System.out.println("[MOCK state] " + before + " -> " + session.state());
                }
            }
        }
    }
}
