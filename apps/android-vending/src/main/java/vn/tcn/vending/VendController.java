package vn.tcn.vending;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.Log;
import java.io.IOException;
import java.util.EnumSet;
import java.util.Set;
import tcn.protocol.CashAcceptanceSession;
import tcn.protocol.CashPaymentAdapter;
import tcn.protocol.Commands;
import tcn.protocol.CommonCashResponse;
import tcn.protocol.Frame;
import tcn.protocol.Response;
import tcn.protocol.StreamingParser;
import tcn.protocol.VendSession;
import vn.tcn.vending.transport.NativeSerialTransport;

/** Opens the Common UART directly and runs one real select+vend exchange per tap. No payment step. */
final class VendController {
    private static final String TAG = "TcnCash";

    interface CashObserver {
        void onCashObservation(CashPaymentAdapter.Observation observation);
        void onCashInfo(CommonCashResponse info);
    }
    interface Callback {
        void onResult(VendSession.State state);
        void onError(String message);
    }

    interface InventoryCallback {
        void onResult(InventoryQuery.Result result);
    }

    private static final String FREE_PRICE = "0";
    private static final long SELECT_TIMEOUT_MS = 6000;
    private static final long VEND_TIMEOUT_MS = 10000;
    private static final int READ_TIMEOUT_MS = 200;
    private static final int SELECT_ATTEMPTS = 4;

    private final String firmware;
    private final NativeSerialTransport transport = new NativeSerialTransport();
    private final StreamingParser parser = new StreamingParser();
    private final HandlerThread thread = new HandlerThread("tcn-vend-worker");
    private final Handler worker;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final CashObserver cashObserver;
    private long counter;
    private CashAcceptanceSession cashSession;

    VendController(String firmware) {
        this(firmware, null);
    }

    VendController(String firmware, CashObserver cashObserver) {
        this.firmware = firmware;
        this.cashObserver = cashObserver;
        thread.start();
        worker = new Handler(thread.getLooper());
    }

    void vend(final int slot, final Callback callback) {
        vend(slot, callback, false);
    }

    void vendOnce(final int slot, final Callback callback) {
        vend(slot, callback, true);
    }

    private void vend(final int slot, final Callback callback, final boolean closeAfterVend) {
        worker.post(new Runnable() {
            @Override public void run() {
                try {
                    runVend(slot, callback);
                } finally {
                    if (closeAfterVend) transport.closeSerial();
                }
            }
        });
    }

    void shutdown() {
        if (cashSession != null) cashSession.cancel();
        worker.post(new Runnable() {
            @Override public void run() {
                transport.closeSerial();
                thread.quit();
            }
        });
    }

    interface CashCallback {
        void ready(long limitVnd);
        void finished(CashAcceptanceSession result);
    }

    /** One worker task owns the complete enable, receive and disable sequence. */
    CashAcceptanceSession startCash(final long price, java.math.BigDecimal unit, final boolean checkOnly,
                                    final CashCallback callback) {
        if (cashSession != null) throw new IllegalStateException("Cash session already active");
        final CashAcceptanceSession session = new CashAcceptanceSession(new CashAcceptanceSession.Port() {
            @Override public long nowMs() { return android.os.SystemClock.elapsedRealtime(); }
            @Override public void write(Frame frame) throws IOException {
                if (!transport.isOpen()) transport.openSerial();
                log("TX " + frame.wire);
                transport.writeSerial(frame.bytes());
            }
            @Override public int read(byte[] buffer, int timeoutMs) throws IOException {
                return transport.readSerial(buffer, timeoutMs);
            }
            @Override public void observed(Response response) {
                boolean config = response.kind == Response.Kind.CONFIG_OK || response.kind == Response.Kind.CONFIG_INFO;
                log("RX " + response.code + " kind=" + response.kind + (config ? "" : " payload=" + response.frame.payload));
                observeCash(response);
            }
            @Override public void ready(final long limitVnd) {
                main.post(new Runnable() {
                    @Override public void run() { callback.ready(limitVnd); }
                });
            }
            @Override public void log(String message) { Log.i(TAG, message); }
        }, unit);
        cashSession = session;
        worker.post(new Runnable() {
            @Override public void run() {
                if (checkOnly) session.disableAndInspect();
                else if (CashBuild.CBA9_TRIAL) session.runFromVerifiedOff(price, 120000);
                else session.run(price, 120000);
                main.post(new Runnable() {
                    @Override public void run() {
                        cashSession = null;
                        callback.finished(session);
                    }
                });
            }
        });
        return session;
    }

    interface IdleResult { void finished(boolean zeroAndOff); }
    void readIdleBalance(final IdleResult finished) {
        worker.post(new Runnable() {
            @Override public void run() {
                boolean verified = false;
                try {
                    if (!transport.isOpen()) transport.openSerial();
                    StreamingParser decoder = new StreamingParser();
                    verified = readIdleValue(decoder, Commands.Query.BALANCE)
                            && readIdleValue(decoder, Commands.Query.BILL_TYPE_ENABLE)
                            && readIdleValue(decoder, Commands.Query.COIN_TYPE_ENABLE)
                            && decoder.rejectedFrames() == 0 && !decoder.hasPartialFrame();
                } catch (IOException e) {
                    Log.w(TAG, "Idle balance: " + e.getMessage());
                } finally {
                    final boolean ok = verified;
                    main.post(new Runnable() {
                        @Override public void run() { finished.finished(ok); }
                    });
                }
            }
        });
    }

    private boolean readIdleValue(StreamingParser decoder, Commands.Query query) throws IOException {
        transport.writeSerial(Commands.query(query).bytes());
        byte[] buffer = new byte[NativeSerialTransport.MAX_IO];
        long deadline = now() + 1500;
        while (now() < deadline) {
            int size = transport.readSerial(buffer, READ_TIMEOUT_MS);
            if (size <= 0) continue;
            boolean matched = false;
            boolean conflict = false;
            for (Frame frame : decoder.feed(java.util.Arrays.copyOf(buffer, size))) {
                Response r = Response.decode(frame);
                observeCash(r);
                if (r.code.matches("[1-4]|6|27|28") || r.kind == Response.Kind.OFFLINE_SELECTION) conflict = true;
                if (r.kind == Response.Kind.BALANCE) {
                    CashPaymentAdapter.Observation cash = CashPaymentAdapter.decode(r);
                    if (cash == null || cash.balance == null || cash.balance.signum() != 0) conflict = true;
                }
                if (query == Commands.Query.BALANCE && r.kind == Response.Kind.BALANCE
                        && CashPaymentAdapter.decode(r) != null) {
                    Log.i(TAG, "Idle RX5 balance=" + r.field(1));
                    matched = true;
                } else if (query.parameter > 0 && r.kind == Response.Kind.CONFIG_INFO
                        && Integer.toString(query.parameter).equals(r.field(1))) {
                    if (frame.fields.size() != 3 || !"0".equals(r.field(2))) conflict = true;
                    Log.i(TAG, "Idle O" + query.parameter + "=" + r.field(2));
                    matched = true;
                }
            }
            if (conflict) return false;
            if (matched) return true;
        }
        Log.w(TAG, "Idle timeout " + query);
        return false;
    }

    void readInventory(final Set<Integer> configuredSlots, final InventoryCallback callback) {
        worker.post(new Runnable() {
            @Override public void run() {
                final InventoryQuery.Result result = InventoryQuery.read(transport, configuredSlots);
                main.post(new Runnable() {
                    @Override public void run() { callback.onResult(result); }
                });
            }
        });
    }

    private void runVend(int slot, Callback callback) {
        try {
            if (!transport.isOpen()) {
                transport.openSerial();
                transport.writeSerial(Commands.networkStatus(true).bytes());
            }
            /* The board may queue status broadcasts while the line sits idle and unread;
               discard that backlog so it cannot flood in and invalidate this selection. */
            transport.flushInput();
            Commands.SelectionFormat format = Commands.stockSelectionFormat(firmware);

            VendSession session = null;
            for (int attempt = 1; attempt <= SELECT_ATTEMPTS; attempt++) {
                session = new VendSession(SELECT_TIMEOUT_MS, VEND_TIMEOUT_MS);
                Frame selectFrame = session.begin("vend-" + (++counter), slot, FREE_PRICE, format, now());
                transport.writeSerial(selectFrame.bytes());
                waitWhile(session, EnumSet.of(VendSession.State.SELECTING));
                if (session.state() == VendSession.State.SELECTED
                        || session.state() == VendSession.State.TIMEOUT
                        || attempt == SELECT_ATTEMPTS) {
                    break;
                }
                /* UNKNOWN: a periodic board status broadcast raced our selection. Retry. */
            }

            if (session.state() != VendSession.State.SELECTED) {
                reportResult(callback, session.state());
                return;
            }
            Frame vendFrame = session.vendSelected(now());
            transport.writeSerial(vendFrame.bytes());
            waitWhile(session, EnumSet.of(VendSession.State.VENDING));
            reportResult(callback, session.state());
        } catch (IOException trouble) {
            reportError(callback, "Lỗi phần cứng: " + trouble.getMessage());
        }
    }

    private void waitWhile(VendSession session, EnumSet<VendSession.State> activeStates) throws IOException {
        byte[] buffer = new byte[NativeSerialTransport.MAX_IO];
        while (activeStates.contains(session.state())) {
            int read = transport.readSerial(buffer, READ_TIMEOUT_MS);
            if (read > 0) {
                byte[] chunk = new byte[read];
                System.arraycopy(buffer, 0, chunk, 0, read);
                for (Frame frame : parser.feed(chunk)) {
                    Response response = Response.decode(frame);
                    observeCash(response);
                    session.receive(response, now());
                }
            }
            session.tick(now());
        }
    }

    private void observeCash(Response response) {
        if (cashObserver == null) return;
        final CashPaymentAdapter.Observation observation = CashPaymentAdapter.decode(response);
        if (observation != null) {
            main.post(new Runnable() {
                @Override public void run() { cashObserver.onCashObservation(observation); }
            });
        }
        final CommonCashResponse info = CommonCashResponse.decode(response);
        if (info != null) {
            main.post(new Runnable() {
                @Override public void run() { cashObserver.onCashInfo(info); }
            });
        }
    }

    private void reportResult(final Callback callback, final VendSession.State state) {
        main.post(new Runnable() {
            @Override public void run() { callback.onResult(state); }
        });
    }

    private void reportError(final Callback callback, final String message) {
        main.post(new Runnable() {
            @Override public void run() { callback.onError(message); }
        });
    }

    private static long now() {
        return System.currentTimeMillis();
    }

    static final class BoardProbe {
        volatile boolean stopped;
        private final StreamingParser decoder = new StreamingParser();
        private final StringBuilder out = new StringBuilder();
        private int paper, coin;
        private boolean partial;
        private void line(String s) { out.append(s).append('\n'); }
        private static boolean number(String v) { return v != null && v.matches("[0-9]{1,15}"); }
        private void showF6(String field, boolean valid) {
            if (field == null) return;
            line("F6 · " + field.length() + " ký tự · " + (valid?"checksum đạt":"CHƯA XÁC THỰC"));
            if (field.length()!=31 || !field.matches("[ -~]{31}")) {
                line("Không tách được theo giả thuyết 3/12/12/4");
                return;
            }
            String maker=field.substring(0,3), model=field.substring(15,27), ver=field.substring(27);
            line("Giả thuyết MDB · 1–3 [" + maker + "] · 4–15 ẩn");
            line("16–27 [" + model + "] · 28–31 [" + ver + "]");
        }
        private void info(Response r) {
            if ("22".equals(r.code)) showF6(r.field(5),true);
            String name = "RX" + r.code;
            if ("23".equals(r.code) && r.frame.fields.size()==2 && r.field(1).matches("[0-9]{1,6}"))
                line("RX23 · Trường phụ = " + r.field(1) + " (chưa giải mã)");
            CommonCashResponse c = CommonCashResponse.decode(r);
            if (c == null || !number(c.scaleFactor) || !number(c.decimalPoint)) {
                line(name + " · Thiếu/sai trường (" + r.frame.fields.size() + " trường)");
                partial = true;
                return;
            }
            if ("22".equals(r.code)) paper++; else coin++;
            line(name + " · Hệ số " + c.scaleFactor + " · Thập phân " + c.decimalPoint
                    + " · Số trường mệnh giá " + c.denominationFields.size());
        }
        private boolean read(NativeSerialTransport port, Commands.Query q) throws IOException {
            if (stopped) return false;
            Frame request = Commands.query(q);
            if (!request.payload.matches("\\|(?:B|G|O\\|(?:3|28|42|43|63|64|65|66|68))\\|"))
                throw new IOException("Lệnh ngoài phạm vi đọc");
            port.writeSerial(request.bytes());
            boolean b = q == Commands.Query.PAYMENT_INFO;
            boolean g = q == Commands.Query.BALANCE;
            long until = android.os.SystemClock.elapsedRealtime() + (b ? 3000 : 1500);
            byte[] bytes = new byte[256];
            String value = null;
            while (!stopped && android.os.SystemClock.elapsedRealtime() < until) {
                int count = port.readSerial(bytes, 120);
                if (count <= 0) continue;
                long priorRejects = decoder.rejectedFrames();
                java.util.List<Frame> batch = decoder.feed(java.util.Arrays.copyOf(bytes, count));
                if (decoder.rejectedFrames() > priorRejects) {
                    java.util.List<tcn.protocol.RejectedFrameEvent> ev = decoder.rejectedFrameEvents();
                    int first = (int)Math.max(0L, ev.size() - (decoder.rejectedFrames()-priorRejects));
                    for (int j=first; j<ev.size() && priorRejects+j-first<6; j++) {
                        tcn.protocol.RejectedFrameEvent e = ev.get(j);
                        String raw = e.rawCandidate == null ? "" : e.rawCandidate;
                        String code = raw.startsWith("$$$|22|") ? "22" : raw.startsWith("$$$|23|") ? "23" : "?";
                        String sums = ""; // RX22_SHAPE, display only
                        if ("22".equals(code) && e.actualChecksum!=null && e.expectedChecksum!=null
                                && raw.endsWith("%%%") && raw.lastIndexOf('|')>=6) {
                            int sep=raw.lastIndexOf('|');
                            String body=raw.substring(3,sep+1);
                            String tail=e.actualChecksum;
                            
                            String[] parts=body.substring(1,body.length()-1).split("[|]",-1);
                            if (parts.length>=6) showF6(parts[5],false);
                            StringBuilder mask=new StringBuilder();
                            for(int k=0;k<tail.length() && k<24;k++){
                                char ch=tail.charAt(k);
                                if(ch>='0' && ch<='9') mask.append('#');
                                else if(ch==' ') mask.append('_');
                                else if(ch=='\r') mask.append("<CR>");
                                else if(ch=='\n') mask.append("<LF>");
                                else if(ch=='*'||ch=='-'||ch=='+'||ch=='.') mask.append(ch);
                                else mask.append('?');
                            }
                            sums="\nRX22 · "+parts.length+" trường trước đuôi · tổng ASCII "+e.expectedChecksum
                                +"\nĐuôi ("+tail.length()+") "+(tail.length()==0?"TRỐNG":mask.toString())
                                +(tail.length()>24?"…":"");
                            String digits=tail.trim();
                            if(digits.matches("[0-9]{1,10}"))
                                sums+=" · số "+digits+(Long.parseLong(digits)==Long.parseLong(e.expectedChecksum)?" (khớp trị số)":" (khác)");
                            if(tail.length()==0 && parts.length>12 && parts[parts.length-1].matches("[0-9]{1,10}")){
                                String prev=parts[parts.length-1];
                                String alt=Frame.checksum(body.substring(0,body.length()-prev.length()-1));
                                sums+="\nNếu bỏ | cuối, tổng "+(alt.equals(prev)?"khớp":"không khớp");
                            }
                            // RX22_PAIRS: display only. Never construct a valid frame from rejected input.
                            if(parts.length>=12 && parts.length<=22){
                                int pairs=0;
                                StringBuilder row=new StringBuilder();
                                for(int k=6;k<parts.length;k++){
                                    String v=parts[k].trim();
                                    boolean pair=v.matches("[0-9]{1,8}[*][0-9]{1,8}");
                                    if(pair) pairs++;
                                    row.append((k-6)%3==0?"\n":"   ").append(k+1).append("=").append(pair?v:"?");
                                }
                                sums+="\nCặp số trước đuôi: "+pairs+"/"+(parts.length-6)+row;
                                if(tail.matches("[0-9]{1,8}[*][0-9]{1,8}")){
                                    sums+="\nĐuôi thực: "+tail+" (chưa xác thực)";
                                    int star=tail.indexOf('*');
                                    String right=tail.substring(star+1);
                                    String note="không khớp";
                                    for(int cut=0;cut<right.length();cut++){
                                        String prefix=body+tail.substring(0,star+1+cut);
                                        String suffix=right.substring(cut);
                                        if(Frame.checksum(prefix).equals(suffix)) note="khớp khi tách "+suffix;
                                        if(Frame.checksum(prefix+"|").equals(suffix)) note="khớp nếu thêm | trước "+suffix;
                                    }
                                    sums+="\nThử tổng ASCII cuối: "+note;
                                }
                            }
                            if(parts.length>=12) sums+="\nThập phân / hệ số (chưa xác thực) "
                                +(parts[2].matches("[0-9]{1,3}")?parts[2]:"?")+" / "
                                +(parts[3].matches("[0-9]{1,6}")?parts[3]:"?");
                        } else if ("23".equals(code) && e.actualChecksum!=null && e.actualChecksum.matches("[0-9]{1,10}"))
                            sums=" · tính "+e.expectedChecksum+" / nhận "+e.actualChecksum;
                        line("Khi chờ " + (q.parameter>0 ? "O"+q.parameter : q.code)
                            + " · đầu RX" + code + " · " + e.reason + " · dài " + e.frameLength + sums);
                    }
                }
                for (Frame f : batch) {
                    Response r = Response.decode(f);
                    if (r.code.matches("[1-4]|6|27|28") || r.kind == Response.Kind.OFFLINE_SELECTION) {
                        line("RX" + r.code + " · Có hoạt động giao dịch, dừng và đối soát");
                        return false;
                    }
                    if (r.kind == Response.Kind.BALANCE) {
                        CashPaymentAdapter.Observation o = CashPaymentAdapter.decode(r);
                        if (o == null || o.balance.signum() != 0) {
                            line("Số dư bo " + (o == null ? "không rõ" : o.balance.toPlainString()) + " · Dừng, cần đối soát");
                            return false;
                        }
                        if (g) value = "0";
                    }
                    if (b && ("22".equals(r.code) || "23".equals(r.code))) info(r);
                    if (q.parameter > 0 && r.kind == Response.Kind.CONFIG_INFO
                            && Integer.toString(q.parameter).equals(r.field(1))) {
                        if (f.fields.size()!=3 || !number(r.field(2)) || (value!=null && !value.equals(r.field(2)))) {
                            line("O" + q.parameter + " · Phản hồi không rõ hoặc mâu thuẫn");
                            return false;
                        }
                        value = r.field(2);
                    }
                }
                if (value != null && !decoder.hasPartialFrame()) break;
            }
            if (stopped) return false;
            if (b) {
                line("B · RX22=" + paper + " · RX23=" + coin + " (số frame đạt)");
                if (paper==0 || coin==0) partial=true;
            } else {
                String label = g ? "G · Số dư bo" : "O" + q.parameter;
                String extra = "";
                if (value != null && (q.parameter==63 || q.parameter==64)) {
                    long n = Long.parseLong(value);
                    if (n <= 4294967295L) extra = String.format(java.util.Locale.US, " · 0x%08X", n);
                }
                if (!extra.isEmpty() && (q.parameter==63 || q.parameter==64)) {
                    long x=Long.parseLong(value);
                    extra+=String.format(java.util.Locale.US,"\nMSB → LSB  %02X %02X %02X %02X",
                        (x>>>24)&255L,(x>>>16)&255L,(x>>>8)&255L,x&255L);
                }
                line(label + " = " + (value==null ? "Chưa có phản hồi hợp lệ" : value) + extra);
                if (value==null) { partial=true; if (g) return false; }
            }
            return true;
        }
        int limitTarget;
        android.content.SharedPreferences fillStore;
        private final StreamingParser fillParser=new StreamingParser();
        private boolean sawMoney, closingFill;
        private long fillNow(){return android.os.SystemClock.elapsedRealtime();}
        private void note98(String s){
            line(s); Log.i("TCNP98",s); errorProgress.show(s);
        }
        private void guard98() throws IOException {
            if(!closingFill && (stopped || !AdminSession.isUnlocked())) throw new IOException("Dừng hoặc hết quyền");
        }
        private long wait98(NativeSerialTransport t,int want,long ms) throws IOException {
            long end=fillNow()+ms, value=-1;
            byte[] buf=new byte[Math.min(256,NativeSerialTransport.MAX_IO)];
            while(fillNow()<end){
                guard98();
                int n=t.readSerial(buf,(int)Math.max(1,Math.min(100,end-fillNow())));
                if(n<0 || n>buf.length) throw new IOException("UART");
                if(n==0) continue;
                long bad=fillParser.rejectedFrames();
                java.util.List<Frame> frames=fillParser.feed(java.util.Arrays.copyOf(buf,n));
                if(fillParser.rejectedFrames()!=bad) throw new IOException("Frame lỗi");
                for(Frame f:frames){
                    Response r=Response.decode(f);
                    if("20".equals(r.code)||"38".equals(r.code)) continue;
                    if("2".equals(r.code)||"5".equals(r.code)){
                        boolean bill="2".equals(r.code);
                        if(bill) sawMoney=true;
                        CashPaymentAdapter.Observation o=CashPaymentAdapter.decode(r);
                        if(o==null || o.balance==null) throw new IOException("RX tiền thiếu dữ liệu");
                        note98("RX"+r.code+(bill?" tờ="+r.field(1):"")+" số dư bo="+o.balance.toPlainString());
                        if(o.balance.signum()!=0) sawMoney=true;
                        if(!bill && want==5) value=0;
                        continue;
                    }
                    if(want==98 && "36".equals(r.code) && f.fields.size()==2 && "98".equals(r.field(1)) && value<0){
                        value=0;continue;
                    }
                    if(want>=63 && want<=68 && "35".equals(r.code) && Integer.toString(want).equals(r.field(1))
                      && f.fields.size()==3 && r.field(2).matches("[0-9]{1,10}") && value<0){
                        value=Long.parseLong(r.field(2));
                        if(value>4294967295L) throw new IOException("Sai O"+want);
                        note98("O"+want+"="+value);continue;
                    }
                    throw new IOException("RX ngoài dự kiến "+r.code);
                }
                if(want==0 && sawMoney && !closingFill) return 0;
                if(value>=0 && !fillParser.hasPartialFrame()) return value;
            }
            if(want==0 && !fillParser.hasPartialFrame()) return 0;
            throw new IOException("Thiếu phản hồi "+want+" hoặc frame dở");
        }
        private long get98(NativeSerialTransport t,int id) throws IOException {
            guard98();
            if(id!=5 && id!=63 && id!=64 && id!=65 && id!=66 && id!=68) throw new IOException("ID");
            t.writeSerial(Frame.build(id==5?"|G|":"|O|"+id+"|").bytes());
            return wait98(t,id,1800);
        }
        private void snap98(NativeSerialTransport t) throws IOException {
            get98(t,5);get98(t,63);get98(t,64);get98(t,65);
            long coin=get98(t,66);get98(t,68);
            if(coin!=0) throw new IOException("O66 khác 0");
        }
        private void runFill(NativeSerialTransport t) throws IOException {
            note98("TCN_P98_V1 · Không đưa tiền");
            boolean recovery=limitTarget==-2;
            if(fillStore==null || fillStore.getBoolean("pending",false)!=recovery) throw new IOException("Kiểm tra lại trạng thái P98");
            boolean attempted=false, entered=false;
            try {
                if(!recovery){
                    wait98(t,0,300);snap98(t);
                    if(sawMoney) throw new IOException("Có tiền, cần đối soát");
                    guard98();
                    if(!fillStore.edit().putBoolean("pending",true).commit()) throw new IOException("Không lưu được phiên");
                    attempted=true;
                    t.writeSerial(Frame.build("|P|98|ENTER|").bytes());
                    wait98(t,98,1800);entered=true;
                    note98("ENTER ACK RX36/98");
                    guard98();
                    if(!sawMoney){
                        note98("ĐƯỢC THỬ 1 tờ 10.000đ trong 20 giây");
                        wait98(t,0,20000);
                    }
                } else {
                    wait98(t,0,350); guard98(); attempted=true;
                }
            } finally {
                if(attempted){
                    closingFill=true;
                    boolean confirmed=false;
                    try {
                        t.writeSerial(Frame.build("|P|98|EXIT|").bytes());
                        note98("DỪNG · Đã gửi EXIT");
                        wait98(t,98,1800);
                        if(!entered && !recovery) throw new IOException("ACK không phân biệt được ENTER/EXIT");
                        note98("EXIT ACK RX36/98");
                        confirmed=fillStore.edit().remove("pending").commit();
                        snap98(t);
                    } finally {
                        if(!confirmed) note98("CHƯA XÁC NHẬN EXIT · Giữ bảo trì, kiểm tra và phục hồi P98 trên cùng bo.");
                        note98("Kiểm đếm thực tế, đối soát trước khi mở bán.");
                    }
                }
            }
        }
        BoardErrorCheck.SavedLimit savedLimit;
        BoardResult errorProgress;
        private String checkErrors(final NativeSerialTransport port) {
            boolean openedHere=!port.isOpen();
            try {
                if(stopped || !AdminSession.isUnlocked()) return "Đã dừng trước khi mở UART.";
                if(openedHere) port.openSerial();
                BoardErrorCheck task = new BoardErrorCheck(new BoardErrorCheck.Port(){
                    @Override public long now(){return android.os.SystemClock.elapsedRealtime();}
                    @Override public boolean allowed(){return !stopped && AdminSession.isUnlocked();}
                    @Override public int read(byte[] data,int ms) throws IOException{return port.readSerial(data,ms);}
                    @Override public void write(Frame f) throws IOException{
                        if(!allowed()) throw new IOException("Đã dừng");
                        port.writeSerial(f.bytes());
                    }
                    @Override public void report(String s){
                        line(s);
                        Log.i("TCNErrorCheck",s);
                        errorProgress.show(s);
                    }
                });
                if(limitTarget<0) runFill(port);
                else if(limitTarget==0) task.run();
                else task.changeLimit(limitTarget,savedLimit);
            } catch(IOException e){line("UART: "+e.getMessage());}
              catch(RuntimeException e){line("Dừng. Kiểm tra lại trạng thái bo: "+e.getClass().getSimpleName());}
              catch(LinkageError e){line("Thiếu thư viện UART");}
            finally {if(openedHere && port.isOpen()) port.closeSerial();}
            return out.toString();
        }
        String run(NativeSerialTransport port) {
            if(errorProgress!=null) return checkErrors(port);
            boolean openedHere = !port.isOpen();
            boolean done = false;
            try {
                if (!stopped && openedHere) port.openSerial();
                Commands.Query[] list = {Commands.Query.BALANCE, Commands.Query.PAYMENT_COMMUNICATION_ERROR,
                    Commands.Query.PAYMENT_ERROR_CODE, Commands.Query.COIN_CHECK_ERROR, Commands.Query.BILL_CHECK_ERROR,
                    Commands.Query.BILL_ESCROW, Commands.Query.LOW_CHANGE_DISABLE_BILL, Commands.Query.BILL_TYPE_ENABLE,
                    Commands.Query.COIN_TYPE_ENABLE, Commands.Query.MAX_ACCEPT_MONEY, Commands.Query.PAYMENT_INFO};
                for (Commands.Query q : list) {
                    if (!read(port,q)) break;
                    if (q==Commands.Query.PAYMENT_INFO) done=true;
                }
            } catch (IOException e) { line("UART · " + e.getMessage()); }
              catch (RuntimeException e) { line("Không đọc được dữ liệu · " + e.getClass().getSimpleName()); }
              catch (LinkageError e) { line("Không tải được thư viện UART"); }
            finally { if (openedHere && port.isOpen()) port.closeSerial(); }
            if (decoder.rejectedFrames()!=0 || decoder.hasPartialFrame()) {
                partial=true;
                line("Frame bị loại " + decoder.rejectedFrames() + " · Dở dang " + decoder.hasPartialFrame());
            }
            return (!done || stopped ? "Đã dừng" : partial ? "Dữ liệu chưa đầy đủ" : "Đã đọc xong") + "\n" + out;
        }
    }

    interface BoardResult { void show(String report); }
    boolean probeBoard(final BoardProbe probe, final BoardResult result) {
        return worker.post(new Runnable() {
            @Override public void run() {
                final String report = probe.run(transport);
                main.post(new Runnable() {
                    @Override public void run() { result.show(report); }
                });
            }
        });
    }
}
