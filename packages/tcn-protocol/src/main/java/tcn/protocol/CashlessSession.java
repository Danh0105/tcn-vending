package tcn.protocol;

/** One UART owner. Cash is disabled and read back before any external payment is accepted. */
public final class CashlessSession {
    public enum State { IDLE, PREPARING, READY, SELECTING, VENDING, SOLD, REVIEW, RESTORING, LOCKED }
    public interface Port {
        boolean send(int command, int slot, int price);
        boolean recordAttempt(String job);
        void result(String job, boolean delivered);
    }
    public static final int BILL_OFF=1, COIN_OFF=2, BILL_QUERY=3, COIN_QUERY=4, BALANCE=5,
            SELECT=6, VEND=7, BILL_ON=8, COIN_ON=9;
    private final Port port;
    private volatile State state=State.IDLE;
    private String owner, job;
    private int step, waiting, slot, price;
    private long deadline, nextBalance, releaseAfter;
    private boolean reported,selectSent;
    public CashlessSession(Port port) { this.port=port; }
    public State state() { return state; }
    public boolean held() { return state!=State.IDLE; }
    public synchronized boolean owns(String id) { return id!=null && id.equals(owner); }
    public synchronized boolean reserve(String id,long now) {
        if (state!=State.IDLE || id==null || id.isEmpty()) return false;
        owner=id; job=null; step=waiting=0; state=State.PREPARING; deadline=now+10000;
        return true;
    }
    public synchronized boolean vend(String id,String paidJob,int selectedSlot,int expectedPrice,long now) {
        if (!owns(id) || state!=State.READY || waiting!=0 || now>=nextBalance || paidJob==null || selectedSlot<1 || expectedPrice<=0) return false;
        // Durable compare-and-set must precede even selection. Interrupted attempts are never replayed.
        if (!port.recordAttempt(paidJob)) { fault(now); return false; }
        job=paidJob; slot=selectedSlot; price=expectedPrice; reported=false;
        state=State.SELECTING; deadline=now+8000; selectSent=false;
        return true;
    }
    public synchronized boolean next(String id,long now) {
        if (!owns(id) || state!=State.SOLD) return false;
        job=null; state=State.READY; nextBalance=now; waiting=0;
        return true;
    }
    public synchronized void release(String id,long now) {
        if (!owns(id) || state==State.IDLE || state==State.RESTORING || state==State.LOCKED) return;
        if (state==State.SELECTING || state==State.VENDING) fault(now);
        if (now<releaseAfter) return;
        state=State.RESTORING; waiting=step=0; deadline=now+10000;
    }
    public synchronized void fault(long now) {
        if (state==State.IDLE || state==State.LOCKED) return;
        if (state==State.RESTORING) { state=State.LOCKED; return; }
        if (state==State.SELECTING || state==State.VENDING) releaseAfter=now+60000;
        state=State.REVIEW;
        if (job!=null && !reported) { reported=true; port.result(job,false); }
    }
    private boolean send(int command,long now) {
        if (!port.send(command,0,0)) { fault(now); return false; }
        return true;
    }
    public synchronized void tick(long now) {
        if (state==State.PREPARING || state==State.RESTORING) {
            if (now>=deadline) { fault(now); return; }
            if (waiting!=0) return;
            boolean restoring=state==State.RESTORING;
            if (step==0) { if(send(restoring ? BILL_ON : BILL_OFF,now)) step++; }
            else if (step==1) { if(send(restoring ? COIN_ON : COIN_OFF,now)) step++; }
            else if (step==2) { waiting=BILL_QUERY; send(BILL_QUERY,now); }
            else if (step==3) { waiting=COIN_QUERY; send(COIN_QUERY,now); }
            else if (step==4 && !restoring) { waiting=BALANCE; send(BALANCE,now); }
            else { state=restoring ? State.IDLE : State.READY; waiting=0; nextBalance=now+2000; }
        } else if (state==State.READY) {
            if (waiting!=0 && now>=deadline) { fault(now); return; }
            if (waiting==0 && now>=nextBalance) {
                waiting=BALANCE; deadline=now+3000; send(BALANCE,now);
            }
        } else if (state==State.SELECTING || state==State.VENDING) {
            if(now>=deadline) fault(now);
            else if(state==State.SELECTING && !selectSent) {
                selectSent=true;
                if(!port.send(SELECT,slot,price)) fault(now);
            }
        }
    }
    public synchronized void receive(Response r,long now) {
        if (state==State.IDLE || state==State.LOCKED || state==State.REVIEW) return;
        if ((state==State.PREPARING || state==State.RESTORING || state==State.SELECTING || state==State.VENDING ||
                state==State.READY && waiting!=0) && now>=deadline) { fault(now); return; }
        if (r.kind==Response.Kind.CONFIG_INFO && ("65".equals(r.field(1)) || "66".equals(r.field(1)))) {
            int query="65".equals(r.field(1)) ? BILL_QUERY : COIN_QUERY;
            String value=r.field(2);
            boolean valid=value!=null && value.matches("[0-9]{1,9}") &&
                (state==State.RESTORING ? Long.parseLong(value)>0 : "0".equals(value));
            if (r.frame.fields.size()!=3 || !valid) { fault(now); return; }
            if (waiting==query) { waiting=0; step++; }
            return;
        }
        if (r.kind==Response.Kind.BALANCE) {
            if (r.frame.fields.size()!=2 || !Commands.validPrice(r.field(1)) ||
                    new java.math.BigDecimal(r.field(1)).signum()!=0) { fault(now); return; }
            if (waiting==BALANCE) { waiting=0; step++; nextBalance=now+2000; }
            return;
        }
        if (r.kind==Response.Kind.BILL_INPUT || r.kind==Response.Kind.COIN_INPUT ||
                r.kind==Response.Kind.CASH_RESULT || r.kind==Response.Kind.OFFLINE_SELECTION ||
                r.kind==Response.Kind.CANCEL_PAYMENT || r.kind==Response.Kind.SLOT_FAULT ||
                r.kind==Response.Kind.BOARD_TIMEOUT || r.kind==Response.Kind.OPERATION_PROHIBITED ||
                (r.kind==Response.Kind.DOOR && !"C".equals(r.field(1))) ||
                r.machineStateSubtype()==4 || r.machineStateSubtype()==15) { fault(now); return; }
        if (r.kind==Response.Kind.SELECTED) {
            if (state!=State.SELECTING || !selectSent || r.frame.fields.size()!=3 || r.slot()!=slot || CommonMachine.encode(r.price())!=price) { fault(now); return; }
            state=State.VENDING; deadline=now+60000;
            if (!port.send(VEND,slot,price)) fault(now);
        } else if (r.kind==Response.Kind.REMOTE_RESULT || r.kind==Response.Kind.OTHER_PAYMENT_RESULT) {
            if (state!=State.VENDING) return;
            if (r.slot()!=slot || CommonMachine.encode(r.price())!=price || r.frame.fields.size()!=4 ||
                    r.vendResult()!=Response.VendResult.SUCCESS) { fault(now); return; }
            port.result(job,true); reported=true; state=State.SOLD;
        }
    }
}
