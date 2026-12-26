package tcn.tests;

import tcn.protocol.BoardPrices;
import tcn.protocol.CancelTrial;
import tcn.protocol.ManualRefund;
import java.math.BigDecimal;
import tcn.protocol.CancelTrial.Action;
import tcn.protocol.Frame;
import tcn.protocol.CommonMachine;
import tcn.protocol.Response;

public final class BoardPricesTests implements BoardPrices.Port {
    final BoardPrices board = new BoardPrices(this,0);
    int written, sent, slot, price, actual;
    int selected;
    int selectedPrice = 5;
    public boolean select(int id, int expected) {
        check(id==3 && expected==selectedPrice);
        selected++;
        return !offline;
    }
    boolean offline;
    String message = "";
    public boolean send(int id, int value) {
        sent++;
        if (value != 0) written++;
        slot = id;
        price = value;
        return !offline;
    }
    public void observed(int id,int value) { if (id == 3) actual = value; }
    public void status(String s) { message = s; }
    static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    void rx(String payload,long now) { board.receive(Response.decode(Frame.build(payload)),now); }
    void start() {
        rx("|25|2|3|6|199|199|0|1|1|5||",100);
        check(actual == 6 && !board.change(3,6,0,200) && !board.change(3,6,10000,200));
        check(board.change(3,6,5,2500) && !board.change(3,6,7,2501));
        board.tick(2502,false);
        check(slot == 3 && price == 0);
    }
    void write() {
        start();
        rx("|35|74|6|",2550);
        board.tick(2700,false);
        check(slot == 3 && price == 5 && written == 1 && actual == -1);
    }
    static void recovery() {
        BoardPricesTests t = new BoardPricesTests();
        t.board.tick(2500,false);
        t.rx("|35|74|7|",2520);
        t.board.tick(2590,false);
        t.rx("|35|74|8|",2610);
        t.rx("|25|2|3|6|199|199|0|1|1|5||",2620);
        t.board.tick(2680,false);
        check(t.slot==3 && t.actual==6);
        t.board.tick(5680,false);
        check(t.actual==-1 && t.board.count()==2);
        t.rx("|38|1|10|0|0|",6500);
        t.rx("|35|74|6|",6670); // queued old reply
        t.board.tick(7000,false);
        check(t.sent==3 && t.actual==-1);
        t.board.tick(7170,false);
        check(t.slot==3 && t.sent==4 && !t.board.change(1,7,5,7171));
        t.rx("|35|74|6|",7200);
        t.board.tick(7700,false);
        t.rx("|35|74|5|",7720);
        check(t.actual==-1 && t.slot==3);
        t.board.tick(8220,true);
        check(t.sent==5);
        t.board.tick(8300,false);
        t.rx("|35|74|5|",8310);
        check(t.actual==5 && t.board.count()==3 && t.written==0);
        t.board.tick(8820,false);
        check(t.slot==4);
        t.board.tick(70000,true);
        check(t.actual==-1 && t.board.count()==0);
        t = new BoardPricesTests();
        t.start();
        t.rx("|35|74|6|",2550);
        t.offline=true;
        t.board.tick(2700,false);
        check(t.board.stopped() && t.written==1);
        t.offline=false;
        t.board.tick(18000,false);
        check(t.written==1 && t.actual==-1);
        t = new BoardPricesTests();
        t.write();
        t.rx("|36|74|",2720);
        t.board.tick(3000,false);
        t.board.tick(6050,false);
        t.board.tick(9600,false);
        check(t.slot==3 && t.price==0);
        t.rx("|35|74|5|",9620);
        t.board.tick(10130,false);
        t.rx("|35|74|5|",10140);
        check(t.actual==5 && t.written==1);
    }
    void touch() {
        check(!board.choose(3,5,2000));
        rx("|25|2|3|5|199|199|0|1|1|5||",2100);
        check(!board.choose(3,6,2200) && board.choose(3,5,2500));
        check(!board.choose(3,5,2501) && !board.change(3,5,6,2501));
        board.tick(2502,false);
        check(slot==3 && price==0 && selected==0);
    }
    static void selections() {
        BoardPricesTests t = new BoardPricesTests();
        t.touch();
        t.rx("|35|74|5|",2520);
        t.board.tick(2600,false);
        check(t.selected==1 && t.written==0 && !t.board.choose(3,5,2700));
        t.rx("|27|3|5|",2800);
        t.board.tick(10000,true);
        check(t.selected==1 && t.sent==1 && t.message.isEmpty());
        t = new BoardPricesTests();
        t.touch();
        t.rx("|35|74|6|",2520);
        t.board.tick(2600,false);
        check(t.selected==0 && t.actual==6 && t.written==0);
        t = new BoardPricesTests();
        t.touch();
        t.rx("|35|74|5|",2520);
        t.rx("|27|11|5|",2550);
        t.board.tick(2600,true);
        check(t.selected==0);
        t = new BoardPricesTests();
        t.touch();
        t.board.tick(5600,false);
        t.rx("|35|74|5|",5700);
        t.board.tick(7000,false);
        check(t.selected==0 && t.written==0);
        t = new BoardPricesTests();
        t.touch();
        t.rx("|35|74|5|",2520);
        t.board.tick(2600,false);
        t.board.tick(10800,false);
        check(!t.board.choose(3,5,12000));
        t.board.tick(43000,false);
        check(t.selected==1 && t.written==0);
    }
    static Response info(String body) { return Response.decode(Frame.build(body)); }
    static void universal() {
        CommonMachine machine = new CommonMachine("rk3399_mid_zj");
        check(machine.path.equals("/dev/ttysWK2") && !machine.ready());
        machine.observe(info("|17|60|39|"));
        check(!machine.ready());
        machine.observe(info("|31|26:11:26:12:52:4|16055.61|12345|"));
        check(machine.ready() && machine.supported() && machine.slots()==60 && machine.defaultUnit()==0);
        String key = machine.preferenceKey();
        machine.observe(info("|17|60|49|"));
        check(key.equals(machine.preferenceKey()) && machine.supported());
        check(CommonMachine.encode("2.50")==250 && CommonMachine.encode("5000.0")==500000);
        check(CommonMachine.encode("2.501")==-1 && CommonMachine.encode("-1")==-1);
        check(CommonMachine.decode(250).toPlainString().equals("2.5"));
        check(CommonMachine.dong(CommonMachine.decode(250),0)==null);
        check(CommonMachine.dong(CommonMachine.decode(250),1)==null);
        check(CommonMachine.dong(CommonMachine.decode(250),1000)==2500L);
        BoardPricesTests t = new BoardPricesTests();
        BoardPrices live = new BoardPrices(t,0,machine.slots(),true);
        for (int i=1;i<=60;i++) {
            long now=2500+i*100;
            live.tick(now,false);
            check(t.slot==i && t.price==0);
            live.receive(info("|35|74|2.5|"),now+10);
        }
        check(live.count()==60 && live.rounds()==1 && t.actual==250);
        check(!live.change(61,250,500000,8600) && live.change(60,250,500000,8600));
        live.tick(8610,false);
        live.receive(info("|35|74|2.50|"),8620);
        live.tick(8700,false);
        check(t.slot==60 && t.price==500000 && t.written==1);
        live.receive(info("|36|74|"),8710);
        live.tick(9000,false);
        live.receive(info("|35|74|5000.0|"),9010);
        check(t.message.contains("5000") && !t.message.contains("500000"));
        t.selectedPrice=250;
        check(live.choose(3,250,9100));
        live.tick(9120,false);
        live.receive(info("|35|74|2.50|"),9130);
        live.tick(9220,false);
        live.receive(info("|27|3|2.5|"),9240);
        check(t.selected==1 && t.message.isEmpty());
        machine.observe(info("|25|2|61|2.0|5|5|255|1|1|0||"));
        check(machine.conflict() && !machine.supported());
        machine = new CommonMachine("INBOX310");
        machine.observe(info("|31|226:1:1:1:54:41|17111.8|1803160058|"));
        machine.observe(info("|17|49|25|"));
        check(machine.supported() && machine.slots()==49 && machine.defaultUnit()==500);
        check(machine.path.equals("/dev/ttymxc1") && !key.equals(machine.preferenceKey()));
        machine.observe(info("|31|226:1:1:1:54:42|17111.9|1803160058|"));
        check(machine.conflict());
        check(new CommonMachine("unrecognized").port==0);
    }
    static CancelTrial readyTrial() {
        CancelTrial t = new CancelTrial();
        check(t.tick(0,false)==Action.QUERY);
        t.receive(info("|5|0|"),10);
        check(t.tick(20,true)==Action.NONE);
        return t;
    }
    static void cancelTrialTests() {
        CancelTrial t = new CancelTrial();
        t.tick(0,false);
        t.receive(info("|5|5|"),10);
        check(t.stage()==CancelTrial.Stage.STOP);
        for (String s : new String[]{"|2|10|10|","|2|5|10|","|2|5|","|4|5|0|"}) {
            t=readyTrial();
            t.receive(info(s),30);
            check(t.stage()==CancelTrial.Stage.STOP);
        }
        for (int i=0;i<6;i++) {
            t=readyTrial();
            t.receive(info("|2|5|5|"),30);
            check(t.tick(40,false)==Action.NONE);
            if (i==0) { check(t.tick(120030,true)==Action.NONE); continue; }
            check(t.tick(50,true)==Action.QUERY);
            if (i==1) { check(t.tick(5050,true)==Action.NONE); continue; }
            t.receive(info(i==2 ? "|5|0|" : "|5|5|"),60);
            if (i==3) t.receive(info("|2|5|10|"),70);
            check(t.tick(309,true)==Action.NONE);
            if (i<4) { check(t.tick(310,true)==Action.NONE); continue; }
            check(t.tick(310,true)==Action.CANCEL);
            check(t.tick(311,true)==Action.NONE);
            if (i==5) t.receive(info("|4|5|0|"),800);
            check(t.tick(35310,true)==Action.QUERY);
            t.receive(info("|5|0|"),35320);
            check(t.stage()==(i==5 ? CancelTrial.Stage.RETURNED : CancelTrial.Stage.STOP));
            check(t.tick(50000,true)==Action.NONE);
            t.receive(info("|2|5|5|"),60000);
            check(t.stage()==CancelTrial.Stage.STOP && t.balance().intValue()==5);
            check(t.tick(60001,true)==Action.NONE);
        }
    }
    static void manualRefundTests() {
        BigDecimal five = BigDecimal.valueOf(5);
        for (int i=0; i<7; i++) {
            BoardPricesTests fixture = new BoardPricesTests();
            BoardPrices b = fixture.board;
            ManualRefund f = new ManualRefund(false,0);
            b.attachRefund(f);
            fixture.rx("|25|2|3|5|199|199|0|1|1|5||",10);
            check(!b.requestRefund(BigDecimal.ZERO,20));
            if (i==0) {
                check(b.choose(3,5,50));
                check(!b.requestRefund(five,60));
                continue;
            }
            fixture.rx("|2|5|5|",100);
            check(b.requestRefund(five,200));
            check(!b.requestRefund(five,201));
            check(f.tick(400,b.refundFree(400))==ManualRefund.Action.NONE);
            check(!b.choose(3,5,4120));
            check(f.tick(4120,b.refundFree(4120))==ManualRefund.Action.QUERY);
            if (i==1) {
                check(f.tick(5200,true)==ManualRefund.Action.NONE && !f.blocked());
                continue;
            }
            fixture.rx(i==2 ? "|5|10|" : "|5|5|",4150);
            if (i==3) fixture.rx("|20|11|0|",4200);
            if (i==4) fixture.rx("|2|5|10|",4200);
            check(f.tick(4300,true)==ManualRefund.Action.NONE);
            if (i<=4) {
                check(f.tick(4500,true)==ManualRefund.Action.NONE);
                check(f.blocked()==(i==3));
                continue;
            }
            check(f.tick(4500,true)==ManualRefund.Action.CANCEL);
            check(f.tick(4600,true)==ManualRefund.Action.NONE && !b.requestRefund(five,4600));
            fixture.rx("|38|5|5|0|0|",4700);
            if (i==5) {
                check(f.tick(40000,true)==ManualRefund.Action.QUERY);
                fixture.rx("|5|5|",40100);
                check(f.blocked() && !b.requestRefund(five,41000));
                check(f.tick(52000,true)==ManualRefund.Action.QUERY);
            } else {
                fixture.rx("|4|5|0|",22590);
                fixture.rx("|38|1|0|0|0|",22900);
                check(f.tick(23600,true)==ManualRefund.Action.QUERY);
                fixture.rx("|5|0|",23650);
                check(f.tick(23700,true)==ManualRefund.Action.CLEAR);
                f.cleared(23710);
                check(!f.blocked() && b.choose(3,5,23720));
            }
        }
        ManualRefund interrupted = new ManualRefund(true,100);
        check(!interrupted.request(five,500));
        check(interrupted.tick(35100,true)==ManualRefund.Action.QUERY);
        interrupted.receive(info("|5|0|"),35200);
        check(interrupted.tick(35300,true)==ManualRefund.Action.CLEAR);
        interrupted.cleared(35300);
        check(!interrupted.blocked());
    }
    public static void main(String[] args) {
        manualRefundTests();
        cancelTrialTests();
        universal();
        selections();
        recovery();
        BoardPricesTests t = new BoardPricesTests();
        for (int i=1;i<=49;i++) {
            long time = 2500+i*200;
            t.board.tick(time,false);
            check(t.slot == i && t.price == 0);
            t.board.tick(time+10,false);
            check(t.sent == i);
            t.rx("|35|74|5|",time+20);
        }
        check(t.board.count()==49 && t.written==0 && t.board.rounds()==1);
        t.rx("|25|2|3|6|199|199|0|1|1|5||",13000);
        check(t.actual==6);
        t.board.tick(14000,false);
        check(t.sent==49);
        t.board.tick(24320,false);
        check(t.slot==1 && t.sent==50);
        t = new BoardPricesTests();
        t.write();
        t.rx("|36|74|",2710);
        t.board.tick(3000,false);
        check(t.slot==3 && t.price==0 && t.actual==-1);
        t.rx("|35|74|5|",3010);
        check(t.actual==5 && t.written==1 && t.message.contains("xác minh"));
        t = new BoardPricesTests();
        t.start();
        t.rx("|35|74|7|",2600);
        t.board.tick(2800,false);
        check(t.actual==7 && t.written==0);
        t = new BoardPricesTests();
        t.start();
        t.rx("|35|74|6|",2600);
        t.rx("|38|20|0|0|0|",2650);
        t.board.tick(2800,false);
        check(t.written==0);
        t = new BoardPricesTests();
        t.start();
        t.board.tick(5600,false);
        t.rx("|35|74|6|",5700);
        t.board.tick(10000,false);
        check(t.written==0);
        t = new BoardPricesTests();
        t.write();
        t.board.tick(5800,false);
        t.board.tick(6100,false);
        check(t.slot==3 && t.price==0);
        t.rx("|35|74|5|",6200);
        check(t.written==1 && t.actual==5 && t.message.contains("thiếu ACK"));
        t = new BoardPricesTests();
        t.write();
        t.rx("|36|74|",2710);
        t.board.tick(3000,false);
        t.rx("|35|74|6|",3020);
        check(t.actual==6 && t.written==1 && t.message.contains("khác"));
        t = new BoardPricesTests();
        t.write();
        t.rx("|36|74|",2710);
        t.board.tick(3000,false);
        t.board.tick(6100,false);
        t.board.tick(10000,false);
        check(t.written==1 && t.actual==-1 && t.message.contains("Chưa xác minh"));
        t = new BoardPricesTests();
        t.start();
        t.rx("|35|74|6|",2600);
        t.rx("|25|2|3|7|199|199|0|1|1|5||",2650);
        t.board.tick(2800,false);
        check(t.written==0 && t.actual==7);
        System.out.println("BoardPricesTests PASS");
    }
}
