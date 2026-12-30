package vn.tcn.vending.uartread;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import org.json.JSONArray;
import org.json.JSONObject;

/** Payment references and dispense attempts only. Never stores student tokens or card IDs. */
final class PaymentLedger extends SQLiteOpenHelper {
    PaymentLedger(Context context) { super(context,"payments.db",null,1); }
    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE payments (id TEXT PRIMARY KEY, kind TEXT NOT NULL, reference TEXT, state TEXT NOT NULL, amount INTEGER NOT NULL, updated INTEGER NOT NULL, detail TEXT)");
        db.execSQL("CREATE TABLE jobs (id TEXT PRIMARY KEY, payment TEXT NOT NULL, slot INTEGER NOT NULL, price INTEGER NOT NULL, state TEXT NOT NULL)");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int old,int next) { throw new IllegalStateException("Unsupported payment database"); }
    synchronized void recover() {
        getWritableDatabase().execSQL("UPDATE payments SET state='REVIEW' WHERE state NOT IN ('DELIVERED','CANCELLED','REVIEW')");
        getWritableDatabase().execSQL("UPDATE jobs SET state='REVIEW' WHERE state IN ('PAID','DISPENSING')");
    }
    synchronized void create(String id,String kind,long amount,JSONArray jobs) throws Exception {
        SQLiteDatabase db=getWritableDatabase(); db.beginTransaction();
        try {
            ContentValues v=new ContentValues(); v.put("id",id); v.put("kind",kind); v.put("amount",amount);
            v.put("state","CREATING"); v.put("updated",System.currentTimeMillis()); v.put("detail",jobs.toString());
            db.insertOrThrow("payments",null,v);
            for(int i=0;i<jobs.length();i++) {
                JSONObject j=jobs.getJSONObject(i); ContentValues line=new ContentValues();
                line.put("id",id+"/"+i); line.put("payment",id); line.put("slot",j.getInt("slot"));
                line.put("price",j.getInt("price")); line.put("state","WAITING"); db.insertOrThrow("jobs",null,line);
            }
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }
    synchronized void update(String id,String state,String reference,String detail) {
        ContentValues v=new ContentValues(); v.put("state",state); v.put("updated",System.currentTimeMillis());
        if(reference!=null) v.put("reference",reference);
        if(detail!=null) v.put("detail",detail);
        if(getWritableDatabase().update("payments",v,"id=?",new String[]{id})!=1) throw new IllegalStateException("Payment missing");
    }
    synchronized void paid(String id,String reference) {
        SQLiteDatabase db=getWritableDatabase(); db.beginTransaction();
        try {
            update(id,"PAID",reference,null);
            ContentValues v=new ContentValues(); v.put("state","PAID");
            db.update("jobs",v,"payment=? AND state='WAITING'",new String[]{id}); db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }
    synchronized boolean attempt(String job) {
        ContentValues v=new ContentValues(); v.put("state","DISPENSING");
        return getWritableDatabase().update("jobs",v,"id=? AND state='PAID'",new String[]{job})==1;
    }
    synchronized boolean matches(String job,int slot,int price) {
        Cursor c=getReadableDatabase().rawQuery("SELECT slot,price FROM jobs WHERE id=? AND state='PAID'",new String[]{job});
        try { return c.moveToFirst() && c.getInt(0)==slot && c.getInt(1)==price; } finally { c.close(); }
    }
    synchronized void result(String job,boolean delivered) {
        ContentValues v=new ContentValues(); v.put("state",delivered ? "DELIVERED" : "REVIEW");
        getWritableDatabase().update("jobs",v,"id=? AND state='DISPENSING'",new String[]{job});
    }
    // Use the durable UART job result even if the Activity was stopped before its UI callback.
    void syncCards(CheckoutApi api) throws Exception {
        SQLiteDatabase db=getWritableDatabase();
        db.execSQL("CREATE TABLE IF NOT EXISTS card_receipts (id TEXT PRIMARY KEY,result TEXT NOT NULL)");
        Cursor rows=db.rawQuery("SELECT p.id,p.amount,j.slot,j.state FROM payments p JOIN jobs j ON j.payment=p.id "+
            "LEFT JOIN card_receipts r ON r.id=p.id WHERE p.kind='CARD' AND p.reference=p.id "+
            "AND j.state IN ('DELIVERED','REVIEW') AND (r.result IS NULL OR r.result<>j.state) LIMIT 10",null);
        try {
            while(rows.moveToNext()) {
                String id=rows.getString(0),result=rows.getString(3);
                JSONObject reply;
                try {
                    reply=api.card(new JSONObject().put("id",id).put("amount",rows.getLong(1))
                        .put("slot",rows.getInt(2)).put("action",result));
                } catch(CheckoutApi.Failure e) {
                    if(e.code==409) { android.util.Log.w("CardSync","Conflicting result: "+id); continue; }
                    throw e;
                }
                if(id.equals(reply.optString("id")) && result.equals(reply.optString("state")))
                    db.execSQL("INSERT OR REPLACE INTO card_receipts(id,result) VALUES(?,?)",new Object[]{id,result});
            }
        } finally { rows.close(); }
    }
    synchronized String recent() {
        StringBuilder result=new StringBuilder();
        Cursor c=getReadableDatabase().rawQuery("SELECT id,kind,reference,state,amount FROM payments ORDER BY updated DESC LIMIT 40",null);
        try {
            while(c.moveToNext()) {
                result.append(c.getString(1)).append(" · ").append(c.getString(3)).append(" · ").append(Shop.money(c.getLong(4)))
                    .append("\nMã: ").append(c.isNull(2) ? c.getString(0) : c.getString(2)).append('\n');
                Cursor jobs=getReadableDatabase().rawQuery("SELECT slot,state FROM jobs WHERE payment=? ORDER BY id",new String[]{c.getString(0)});
                try { while(jobs.moveToNext()) result.append("Khay ").append(jobs.getInt(0)).append(": ").append(jobs.getString(1)).append("  "); }
                finally { jobs.close(); }
                result.append("\n\n");
            }
        } finally { c.close(); }
        return result.length()==0 ? "Chưa có giao dịch QR hoặc căn tin." : result.toString();
    }
}
