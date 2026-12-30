package vn.tcn.vending.uartread;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Toast;
import org.json.JSONObject;
import tcn.protocol.CheckoutRules;

final class PaymentSettings {
    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("checkout",0); }
    static String device(Context c) { return prefs(c).getString("device","inbox310-1"); }
    static String boardToken(Context c) {
        String token=prefs(c).getString("qr_token","");
        if(token.matches("[A-Za-z0-9_-]{43}")) return token;
        try {
            java.io.InputStream in=c.openFileInput("board-device-token");
            try {
                java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
                int ch; while(out.size()<65 && (ch=in.read())!=-1) out.write(ch);
                token=out.toString("US-ASCII").trim();
                return token.matches("[A-Za-z0-9_-]{43}") ? token : "";
            } finally { in.close(); }
        } catch(java.io.IOException e) { return ""; }
    }
    static String product(Context c,int slot,String field) {
        try { return new JSONObject(prefs(c).getString("mapping","{}")).optJSONObject(Integer.toString(slot)).optString(field,""); }
        catch(Exception e) { return ""; }
    }
    static int slot(Context c,String product) {
        try {
            JSONObject map=new JSONObject(prefs(c).getString("mapping","{}"));
            java.util.Iterator<?> keys=map.keys();
            while(keys.hasNext()) { String k=(String)keys.next(); if(product.equals(map.getJSONObject(k).optString("kido"))) return Integer.parseInt(k); }
        } catch(Exception ignored) { }
        return 0;
    }
    static int timeout(Context c) { return prefs(c).getInt("timeout",120); }
    private static EditText field(Shop host,LinearLayout form,String label,String value,boolean secret) {
        android.widget.TextView title=new android.widget.TextView(host); title.setText(label); title.setTextSize(16); form.addView(title);
        EditText input=new EditText(host); input.setText(value); input.setSingleLine(true); input.setSaveEnabled(false);
        if(secret) input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        form.addView(input); return input;
    }
    static void show(final Shop host) {
        if(!Shop.admin) return;
        final SharedPreferences p=prefs(host);
        LinearLayout form=new LinearLayout(host); form.setOrientation(1); form.setPadding(24,16,24,16);
        final EditText device=field(host,form,"Mã thiết bị",device(host),false);
        final EditText token=field(host,form,"Khóa thiết bị QR và đồng bộ bo (để trống để giữ khóa hiện tại)","",true);
        final EditText timeout=field(host,form,"Thời gian chờ thanh toán (giây, 30–600)",Integer.toString(timeout(host)),false);
        android.widget.TextView label=new android.widget.TextView(host);
        label.setText("Ghép hàng, mỗi dòng: số khay | mã hàng QR | UUID sản phẩm Kido\nCó thể để trống một mã nếu khay chỉ dùng phương thức còn lại."); form.addView(label);
        final EditText mapping=new EditText(host); mapping.setMinLines(5); mapping.setGravity(48); mapping.setSaveEnabled(false);
        StringBuilder rows=new StringBuilder();
        try {
            JSONObject map=new JSONObject(p.getString("mapping","{}")); java.util.Iterator<?> keys=map.keys();
            while(keys.hasNext()) { String key=(String)keys.next(); JSONObject row=map.getJSONObject(key);
                rows.append(key).append(" | ").append(row.optString("qr")).append(" | ").append(row.optString("kido")).append('\n'); }
        } catch(Exception ignored) { }
        mapping.setText(rows.toString()); form.addView(mapping);
        ScrollView scroll=new ScrollView(host); scroll.addView(form);
        final AlertDialog dialog=new AlertDialog.Builder(host).setTitle("QR, tiền mặt và căn tin số").setView(scroll)
            .setNegativeButton("Đóng",null).setPositiveButton("Lưu",null).create(); dialog.show();
        dialog.getButton(-1).setOnClickListener(new android.view.View.OnClickListener() { public void onClick(android.view.View v) {
            if(!Shop.admin) { dialog.dismiss(); return; }
            try {
                String id=device.getText().toString().trim(), key=token.getText().toString().trim();
                int seconds=Integer.parseInt(timeout.getText().toString().trim());
                if(!id.matches("[a-z0-9-]{1,64}") || seconds<30 || seconds>600 || (!key.isEmpty() && !key.matches("[A-Za-z0-9_-]{43}"))) throw new Exception();
                JSONObject map=new JSONObject(); java.util.HashSet<String> products=new java.util.HashSet<String>();
                for(String row:mapping.getText().toString().split("\\r?\\n")) {
                    if(row.trim().isEmpty()) continue;
                    String[] f=row.split("\\|",-1); if(f.length!=3) throw new Exception();
                    int slot=Integer.parseInt(f[0].trim()); String qr=f[1].trim(), kido=f[2].trim();
                    if(slot<1 || slot>999 || map.has(Integer.toString(slot)) ||
                        (!qr.isEmpty() && (!qr.matches("[a-zA-Z0-9_-]{1,64}") || !products.add("qr:"+qr))) ||
                        (!kido.isEmpty() && (!CheckoutRules.uuid(kido) || !products.add("kido:"+kido)))) throw new Exception();
                    map.put(Integer.toString(slot),new JSONObject().put("qr",qr).put("kido",kido));
                }
                SharedPreferences.Editor edit=p.edit().putString("device",id).putString("mapping",map.toString()).putInt("timeout",seconds);
                if(!key.isEmpty()) edit.putString("qr_token",key);
                if(!edit.commit()) throw new Exception();
                Toast.makeText(host,"Đã lưu cấu hình",1).show(); dialog.dismiss();
            } catch(Exception e) { Toast.makeText(host,"Kiểm tra mã thiết bị, thời gian chờ và bảng ghép khay. Không dùng trùng mã hàng.",1).show(); }
        }});
    }
    static void history(Shop host) {
        PaymentLedger db=new PaymentLedger(host); String entries;
        try { entries=db.recent(); } finally { db.close(); }
        new AlertDialog.Builder(host).setTitle("Giao dịch QR và căn tin").setMessage(entries).setPositiveButton("Đóng",null).show();
    }
}
