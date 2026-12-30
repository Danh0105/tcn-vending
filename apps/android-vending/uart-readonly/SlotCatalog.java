package vn.tcn.vending.uartread;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import java.util.TreeMap;
import org.json.JSONArray;
import org.json.JSONObject;
import tcn.protocol.BoardPrices;
import tcn.protocol.CommonMachine;

final class SlotCatalog {
    private static volatile TreeMap<Integer,JSONObject> rows=new TreeMap<Integer,JSONObject>();
    private final SharedPreferences prefs;
    private volatile JSONObject pending;
    private volatile boolean inventory;
    private JSONObject writing;
    void reset() { pending=null; writing=null; inventory=false; }

    SlotCatalog(Context context) {
        prefs=context.getSharedPreferences("slot-catalog-"+PaymentSettings.device(context),0);
        TreeMap<Integer,JSONObject> copy=new TreeMap<Integer,JSONObject>();
        for(String key:prefs.getAll().keySet()) if(key.startsWith("slot/")) {
            try {
                JSONObject row=new JSONObject(prefs.getString(key,""));
                copy.put(row.getInt("slot"),row);
            } catch(Exception ignored) { /* missing revisions are downloaded again */ }
        }
        rows=copy;
    }
    static boolean ready(int slot,CommonMachine machine) {
        JSONObject row=rows.get(slot);
        return row==null || (row.optBoolean("ready") && machine!=null &&
            row.optString("boardId").equals(machine.boardId()));
    }
    static String name(int slot,String fallback) {
        JSONObject row=rows.get(slot);
        return row==null?fallback:row.optString("name",fallback);
    }
    static String image(int slot) {
        JSONObject row=rows.get(slot);
        return row==null?"":row.optString("image","");
    }
    static int picture(int slot) {
        JSONObject row=rows.get(slot);
        return row==null || row.optString("image","").isEmpty()?0:row.optInt("revision");
    }
    static void preview(JSONArray products) throws Exception {
        for(JSONObject row:rows.values()) {
            int slot=row.getInt("slot");
            products.put(new JSONObject().put("slot",slot).put("name",row.getString("name"))
                .put("image",picture(slot)).put("price",row.getLong("price")).put("stock",row.getInt("stock"))
                .put("available",false).put("waiting",true));
        }
    }
    JSONObject receipt() throws Exception {
        JSONObject slots=new JSONObject();
        for(JSONObject row:rows.values()) {
            String slot=row.getString("slot");
            slots.put(slot,new JSONObject().put("revision",row.getInt("revision"))
                .put("ready",row.optBoolean("ready"))
                .put("price",prefs.getString("price/"+slot,"")).put("stock",prefs.getString("stock/"+slot,"")));
        }
        return new JSONObject().put("version",1).put("slots",slots);
    }
    void receive(JSONObject config,long started) throws Exception {
        if(config==null) return;
        JSONArray updates=config.getJSONArray("updates");
        if(updates.length()>0) {
            TreeMap<Integer,JSONObject> copy=new TreeMap<Integer,JSONObject>(rows);
            SharedPreferences.Editor editor=prefs.edit();
            for(int i=0;i<updates.length();i++) {
                JSONObject row=updates.getJSONObject(i);
                int slot=row.getInt("slot");
                if(slot<1 || slot>999 || row.getString("image").length()>12000) continue;
                copy.put(slot,row);
                editor.putString("slot/"+slot,row.toString());
            }
            if(!editor.commit()) return;
            rows=copy;
        }
        inventory=config.optBoolean("inventory");
        JSONObject command=config.optJSONObject("command");
        pending=command==null?null:command.put("started",started);
    }
    private boolean valid(JSONObject c,CommonMachine m,long now) {
        if(c==null || !Shop.catalogIdle(now) || !m.supported() || !m.boardId().equals(c.optString("boardId"))
            || c.optInt("unit")!=Shop.unitVnd() || now-c.optLong("started")>10000) return false;
        int slot=c.optInt("slot");
        JSONObject row=rows.get(slot);
        Shop.Item item=Shop.item(slot);
        String key=c.optString("key"),id=c.optString("id");
        if(row==null || slot>m.slots() || row.optInt("revision")!=c.optInt("revision") || item==null ||
           item.work!=0 || id.length()!=36 || id.equals(prefs.getString(key+"/"+slot,""))) return false;
        int target=c.optInt("target",-1);
        if("price".equals(key)) return target>0 && (long)target*Shop.unitVnd()==row.optLong("price")*100L;
        return item.price!=null && Long.valueOf(row.optLong("price")).equals(Shop.dong(item.price)) &&
            "stock".equals(key) && "INBOX310".equalsIgnoreCase(android.os.Build.MODEL) &&
            "17111.8".equals(m.firmware()) && target>=0 && target<=999 && target==row.optInt("stock") &&
            item.quantity==c.optInt("expected",-1) && item.quantity>=0 && target!=item.quantity;
    }
    // Persist before UART transmission. Even a crash during the write must not replay a refill.
    private boolean mark(JSONObject c) {
        return prefs.edit().putString(c.optString("key")+"/"+c.optInt("slot"),c.optString("id")).commit();
    }
    boolean priceAllowed(CommonMachine m,int slot,int price) {
        JSONObject c=writing;
        writing=null;
        if(c==null) return Shop.admin && Shop.enabled();
        return c.optInt("slot")==slot && c.optInt("target")==price && valid(c,m,SystemClock.elapsedRealtime()) && mark(c);
    }
    // Only called by the UART owner between operations.
    boolean service(CommonMachine m,BoardPrices prices,int fd,long now) {
        if(!Shop.catalogIdle(now)) return false;
        writing=null;
        JSONObject c=pending;
        if(valid(c,m,now)) {
            int slot=c.optInt("slot"),target=c.optInt("target");
            if("price".equals(c.optString("key"))) {
                if(prices.change(slot,c.optInt("expected",-1),target,now)) {
                    writing=c; pending=null; return false;
                }
            } else if(mark(c)) {
                pending=null;
                ReadProbe.stockCommand(fd,slot,target);
                return true;
            }
        }
        if(inventory) { inventory=false; return true; }
        return false;
    }
}
