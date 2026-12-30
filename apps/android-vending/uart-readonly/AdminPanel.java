package vn.tcn.vending.uartread;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.database.Cursor;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import vn.tcn.vending.AdminSession;
import tcn.protocol.KeypadSales;

final class AdminPanel implements View.OnClickListener {
    private final Shop host;
    private final GridView grid;
    private final LinearLayout home, nav;
    private final ListView history;
    private final TextView stats, pin, overview, prices, records, doors;
    private boolean showingDoors;
    private final boolean offline;
    private final float scale;
    private long nextUpdate;

    AdminPanel(Shop h, LinearLayout page, GridView g, boolean local) {
        host=h; grid=g; offline=local;
        scale=Math.max(1f,Math.min(1.65f,h.getResources().getConfiguration().screenWidthDp/650f));
        nav=new LinearLayout(h);
        nav.setPadding(dp(12),0,dp(12),dp(8));
        page.addView(nav,-1,-2);
        overview=action(nav,"Tổng quan");
        records=action(nav,"Giao dịch");
        doors=action(nav,"Cửa máy");
        prices=action(nav,"Giá khay");
        prices.setVisibility(local ? View.GONE : View.VISIBLE);
        action(nav,"Thoát");
        ScrollView scroll=new ScrollView(h);
        home=new LinearLayout(h);
        home.setOrientation(LinearLayout.VERTICAL);
        home.setPadding(dp(12),dp(12),dp(12),dp(12));
        scroll.addView(home);
        page.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        stats=new TextView(h);
        stats.setTextSize(20*scale);
        stats.setTextColor(0xff102e40);
        stats.setLineSpacing(dp(8),1);
        stats.setPadding(dp(24),dp(24),dp(24),dp(24));
        stats.setBackground(surface(0xffffffff));
        home.addView(stats,-1,-2);
        pin=action(home,AdminSession.hasPin(h) ? "Đổi PIN quản trị" : "Tạo PIN quản trị");
        if (!local) action(home,"Cài hệ số tiền");
        if(!local && Mode.KIOSK) action(home,"Cấu hình QR và căn tin");
        if(Mode.KIOSK) action(home,"Lịch sử QR và căn tin");
        history=new ListView(h);
        history.setBackgroundColor(0xff102e40);
        page.addView(history,new LinearLayout.LayoutParams(-1,0,1));
        onClick(overview);
    }
    private int dp(int n) { return Math.round(n*scale*host.getResources().getDisplayMetrics().density); }
    private GradientDrawable surface(int color) {
        GradientDrawable d=new GradientDrawable();
        d.setColor(color); d.setCornerRadius(dp(12));
        return d;
    }
    private TextView action(LinearLayout row,String title) {
        TextView v=new TextView(host);
        v.setText(title); v.setTextSize(16*scale); v.setGravity(Gravity.CENTER); v.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        v.setTextColor(0xff102e40); v.setBackground(surface(0xff7df1d0));
        v.setOnClickListener(this);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(row==nav ? 0 : -1,dp(64),row==nav ? 1 : 0);
        p.setMargins(dp(4),dp(10),dp(4),0);
        row.addView(v,p);
        return v;
    }
    boolean prices() { return grid.getVisibility()==View.VISIBLE; }
    public void onClick(View v) {
        if (v==pin) { prompt(host,true); return; }
        if (v==overview || v==records || v==prices || v==doors) {
            if (showingDoors!=(v==doors)) history.setAdapter(null);
            showingDoors=v==doors;
            ((View)home.getParent()).setVisibility(v==overview ? View.VISIBLE : View.GONE);
            history.setVisibility(v==records || showingDoors ? View.VISIBLE : View.GONE);
            grid.setVisibility(v==prices ? View.VISIBLE : View.GONE);
            for(int i=0;i<nav.getChildCount();i++) {
                View tab=nav.getChildAt(i);
                tab.setBackground(surface(tab==v ? 0xff7df1d0 : 0xffffffff));
            }
            nextUpdate=0;
            refresh(android.os.SystemClock.elapsedRealtime());
        } else if(v instanceof TextView && "Cấu hình QR và căn tin".contentEquals(((TextView)v).getText())) PaymentSettings.show(host);
        else if(v instanceof TextView && "Lịch sử QR và căn tin".contentEquals(((TextView)v).getText())) PaymentSettings.history(host);
        else if (v.getParent()==home) host.editUnit();
        else host.exitAdmin();
    }
    void refresh(long now) {
        if (prices() || now<nextUpdate) return;
        nextUpdate=now+5000;
        pin.setText(AdminSession.hasPin(host) ? "Đổi PIN quản trị" : "Tạo PIN quản trị");
        Journal db=new Journal(host,false);
        try {
            if (history.getVisibility()==View.VISIBLE) {
                int pos=history.getFirstVisiblePosition();
                int top=history.getChildCount()==0 ? 0 : history.getChildAt(0).getTop();
                ArrayList<String> entries=new ArrayList<String>();
                if (showingDoors) {
                    DoorLog log=new DoorLog(host,false);
                    try { log.recent(entries); } finally { log.close(); }
                } else {
                SimpleDateFormat fmt=new SimpleDateFormat("dd/MM/yyyy  HH:mm",Locale.US);
                Cursor c=db.getReadableDatabase().rawQuery("SELECT ts,name,state,dong FROM sales ORDER BY _id DESC LIMIT 100",null);
                try {
                    while(c.moveToNext()) entries.add(fmt.format(new Date(c.getLong(0)))+"    "+c.getString(1)+"\n"
                        +Shop.label(KeypadSales.State.valueOf(c.getString(2)))+"    "+(c.isNull(3) ? "Chưa quy đổi" : Shop.money(c.getLong(3))));
                } finally { c.close(); }
                if(entries.isEmpty()) entries.add("Chưa có giao dịch");
                }
                history.setAdapter(new ArrayAdapter<String>(host,android.R.layout.simple_list_item_1,entries) {
                    @Override public View getView(int index, View previous, android.view.ViewGroup parent) {
                        TextView row = previous instanceof TextView ? (TextView)previous : new TextView(host);
                        row.setTextSize(17*scale);
                        row.setTextColor(showingDoors && getItem(index).contains("CẢNH BÁO") ? 0xffffd16b : 0xffffffff);
                        row.setPadding(dp(20),dp(14),dp(20),dp(14));
                        row.setLineSpacing(dp(5),1);
                        row.setText(getItem(index));
                        return row;
                    }
                });
                history.setSelectionFromTop(pos,top);
            } else {
                long[] t=db.totals();
                long review=android.database.DatabaseUtils.longForQuery(db.getReadableDatabase(),
                        "SELECT COUNT(*) FROM sales WHERE state='REVIEW'",null);
                stats.setText("TỔNG KẾT  /  TCN UNIVERSAL\n\n"+t[0]+" lượt bán thành công\nDoanh thu ước tính    "+Shop.money(t[1])
                    +"\nCần đối soát    "+review+" lượt\nChưa quy đổi    "+t[2]+" lượt\n\n"+(offline ? "Không ghi giá hoặc gửi lệnh tới máy" : Shop.unitText())
                    +"\nPhiên tự khóa sau 2 phút không thao tác");
            }
        } catch(android.database.sqlite.SQLiteException e) {
            Toast.makeText(host,"Không đọc được nhật ký",Toast.LENGTH_SHORT).show();
        } finally { db.close(); }
    }
    static void login(Shop h) {
        if (!AdminSession.hasPin(h)) Toast.makeText(h,"Chưa thiết lập PIN quản trị",1).show();
        else prompt(h,false);
    }
    private static EditText field(Shop h,LinearLayout form,String hint) {
        EditText e=new EditText(h);
        e.setHint(hint);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        e.setSaveEnabled(false);
        form.addView(e,-1,-2);
        return e;
    }
    private static void prompt(final Shop h,final boolean change) {
        LinearLayout form=new LinearLayout(h);
        form.setOrientation(LinearLayout.VERTICAL);
        final EditText old=AdminSession.hasPin(h) ? field(h,form,"PIN hiện tại") : null;
        final EditText first=change ? field(h,form,"PIN mới từ 6 đến 10 chữ số") : null;
        final EditText again=change ? field(h,form,"Nhập lại PIN mới") : null;
        new AlertDialog.Builder(h).setTitle(change ? "Thiết lập PIN" : "Đăng nhập quản trị")
            .setView(form).setNegativeButton("Hủy",null)
            .setPositiveButton(change ? "Lưu" : "Đăng nhập",new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d,int which) {
                    if (h.isFinishing() || change!=Shop.admin) return;
                    String msg;
                    if (old!=null && !AdminSession.verifyPin(h,old.getText().toString()))
                        msg=AdminSession.isLockedOut() ? "Tạm khóa • Thử lại sau "+(AdminSession.lockoutRemainingMs()/1000+1)+" giây" : "PIN không đúng";
                    else if (!change) { if(old!=null) h.enterAdmin(); return; }
                    else {
                        String value=first.getText().toString();
                        if (!value.matches("[0-9]{6,10}") || !value.equals(again.getText().toString()))
                            msg="Cần nhập hai PIN giống nhau từ 6 đến 10 chữ số";
                        else { AdminSession.setPin(h,value); msg="Đã lưu PIN quản trị"; }
                    }
                    Toast.makeText(h,msg,1).show();
                }
            }).show();
    }
}
