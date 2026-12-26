package vn.tcn.vending.uartread;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.util.Log;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import tcn.protocol.Frame;
import tcn.protocol.Response;

/** One observer per UART session. RX19 and RX38 can describe different doors. */
final class DoorLog extends SQLiteOpenHelper {
    private static final long ALERT_MS = 60000;
    private final Channel direct = new Channel("RX19"), machine = new Channel("RX38");
    private boolean failed;

    DoorLog(Context context, boolean memory) {
        super(context, memory ? null : "door-events.db", null, 1);
    }
    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE events (_id INTEGER PRIMARY KEY,ts INTEGER NOT NULL,source TEXT,event TEXT,warning INTEGER)");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int from,int to) {
        throw new IllegalStateException("Unsupported door log version");
    }
    private void write(String source,String event,boolean warning) {
        if (failed) return;
        try {
            SQLiteDatabase db=getWritableDatabase();
            db.beginTransaction();
            try {
                db.execSQL("INSERT INTO events(ts,source,event,warning) VALUES(?,?,?,?)",
                        new Object[]{System.currentTimeMillis(),source,event,warning ? 1 : 0});
                db.execSQL("DELETE FROM events WHERE _id <= (SELECT MAX(_id)-2000 FROM events)");
                db.setTransactionSuccessful();
            } finally { db.endTransaction(); }
        } catch (android.database.SQLException e) {
            failed=true;
            Log.e("TcnDoor","Door log unavailable for this session",e);
        }
    }
    private final class Channel {
        final String name;
        long opened=-1;
        boolean alerted, invalid;
        Channel(String source) { name=source; }
        void tick(long now) {
            if (opened>=0 && !alerted && now-opened>=ALERT_MS) {
                alerted=true;
                write(name,"Chưa nhận tín hiệu đóng sau 60 giây",true);
            }
        }
        void observe(boolean open,long now) {
            invalid=false;
            tick(now);
            if (open && opened<0) {
                opened=now;
                alerted=false;
                write(name,"Cửa mở",false);
            } else if (!open && opened>=0) {
                write(name,"Cửa đóng sau " + (now-opened)/1000 + "," + ((now-opened)/100)%10 + " giây",false);
                opened=-1;
            }
        }
        void disconnected() {
            if (opened>=0) write(name,"Phiên kết thúc khi chưa nhận tín hiệu đóng",true);
        }
    }
    void tick(long now) { direct.tick(now); machine.tick(now); }
    void receive(Response r,long now) {
        if (r.kind==Response.Kind.DOOR) {
            if ("O".equals(r.field(1))) direct.observe(true,now);
            else if ("C".equals(r.field(1))) direct.observe(false,now);
            else if (!direct.invalid) {
                direct.invalid=true;
                write("RX19","Tín hiệu cửa không xác định",true);
            }
        } else if (r.machineStateSubtype()==15) machine.observe(true,now);
        else if (r.machineStateSubtype()==1) machine.observe(false,now);
    }
    void endSession() {
        direct.disconnected();
        machine.disconnected();
        close();
    }
    void recent(List<String> rows) {
        SimpleDateFormat fmt=new SimpleDateFormat("dd/MM/yyyy  HH:mm:ss",Locale.US);
        Cursor c=getReadableDatabase().rawQuery("SELECT ts,source,event,warning FROM events ORDER BY _id DESC LIMIT 100",null);
        try {
            while(c.moveToNext()) rows.add(fmt.format(new Date(c.getLong(0)))+"    "+c.getString(1)
                    +"\n"+(c.getInt(3)==1 ? "CẢNH BÁO  •  " : "")+c.getString(2));
        } finally { c.close(); }
        if(rows.isEmpty()) rows.add("Chưa ghi nhận sự kiện cửa");
    }

    static void test(Context context) {
        DoorLog log=new DoorLog(context,true);
        try {
            Response open=Response.decode(Frame.parse("$$$|19|O|557%%%"));
            Response shut=Response.decode(Frame.parse("$$$|19|C|545%%%"));
            log.receive(shut,0);
            log.receive(open,100);
            log.receive(open,200);
            log.receive(Response.decode(Frame.build("|38|1|15|0|0|")),300);
            log.tick(60099);
            if (log.direct.alerted) throw new IllegalStateException("Early warning");
            log.tick(60100);
            log.tick(62000);
            log.receive(shut,63000);
            log.receive(shut,63100);
            log.receive(Response.decode(Frame.build("|38|15|0|0|0|")),64000);
            log.receive(Response.decode(Frame.build("|38|1|0|0|0|")),64500);
            log.receive(Response.decode(Frame.build("|19|X|")),65000);
            log.receive(open,66000);
            log.direct.disconnected();
            java.util.ArrayList<String> rows=new java.util.ArrayList<String>();
            log.recent(rows);
            if(rows.size()!=8 || !rows.get(0).contains("Phiên kết thúc") || !rows.get(2).contains("không xác định")
                    || !rows.get(3).contains("0,5 giây") || !rows.get(5).contains("62,9 giây")
                    || !rows.get(6).contains("CẢNH BÁO")) throw new IllegalStateException(rows.toString());
            Log.i("TcnDoor","SELFTEST PASS SQLite memory only rows=8");
        } finally { log.close(); }
    }
}
