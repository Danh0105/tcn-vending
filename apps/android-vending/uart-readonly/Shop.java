package vn.tcn.vending.uartread;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.GridView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Locale;
import java.util.TreeMap;
import tcn.protocol.KeypadSales;
import tcn.protocol.CommonMachine;
import tcn.protocol.Response;

/** Keypad and confirmed touch selection. Cash settlement stays on the board. */
public final class Shop extends Activity {
    private static final int INK = 0xff102e40, MINT = 0xff7df1d0, LIGHT = 0xffeaf3f3;
    private static final TreeMap<Integer,Item> items = new TreeMap<Integer,Item>();
    private static volatile int version;
    static volatile KeypadSales.Sale sale;
    static volatile boolean storageError;
    static volatile boolean active;
    static volatile boolean admin;
    private static volatile CommonMachine machine;
    static boolean refundDevice(CommonMachine m) {
        return Mode.SYNC && m != null && m.port == 1 && m.supported() && m.slots()==49 &&
                "BD3101745001668".equals(android.os.Build.SERIAL);
    }
    static boolean refundAllowed() {
        KeypadSales.Sale s = sale;
        return refundDevice(machine) && active && !admin && !priceTest && !storageError && !ReadProbe.paymentBusy() &&
                unit > 0 && ReadProbe.listening && (s == null || (!s.pending() && s.state != KeypadSales.State.REVIEW));
    }
    private static volatile int unit = Mode.SYNC || !"INBOX310".equalsIgnoreCase(android.os.Build.MODEL) ? 0 : 500;
    static int unitVnd() { return unit; }
    static boolean enabled() {
        CommonMachine m = machine;
        return m != null && m.supported() && unit > 0;
    }
    static synchronized void resetBoard() {
        machine = null;
        unit = 0;
        items.clear();
        version++;
    }
    static synchronized void configureBoard(Context context, CommonMachine board) {
        resetBoard();
        machine = board;
        android.content.SharedPreferences prefs = context.getSharedPreferences("units",0);
        String key = board.preferenceKey();
        unit = prefs.getInt(key,board.defaultUnit());
        if (refundDevice(board) && !prefs.contains(key+"/cash1225")) {
            if (unit == 500) unit = 1000;
            prefs.edit().putInt(key,unit).putBoolean(key+"/cash1225",true).apply();
        }
        if (board.port == 1 && board.slots() == 49) load(context);
        for (int i=1; i<=board.slots(); i++)
            if (!items.containsKey(i)) items.put(i,new Item(i,null,-1,0,""));
        version++;
    }
    static synchronized void observePrice(int slot, int value) {
        Item item = items.get(slot);
        if (item == null) return;
        items.put(slot,new Item(slot,value < 0 ? null : CommonMachine.decode(value),item.quantity,item.work,item.name));
        version++;
    }
    private static synchronized boolean known(Item item) {
        return item.price != null && items.get(item.slot) == item;
    }
    static synchronized boolean canSelect(int slot, int price) {
        Item item = items.get(slot);
        KeypadSales.Sale current = sale;
        return Mode.SYNC && enabled() && active && !admin && ReadProbe.listening && !storageError && !ReadProbe.paymentBusy() &&
                (current == null || !current.pending()) && item != null && item.work == 0 &&
                item.quantity > 0 && price > 0 && item.price != null && CommonMachine.decode(price).compareTo(item.price) == 0;
    }
    static volatile boolean priceTest;
    static volatile String lastPrice = "";
    private final Handler main = new Handler();
    private final ArrayList<Item> visible = new ArrayList<Item>();
    private TextView balance, status, meta;
    private GridView grid;
    private TextView refundButton;
    private boolean customer;
    private CheckoutFlow checkout;
    private CanteenPanel canteen;
    private boolean canteenTab,choosing;
    private View customerFooter;
    private KioskDisplay kioskDisplay;
    private static volatile boolean catalogBlocked=true;
    static boolean catalogIdle(long now) {
        if(catalogBlocked || now-lastKioskTouch<5000 || !enabled() || !active || admin || storageError ||
            ReadProbe.paymentBusy() || (sale!=null && (sale.pending() || sale.state==KeypadSales.State.REVIEW))) return false;
        BigDecimal balance=ReadProbe.visibleBalance(now);
        return balance!=null && balance.signum()==0;
    }
    private static volatile long lastKioskTouch=SystemClock.elapsedRealtime();
    void kioskTouch() { lastKioskTouch=SystemClock.elapsedRealtime(); }
    void kioskCanteen() { kioskTouch(); switchTab(true); }
    void kioskRefund() { kioskTouch(); if(!choosing) confirmRefund(); }
    void kioskPay(int slot,String expected,String method) {
        kioskTouch();
        Item item=item(slot);
        if(!customer || canteenTab || choosing || checkout==null || checkout.busy() || ReadProbe.paymentBusy() ||
                !sellable(item) || (sale!=null && (sale.pending() || sale.state==KeypadSales.State.REVIEW))) return;
        Long price=dong(item.price);
        if(price==null || !String.valueOf(price).equals(expected)) return;
        if("QR".equals(method)) checkout.qr(item);
        else if("CARD".equals(method)) awaitCard(item);
        else if("CASH".equals(method)) cashChoice(item);
    }
    private android.app.AlertDialog cardPrompt;
    private void awaitCard(final Item item) {
        final CardReader reader=new CardReader();
        final long expires=SystemClock.elapsedRealtime()+20000;
        final long expected=dong(item.price);
        final android.app.AlertDialog prompt=new android.app.AlertDialog.Builder(this)
            .setTitle("Quẹt thẻ trả sau · "+money(expected))
            .setMessage(productName(item.slot)+"\nQuẹt thẻ nội bộ trong 20 giây để xác nhận mua. Chỉ ghi nợ khi giao hàng thành công.")
            .setNegativeButton("Hủy",null).create();
        final Runnable timeout=new Runnable(){ public void run(){ prompt.dismiss(); }};
        prompt.setOnKeyListener(new android.content.DialogInterface.OnKeyListener(){
            public boolean onKey(android.content.DialogInterface d,int key,android.view.KeyEvent event) {
                if(!reader.owns(event)) return key!=android.view.KeyEvent.KEYCODE_BACK;
                String code=reader.read(event);
                if(code==null) return true;
                if(code.isEmpty()) { prompt.setMessage("Không đọc được thẻ nội bộ. Vui lòng quẹt lại."); return true; }
                if(cardPrompt!=prompt) return true;
                cardPrompt=null;
                prompt.dismiss();
                if(active && customer && !admin && !canteenTab && checkout!=null && !checkout.busy() &&
                        SystemClock.elapsedRealtime()<expires && sellable(item) && dong(item.price)==expected &&
                        !ReadProbe.paymentBusy() && !ReadProbe.outstandingCash() &&
                        (sale==null || !sale.pending() && sale.state!=KeypadSales.State.REVIEW)) checkout.card(item,code);
                else android.widget.Toast.makeText(Shop.this,"Máy chưa sẵn sàng hoặc giá đã đổi. Vui lòng chọn lại.",1).show();
                return true;
            }
        });
        prompt.setOnDismissListener(new android.content.DialogInterface.OnDismissListener(){
            public void onDismiss(android.content.DialogInterface d) {
                main.removeCallbacks(timeout); cardPrompt=null; choosing=false; kioskTouch();
            }
        });
        choosing=true; cardPrompt=prompt; prompt.show(); main.postDelayed(timeout,20000);
    }
    private int u(int n) { return dp(Math.round(n*scale)); }
    private GradientDrawable rounded(int color,int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(u(radius));
        return d;
    }
    private String displayMoney(BigDecimal value) {
        Long v = dong(value);
        return v == null ? value.toPlainString()+" đơn vị" : money(v);
    }
    private View machineIcon() {
        View icon = new View(this) {
            @Override protected void onDraw(android.graphics.Canvas canvas) {
                super.onDraw(canvas);
                canvas.scale(getWidth()/48f,getHeight()/48f);
                android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
                p.setColor(INK);
                p.setStrokeWidth(2.2f);
                p.setStyle(android.graphics.Paint.Style.STROKE);
                p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
                canvas.drawRoundRect(new android.graphics.RectF(12,9,36,38),3,3,p);
                canvas.drawLine(12,26,36,26,p);
                canvas.drawLine(18,32,26,32,p);
                canvas.drawPoint(31,32,p);
                p.setStrokeWidth(3.8f);
                for (int x=18;x<=30;x+=6) canvas.drawLine(x,16,x,21,p);
            }
        };
        icon.setBackground(rounded(MINT,13));
        return icon;
    }
    private int lastVersion = -1, selected = -1, tileHeight;
    private float scale;
    private boolean preview, offlineAdmin;
    private AdminPanel panel;
    private boolean idleForAdmin() {
        BigDecimal balance = ReadProbe.visibleBalance(SystemClock.elapsedRealtime());
        return active && !ReadProbe.paymentBusy() && (checkout==null || !checkout.busy()) &&
                (canteen==null || !canteen.loading()) && (sale == null || !sale.pending()) && balance != null && balance.signum() == 0
                && !getSharedPreferences("refund",0).getBoolean("pending",false);
    }
    void enterAdmin() {
        if (!idleForAdmin()) {
            android.widget.Toast.makeText(this,"Cần xác nhận số dư 0 và kết thúc giao dịch",1).show();
            return;
        }
        admin = true;
        if(canteen!=null) canteen.logout("");
        adminUntil = SystemClock.elapsedRealtime()+120000;
        render();
    }
    void exitAdmin() {
        admin = false;
        vn.tcn.vending.AdminSession.lock();
        if (offlineAdmin) finish();
        else {
            startActivity(new android.content.Intent(this,Shop.class));
            finish();
        }
    }
    @Override public void onBackPressed() {
        if (admin) exitAdmin();
        else if(Mode.KIOSK) {
            if(checkout!=null && checkout.busy()) return;
            if(canteenTab) switchTab(false);
        }
        else super.onBackPressed();
    }
    private long adminUntil;
    @Override public void onUserInteraction() {
        super.onUserInteraction();
        kioskTouch();
        if (admin && SystemClock.elapsedRealtime() < adminUntil) adminUntil = SystemClock.elapsedRealtime() + 120000;
        if(canteen!=null) canteen.touch();
    }
    static final class Item {
        final int slot, quantity, work;
        final String name;
        final BigDecimal price;
        Item(int slot, BigDecimal price, int qty, int work, String name) {
            this.slot = slot; this.price = price; quantity = qty; this.work = work; this.name = name;
        }
    }
    static synchronized Item item(int slot) { return items.get(slot); }
    static synchronized boolean sellable(Item item) {
        return item!=null && SlotCatalog.ready(item.slot,machine) && known(item) && ReadProbe.listening && enabled() && !storageError && item.quantity>0 && item.work==0 && item.price.signum()>0 && dong(item.price)!=null;
    }
    static synchronized void consume(int slot) {
        Item item=items.get(slot);
        if(item!=null && item.quantity>0) {
            items.put(slot,new Item(slot,item.price,item.quantity-1,item.work,item.name)); version++;
        }
    }
    static synchronized void load(Context context) {
        if (!items.isEmpty() || (Mode.SYNC && machine == null)) return;
        try {
            BufferedReader reader = new BufferedReader(new InputStreamReader(context.getAssets().open("catalog.txt"), "UTF-8"));
            try {
                String row;
                while ((row = reader.readLine()) != null) {
                    String[] f = row.split("\\|", -1);
                    if (f.length != 5) continue;
                    // The live keypad shop uses the catalog for labels and initial stock only.
                    BigDecimal initial = Mode.SYNC ? null : KeypadSales.price(f[1]);
                    if (!Mode.SYNC && initial == null) continue;
                    int id = Integer.parseInt(f[0]);
                    items.put(id, new Item(id, initial, Mode.SYNC ? -1 : Integer.parseInt(f[2]),
                            Integer.parseInt(f[3]), f[4].trim()));
                }
            } finally { reader.close(); }
        } catch (IOException | NumberFormatException ex) {
            android.util.Log.e("TcnUartRead", "Catalog unavailable", ex);
        }
        version++;
    }
    static synchronized void update(Response r) {
        if (r.slot() < 1 || r.slot() > 999 || KeypadSales.price(r.price()) == null) return;
        Item old = items.get(r.slot());
        int qty = old == null ? -1 : old.quantity;
        int work = old == null ? 0 : old.work;
        if (r.kind == Response.Kind.SLOT_INFO) {
            if (r.frame.fields.size() < 11 || !r.field(5).matches("[0-9]{1,9}") || !r.field(6).matches("[0-9]{1,3}")) return;
            qty = Integer.parseInt(r.field(5));
            work = Integer.parseInt(r.field(6));
        }
        BigDecimal price = KeypadSales.price(r.price());
        if (Mode.SYNC) {
            if (old == null || r.kind != Response.Kind.SLOT_INFO) return;
            price = old.price;
        }
        if (priceTest) {
            String previous = old == null ? "?" : old.price.toPlainString();
            android.util.Log.i("TcnPrice", "RX" + r.code + " slot=" + r.slot() + " before=" + previous
                    + " price=" + price.toPlainString() + " frame=" + r.frame.wire);
            if (old != null && old.price.compareTo(price) != 0)
                lastPrice = "Khay " + number(r.slot()) + "  •  " + previous + " → " + price.toPlainString()
                        + " đơn vị  •  RX" + r.code;
        }
        if (old != null && old.quantity == qty && old.work == work &&
                (old.price == price || (old.price != null && price != null && old.price.compareTo(price) == 0))) return;
        items.put(r.slot(), new Item(r.slot(), price, qty, work, old == null ? "" : old.name));
        version++;
    }
    static String number(int slot) { return String.format(Locale.US, "%02d", slot); }
    static synchronized String productName(int slot) {
        if (slot <= 0) return "Chưa rõ khay";
        Item item = items.get(slot);
        String name=SlotCatalog.name(slot,item==null?"":item.name);
        return "Khay " + number(slot) + (name.isEmpty() ? "" : " · " + name);
    }
    static Long dong(BigDecimal price) { return CommonMachine.dong(price,unit); }
    static String estimate(BigDecimal amount) {
        Long result = dong(amount);
        return result == null ? "" : "≈ " + money(result);
    }
    static String unitText() { return unit == 0 ? "Chưa đặt hệ số tiền" : "1 đơn vị ≈ " + money(unit); }
    static String money(long value) { return String.format(Locale.US, "%,d", value).replace(',', '.') + " đ"; }
    static String label(KeypadSales.State state) {
        switch (state) {
            case SELECTED: return "Đã chọn";
            case DISPENSING: return "Đang xuất hàng";
            case SOLD: return "Thành công";
            case FAILED: return "Không thành công";
            case UNAVAILABLE: return "Hết hàng hoặc lỗi khay";
            default: return "Cần đối soát";
        }
    }
    private int dp(int n) { return Math.round(getResources().getDisplayMetrics().density * n); }
    private TextView text(String s, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(size * scale); t.setTextColor(color); t.setGravity(Gravity.CENTER_VERTICAL);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
    private LinearLayout box(boolean vertical, int color, int pad) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        l.setBackgroundColor(color); l.setPadding(dp(pad),dp(pad),dp(pad),dp(pad));
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        offlineAdmin = Mode.SYNC && getIntent().getBooleanExtra("offlineAdmin",false);
        preview = offlineAdmin || !Mode.KIOSK && getIntent().getBooleanExtra("preview",false);
        priceTest = !Mode.SYNC && !preview && getIntent().getBooleanExtra("priceTest", false);
        admin = offlineAdmin || Mode.SYNC && !preview && !priceTest && getIntent().getBooleanExtra("admin",false);
        adminUntil = SystemClock.elapsedRealtime() + 120000;
        lastPrice = "";
        load(this);
        getIntent().removeExtra("admin");
        getIntent().removeExtra("offlineAdmin");
        if (offlineAdmin) getIntent().putExtra("preview",true);
        if(Mode.KIOSK && !offlineAdmin) checkout=new CheckoutFlow(this);
        render();
    }
    private void render() {
        if(kioskDisplay!=null) { ((ViewGroup)kioskDisplay.getParent()).removeView(kioskDisplay); kioskDisplay.dispose(); kioskDisplay=null; }
        lastVersion = -1;
        refundButton = null;
        customerFooter=null;
        int width = getResources().getConfiguration().screenWidthDp;
        int height = getResources().getConfiguration().screenHeightDp;
        scale = Math.min(2.15f, Math.max(1f, Math.min(width / 515f, height / 820f)));
        customer = Mode.SYNC && !admin && !priceTest && !preview;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        LinearLayout page = box(true, LIGHT, 0);
        LinearLayout header = box(false, INK, Math.round(16*scale));
        if (customer) {
            header.setPadding(u(16),u(19),u(16),u(19));
            LinearLayout.LayoutParams logo = new LinearLayout.LayoutParams(u(46),u(46));
            logo.rightMargin = u(12);
            header.addView(machineIcon(),logo);
        }
        LinearLayout left = box(true, INK, 0);
        if (!customer) left.addView(text(offlineAdmin ? "TCN    /    NHẬT KÝ TRÊN MÁY" : preview ? "BẢN XEM TRƯỚC" : "TCN    /    " + android.os.Build.MODEL, 13, MINT, true));
        left.addView(text(admin ? "Quản trị máy" : priceTest ? "Kiểm tra giá" : "Chọn sản phẩm", 24, 0xffffffff, true));
        header.addView(left, new LinearLayout.LayoutParams(0,-2,1));
        balance = text("—", customer ? 26 : 18, MINT, true);
        if (customer) {
            TextView brand = text("TCN",17,MINT,true);
            brand.setPadding(u(12),u(12),u(12),u(12));
            brand.setOnLongClickListener(new View.OnLongClickListener() {
                public boolean onLongClick(View v) {
                    AdminPanel.login(Shop.this);
                    return true;
                }
            });
            header.addView(brand);
        }
        else {
            balance.setGravity(Gravity.RIGHT);
            if (!offlineAdmin) header.addView(balance);
        }
        page.addView(header,-1,-2);
        if(customer && Mode.KIOSK) {
            LinearLayout tabs=box(false,LIGHT,8);
            final TextView shopTab=text("Mua hàng · QR / Tiền mặt",17,INK,true);
            final TextView studentTab=text("Căn tin số",17,INK,true);
            for(TextView tab:new TextView[]{shopTab,studentTab}) {
                tab.setGravity(Gravity.CENTER); tab.setPadding(u(8),u(14),u(8),u(14));
                tabs.addView(tab,new LinearLayout.LayoutParams(0,-2,1));
            }
            shopTab.setBackground(rounded(canteenTab ? 0xffffffff : MINT,10)); studentTab.setBackground(rounded(canteenTab ? MINT : 0xffffffff,10));
            shopTab.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                if(switchTab(false)) { shopTab.setBackground(rounded(MINT,10)); studentTab.setBackground(rounded(-1,10)); }
            }});
            studentTab.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                if(switchTab(true)) { studentTab.setBackground(rounded(MINT,10)); shopTab.setBackground(rounded(-1,10)); }
            }});
            page.addView(tabs,-1,-2);
        }
        status = text("", customer ? 13 : 15, customer ? 0xffd4e6ed : INK, !customer);
        if (customer) {
            status.setPadding(0,u(3),0,0);
            left.addView(status,-1,-2);
        } else {
            status.setGravity(Gravity.CENTER);
            status.setPadding(dp(12),dp(18),dp(12),dp(18));
            page.addView(status,-1,-2);
        }
        grid = new GridView(this);
        int gap = u(7);
        grid.setPadding(gap*2,customer ? gap*2 : 0,gap*2,customer ? gap*2 : gap);
        grid.setVerticalScrollBarEnabled(false);
        grid.setVerticalSpacing(gap); grid.setHorizontalSpacing(gap);
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setNumColumns(width >= 670 ? 5 : width >= 440 ? 4 : 3);
        grid.setAdapter(adapter);
        if (Mode.SYNC && !preview) grid.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            public void onItemClick(android.widget.AdapterView<?> parent, View view, int index, long id) {
                Item item = visible.get(index);
                if (item.slot != id) return;
                if (admin) editPrice(item);
                else confirmChoice(item);
            }
        });
        if (admin) panel = new AdminPanel(this,page,grid,offlineAdmin);
        page.addView(grid, new LinearLayout.LayoutParams(-1,0,1));
        if(customer && Mode.KIOSK && checkout!=null) {
            if(canteen!=null) canteen.close();
            canteen=new CanteenPanel(this,checkout); page.addView(canteen.root,new LinearLayout.LayoutParams(-1,0,1));
            canteen.root.setVisibility(canteenTab ? View.VISIBLE : View.GONE); grid.setVisibility(canteenTab ? View.GONE : View.VISIBLE);
        }
        if (customer) {
            LinearLayout footer = box(false,INK,0);
            footer.setPadding(u(18),u(14),u(18),u(14));
            LinearLayout wallet = box(true,INK,0);
            wallet.addView(text("Số dư hiện tại",13,0xffd4e6ed,false));
            wallet.addView(balance);
            footer.addView(wallet,new LinearLayout.LayoutParams(0,-2,1));
            refundButton = text("Hoàn tiền",17,INK,true);
            refundButton.setGravity(Gravity.CENTER);
            android.graphics.drawable.StateListDrawable states = new android.graphics.drawable.StateListDrawable();
            states.addState(new int[]{-android.R.attr.state_enabled},rounded(0xff345265,12));
            states.addState(new int[]{android.R.attr.state_pressed},rounded(0xfff0ab32,12));
            states.addState(new int[]{},rounded(0xffffd16b,12));
            refundButton.setBackground(states);
            refundButton.setVisibility(View.GONE);
            refundButton.setOnClickListener(new View.OnClickListener() {
                public void onClick(View view) { confirmRefund(); }
            });
            footer.addView(refundButton,new LinearLayout.LayoutParams(u(145),Math.max(dp(52),u(49))));
            page.addView(footer,-1,-2);
            customerFooter=footer; footer.setVisibility(canteenTab ? View.GONE : View.VISIBLE);
        }
        meta = text(unitText(), 13, 0xff416372, false);
        if (admin && !offlineAdmin) meta.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { editUnit(); }
        });
        meta.setGravity(Gravity.CENTER);
        meta.setPadding(dp(16),dp(8),dp(16),dp(10));
        if (!customer && !offlineAdmin) page.addView(meta,-1,-2);
        if(customer && Mode.KIOSK) {
            android.widget.FrameLayout frame=new android.widget.FrameLayout(this);
            frame.addView(page,new android.widget.FrameLayout.LayoutParams(-1,-1));
            kioskDisplay=new KioskDisplay(this);
            frame.addView(kioskDisplay,new android.widget.FrameLayout.LayoutParams(-1,-1));
            kioskDisplay.setVisibility(canteenTab ? View.GONE : View.VISIBLE);
            setContentView(frame);
        } else setContentView(page);
        grid.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            public void onLayoutChange(View v,int l,int t,int r,int b,int ol,int ot,int or,int ob) {
                if (b-t != ob-ot || r-l != or-ol) grid.post(new Runnable() {
                    public void run() { if (fitTiles()) adapter.notifyDataSetChanged(); }
                });
            }
        });
    }
    private boolean switchTab(boolean student) {
        if(canteenTab==student) return true;
        if(choosing || ReadProbe.transactionBusy() || (checkout!=null && checkout.busy()) || (canteen!=null && canteen.loading()) || (sale!=null && sale.pending())) {
            android.widget.Toast.makeText(this,"Vui lòng chờ giao dịch hiện tại kết thúc.",1).show(); return false;
        }
        canteenTab=student;
        kioskTouch();
        if(kioskDisplay!=null) { kioskDisplay.wake(); kioskDisplay.setVisibility(student ? View.GONE : View.VISIBLE); }
        if(!student && canteen!=null) canteen.logout("");
        grid.setVisibility(student ? View.GONE : View.VISIBLE);
        if(canteen!=null) canteen.root.setVisibility(student ? View.VISIBLE : View.GONE);
        if(student && canteen!=null) canteen.focusCard();
        if(customerFooter!=null) customerFooter.setVisibility(student ? View.GONE : View.VISIBLE);
        return true;
    }
    private boolean fitTiles() {
        int columns = Math.max(1,grid.getNumColumns());
        int rows = Math.max(1,(visible.size()+columns-1)/columns);
        int space = grid.getHeight()-grid.getPaddingTop()-grid.getPaddingBottom();
        int next = Math.max(u(customer ? 94 : 105), Math.min(u(145),
                (space-grid.getVerticalSpacing()*(rows-1))/rows));
        if (next==tileHeight) return false;
        tileHeight = next;
        return true;
    }
    void editUnit() {
        final CommonMachine board = machine;
        if (!admin || preview || board == null || !board.ready() || (sale != null && sale.pending())) return;
        final android.widget.EditText input = new android.widget.EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setHint("Số đồng cho 1 đơn vị bo");
        new android.app.AlertDialog.Builder(this).setTitle("Hệ số tiền • " + board.firmware())
            .setMessage("Nhập giá trị đã kiểm chứng, từ 1 đến 1.000.000. Nhập 0 để chỉ đọc. Không thay đổi giá trên bo.")
            .setView(input).setNegativeButton("Hủy",null)
            .setPositiveButton("Tiếp tục",new android.content.DialogInterface.OnClickListener() {
                public void onClick(android.content.DialogInterface d, int which) {
                    String s = input.getText().toString().trim();
                    if (!s.matches("[0-9]{1,7}") || Integer.parseInt(s)>1000000) {
                        ReadProbe.priceStatus = "Hệ số không hợp lệ";
                        return;
                    }
                    final int next = Integer.parseInt(s);
                    new android.app.AlertDialog.Builder(Shop.this).setTitle("Lưu trên máy này?")
                        .setMessage(next == 0 ? "Chỉ đọc" : "1 đơn vị = " + money(next) + "\nKhông tính lại giao dịch cũ.")
                        .setNegativeButton("Hủy",null)
                        .setPositiveButton("Lưu",new android.content.DialogInterface.OnClickListener() {
                            public void onClick(android.content.DialogInterface dialog, int button) {
                                synchronized (Shop.class) {
                                    if (!active || !admin || board != machine || (sale != null && sale.pending())) return;
                                    if (getSharedPreferences("units",0).edit().putInt(board.preferenceKey(),next).commit()) {
                                        unit = next;
                                        version++;
                                        ReadProbe.priceStatus = unitText();
                                    }
                                }
                            }
                        }).show();
                }
            }).show();
    }
    private void confirmRefund() {
        final long opened = SystemClock.elapsedRealtime();
        final BigDecimal amount = ReadProbe.visibleBalance(opened);
        final tcn.protocol.BoardPrices board = ReadProbe.sync;
        if (!ReadProbe.canRefund(board,amount,opened,false)) return;
        choosing=true;
        final android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(this)
            .setTitle("Hoàn toàn bộ số dư?")
            .setMessage(displayMoney(amount)+"\n\nVui lòng nhận tiền ở cửa trả tiền.")
            .setNegativeButton("Quay lại",null)
            .setPositiveButton("Xác nhận hoàn",new android.content.DialogInterface.OnClickListener() {
                public void onClick(android.content.DialogInterface d,int which) {
                    long now = SystemClock.elapsedRealtime();
                    if (now-opened>=15000 || !ReadProbe.canRefund(board,amount,now,true))
                        android.widget.Toast.makeText(Shop.this,"Chưa gửi hoàn tiền. Kiểm tra số dư và trạng thái máy.",
                                android.widget.Toast.LENGTH_LONG).show();
                }
            }).show();
        dialog.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() { public void onDismiss(android.content.DialogInterface d) { choosing=false; kioskTouch(); } });
        main.postDelayed(new Runnable() {
            public void run() { if (dialog.isShowing()) dialog.dismiss(); }
        },15000);
    }
    private void confirmChoice(final Item item) {
        if(Mode.KIOSK && checkout!=null) {
            if(choosing || checkout.busy() || ReadProbe.paymentBusy() || !sellable(item) || (sale!=null && sale.pending())) return;
            choosing=true;
            android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this)
                .setTitle(productName(item.slot)+" · "+displayMoney(item.price))
                .setItems(new String[]{"Thanh toán QR ngân hàng","Thanh toán tiền mặt"},new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d,int which) {
                        choosing=false;
                        if(which==0) checkout.qr(item); else cashChoice(item);
                    }
                }).setNegativeButton("Quay lại",null).create();
            dialog.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() { public void onDismiss(android.content.DialogInterface d) { choosing=false; }});
            dialog.show(); return;
        }
        cashChoice(item);
    }
    private void cashChoice(final Item item) {
        final tcn.protocol.BoardPrices session = ReadProbe.sync;
        if (session == null || !known(item)) return;
        final int price = CommonMachine.encode(item.price.toPlainString());
        if (!canSelect(item.slot,price)) return;
        choosing=true;
        final long opened = SystemClock.elapsedRealtime();
        final String detail = displayMoney(item.price)+"\n\nĐưa tiền vào máy sau khi xác nhận. Máy sẽ giao hàng khi nhận đủ tiền.";
        final android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(this)
            .setTitle(productName(item.slot))
            .setMessage(detail)
            .setNegativeButton("Hủy",null)
            .setPositiveButton("Xác nhận chọn",new android.content.DialogInterface.OnClickListener() {
                public void onClick(android.content.DialogInterface dialog, int which) {
                    long now = SystemClock.elapsedRealtime();
                    if (now - opened >= 20000 || !known(item) || session != ReadProbe.sync ||
                            !canSelect(item.slot,price) || !session.choose(item.slot,price,now))
                        android.widget.Toast.makeText(Shop.this,"Chưa gửi lựa chọn. Kiểm tra giá và trạng thái máy.",
                                android.widget.Toast.LENGTH_LONG).show();
                }
            }).show();
        final Runnable timeout = new Runnable() {
            public void run() { if (dialog.isShowing()) dialog.dismiss(); }
        };
        dialog.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            public void onDismiss(android.content.DialogInterface ignored) { choosing=false; kioskTouch(); main.removeCallbacks(timeout); }
        });
        main.postDelayed(timeout,20000);
    }
    private void editPrice(final Item item) {
        final tcn.protocol.BoardPrices session = ReadProbe.sync;
        if (!admin || !enabled() || session == null || !known(item)) return;
        final android.widget.EditText input = new android.widget.EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        input.setHint("Giá mới • Tối đa 2 số thập phân");
        final String title = "Khay " + number(item.slot);
        new android.app.AlertDialog.Builder(this).setTitle(title)
            .setMessage("Giá trên bo " + item.price.toPlainString() + " đơn vị • " + unitText())
            .setView(input).setNegativeButton("Hủy",null)
            .setPositiveButton("Tiếp tục",new android.content.DialogInterface.OnClickListener() {
                public void onClick(android.content.DialogInterface dialog, int button) {
                    String value = input.getText().toString().trim();
                    final int next = CommonMachine.encode(value.replace(',','.'));
                    if (next <= 0 || next > 99999999 || dong(CommonMachine.decode(next)) == null) {
                        ReadProbe.priceStatus = "Giá phải dương, tối đa 999999,99 và quy đổi được ra đồng nguyên";
                        return;
                    }
                    final int old = CommonMachine.encode(item.price.toPlainString());
                    if (next == old) { ReadProbe.priceStatus = "Giá không thay đổi"; return; }
                    new android.app.AlertDialog.Builder(Shop.this).setTitle("Ghi giá lên bo?")
                        .setMessage(title + " • " + item.price.toPlainString() + " → " + CommonMachine.decode(next).toPlainString() + " đơn vị\n" + estimate(CommonMachine.decode(next)))
                        .setNegativeButton("Hủy",null)
                        .setPositiveButton("Ghi giá",new android.content.DialogInterface.OnClickListener() {
                            public void onClick(android.content.DialogInterface d, int which) {
                                if (!active || !admin || !known(item) || session != ReadProbe.sync ||
                                        !session.change(item.slot,old,next,SystemClock.elapsedRealtime()))
                                    ReadProbe.priceStatus = "Bo đang bận hoặc giá đã đổi • Chưa ghi";
                            }
                        }).show();
                }
            }).show();
    }
    private void tileLine(LinearLayout tile, String label, int size, int color, boolean bold) {
        TextView line = text(label,size,color,bold);
        line.setGravity(Gravity.CENTER);
        line.setSingleLine(true);
        line.setEllipsize(android.text.TextUtils.TruncateAt.END);
        tile.addView(line,-1,-2);
    }
    private final BaseAdapter adapter = new BaseAdapter() {
        public int getCount() { return visible.size(); }
        public Item getItem(int i) { return visible.get(i); }
        public long getItemId(int i) { return getItem(i).slot; }
        @Override public boolean areAllItemsEnabled() { return false; }
        @Override public boolean isEnabled(int i) {
            Item item = getItem(i);
            return Mode.SYNC && enabled() && !preview && known(item) && (admin ||
                    (item.quantity > 0 && item.work == 0 && item.price.signum() > 0));
        }
        public View getView(int i, View recycled, ViewGroup parent) {
            Item item = getItem(i);
            boolean focus = item.slot == selected;
            boolean off = !admin && (item.quantity == 0 || item.work != 0 ||
                    (Mode.SYNC && (item.quantity < 0 || (item.price != null && item.price.signum() <= 0))));
            boolean waiting = Mode.SYNC && !preview && (!known(item) || ReadProbe.sync == null);
            if (customer) {
                LinearLayout card = box(true,0,0);
                card.setGravity(Gravity.CENTER);
                card.setMinimumHeight(tileHeight);
                GradientDrawable surface = rounded(focus ? INK : off ? 0xffe0e8ea : 0xffffffff,12);
                surface.setStroke(dp(1),focus ? INK : 0xffcbdcdf);
                android.graphics.drawable.StateListDrawable bg = new android.graphics.drawable.StateListDrawable();
                bg.addState(new int[]{android.R.attr.state_pressed,android.R.attr.state_enabled},rounded(0xffbdf5e4,12));
                bg.addState(new int[]{},surface);
                card.setBackground(bg);
                tileLine(card,item.name.isEmpty() ? "KHAY" : item.name,11,focus ? MINT : 0xff536c78,true);
                tileLine(card,number(item.slot),34,focus ? -1 : off ? 0xff778b95 : INK,true);
                String label = off ? (item.quantity==0 ? "Hết hàng" : "Tạm ngưng") :
                        waiting ? "Chờ giá" : displayMoney(item.price);
                TextView price = text(label,label.length()>9 ? 11 : 14,off ? 0xff85421c : 0xff006452,true);
                price.setBackground(rounded(off ? 0xffffebd9 : focus ? MINT : 0xffd9f7ed,16));
                price.setGravity(Gravity.CENTER);
                price.setSingleLine(true);
                price.setPadding(u(6),0,u(6),0);
                LinearLayout.LayoutParams line = new LinearLayout.LayoutParams(-1,u(26));
                line.setMargins(u(6),u(5),u(6),0);
                card.addView(price,line);
                return card;
            }
            LinearLayout tile = box(true, 0, 8);
            tile.setMinimumHeight(tileHeight);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(focus ? INK : off ? 0xffdae4e6 : 0xffffffff);
            bg.setCornerRadius(dp(Math.round(10*scale)));
            bg.setStroke(dp(1), focus ? 0xff008d77 : 0xffd0e1e4);
            tile.setBackground(bg);
            tileLine(tile, item.name.isEmpty() ? "KHAY" : item.name, 11, focus ? MINT : 0xff486070, true);
            tileLine(tile, number(item.slot), 32, focus ? -1 : off ? 0xff607383 : INK, true);
            View dash = new View(Shop.this);
            dash.setBackgroundColor(focus ? MINT : off ? 0xffa8b9bc : 0xff31bca5);
            LinearLayout.LayoutParams rule = new LinearLayout.LayoutParams(dp(Math.round(25*scale)),dp(2));
            rule.gravity = Gravity.CENTER_HORIZONTAL;
            rule.setMargins(0,dp(3),0,dp(5));
            tile.addView(dash,rule);
            tileLine(tile,off ? (item.quantity == 0 ? "Hết hàng" : "Tạm ngưng") : waiting ? "Chờ giá" : item.price.toPlainString() + " đơn vị",
                    13, focus ? -1 : off ? 0xff80502a : 0xff006957, true);
            tileLine(tile,off || waiting || preview ? "—" : estimate(item.price), 12, focus ? -1 : 0xff466375, false);
            return tile;
        }
    };
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            long now = SystemClock.elapsedRealtime();
            if(canteen!=null) canteen.tick(now);
            if (admin && now >= adminUntil) {
                exitAdmin();
                return;
            }
            KeypadSales.Sale s = preview ? null : sale;
            if (s != null && !s.pending() && now - s.at > 9000) s = null;
            int slot = s == null ? -1 : s.slot;
            if (lastVersion != version || slot != selected) {
                boolean changed = selected != slot;
                selected = slot;
                synchronized (Shop.class) {
                    visible.clear();
                    if (Mode.SYNC && preview && !offlineAdmin) {
                        // Local examples only, never enter the live catalog or open the UART.
                        int examples = "rk3399_mid_zj".equalsIgnoreCase(android.os.Build.MODEL) ? 60 : 49;
                        for (int i=1; i<=examples; i++)
                            visible.add(new Item(i,new BigDecimal(i%2==0 ? "2.5" : "5"),1,0,"Mẫu"));
                    } else {
                        for (Item item : items.values()) if (admin || item.work != 255 || item.slot == slot) visible.add(item);
                    }
                    lastVersion = version;
                }
                fitTiles();
                adapter.notifyDataSetChanged();
                if (changed && slot > 0) for (int i = 0; i < visible.size(); i++)
                    if (visible.get(i).slot == slot) grid.smoothScrollToPosition(i);
            }
            BigDecimal raw = preview ? null : ReadProbe.visibleBalance(now);
            String amount = raw == null ? "Số dư  —" : "Số dư  " + raw.toPlainString() + "\n" + estimate(raw);
            if (customer) amount = raw==null ? "—" : displayMoney(raw);
            if (!amount.contentEquals(balance.getText())) balance.setText(amount);
            String message = Mode.KIOSK ? "Chọn sản phẩm và thanh toán QR hoặc tiền mặt" : Mode.SYNC ? "Chạm để chọn sản phẩm hoặc nhập số khay trên bàn phím"
                    : "Nhập số khay trên bàn phím của máy";
            if (Mode.SYNC && !preview && !priceTest) {
                tcn.protocol.BoardPrices sync = ReadProbe.sync;
                CommonMachine board = machine;
                String progress = (sync == null || board == null ? "Chờ nhận diện bo" :
                        board.firmware() + " • " + sync.count() + "/" + sync.slots + " khay") +
                        " • " + unitText() + (admin ? " • Chạm để cài" : "");
                if (!progress.contentEquals(meta.getText())) meta.setText(progress);
                if (admin && panel.prices()) message = ReadProbe.priceStatus.isEmpty() ? "Chạm vào khay để sửa giá • Không mua hàng" : ReadProbe.priceStatus;
                else if (!ReadProbe.priceStatus.isEmpty()) message = ReadProbe.priceStatus;
                if (!enabled() && ReadProbe.priceStatus.isEmpty()) message = "Chỉ đọc • Chưa xác nhận cấu hình máy";
            }
            if (s != null) message = label(s.state) + (slot > 0 ? "  ·  " + productName(slot) : "")
                    + (s.price == null ? "" : "  ·  " + displayMoney(s.price));
            if (s != null && s.state == KeypadSales.State.SOLD) message += "  ·  Vui lòng nhận hàng";
            if (priceTest) message = lastPrice.isEmpty() ? "Chờ bo báo giá  •  Không mua hàng" : lastPrice;
            if (refundButton != null) {
                boolean show = refundDevice(machine);
                boolean ready = show && ReadProbe.canRefund(ReadProbe.sync,raw,now,false);
                refundButton.setVisibility(show ? View.VISIBLE : View.GONE);
                refundButton.setEnabled(ready);
                refundButton.setTextColor(ready ? INK : 0xffc4d4dc);
                String notice = ReadProbe.refundMessage(now);
                if (!notice.isEmpty()) message = notice;
            }
            if (!ReadProbe.listening) message = new CommonMachine(android.os.Build.MODEL).port == 0
                    ? "Chưa hỗ trợ cổng UART của máy này" : "Chưa kết nối bo mạch. Vui lòng chờ.";
            if (storageError) message = "Lỗi lưu giao dịch. Vui lòng liên hệ nhân viên.";
            if(customer && Mode.KIOSK) {
                if(!ReadProbe.listening || !enabled()) message="Máy đang kết nối. Vui lòng chờ.";
                else if(ReadProbe.cashless!=null && ReadProbe.cashless.state()==tcn.protocol.CashlessSession.State.LOCKED)
                    message="Máy cần nhân viên kiểm tra trước khi tiếp tục.";
                else if(ReadProbe.paymentBusy()) message="Đang xử lý giao dịch. Vui lòng chờ.";
                else if(s==null) message=canteenTab ? "Căn tin số · Thanh toán bằng tài khoản học sinh" : "Chọn sản phẩm và thanh toán QR hoặc tiền mặt";
                if(storageError) message="Máy cần nhân viên kiểm tra. Vui lòng liên hệ hỗ trợ.";
            }
            if (preview) message = "Dữ liệu mẫu  •  Không nạp tiền hoặc bấm phím";
            if (admin) {
                if (offlineAdmin) message = "Ngoại tuyến  •  Không kết nối bo mạch";
                else if (!panel.prices() && ReadProbe.listening && !storageError && s == null)
                    message = "Chế độ quản trị  •  Tự khóa sau 2 phút không thao tác";
                panel.refresh(now);
            }
            if (!message.contentEquals(status.getText())) status.setText(message);
            if(kioskDisplay!=null) {
                try {
                    org.json.JSONObject ads=Advertising.config(Shop.this);
                    if(ads.optBoolean("enabled",true) && canteenTab && canteen!=null && !canteen.loggedIn() && !canteen.loading() &&
                            now-lastKioskTouch>=ads.optInt("idleSeconds",60)*1000L) {
                        long touched=lastKioskTouch;
                        if(switchTab(false)) lastKioskTouch=touched;
                    }
                    boolean busy=admin || choosing || canteenTab || ReadProbe.paymentBusy() || storageError ||
                        (checkout!=null && checkout.busy()) || (sale!=null && (sale.pending() || sale.state==KeypadSales.State.REVIEW)) ||
                        getSharedPreferences("refund",0).getBoolean("pending",false);
                    boolean adBlocked=admin || choosing || canteenTab || storageError || ReadProbe.transactionBusy() ||
                        ReadProbe.outstandingCash() || getSharedPreferences("checkout-hardware",0).getBoolean("held",false) ||
                        (checkout!=null && checkout.busy()) || (sale!=null && (sale.pending() || sale.state==KeypadSales.State.REVIEW)) ||
                        getSharedPreferences("refund",0).getBoolean("pending",false);
                    catalogBlocked=busy || adBlocked;
                    org.json.JSONArray products=new org.json.JSONArray();
                    if(visible.isEmpty()) SlotCatalog.preview(products);
                    for(Item item:visible) products.put(new org.json.JSONObject().put("slot",item.slot)
                        .put("name",SlotCatalog.name(item.slot,item.name.isEmpty()?"Sản phẩm "+number(item.slot):item.name))
                        .put("image",SlotCatalog.picture(item.slot))
                        .put("waiting",!SlotCatalog.ready(item.slot,machine))
                        .put("price",item.price==null || dong(item.price)==null?org.json.JSONObject.NULL:dong(item.price))
                        .put("stock",item.quantity<0?org.json.JSONObject.NULL:Integer.valueOf(item.quantity))
                        .put("available",sellable(item)));
                    org.json.JSONObject state=new org.json.JSONObject().put("products",products).put("busy",busy).put("adBlocked",adBlocked)
                        .put("balance",raw==null || dong(raw)==null?org.json.JSONObject.NULL:dong(raw)).put("status",message)
                        .put("refund",refundButton!=null && refundButton.getVisibility()==View.VISIBLE && refundButton.isEnabled());
                    // Board discovery blocks purchasing, but must not block the advertising screen.
                    boolean idle=!adBlocked && now-lastKioskTouch>=ads.optInt("idleSeconds",60)*1000L;
                    if(adBlocked && !canteenTab || canteen!=null && (canteen.loading() || canteen.loggedIn())) lastKioskTouch=now;
                    kioskDisplay.update(state,idle && ads.optBoolean("enabled",true));
                } catch(Exception e) { android.util.Log.w("KidoDisplay","Unable to refresh storefront",e); }
            }
            main.postDelayed(this, 250);
        }
    };
    @Override protected void onResume() {
        super.onResume();
        kioskTouch();
        if(Mode.KIOSK && !offlineAdmin && checkout==null) { checkout=new CheckoutFlow(this); canteenTab=false; render(); }
        if (!preview) {
            active = true;
            startService(new android.content.Intent(this, ReadProbe.class).putExtra("shop",true));
        }
        refresh.run();
    }
    @Override protected void onPause() {
        if(cardPrompt!=null) { cardPrompt.dismiss(); cardPrompt=null; }
        if(kioskDisplay!=null) { ((ViewGroup)kioskDisplay.getParent()).removeView(kioskDisplay); kioskDisplay.dispose(); kioskDisplay=null; }
        if(canteen!=null) { canteen.close(); canteen=null; }
        if(checkout!=null) { checkout.dispose(); checkout=null; }
        active = false;
        main.removeCallbacks(refresh);
        super.onPause();
    }
}
