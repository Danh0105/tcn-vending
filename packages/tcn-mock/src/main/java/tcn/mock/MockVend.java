package tcn.mock;

import tcn.protocol.Commands;
import tcn.protocol.Frame;
import tcn.protocol.Response;
import tcn.protocol.StreamingParser;
import tcn.protocol.VendSession;

public final class MockVend {
    private MockVend() {}

    public static VendSession.State run(String id, int slot, int price, MockSerialTransport.Scenario scenario) {
        VendSession session = new VendSession(3000, 10000);
        MockSerialTransport transport = new MockSerialTransport(scenario, false);
        StreamingParser parser = new StreamingParser();
        transport.write(session.begin(id, slot, Integer.toString(price), Commands.SelectionFormat.SLOT_PREFIX, 0).bytes());
        receive(transport, parser, session, 1);
        if (session.state() == VendSession.State.SELECTED) {
            transport.write(session.vendSelected(2).bytes());
            receive(transport, parser, session, 3);
        }
        session.tick(13002);
        return session.state();
    }

    private static void receive(MockSerialTransport transport, StreamingParser parser, VendSession session, long now) {
        byte[] bytes;
        while ((bytes = transport.poll()) != null) {
            for (Frame frame : parser.feed(bytes)) session.receive(Response.decode(frame), now);
        }
    }
}
