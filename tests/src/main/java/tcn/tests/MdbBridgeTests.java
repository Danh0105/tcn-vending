package tcn.tests;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import tcn.protocol.mdb.MdbCashEvent;
import tcn.protocol.mdb.MdbCashPaymentAdapter;
import tcn.protocol.mdb.MdbDeviceDiscovery;
import tcn.protocol.mdb.MdbDeviceInfo;
import tcn.protocol.mdb.MdbDiscoveryCapture;
import tcn.protocol.mdb.TcnMdbBridgeCodec;
import tcn.protocol.mdb.TcnMdbBridgeCodec.Frame;
import tcn.protocol.mdb.TcnMdbBridgeCommand;
import tcn.protocol.mdb.TcnMdbBridgeParser;

public final class MdbBridgeTests {
    private MdbBridgeTests() {}

    public static void main(String[] args) {
        commandChecksums();
        fragmentsAndResynchronization();
        statusAndDiscovery();
        denominationsAndReplay();
        capture();
        System.out.println("PASS: 5 TCN MDB Bridge test groups");
    }

    private static void commandChecksums() {
        String[] expected = {"48010C55", "49010C56", "460301FFFF48", "460300000049", "470301FFFF49", "47030000004A"};
        TcnMdbBridgeCommand[] commands = TcnMdbBridgeCommand.values();
        equal(expected.length, commands.length);
        for (int i = 0; i < expected.length; i++) {
            Frame frame = commands[i].frame();
            equal(expected[i], frame.hex());
            equal(frame.length() + 3, frame.bytes().length);
            equal(frame.hex(), TcnMdbBridgeCodec.decode(frame.bytes()).hex());
        }
    }

    private static void fragmentsAndResynchronization() {
        byte[] money = hex("4B05000027100289");
        byte[] resend = hex("55012177");
        for (int split = 1; split < money.length; split++) {
            TcnMdbBridgeParser parser = new TcnMdbBridgeParser();
            equal(0, parser.feed(Arrays.copyOfRange(money, 0, split)).size());
            equal("4B05000027100289", parser.feed(Arrays.copyOfRange(money, split, money.length)).get(0).hex());
        }
        TcnMdbBridgeParser parser = new TcnMdbBridgeParser();
        List<Frame> parsed = parser.feed(hex("004B050000271002884800" + TcnMdbBridgeCodec.hex(money)
                + TcnMdbBridgeCodec.hex(resend)));
        equal(2, parsed.size());
        equal(1L, parser.checksumErrors());
        equal(1L, parser.lengthErrors());
        TcnMdbBridgeParser truncated = new TcnMdbBridgeParser();
        equal(0, truncated.feed(hex("4BFF" + TcnMdbBridgeCodec.hex(resend))).size());
        equal("55012177", truncated.finish().get(0).hex());
        Frame withEmbeddedHeader = TcnMdbBridgeCodec.encode(0x48, hex("005501217700"));
        byte[] wire = withEmbeddedHeader.bytes();
        TcnMdbBridgeParser nested = new TcnMdbBridgeParser();
        equal(0, nested.feed(Arrays.copyOf(wire, wire.length - 1)).size());
        equal(withEmbeddedHeader.hex(), nested.feed(new byte[]{wire[wire.length - 1]}).get(0).hex());
        Frame max = TcnMdbBridgeCodec.encode(0x48, new byte[255]);
        equal(max.hex(), new TcnMdbBridgeParser().feed(max.bytes()).get(0).hex());
    }

    private static void statusAndDiscovery() {
        equal(0, MdbDeviceInfo.Status.fromWire(0x00).stockCode);
        equal(10, MdbDeviceInfo.Status.fromWire(0x10).stockCode);
        equal(11, MdbDeviceInfo.Status.fromWire(0x11).stockCode);
        equal(12, MdbDeviceInfo.Status.fromWire(0x12).stockCode);
        equal(20, MdbDeviceInfo.Status.fromWire(0x20).stockCode);
        equal(21, MdbDeviceInfo.Status.fromWire(0x21).stockCode);
        equal(-1, MdbDeviceInfo.Status.fromWire(0xA4).stockCode);
        Frame present = TcnMdbBridgeCodec.encode(0x48, hex("000000010101000A"));
        Frame absent = TcnMdbBridgeCodec.encode(0x48, hex("10"));
        equal(1, MdbDeviceInfo.decode(present).multiplier);
        equal(MdbDeviceDiscovery.Result.PAPER_DEVICE_REPORTED_PRESENT, classify(present));
        equal(MdbDeviceDiscovery.Result.PAPER_DEVICE_REPORTED_ABSENT, classify(absent));
        equal(MdbDeviceDiscovery.Result.UNKNOWN, MdbDeviceDiscovery.classify(true, 0, 32, Arrays.asList(present, absent)));
        equal(MdbDeviceDiscovery.Result.INVALID_RESPONSE, classify(TcnMdbBridgeCodec.encode(0x48, hex("00"))));
        equal(MdbDeviceDiscovery.Result.INVALID_RESPONSE, classify(TcnMdbBridgeCommand.QUERY_PAPER.frame()));
        equal(MdbDeviceDiscovery.Result.BRIDGE_RESPONDED, classify(TcnMdbBridgeCodec.decode(hex("55012177"))));
        equal(MdbDeviceDiscovery.Result.BRIDGE_RESPONDED, classify(TcnMdbBridgeCodec.encode(0x49, hex("10"))));
        equal(MdbDeviceDiscovery.Result.NO_RESPONSE, MdbDeviceDiscovery.classify(true, 0, 0, Collections.<Frame>emptyList()));
        equal(MdbDeviceDiscovery.Result.INVALID_RESPONSE, MdbDeviceDiscovery.classify(true, 0, 1, Collections.<Frame>emptyList()));
        equal(MdbDeviceDiscovery.Result.UNKNOWN, MdbDeviceDiscovery.classify(false, 13, 0, Collections.<Frame>emptyList()));
    }

    private static void denominationsAndReplay() {
        Frame amount = TcnMdbBridgeCodec.encode(0x4B, hex("00FFFFFF02"));
        equal(new BigDecimal("167772.15"), MdbCashEvent.decode(amount).denomination);
        equal(new BigDecimal("100.0"), MdbCashEvent.decode(TcnMdbBridgeCodec.encode(0x4B, hex("000003E801"))).denomination);
        equal(new BigDecimal("1000"), MdbCashEvent.decode(TcnMdbBridgeCodec.encode(0x4B, hex("000003E800"))).denomination);
        equal(null, MdbCashEvent.decode(TcnMdbBridgeCodec.encode(0x4B, hex("000003E803"))).denomination);
        equal(null, MdbCashEvent.decode(TcnMdbBridgeCodec.encode(0x4B, hex("00"))));
        equal(null, MdbCashEvent.decode(TcnMdbBridgeCodec.encode(0x48, hex("000000010101000A"))));
        equal(new BigDecimal("12.34"), MdbCashEvent.decode(TcnMdbBridgeCodec.encode(0x4C, hex("0004D202"))).denomination);
        equal(MdbDeviceInfo.Status.STATUS_21, MdbCashEvent.decode(TcnMdbBridgeCodec.encode(0x4B, hex("210003E802"))).status);
        MdbCashPaymentAdapter adapter = new MdbCashPaymentAdapter();
        adapter.observe(amount);
        adapter.observe(amount);
        equal(new BigDecimal("167772.15"), adapter.lastObservation().denomination);
        equal(BigDecimal.ZERO, adapter.creditedTotal());
        MdbCashPaymentAdapter restarted = new MdbCashPaymentAdapter();
        restarted.observe(amount);
        equal(MdbCashPaymentAdapter.State.DISABLED, restarted.state());
        equal(BigDecimal.ZERO, restarted.creditedTotal());
    }

    private static void capture() {
        String trace = "PRE_RX 9 48011059\nTX 10 48010C55\nRX 11 4801\nRX 12 1059\nRESULT rx 0\n";
        equal(MdbDeviceDiscovery.Result.PAPER_DEVICE_REPORTED_ABSENT, MdbDiscoveryCapture.parse(trace).result);
        equal(MdbDeviceDiscovery.Result.UNKNOWN, MdbDiscoveryCapture.parse(trace.replace("48010C55", "460301FFFF48")).result);
        equal(MdbDeviceDiscovery.Result.UNKNOWN, MdbDiscoveryCapture.parse(trace.replace("RESULT rx 0", "RESULT rx 5")).result);
        equal(MdbDeviceDiscovery.Result.INVALID_RESPONSE, MdbDiscoveryCapture.parse(trace.replace("RX 12 1059", "RX 12 1058")).result);
        equal(1L, MdbDiscoveryCapture.parse(trace.replace("RX 12 1059", "RX 12 1058")).checksumErrors);
    }

    private static MdbDeviceDiscovery.Result classify(Frame frame) {
        return MdbDeviceDiscovery.classify(true, 0, frame.bytes().length, Collections.singletonList(frame));
    }

    private static byte[] hex(String text) { return TcnMdbBridgeCodec.parseHex(text); }

    private static void equal(Object expected, Object actual) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError("Expected " + expected + " but got " + actual);
        }
    }
}
