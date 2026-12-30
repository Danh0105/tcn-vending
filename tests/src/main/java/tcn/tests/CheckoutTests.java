package tcn.tests;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import tcn.protocol.CashlessSession;
import tcn.protocol.CashlessSession.State;
import tcn.protocol.CheckoutRules;
import tcn.protocol.Frame;
import tcn.protocol.Response;

public final class CheckoutTests implements CashlessSession.Port {
    private final CashlessSession session=new CashlessSession(this);
    private final ArrayList<Integer> commands=new ArrayList<Integer>();
    private final Set<String> attempts=new HashSet<String>();
    private boolean offline,storageFailure;
    private int delivered,reviews;
    private long time=1;
    public boolean send(int command,int slot,int price) { commands.add(command); return !offline; }
    public boolean recordAttempt(String job) { return !storageFailure && attempts.add(job); }
    public void result(String job,boolean success) { if(success) delivered++; else reviews++; }
    private static void check(boolean condition,String message) { if(!condition) throw new AssertionError(message); }
    private void tick() { session.tick(++time); }
    private void rx(String body) { session.receive(Response.decode(Frame.build(body)),++time); }
    private int count(int command) { int n=0; for(Integer sent:commands) if(sent==command) n++; return n; }
    private void prepare() {
        int disabledBills=count(CashlessSession.BILL_OFF),disabledCoins=count(CashlessSession.COIN_OFF);
        check(session.reserve("order",time),"reserve");
        check(!session.vend("order","job",3,500,time),"cannot vend before disabling inputs");
        tick(); tick(); tick();
        check(count(CashlessSession.BILL_OFF)==disabledBills+1 && count(CashlessSession.COIN_OFF)==disabledCoins+1,"disable both inputs");
        rx("|35|65|0|"); tick(); rx("|35|66|0|"); tick(); rx("|5|0|"); tick();
        check(session.state()==State.READY,"requires both input readbacks and zero balance");
    }
    private void sold(String job) {
        int selections=count(CashlessSession.SELECT);
        check(session.vend("order",job,3,500,++time),"paid job accepted");
        check(count(CashlessSession.SELECT)==selections,"UI only queues a job; UART owner transmits it");
        check(count(CashlessSession.VEND)==delivered,"selection alone never vends");
        tick(); rx("|27|3|5|"); check(session.state()==State.VENDING,"matching selection");
        rx("|10|5|3|1|"); check(session.state()==State.SOLD,"matching delivery");
    }
    private void restore() {
        session.release("order",++time); tick(); tick(); tick();
        rx("|35|65|7|"); tick(); rx("|35|66|1|"); tick();
        check(session.state()==State.IDLE,"cash inputs confirmed restored");
    }
    private static void happyPath() {
        CheckoutTests t=new CheckoutTests(); t.prepare();
        check(!t.session.vend("other","job",3,500,t.time),"owner isolated");
        t.sold("first"); t.rx("|10|5|3|1|");
        check(t.delivered==1 && t.count(CashlessSession.VEND)==1,"duplicate result ignored");
        check(t.session.next("order",++t.time),"second quantity");
        t.tick(); t.rx("|5|0|"); t.sold("second"); t.restore();
        check(t.delivered==2 && t.count(CashlessSession.VEND)==2,"two products delivered once each");
    }
    private static void paymentProofs() {
        check(CheckoutRules.money("10000.00")==10000,"decimal string money");
        check(CheckoutRules.money(150000)==150000,"numeric money");
        for(Object value:new Object[]{"0.01","-10","NaN","100000000000000000000",null}) {
            boolean rejected=false; try { CheckoutRules.money(value); } catch(RuntimeException expected) { rejected=true; }
            check(rejected,"reject invalid money");
        }
        check(CheckoutRules.studentPaid("WAITING_FOR_PREPARATION","PAID"),"paid wallet");
        check(!CheckoutRules.studentPaid("WAITING_FOR_PREPARATION","PENDING"),"2xx pending cannot vend");
        check(!CheckoutRules.studentPaid("WAITING_FOR_AUTO_DEBIT","PENDING"),"auto debit must poll");
        check(!CheckoutRules.studentPaid("WAITING_FOR_CASHIER_PAYMENT","PAID"),"contradictory reply blocked");
        check(!CheckoutRules.studentPaid(null,"PAID"),"missing action blocked");
        check(CheckoutRules.debitPaid("SUCCESS") && !CheckoutRules.debitPaid("PENDING") && !CheckoutRules.debitPaid("FAILED"),"debit proof");
        check(CheckoutRules.uuid("11111111-1111-4111-8111-111111111111") && !CheckoutRules.uuid("1/claim"),"order identity");
    }
    private static void unsafeInputs() {
        for(String event:new String[]{"|5|1|","|5|0|0|","|5|no|","|35|65|1|","|35|66|0|extra|","|2|5|5|","|1|1|1|","|27|3|5|","|19|O|","|38|4|0|0|0|"}) {
            CheckoutTests t=new CheckoutTests(); t.prepare(); t.rx(event);
            check(t.session.state()==State.REVIEW,"unsafe board event: "+event);
            check(!t.session.vend("order","paid",3,500,t.time) && t.count(CashlessSession.VEND)==0,"unsafe event prevents vend");
        }
        CheckoutTests t=new CheckoutTests(); t.session.reserve("order",t.time); t.tick(); t.tick(); t.tick();
        t.rx("|5|0|"); t.time+=11000; t.tick();
        check(t.session.state()==State.REVIEW,"zero balance alone cannot establish readiness");
    }
    private static void correlation() {
        for(String selected:new String[]{"|27|4|5|","|27|3|6|","|27|3|bad|","|27|3|5|extra|"}) {
            CheckoutTests t=new CheckoutTests(); t.prepare(); t.session.vend("order","paid",3,500,++t.time); t.tick(); t.rx(selected);
            check(t.session.state()==State.REVIEW && t.count(CashlessSession.VEND)==0,"wrong selection cannot dispense");
        }
        for(String result:new String[]{"|10|5|4|1|","|10|6|3|1|","|10|5|3|0|","|10|5|3|1|extra|","|6|5|3|1|"}) {
            CheckoutTests t=new CheckoutTests(); t.prepare(); t.session.vend("order","paid",3,500,++t.time); t.tick(); t.rx("|27|3|5|"); t.rx(result);
            check(t.session.state()==State.REVIEW && t.delivered==0,"wrong or cash result cannot complete prepaid vend");
        }
    }
    private static void interrupted() {
        CheckoutTests t=new CheckoutTests(); t.prepare(); t.session.vend("order","paid",3,500,++t.time); t.tick(); t.rx("|27|3|5|");
        t.session.fault(++t.time); t.session.release("order",++t.time);
        check(t.session.state()==State.REVIEW,"do not enable cash during possibly moving motor");
        t.rx("|10|5|3|1|"); t.time+=60001; t.restore();
        check(t.delivered==0 && t.reviews==1,"late success after fault remains for review");
        t.prepare(); check(!t.session.vend("order","paid",3,500,++t.time),"durable attempt cannot replay");
        check(t.count(CashlessSession.VEND)==1,"exactly one motor command despite reconnect");
        t=new CheckoutTests(); t.prepare(); t.storageFailure=true;
        check(!t.session.vend("order","paid",3,500,++t.time) && t.count(CashlessSession.SELECT)==0,"storage failure prevents selection");
        t=new CheckoutTests(); t.prepare(); t.offline=true; t.session.vend("order","paid",3,500,++t.time);
        t.tick(); check(t.session.state()==State.REVIEW && t.count(CashlessSession.VEND)==0,"failed UART selection");
    }
    private static void timeouts() {
        CheckoutTests t=new CheckoutTests(); t.prepare(); t.session.vend("order","paid",3,500,++t.time);
        t.time+=8001; t.tick(); check(t.session.state()==State.REVIEW && t.count(CashlessSession.VEND)==0,"selection timeout");
        t=new CheckoutTests(); t.prepare(); t.session.vend("order","paid",3,500,++t.time); t.tick(); t.rx("|27|3|5|");
        t.time+=60001; t.tick(); check(t.session.state()==State.REVIEW && t.reviews==1,"delivery timeout");
        t=new CheckoutTests(); t.prepare(); t.time+=2001; t.tick();
        check(!t.session.vend("order","paid",3,500,t.time),"do not vend while refreshing balance");
        t.time+=3001; t.tick(); check(t.session.state()==State.REVIEW,"stale balance");
        t=new CheckoutTests(); t.prepare(); t.session.release("order",++t.time); t.time+=10001; t.tick();
        check(t.session.state()==State.LOCKED && !t.session.reserve("new",t.time),"cash restoration failure locks further payments");
        t=new CheckoutTests(); t.prepare(); t.session.vend("order","paid",3,500,++t.time); t.tick(); t.time+=8001; t.rx("|27|3|5|");
        check(t.session.state()==State.REVIEW && t.count(CashlessSession.VEND)==0,"late selection cannot bypass the timer");
        t=new CheckoutTests(); t.prepare(); t.session.vend("order","paid",3,500,++t.time); t.tick(); t.rx("|27|3|5|"); t.time+=60001; t.rx("|10|5|3|1|");
        check(t.session.state()==State.REVIEW && t.delivered==0,"late result cannot bypass the timer");
        t=new CheckoutTests(); t.prepare(); t.time+=2001;
        check(!t.session.vend("order","paid",3,500,t.time),"expired balance blocks queueing even before the UART tick");
    }
    public static void main(String[] args) {
        paymentProofs(); happyPath(); unsafeInputs(); correlation(); interrupted(); timeouts();
        System.out.println("PASS: Checkout payment proof, input interlocks, multi-item dispensing, correlation, recovery and timeout tests");
    }
}
