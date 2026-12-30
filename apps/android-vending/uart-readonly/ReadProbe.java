package vn.tcn.vending.uartread;

import android.app.ActivityManager;
import android.app.IntentService;
import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.math.BigDecimal;
import java.util.Locale;
import android.content.Intent;
import android.os.SystemClock;
import android.util.Log;
import java.util.Arrays;
import java.util.List;
import tcn.protocol.CashDisplay;
import tcn.protocol.BoardPrices;
import tcn.protocol.ManualRefund;
import tcn.protocol.CommonMachine;
import tcn.protocol.Frame;
import tcn.protocol.KeypadSales;
import tcn.protocol.Response;
import tcn.protocol.StreamingParser;
import tcn.protocol.CashlessSession;

public final class ReadProbe extends IntentService {
    private static final String TAG = "TcnUartRead";
    private BoardSync boardSync;
    static { System.loadLibrary("inputonly"); }
    private static native int openInput(int port);
    private static native boolean queryInfo(int fd, boolean slots);
    private static native int readInput(int fd, byte[] bytes);
    private static native void closeInput(int fd);
    static native boolean stockCommand(int fd,int slot,int value);
    private static native boolean priceCommand(int fd, int slot, int value);
    private static native boolean selectSlot(int fd, int slot);
    private static native boolean refundCommand(int fd, boolean cancel);
    private static native boolean paymentCommand(int fd, int command, int slot, int price);
    static volatile CashlessSession cashless;
    private static volatile boolean recoveringPayments;
    static boolean paymentBusy() { CashlessSession c=cashless; return recoveringPayments || c!=null && c.held(); }
    static boolean transactionBusy() { CashlessSession c=cashless; return c!=null && c.held(); }
    static boolean reservePayment(android.content.Context context,String id) {
        BoardPrices board=sync; CashlessSession c=cashless;
        if(board==null || c==null || recoveringPayments || !Shop.active || Shop.admin || Shop.storageError) return false;
        synchronized(board) {
            long now=SystemClock.elapsedRealtime();
            if(board!=sync || !board.refundFree(now) || (Shop.sale!=null && Shop.sale.pending())) return false;
            BigDecimal amount=visibleBalance(now);
            if(amount==null || amount.signum()!=0 || !c.owns(id) && c.held()) return false;
            if(!context.getSharedPreferences("checkout-hardware",0).edit().putBoolean("held",true).commit()) return false;
            return c.reserve(id,now);
        }
    }
    static boolean paidVend(android.content.Context context,String id,String job,int slot,int price) {
        CashlessSession c=cashless;
        if(c==null || !Shop.active || Shop.storageError || !job.startsWith(id+"/")) return false;
        PaymentLedger db=new PaymentLedger(context);
        try { return db.matches(job,slot,price) && c.vend(id,job,slot,price,SystemClock.elapsedRealtime()); }
        finally { db.close(); }
    }
    private static volatile ManualRefund refund;
    static String refundMessage(long now) {
        BoardPrices b = sync;
        if (b == null) return "";
        synchronized (b) { return b == sync && refund != null ? refund.message(now) : ""; }
    }
    static boolean canRefund(BoardPrices b,BigDecimal amount,long now,boolean submit) {
        if (b == null || amount == null || amount.signum() <= 0) return false;
        synchronized (b) {
            BigDecimal current = visibleBalance(now);
            return b == sync && refund != null && !refund.blocked() && Shop.refundAllowed() &&
                    current != null && current.compareTo(amount)==0 && (!submit || b.requestRefund(amount,now));
        }
    }
    private boolean serviceRefund(int fd,BoardPrices board,long now) {
        synchronized (board) {
            if (refund == null) return false;
            boolean free = board.refundFree(now) && Shop.refundAllowed();
            ManualRefund.Action action = refund.tick(now,free);
            if (action == ManualRefund.Action.NONE) return false;
            android.content.SharedPreferences prefs = getSharedPreferences("refund",0);
            if (action == ManualRefund.Action.CLEAR) {
                if (prefs.edit().remove("pending").commit()) refund.cleared(now);
                else refund.fault(now);
                Log.i("TcnRefund",refund.message(now));
                return true;
            }
            boolean cancel = action == ManualRefund.Action.CANCEL;
            if (stockRunning() || !Shop.active || (cancel && (!Shop.refundAllowed() ||
                    !prefs.edit().putBoolean("pending",true).commit())) ||
                    !Shop.active || !refundCommand(fd,cancel)) {
                refund.fault(now);
                Log.w("TcnRefund","Unconfirmed " + action);
            } else Log.i("TcnRefund","Sent " + action);
            return true;
        }
    }
    static volatile BoardPrices sync;
    static volatile String priceStatus = "";
    public ReadProbe() { super(TAG); }

    static volatile boolean listening;
    static BigDecimal visibleBalance(long now) {
        Reading r = latest;
        return listening && r != null && now - r.time <= 45000 ? r.value : null;
    }
    private static volatile Reading latest;
    static boolean outstandingCash() { Reading r=latest; return r!=null && r.value.signum()>0; }
    private static volatile String saleMessage = "";
    private static final class Reading {
        final BigDecimal value;
        final long time;
        final int count;
        Reading(BigDecimal value, long time, int count) {
            this.value = value;
            this.time = time;
            this.count = count;
        }
    }

    public static final class Screen extends Activity {
        private final Handler handler = new Handler();
        private TextView raw, estimate, status, notice;
        private boolean keypad;
        private Reading rendered;
        private int mode = -1;

        private TextView line(LinearLayout panel, String label, int size, int color, boolean bold) {
            TextView view = new TextView(this);
            view.setGravity(Gravity.CENTER);
            view.setTextColor(color);
            view.setTextSize(size);
            view.setText(label);
            view.setTypeface(android.graphics.Typeface.create("sans-serif", bold ? 1 : 0));
            panel.addView(view, -1, -2);
            return view;
        }

        @Override protected void onCreate(Bundle state) {
            super.onCreate(state);
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            LinearLayout panel = new LinearLayout(this);
            panel.setOrientation(LinearLayout.VERTICAL);
            panel.setGravity(Gravity.CENTER);
            panel.setBackgroundColor(0xff0c2130);
            int u = Math.max(1, (int)(Math.min(getResources().getDisplayMetrics().widthPixels,
                    getResources().getDisplayMetrics().heightPixels) / getResources().getDisplayMetrics().scaledDensity / 32));
            line(panel, android.os.Build.MODEL + "    /    UART  •  CHỈ ĐỌC", u, 0xff71dfcb, true);
            line(panel, "Số dư tạm tính", 2*u, 0xffeaf3fb, false).setPadding(0, 2*u, 0, 0);
            raw = line(panel, "—", 7*u, 0xffffffff, true);
            estimate = line(panel, "", 2*u, 0xff71dfcb, true);
            status = line(panel, "", u, 0xffc4d9e7, false);
            status.setPadding(0, 3*u, 0, u);
            keypad = getIntent().getBooleanExtra("keypad", false);
            notice = line(panel, "Đang thử máy  •  Không chọn sản phẩm", u, 0xffffd191, false);
            setContentView(panel);
        }

        private final Runnable tick = new Runnable() {
            @Override public void run() {
                Reading r = latest;
                int next = !listening ? 0 : r == null ? 1 : SystemClock.elapsedRealtime() - r.time > 45000 ? 2 : 3;
                if (keypad) {
                    String message = !saleMessage.isEmpty() ? saleMessage
                            : next == 3 ? "Thử bàn phím  •  Chỉ chọn một lần khi được báo"
                            : "Đang chờ  •  Chưa chọn sản phẩm";
                    if (!message.contentEquals(notice.getText())) notice.setText(message);
                }
                if (rendered != r || mode != next) {
                    mode = next;
                    rendered = r;
                    raw.setText(next == 3 ? r.value.toPlainString() : "—");
                    estimate.setText(next == 3 ? Shop.estimate(r.value) : "");
                    status.setText(next == 0 ? "Chưa mở cổng hoặc đã dừng" : next == 1 ? "Đang chờ bo báo số dư"
                            : next == 2 ? "Chưa có số dư mới" : "Đã nhận từ bo   •   " + r.count + " mẫu số dư");
                    if (next == 3) Log.i(TAG, "Screen raw=" + raw.getText() + " sample=" + r.count);
                }
                handler.postDelayed(this, 200);
            }
        };
        @Override protected void onResume() { super.onResume(); tick.run(); }
        @Override protected void onPause() { handler.removeCallbacks(tick); super.onPause(); }
    }

    private boolean stockRunning() {
        // Android 7 filters other apps from getRunningAppProcesses.
        if (android.os.Build.VERSION.SDK_INT >= 21) {
            try {
                int flags = getPackageManager().getApplicationInfo("com.tcn.vending",0).flags;
                if ((flags & android.content.pm.ApplicationInfo.FLAG_STOPPED) == 0) return true;
            } catch (android.content.pm.PackageManager.NameNotFoundException absent) { /* no stock app */ }
        }
        ActivityManager am = (ActivityManager)getSystemService(ACTIVITY_SERVICE);
        List<ActivityManager.RunningAppProcessInfo> processes = am.getRunningAppProcesses();
        if (processes == null) return true;
        for (ActivityManager.RunningAppProcessInfo p : processes) {
            if (getPackageName().equals(p.processName)) continue;
            if (p.processName.startsWith("com.tcn.vending") ||
                    p.processName.equals("vn.tcn.vending") ||
                    p.processName.equals("vn.tcn.vending.price03") ||
                    p.processName.equals("vn.tcn.vending.cancelprobe") ||
                    p.processName.equals("vn.tcn.vending.universal") ||
                    p.processName.equals("vn.tcn.vending.uartread") ||
                    p.processName.equals("vn.tcn.vending.pricesync")) return true;
        }
        return false;
    }

    @Override protected void onHandleIntent(Intent intent) {
        if (intent != null && intent.getBooleanExtra("selftest",false)) {
            DoorLog.test(this);
            Journal.test(this);
            return;
        }
        if (stockRunning()) { Log.w(TAG, "Blocked: stock running"); return; }
        final boolean shop = intent != null && intent.getBooleanExtra("shop",false);
        if (!Mode.SYNC || !shop) {
            runSession(intent,shop);
            return;
        }
        // A new connection always starts with reads. Never replay an interrupted edit.
        if (Mode.KIOSK && !Shop.priceTest) {
            try { boardSync = new BoardSync(this); }
            catch (Exception e) { Log.e("TcnBoardSync","Cannot start board reporting",e); }
        }
        int delay = 2000;
        try {
        while (Shop.active && !stockRunning()) {
            long openedAt = SystemClock.elapsedRealtime();
            runSession(intent,true);
            if (!Shop.active || Shop.storageError || stockRunning()) return;
            if (SystemClock.elapsedRealtime() - openedAt > 30000) delay = 2000;
            Log.w("TcnSync","Reconnect in " + delay + " ms");
            for (int waited = 0; Shop.active && waited < delay; waited += 200) SystemClock.sleep(200);
            delay = Math.min(10000,delay * 2);
        }
        } finally { if (boardSync != null) { boardSync.close(); boardSync=null; } }
    }

    private void runSession(Intent intent, final boolean shop) {
        if (boardSync != null) boardSync.reset();
        final boolean prices = shop && Shop.priceTest;
        Shop.load(this);
        final Journal journal = new Journal(this, prices);
        final PaymentLedger payments = new PaymentLedger(this);
        Shop.sale = null;
        Shop.storageError = false;
        try { journal.recover(); }
        catch (android.database.SQLException problem) {
            Shop.storageError = true;
            journal.close();
            payments.close();
            Log.e(TAG, "Journal unavailable", problem);
            return;
        }
        KeypadSales sales = new KeypadSales(new KeypadSales.Sink() {
            @Override public void save(KeypadSales.Sale sale) {
                journal.save(sale);
                if (boardSync != null) boardSync.sale(sale);
                if(sale.state==KeypadSales.State.SOLD && (Shop.sale==null || !sale.id.equals(Shop.sale.id) || Shop.sale.state!=KeypadSales.State.SOLD)) Shop.consume(sale.slot);
                Shop.sale = sale;
            }
        });
        final CommonMachine machine = new CommonMachine(android.os.Build.MODEL);
        if (machine.port == 0) { journal.close(); payments.close(); priceStatus = "Chưa hỗ trợ cổng UART của máy này"; return; }
        final int fd = openInput(machine.port);
        if (fd < 0) { journal.close(); payments.close(); Log.e(TAG, "Open/config check failed " + fd); return; }
        final CashlessSession external = new CashlessSession(new CashlessSession.Port() {
            public boolean send(int command,int slot,int price) {
                return Mode.KIOSK && Shop.active && !Shop.admin && machine.supported() && !stockRunning()
                    && paymentCommand(fd,command,slot,price);
            }
            public boolean recordAttempt(String job) { return payments.attempt(job); }
            public void result(String job,boolean delivered) {
                payments.result(job,delivered);
                if(delivered) {
                    android.database.Cursor row=payments.getReadableDatabase().rawQuery("SELECT slot FROM jobs WHERE id=?",new String[]{job});
                    try { if(row.moveToFirst()) Shop.consume(row.getInt(0)); } finally { row.close(); }
                }
            }
        });
        if(Mode.KIOSK) cashless=external;
        final boolean recoverCash=Mode.KIOSK;
        recoveringPayments=recoverCash;
        long restoreAt=SystemClock.elapsedRealtime()+(getSharedPreferences("checkout-hardware",0).getBoolean("held",false) ? 60000 : 0);
        boolean recoveryStarted=false;
        DoorLog doors = new DoorLog(this,prices);
        int bytes = 0, frames = 0, balances = 0;
        StreamingParser parser = new StreamingParser();
        CashDisplay display = new CashDisplay();
        long start = SystemClock.elapsedRealtime();
        priceStatus = "";
        final boolean discover = Mode.SYNC && shop && !prices;
        if (discover) {
            Shop.resetBoard();
            priceStatus = "Đang nhận diện bo • " + machine.path;
        }
        BoardPrices.Port pricePort = new BoardPrices.Port() {
                public boolean select(int slot, int expectedPrice) {
                    if (!machine.supported() || stockRunning() || !Shop.canSelect(slot,expectedPrice)) return false;
                    boolean sent = selectSlot(fd,slot);
                    Log.i("TcnSync","Touch selection slot=" + slot + " sent=" + sent);
                    return sent;
                }
                public boolean send(int slot, int price) {
                    if (!machine.supported() || !Shop.active || stockRunning() ||
                            (price > 0 && !(Mode.KIOSK && boardSync!=null ? boardSync.catalog.priceAllowed(machine,slot,price) : Shop.admin && Shop.enabled()))) return false;
                    if (price > 0) Log.i("TcnSync","Write slot=" + slot + " price=" + CommonMachine.decode(price).toPlainString());
                    return priceCommand(fd,slot,price);
                }
                public void observed(int slot, int price) {
                    Shop.observePrice(slot,price);
                    Log.i("TcnSync","Slot=" + slot + " price=" + (price < 0 ? "?" : CommonMachine.decode(price).toPlainString()));
                }
                public void status(String message) {
                    priceStatus = message;
                    Log.i("TcnSync",message.isEmpty() ? "Price recovered" : message);
                }
            };
        boolean extended = intent != null && intent.getBooleanExtra("display", false);
        latest = null;
        saleMessage = "";
        listening = true;
        if (boardSync != null) boardSync.opened();
        try {
            Log.i(TAG, Mode.SYNC ? "Opened price sync 38400 8N1" : "Opened read only 38400 8N1");
            if (prices) Log.i("TcnPrice", "BEGIN input only");
            byte[] buffer = new byte[256];
            long lastByte = start;
            long queryAt = start + 1200;
            long balanceAt=start+1000;
            boolean needSlots = true;
            int loggedRounds = 0;
            while (shop ? Shop.active : (SystemClock.elapsedRealtime() - start < (extended ? 300000 : 80000)
                    && bytes < 65536 && (extended || balances < 3))) {
                sales.tick(SystemClock.elapsedRealtime());
                doors.tick(SystemClock.elapsedRealtime());
                if (stockRunning()) { Log.w(TAG, "Stock restarted"); break; }
                int n = readInput(fd, buffer);
                if (n < 0) { Log.e(TAG, "Read error " + n); break; }
                if (n == 0) {
                    KeypadSales.Sale current = Shop.sale;
                    long now = SystemClock.elapsedRealtime();
                    if (discover && parser.hasPartialFrame() && now - lastByte >= 1500) {
                        parser = new StreamingParser();
                        if (sync != null) sync.fault(now);
                        external.fault(now);
                    }
                    if (discover && !external.held() && !machine.conflict() && !parser.hasPartialFrame() &&
                            (current == null || !current.pending()) && now >= queryAt && Shop.active) {
                        if (sync == null || needSlots) {
                            boolean inventory = sync != null;
                            if (stockRunning() || !queryInfo(fd,inventory)) break;
                            if (inventory) needSlots = false;
                            queryAt = now + 10000;
                        }
                    }
                    if (sync != null) {
                        if (parser.hasPartialFrame() || needSlots || !machine.supported()) continue;
                        if(recoverCash && !recoveryStarted && now>=restoreAt && sync.refundFree(now)) {
                            external.reserve("recovery",now); external.release("recovery",now); recoveryStarted=true;
                        }
                        if(external.held()) {
                            external.tick(now);
                            if(!external.held()) {
                                recoveringPayments=false;
                                if(!getSharedPreferences("checkout-hardware",0).edit().putBoolean("held",false).commit()) Shop.storageError=true;
                            }
                            continue;
                        }
                        if(Mode.KIOSK && now>=balanceAt && sync.refundFree(now)) {
                            if(!paymentCommand(fd,CashlessSession.BALANCE,0,0)) break;
                            balanceAt=now+3000;
                        }
                        if (serviceRefund(fd,sync,now)) continue;
                        if(Mode.KIOSK && boardSync!=null && sync.refundFree(now) &&
                            (current==null || !current.pending()) && boardSync.catalog.service(machine,sync,fd,now)) {
                            needSlots=true; queryAt=now+1000; continue;
                        }
                        sync.tick(now,current != null && current.pending());
                        if (sync.stopped()) break;
                        if (sync.rounds() != loggedRounds) {
                            loggedRounds = sync.rounds();
                            Log.i("TcnSync","Round=" + loggedRounds + " known=" + sync.count()
                                    + " elapsedMs=" + (now - start));
                        }
                    }
                    continue;
                }
                lastByte = SystemClock.elapsedRealtime();
                bytes += n;
                long rejected = parser.rejectedFrames();
                List<Frame> batch = parser.feed(Arrays.copyOf(buffer,n));
                if (sync != null && parser.rejectedFrames() != rejected) { sync.fault(SystemClock.elapsedRealtime()); external.fault(SystemClock.elapsedRealtime()); }
                for (Frame frame : batch) {
                    Response r = Response.decode(frame);
                    if (boardSync != null) boardSync.receive(r,SystemClock.elapsedRealtime());
                    doors.receive(r,SystemClock.elapsedRealtime());
                    if (discover) {
                        machine.observe(r);
                        if (machine.conflict()) {
                            sync = null;
                            refund = null;
                            Shop.resetBoard();
                            priceStatus = "Thông tin bo không nhất quán • Dừng đồng bộ";
                        }
                        if (sync == null && machine.ready()) {
                            Shop.configureBoard(this,machine);
                            BoardPrices board = new BoardPrices(pricePort,SystemClock.elapsedRealtime(),machine.slots(),true);
                            if (Shop.refundDevice(machine)) {
                                refund = new ManualRefund(getSharedPreferences("refund",0).getBoolean("pending",false),
                                        SystemClock.elapsedRealtime());
                                board.attachRefund(refund);
                            }
                            sync = board;
                            if (boardSync != null) boardSync.prices(board);
                            queryAt = SystemClock.elapsedRealtime() + 300;
                            priceStatus = machine.supported() ? "" : "Firmware chưa kiểm chứng • Chỉ đọc";
                            Log.i("TcnSync",machine.path + " firmware=" + machine.firmware() + " slots=" + machine.slots());
                        }
                    }
                    if (sync != null) sync.receive(r,SystemClock.elapsedRealtime());
                    if(external.held()) external.receive(r,SystemClock.elapsedRealtime());
                    frames++;
                    if (prices && r.kind != Response.Kind.SLOT_INFO && r.kind != Response.Kind.SELECTED) {
                        boolean priceReply = ("35".equals(r.code) || "36".equals(r.code)) && "74".equals(r.field(1));
                        Log.i("TcnPrice", "RX" + r.code + (priceReply ? " " + frame.wire
                                : r.kind == Response.Kind.MACHINE_STATE ? " subtype=" + r.machineStateSubtype() : ""));
                    }
                    if (r.kind == Response.Kind.SLOT_INFO || r.kind == Response.Kind.SELECTED) Shop.update(r);
                    if (!prices && !external.held()) sales.receive(r, SystemClock.elapsedRealtime());
                    if (r.kind == Response.Kind.SELECTED || r.kind == Response.Kind.CANCEL_PAYMENT
                            || r.kind == Response.Kind.CASH_RESULT || r.kind == Response.Kind.SLOT_FAULT
                            || r.kind == Response.Kind.REFUND || r.kind == Response.Kind.OFFLINE_SELECTION
                            || r.machineStateSubtype() == 20 || r.machineStateSubtype() == 4) {
                        Log.i(TAG, "Board " + frame.wire);
                    }
                    if (r.kind == Response.Kind.SELECTED && r.slot() > 0)
                        saleMessage = "Khay " + r.slot() + "  •  Đã chọn, vui lòng chờ";
                    if (r.kind == Response.Kind.CASH_RESULT)
                        saleMessage = "Khay " + r.slot() + (r.vendResult() == Response.VendResult.SUCCESS
                                ? "  •  Bo báo thành công, kiểm tra hàng" : "  •  Chưa xác nhận thành công");
                    if (r.machineStateSubtype() == 4 || r.kind == Response.Kind.SLOT_FAULT)
                        saleMessage = "Khay hết hàng hoặc gặp lỗi  •  Không bấm lại";
                    long now = SystemClock.elapsedRealtime();
                    if (display.observe(r, now)) {
                        if (display.balance(now) != null && display.event() != CashDisplay.Event.UNAVAILABLE
                                && display.event() != CashDisplay.Event.SOLD && display.event() != CashDisplay.Event.FAILED) {
                            latest = new Reading(display.balance(now), now, ++balances);
                        }
                        Log.i(TAG, "RX" + r.code + " " + display.event() + " raw=" + display.balance(now)
                                + " elapsedMs=" + (now - start));
                    } else if (frames <= 10) Log.i(TAG, "RX" + r.code + " subtype=" + r.machineStateSubtype());
                }
            }
        } catch (android.database.SQLException problem) {
            Shop.storageError = true;
            Log.e(TAG, "Journal write failed", problem);
        } finally {
            try { external.fault(SystemClock.elapsedRealtime()); }
            catch(android.database.SQLException problem) { Shop.storageError=true; Log.e(TAG,"Payment journal unavailable",problem); }
            if(cashless==external) cashless=null;
            recoveringPayments=false;
            sync = null;
            refund = null;
            if (Mode.SYNC) Shop.resetBoard();
            closeInput(fd);
            listening = false;
            if (boardSync != null) boardSync.disconnected();
            doors.endSession();
            try { sales.close(SystemClock.elapsedRealtime()); }
            catch (android.database.SQLException problem) { Shop.storageError = true; }
            finally { journal.close(); payments.close(); }
            Log.i(TAG, "Closed bytes=" + bytes + " frames=" + frames + " balances=" + balances
                    + " rejected=" + parser.rejectedFrames() + " elapsedMs=" + (SystemClock.elapsedRealtime() - start));
        }
    }
}
