import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import tcn.protocol.BoardPrices;
import tcn.protocol.CashDisplay;
import tcn.protocol.CommonMachine;
import tcn.protocol.Frame;
import tcn.protocol.Response;

/** Offline replay of Common RX frames. No Android or UART access. */
public final class PriceSyncReplay {
    private static final Pattern WIRE = Pattern.compile("[$]{3}[|][0-9]+[|][^%]*%%%");
    public static void main(String[] files) throws Exception {
        CommonMachine machine = null;
        for (String file : files) {
            if (file.startsWith("--model=")) {
                machine = new CommonMachine(file.substring(8));
                continue;
            }
            BoardPrices.Port port = new BoardPrices.Port() {
                public boolean send(int slot, int price) { throw new AssertionError("Unexpected TX"); }
                public boolean select(int slot, int price) { throw new AssertionError("Unexpected selection"); }
                public void status(String message) {}
                public void observed(int slot, int price) {}
            };
            BoardPrices board = new BoardPrices(port,0);
            java.util.List<Response> captured = new java.util.ArrayList<Response>();
            int valid=0, invalid=0, balances=0, selected=0, rows=0, decimals=0;
            Set<Integer> slots = new TreeSet<Integer>();
            Set<Integer> outside = new TreeSet<Integer>();
            try (BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(file),"UTF-8"))) {
                String line;
                while ((line = in.readLine()) != null) {
                    Matcher match = WIRE.matcher(line);
                    while (match.find()) {
                        Frame f;
                        try { f = Frame.parse(match.group()); }
                        catch (IllegalArgumentException badFrame) { invalid++; continue; }
                        Response r = Response.decode(f);
                        if (machine != null) machine.observe(r);
                        board.receive(r, ++valid);
                        captured.add(r);
                        if (CashDisplay.statusBalance(r) != null) balances++;
                        if (r.kind == Response.Kind.SELECTED) selected++;
                        if (r.kind == Response.Kind.SLOT_INFO) {
                            rows++;
                            slots.add(r.slot());
                            if (r.slot() > 49) outside.add(r.slot());
                            if (r.price()!=null && r.price().contains(".")) decimals++;
                        }
                    }
                }
            }
            if (valid==0) throw new IllegalArgumentException("No valid frames in " + file);
            int max = slots.isEmpty() ? 1 : java.util.Collections.max(slots);
            if (machine != null) {
                if (!machine.ready()) throw new IllegalArgumentException("Board identity missing or conflicting");
                max = machine.slots();
                System.out.println("UART=" + machine.path + " firmware=" + machine.firmware()
                        + " slots=" + max + " defaultDongPerUnit=" + machine.defaultUnit());
            }
            BoardPrices universal = new BoardPrices(port,0,max,true);
            long at = 0;
            for (Response r : captured) universal.receive(r,++at);
            System.out.println(file + " valid=" + valid + " invalid=" + invalid + " balances=" + balances
                + " selections=" + selected + " RX25=" + rows + " decimalRows=" + decimals
                + " distinctSlots=" + slots.size() + " outside49=" + outside.size()
                + " PriceSyncKnownSlots=" + board.count() + " UniversalKnownSlots=" + universal.count());
        }
    }
}
