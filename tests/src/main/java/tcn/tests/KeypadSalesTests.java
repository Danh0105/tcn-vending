package tcn.tests;

import java.util.HashMap;
import java.util.Map;
import tcn.protocol.Frame;
import tcn.protocol.KeypadSales;
import tcn.protocol.KeypadSales.State;
import tcn.protocol.Response;

public final class KeypadSalesTests implements KeypadSales.Sink {
    private final Map<String,KeypadSales.Sale> rows = new HashMap<String,KeypadSales.Sale>();
    private final KeypadSales sales = new KeypadSales(this);
    private long now;
    @Override public void save(KeypadSales.Sale sale) {
        KeypadSales.Sale old = rows.put(sale.id, sale);
        require(old == null || old.pending(), "terminal row rewritten");
    }
    private void frames(String... data) {
        for (String frame : data) {
            sales.receive(Response.decode(Frame.parse(frame)), now += 100);
        }
    }
    private static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
    private void run() {
        String pick = "$$$|27|3|5|705%%%", motor = "$$$|38|20|3|0|0|1096%%%";
        String next = "$$$|28|3|5|706%%%", sold = "$$$|6|5|3|1|827%%%";
        String empty = "$$$|38|4|0|0|0|1047%%%";
        frames("$$$|38|1|15|0|0|1098%%%", "$$$|2|20|20|742%%%");
        require(rows.isEmpty(), "cash reports cannot create sales");
        frames(pick, pick, "$$$|37|480|634%%%", motor, next);
        require(sales.current().state == State.DISPENSING, "RX28 is not sufficient to cancel");
        frames(sold, sold, "$$$|38|1|10|0|0|1093%%%", motor, next, sold);
        require(rows.size() == 1 && sales.current().state == State.SOLD, "replayed result");
        now += 3000;
        frames(pick, motor, next, sold);
        require(rows.size() == 2 && sales.current().state == State.SOLD, "second real sale");
        frames(empty, empty);
        require(rows.size() == 3 && sales.current().state == State.UNAVAILABLE, "unavailable without selection");
        frames(pick, empty, sold);
        require(sales.current().state == State.UNAVAILABLE, "late result after refusal");
        frames(pick, motor, Frame.build("|6|5|3|0|").wire);
        require(sales.current().state == State.FAILED, "failed vend");
        frames(pick, motor, Frame.build("|6|6|3|1|").wire);
        require(sales.current().state == State.REVIEW, "mismatched price");
        frames(pick, motor, "$$$|6|5|1|1|825%%%");
        require(sales.current().state == State.REVIEW, "mismatched slot");
        frames(pick, motor);
        now += 31000;
        frames(sold);
        require(sales.current().state == State.REVIEW, "late result");
        frames(pick);
        sales.close(now);
        require(sales.current().state == State.REVIEW, "interrupted selection");
        int revenue = 0;
        for (KeypadSales.Sale s : rows.values()) if (s.state == State.SOLD) revenue += s.price.intValueExact();
        require(revenue == 10, "revenue total");
        KeypadSalesTests orphan = new KeypadSalesTests();
        orphan.frames(sold, sold);
        require(orphan.rows.size() == 1 && orphan.sales.current().state == State.REVIEW, "orphan result");
    }
    public static void main(String[] args) {
        new KeypadSalesTests().run();
        System.out.println("PASS: keypad transactions, duplicate reports and review");
    }
}
