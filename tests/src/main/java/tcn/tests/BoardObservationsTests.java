package tcn.tests;
import tcn.protocol.BoardObservations;
import tcn.protocol.BoardPrices;
import tcn.protocol.Frame;
import tcn.protocol.Response;

public final class BoardObservationsTests {
    private static Response rx(String payload) { return Response.decode(Frame.build(payload)); }
    private static void check(boolean value) { if(!value) throw new AssertionError("Board observation mismatch"); }
    public static void main(String[] args) {
        BoardObservations o=new BoardObservations("INBOX310");
        check(!o.snapshot().identified && o.snapshot().lastRx==-1 && o.snapshot().stocks[3]==-1 && o.snapshot().balance==null);
        o.receive(rx("|17|49|0|"),10);
        o.receive(rx("|31|226:1:1:1:54:41|17111.8|1803160058|"),20);
        check(o.snapshot().identified && o.snapshot().slotCount==49 && "1803160058".equals(o.snapshot().boardId));
        o.receive(rx("|25|2|3|5|199|0|0|1|1|5||"),30);
        check(o.snapshot().stocks[3]==0 && o.snapshot().works[3]==0 && o.snapshot().inventoryAt[3]==30);
        o.receive(rx("|27|3|5|"),40);
        check(o.snapshot().stocks[3]==0 && o.snapshot().inventoryAt[3]==30);
        o.receive(rx("|25|2|3|5|199|bad|0|1|1|5||"),50);
        check(o.snapshot().stocks[3]==0 && o.snapshot().inventoryAt[3]==30);
        o.receive(rx("|38|1|0|0|0|"),60);
        check(o.snapshot().balance.signum()==0 && o.snapshot().balanceAt==60);
        o.receive(rx("|6|5|3|1|"),70);
        check(o.snapshot().balanceAt==60);
        BoardObservations.Snapshot copy=o.snapshot(); copy.stocks[3]=99;
        check(o.snapshot().stocks[3]==0);
        o.receive(rx("|31|226:1:1:1:54:41|17111.9|1803160058|"),80);
        check(o.snapshot().conflict && !o.snapshot().identified);
        BoardPrices prices=new BoardPrices(new BoardPrices.Port() {
            public boolean send(int slot,int price) { return true; }
            public boolean select(int slot,int expected) { throw new AssertionError("Telemetry selected a slot"); }
            public void observed(int slot,int price) { }
            public void status(String message) { }
        },0,49,true);
        prices.receive(rx("|35|74|5|"),100);
        check(prices.observations(101)[2][1]==-1);
        prices.receive(rx("|25|2|3|5|199|199|0|1|1|5||"),200);
        check(prices.observations(300)[2][1]==500 && prices.observations(300)[2][2]==100);
        prices.receive(rx("|25|2|3|5|199|199|0|1|1|5||"),1000);
        check(prices.observations(1100)[2][2]==100);
        check(prices.observations(61000)[2][1]==-1);
        System.out.println("PASS: Board source, inventory, balance, identity and price freshness");
    }
}
