package vn.tcn.vending.uartread;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.SimpleCursorAdapter;
import android.widget.TextView;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import tcn.protocol.KeypadSales;

public final class Journal extends SQLiteOpenHelper implements KeypadSales.Sink {
    Journal(Context context, boolean test) {
        super(context, test ? null : "keypad-sales.db", null, 1);
    }
    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE sales (_id INTEGER PRIMARY KEY, token TEXT UNIQUE NOT NULL,"
                + " ts INTEGER NOT NULL, slot INTEGER, name TEXT, price TEXT, dong INTEGER, state TEXT NOT NULL)");
    }
    @Override public void onUpgrade(SQLiteDatabase db, int from, int to) {
        throw new IllegalStateException("Unsupported journal migration");
    }
    void recover() {
        getWritableDatabase().execSQL("UPDATE sales SET state='REVIEW' WHERE state IN ('SELECTED','DISPENSING')");
    }
    @Override public void save(KeypadSales.Sale sale) {
        ContentValues fields = new ContentValues();
        fields.put("token", sale.id);
        fields.put("ts", System.currentTimeMillis());
        fields.put("slot", sale.slot);
        fields.put("name", Shop.productName(sale.slot));
        fields.put("state", sale.state.name());
        if (sale.price != null) fields.put("price", sale.price.toPlainString());
        Long amount = sale.state == KeypadSales.State.SOLD ? Shop.dong(sale.price) : Long.valueOf(0);
        fields.put("dong", amount);
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            if (db.update("sales", fields, "token=? AND state IN ('SELECTED','DISPENSING')",
                    new String[]{sale.id}) == 0)
                db.insertWithOnConflict("sales", null, fields, SQLiteDatabase.CONFLICT_IGNORE);
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }
    long[] totals() {
        Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*),COALESCE(SUM(dong),0),COUNT(*)-COUNT(dong) FROM sales WHERE state='SOLD'", null);
        try { c.moveToFirst(); return new long[]{c.getLong(0), c.getLong(1), c.getLong(2)}; }
        finally { c.close(); }
    }
    // Runs only on an explicitly requested bench test, with an in-memory SQLite database.
    static void test(Context context) {
        Shop.load(context);
        Journal memory = new Journal(context, true);
        try {
            KeypadSales tracker = new KeypadSales(memory);
            long time = 1;
            for (int i = 0; i < 2; i++) {
                for (String frame : new String[]{"$$$|27|1|5|703%%%", "$$$|38|20|1|0|0|1094%%%",
                        "$$$|28|1|5|704%%%", "$$$|6|5|1|1|825%%%", "$$$|6|5|1|1|825%%%"}) {
                    tracker.receive(tcn.protocol.Response.decode(tcn.protocol.Frame.parse(frame)), time++);
                }
                memory.save(tracker.current());
            }
            tracker.receive(tcn.protocol.Response.decode(tcn.protocol.Frame.parse("$$$|38|4|0|0|0|1047%%%")), time++);
            tracker.receive(tcn.protocol.Response.decode(tcn.protocol.Frame.parse("$$$|27|3|5|705%%%")), time++);
            memory.recover();
            long[] total = memory.totals();
            long review = android.database.DatabaseUtils.longForQuery(memory.getReadableDatabase(),
                    "SELECT COUNT(*) FROM sales WHERE state='REVIEW'", null);
            long rows = android.database.DatabaseUtils.longForQuery(memory.getReadableDatabase(),
                    "SELECT COUNT(*) FROM sales", null);
            Long expected = Shop.dong(java.math.BigDecimal.TEN);
            if (total[0] != 2 || total[1] != (expected == null ? 0 : expected.longValue())
                    || total[2] != (expected == null ? 2 : 0) || review != 1 || rows != 4)
                throw new IllegalStateException("Unexpected journal result");
            android.util.Log.i("TcnUartRead", "SELFTEST PASS SQLite memory only rows=4 sold=2 dong=" + total[1] + " review=1");
        } finally { memory.close(); }
    }
    public static final class History extends Activity {
        private Journal journal;
        private Cursor rows;
        private final SimpleDateFormat date = new SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.US);
        @Override protected void onCreate(Bundle saved) {
            super.onCreate(saved);
            journal = new Journal(this, false);
            LinearLayout panel = new LinearLayout(this);
            panel.setOrientation(LinearLayout.VERTICAL);
            panel.setBackgroundColor(0xff10293a);
            long[] total = journal.totals();
            TextView heading = new TextView(this);
            heading.setTextSize(21);
            heading.setTextColor(0xff7af0cc);
            heading.setPadding(32,32,32,32);
            heading.setText("Lịch sử trên máy  •  " + total[0] + " lượt thành công\nDoanh thu ước tính  "
                    + Shop.money(total[1]) + (total[2] == 0 ? "" : "  ·  " + total[2] + " lượt chưa quy đổi"));
            panel.addView(heading);
            rows = journal.getReadableDatabase().rawQuery("SELECT * FROM sales ORDER BY _id DESC", null);
            ListView list = new ListView(this);
            list.setAdapter(new SimpleCursorAdapter(this, android.R.layout.simple_list_item_2, rows,
                    new String[]{"name","state"}, new int[]{android.R.id.text1,android.R.id.text2}, 0) {
                @Override public void bindView(android.view.View view, Context context, Cursor c) {
                    String price = c.getString(c.getColumnIndexOrThrow("price"));
                    KeypadSales.State state = KeypadSales.State.valueOf(c.getString(c.getColumnIndexOrThrow("state")));
                    TextView title = (TextView)view.findViewById(android.R.id.text1);
                    TextView detail = (TextView)view.findViewById(android.R.id.text2);
                    title.setText(c.getString(c.getColumnIndexOrThrow("name")) + "   ·   " + Shop.label(state)
                            + (price == null ? "" : "   ·   " + price + " đơn vị"));
                    detail.setText(date.format(new Date(c.getLong(c.getColumnIndexOrThrow("ts"))))
                            + (c.isNull(c.getColumnIndexOrThrow("dong")) ? "    Chưa quy đổi" :
                            "    Doanh thu  " + Shop.money(c.getLong(c.getColumnIndexOrThrow("dong")))));
                }
            });
            panel.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));
            setContentView(panel);
        }
        @Override protected void onDestroy() {
            if (rows != null) rows.close();
            if (journal != null) journal.close();
            super.onDestroy();
        }
    }
}
