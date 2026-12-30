package vn.tcn.vending.uartread;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.os.SystemClock;
import android.util.Log;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;
import tcn.protocol.BoardObservations;
import tcn.protocol.BoardPrices;
import tcn.protocol.CommonMachine;
import tcn.protocol.KeypadSales;
import tcn.protocol.Response;

/** Uploads observations from the single UART owner. Does not read the local product or sales databases. */
final class BoardSync {
    private final Context context;
    final SlotCatalog catalog;
    private final Outbox outbox;
    private final CheckoutApi api;
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor();
    private BoardObservations observations;
    private BoardPrices prices;
    private String session;
    private long sequence;
    private boolean listening;
    private volatile boolean stopped;
    BoardSync(Context context) {
        this.context=context.getApplicationContext(); outbox=new Outbox(this.context); api=new CheckoutApi(this.context);
        catalog=new SlotCatalog(context);
        outbox.recover();
        reset();
        worker.scheduleWithFixedDelay(new Runnable() { public void run() { upload(); } },2,15,TimeUnit.SECONDS);
    }
    synchronized void reset() {
        catalog.reset();
        observations=new BoardObservations(android.os.Build.MODEL);
        prices=null; listening=false; session=UUID.randomUUID().toString(); sequence=0;
    }
    synchronized void opened() { listening=true; }
    synchronized void disconnected() { listening=false; prices=null; }
    synchronized void prices(BoardPrices value) { prices=value; }
    synchronized void receive(Response r,long now) { observations.receive(r,now); }
    void sale(KeypadSales.Sale sale) {
        try { outbox.save(sale); }
        catch(Exception e) { Log.e("TcnBoardSync","Cannot queue board observation",e); }
    }
    private synchronized JSONObject report() throws Exception {
        long now=SystemClock.elapsedRealtime();
        BoardObservations.Snapshot s=observations.snapshot();
        JSONObject report=new JSONObject().put("source","BOARD_UART").put("schemaVersion",1)
            .put("session",session).put("sequence",++sequence).put("model",android.os.Build.MODEL)
            .put("appVersion",context.getPackageManager().getPackageInfo(context.getPackageName(),0).versionName)
            .put("deviceTime",System.currentTimeMillis()).put("uart",s.uart).put("listening",listening)
            .put("conflict",s.conflict).put("unitVnd",Shop.unitVnd())
            .put("lastRxAgeMs",s.lastRx<0 ? JSONObject.NULL : Long.valueOf(Math.max(0,now-s.lastRx)));
        report.put("identity",s.identified ? new JSONObject().put("firmware",s.firmware)
            .put("boardId",s.boardId).put("slotCount",s.slotCount) : JSONObject.NULL);
        report.put("balance",s.balance==null ? JSONObject.NULL : new JSONObject()
            .put("raw",s.balance.toPlainString()).put("ageMs",Math.max(0,now-s.balanceAt)));
        JSONArray slots=new JSONArray();
        long[][] readings=prices==null ? new long[0][0] : prices.observations(now);
        if(s.identified) for(int id=1;id<=s.slotCount;id++) {
            long[] p=id<=readings.length ? readings[id-1] : null;
            boolean known=p!=null && p[1]>=0;
            slots.put(new JSONObject().put("slot",id)
                .put("priceRaw",known ? CommonMachine.decode((int)p[1]).toPlainString() : JSONObject.NULL)
                .put("priceAgeMs",known ? Long.valueOf(p[2]) : JSONObject.NULL)
                .put("stock",s.stocks[id]<0 ? JSONObject.NULL : Integer.valueOf(s.stocks[id]))
                .put("work",s.works[id]<0 ? JSONObject.NULL : Integer.valueOf(s.works[id]))
                .put("inventoryAgeMs",s.inventoryAt[id]<0 ? JSONObject.NULL : Long.valueOf(Math.max(0,now-s.inventoryAt[id]))));
        }
        if(Mode.KIOSK) report.put("catalog",catalog.receipt());
        return report.put("slots",slots).put("sales",outbox.pending()).put("advertising",Advertising.receipt(context));
    }
    private void upload() {
        if(stopped) return;
        if(PaymentSettings.boardToken(context).isEmpty()) {
            Log.w("TcnBoardSync","Device key not configured; board observations retained locally"); return;
        }
        try {
            long started=SystemClock.elapsedRealtime();
            JSONObject sent=report();
            JSONObject result=api.syncBoard(sent);
            synchronized(this) {
                if(!stopped && Mode.KIOSK && session.equals(sent.optString("session")) && result.optBoolean("accepted"))
                    catalog.receive(result.optJSONObject("slotConfig"),started);
            }
            if(result.optBoolean("accepted")) outbox.acknowledge(result.getJSONArray("acknowledged"));
            if(Mode.KIOSK && result.optBoolean("accepted")) {
                PaymentLedger payments=new PaymentLedger(context);
                try { payments.syncCards(api); }
                catch(Exception e) { Log.w("CardSync","Retry pending: "+e.getClass().getSimpleName()); }
                finally { payments.close(); }
            }
            if(result.optBoolean("accepted")) Advertising.receive(context,result.optJSONObject("advertising"));
            Log.i("TcnBoardSync","Board report accepted="+result.optBoolean("accepted"));
        } catch(Exception e) { Log.w("TcnBoardSync","Board upload deferred: "+e.getClass().getSimpleName()); }
    }
    void close() {
        disconnected();
        worker.execute(new Runnable() { public void run() {
            try { upload(); } finally { stopped=true; outbox.close(); }
        } });
        worker.shutdown();
    }
    private static final class Outbox extends SQLiteOpenHelper {
        Outbox(Context context) { super(context,"board-observations.db",null,1); }
        public void onCreate(SQLiteDatabase db) {
            db.execSQL("CREATE TABLE observations (id TEXT PRIMARY KEY, revision INTEGER NOT NULL, slot INTEGER NOT NULL,"
                +" state TEXT NOT NULL, price TEXT, amount INTEGER, observed_at INTEGER NOT NULL, pending INTEGER NOT NULL)");
        }
        public void onUpgrade(SQLiteDatabase db,int oldVersion,int newVersion) { throw new IllegalStateException("Unsupported board schema"); }
        synchronized void recover() {
            getWritableDatabase().execSQL("UPDATE observations SET state='REVIEW', revision=revision+1, pending=1 WHERE state IN ('SELECTED','DISPENSING')");
        }
        synchronized void save(KeypadSales.Sale sale) {
            SQLiteDatabase db=getWritableDatabase();
            ContentValues v=new ContentValues();
            v.put("slot",Math.max(0,sale.slot)); v.put("state",sale.state.name());
            v.put("price",sale.price==null ? null : sale.price.toPlainString());
            v.put("amount",sale.state==KeypadSales.State.SOLD ? Shop.dong(sale.price) : null);
            v.put("observed_at",System.currentTimeMillis()); v.put("pending",1);
            db.beginTransaction();
            try {
                if(db.update("observations",v,"id=?",new String[]{sale.id})==0) {
                    v.put("id",sale.id); v.put("revision",1); db.insertOrThrow("observations",null,v);
                } else db.execSQL("UPDATE observations SET revision=revision+1 WHERE id=?",new Object[]{sale.id});
                db.setTransactionSuccessful();
            } finally { db.endTransaction(); }
        }
        synchronized JSONArray pending() throws Exception {
            JSONArray rows=new JSONArray();
            Cursor c=getReadableDatabase().rawQuery("SELECT id,revision,slot,state,price,amount,observed_at FROM observations WHERE pending=1 ORDER BY observed_at LIMIT 500",null);
            try { while(c.moveToNext()) rows.put(new JSONObject().put("id",c.getString(0)).put("revision",c.getLong(1))
                .put("slot",c.getInt(2)).put("state",c.getString(3)).put("priceRaw",c.isNull(4)?JSONObject.NULL:c.getString(4))
                .put("amountVnd",c.isNull(5)?JSONObject.NULL:Long.valueOf(c.getLong(5))).put("observedAt",c.getLong(6))); }
            finally { c.close(); }
            return rows;
        }
        synchronized void acknowledge(JSONArray rows) throws Exception {
            SQLiteDatabase db=getWritableDatabase(); db.beginTransaction();
            try { for(int i=0;i<rows.length();i++) {
                JSONObject row=rows.getJSONObject(i);
                db.execSQL("UPDATE observations SET pending=0 WHERE id=? AND revision=?",new Object[]{row.getString("id"),row.getLong("revision")});
            } db.setTransactionSuccessful(); } finally { db.endTransaction(); }
        }
    }
}
