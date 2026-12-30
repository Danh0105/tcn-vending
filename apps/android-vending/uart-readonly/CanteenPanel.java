package vn.tcn.vending.uartread;

import android.app.AlertDialog;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import org.json.*;
import tcn.protocol.CheckoutRules;

/** Student access tokens live in this view's memory only, for one shopping session. */
final class CanteenPanel {
    final LinearLayout root;
    private final Shop host;
    private final CheckoutFlow checkout;
    private String token,name;
    private JSONObject profile,cart=new JSONObject();
    private JSONArray products=new JSONArray();
    private boolean loading,closed;
    private EditText cardInput;
    private long touched;
    private int epoch;
    CanteenPanel(Shop host,CheckoutFlow checkout) {
        this.host=host; this.checkout=checkout; root=new LinearLayout(host); root.setOrientation(1); root.setPadding(22,16,22,12); loginView("");
    }
    boolean loggedIn() { return token!=null; }
    boolean loading() { return loading; }
    void focusCard() { if(token==null && cardInput!=null) cardInput.requestFocus(); }
    void touch() { touched=SystemClock.elapsedRealtime(); }
    void tick(long now) { if(token!=null && !loading && !checkout.busy() && now-touched>=120000) logout("Phiên đã kết thúc. Vui lòng quẹt thẻ để đăng nhập."); }
    private TextView text(String value,int size) {
        TextView t=new TextView(host); t.setText(value); t.setTextSize(size); t.setTextColor(0xff102e40); t.setPadding(6,8,6,8); return t;
    }
    private Button button(String value,View.OnClickListener listener) {
        Button b=new Button(host); b.setText(value); b.setTextSize(16); b.setOnClickListener(listener); b.setEnabled(!loading && !checkout.busy()); return b;
    }
    private void loginView(String message) {
        root.removeAllViews(); root.addView(text("Căn tin số",26));
        root.addView(text("Quẹt thẻ học sinh để chọn món và thanh toán bằng tài khoản căn tin.",18));
        if(!message.isEmpty()) root.addView(text(message,16));
        final EditText card=new EditText(host); card.setSingleLine(true); card.setHint("Mã thẻ học sinh"); card.setTextSize(22);
        cardInput=card;
        card.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        card.setSaveEnabled(false); card.setImeOptions(EditorInfo.IME_ACTION_GO); root.addView(card,-1,-2);
        final View.OnClickListener action=new View.OnClickListener() { public void onClick(View v) {
            final String id=card.getText().toString().trim();
            if(loading || checkout.busy() || id.isEmpty()) return;
            loading=true; card.setText(""); root.addView(text("Đang đăng nhập…",17));
            android.view.inputmethod.InputMethodManager keyboard=(android.view.inputmethod.InputMethodManager)host.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
            if(keyboard!=null) keyboard.hideSoftInputFromWindow(card.getWindowToken(),0);
            final int session=++epoch;
            checkout.work(new CheckoutFlow.Work() { public Object run() throws Exception {
                JSONObject profile=checkout.api.request(false,"POST","/auth/login/student",new JSONObject().put("cardId",id).put("deviceId",PaymentSettings.device(host)),null,null);
                if(!"STUDENT".equals(profile.optString("userType")) || profile.optString("accessToken").isEmpty()) throw new Exception("Tài khoản không hợp lệ.");
                if(profile.isNull("branchId") || !CheckoutRules.uuid(profile.optString("branchId"))) throw new Exception("Tài khoản chưa được gắn với trường. Vui lòng liên hệ nhà trường.");
                String access=profile.getString("accessToken");
                checkout.api.request(false,"DELETE","/cart/me/clear",null,access,null);
                return new JSONObject().put("profile",profile).put("products",menu(access)).put("cart",checkout.api.request(false,"GET","/cart/me",null,access,null));
            }},new CheckoutFlow.Done() {
                public void ok(Object value) {
                    if(closed || session!=epoch) return;
                    try {
                        JSONObject result=(JSONObject)value; profile=result.getJSONObject("profile");
                        token=profile.getString("accessToken"); profile.remove("accessToken"); name=profile.optString("studentFullName",profile.optString("fullName","Học sinh"));
                        products=result.getJSONArray("products"); cart=result.getJSONObject("cart"); loading=false; touch(); render();
                    } catch(Exception e) { error(e); }
                }
                public void error(Exception e) { if(!closed && session==epoch) { loading=false; logout(CheckoutFlow.message(e)); } }
            });
        }};
        root.addView(button("Đăng nhập",action),-1,-2);
        card.setOnEditorActionListener(new TextView.OnEditorActionListener() { public boolean onEditorAction(TextView v,int actionId,KeyEvent event) {
            if(actionId==EditorInfo.IME_ACTION_GO || event!=null && event.getKeyCode()==KeyEvent.KEYCODE_ENTER && event.getAction()==KeyEvent.ACTION_DOWN) { action.onClick(v); return true; } return false;
        }});
        if(root.getParent()!=null && root.getVisibility()==View.VISIBLE) card.requestFocus();
    }
    private JSONArray menu(String access) throws Exception {
        JSONArray all=new JSONArray();
        for(int page=1;page<=100;page++) {
            JSONObject result=checkout.api.request(false,"GET","/products/full?isCanteenItem=true&hasInventory=true&page="+page+"&size=100",null,access,null);
            JSONArray categories=result.getJSONArray("data");
            for(int i=0;i<categories.length();i++) {
                JSONObject category=categories.getJSONObject(i); JSONArray lines=category.optJSONArray("products"); if(lines==null) continue;
                for(int j=0;j<lines.length();j++) { JSONObject product=lines.getJSONObject(j); product.put("categoryName",category.optString("name")); all.put(product); }
            }
            if(categories.length()<100 || page*100>=result.optInt("total",Integer.MAX_VALUE)) return all;
        }
        throw new Exception("Thực đơn vượt giới hạn tải. Vui lòng liên hệ nhân viên.");
    }
    private JSONObject product(String id) throws JSONException {
        for(int i=0;i<products.length();i++) { JSONObject p=products.getJSONObject(i); if(id.equals(p.optString("id"))) return p; } return null;
    }
    private int quantity(String id) {
        JSONArray lines=cart.optJSONArray("items"); if(lines==null) return 0;
        for(int i=0;i<lines.length();i++) { JSONObject item=lines.optJSONObject(i); if(item!=null && id.equals(item.optString("productId"))) return item.optInt("quantity"); } return 0;
    }
    private int available(JSONObject p) {
        int slot=PaymentSettings.slot(host,p.optString("id")); Shop.Item item=Shop.item(slot);
        return Shop.sellable(item) ? Math.min(item.quantity,Math.max(0,p.optInt("remain",p.optInt("quantity",0)))) : 0;
    }
    private void render() {
        if(token==null) { loginView(""); return; }
        root.removeAllViews();
        LinearLayout header=new LinearLayout(host); header.setGravity(16);
        TextView student=text(name+" · "+profile.optString("class","")+"\n"+profile.optString("school",profile.optString("branchName","")),19);
        header.addView(student,new LinearLayout.LayoutParams(0,-2,1));
        header.addView(button("Đăng xuất",new View.OnClickListener() { public void onClick(View v) { logout(""); }})); root.addView(header);
        try { root.addView(text("Số dư ví: "+Shop.money(CheckoutRules.money(profile.get("walletBalance"))),17)); }
        catch(Exception ignored) { }
        if(loading) root.addView(text("Đang cập nhật…",16));
        ScrollView scroll=new ScrollView(host); LinearLayout body=new LinearLayout(host); body.setOrientation(1); scroll.addView(body);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        body.addView(text("Thực đơn trong máy",21)); int count=0;
        try {
            for(int i=0;i<products.length();i++) {
                final JSONObject p=products.getJSONObject(i); final String id=p.getString("id");
                int slot=PaymentSettings.slot(host,id); if(slot==0) continue; count++;
                LinearLayout row=new LinearLayout(host); row.setGravity(16); row.setPadding(4,8,4,8);
                TextView label=text(p.getString("name")+"\n"+Shop.money(CheckoutRules.money(p.get("price")))+" · Khay "+Shop.number(slot)+" · "+p.optString("categoryName"),17);
                row.addView(label,new LinearLayout.LayoutParams(0,-2,1));
                int stock=available(p);
                Button add=button(stock>0 ? "Thêm" : "Hết hàng",new View.OnClickListener() { public void onClick(View v) {
                    if(available(p)<=quantity(id)) { checkout.showError(new Exception("Số lượng đã đạt số hàng có trong máy.")); return; }
                    try { mutate("POST","/cart/me/items",new JSONObject().put("productId",id).put("quantity",1)); } catch(Exception e) { checkout.showError(e); }
                }}); add.setEnabled(!loading && stock>quantity(id)); row.addView(add); body.addView(row);
            }
            if(count==0) body.addView(text("Chưa có món được ghép với khay của máy. Vui lòng liên hệ nhân viên.",17));
            body.addView(text("Giỏ hàng",21)); JSONArray lines=cart.optJSONArray("items");
            if(lines!=null) for(int i=0;i<lines.length();i++) {
                final JSONObject line=lines.getJSONObject(i); final int qty=line.getInt("quantity");
                LinearLayout row=new LinearLayout(host); row.setGravity(16);
                row.addView(text(line.getString("productName")+" × "+qty+"\n"+Shop.money(CheckoutRules.money(line.get("subtotal"))),17),new LinearLayout.LayoutParams(0,-2,1));
                row.addView(button("−",new View.OnClickListener() { public void onClick(View v) { change(line,qty-1); }}));
                row.addView(button("+",new View.OnClickListener() { public void onClick(View v) { change(line,qty+1); }}));
                row.addView(button("Xóa",new View.OnClickListener() { public void onClick(View v) {
                    if(CheckoutRules.uuid(line.optString("id"))) mutate("DELETE","/cart/me/items/"+line.optString("id"),null);
                }})); body.addView(row);
            }
            long total=CheckoutRules.money(cart.opt("totalAmount"));
            Button pay=button("Thanh toán · "+Shop.money(total),new View.OnClickListener() { public void onClick(View v) { checkout(); }});
            pay.setEnabled(!loading && !checkout.busy() && lines!=null && lines.length()>0 && total>0); root.addView(pay,-1,-2);
        } catch(Exception e) { body.addView(text("Không đọc được giỏ hàng. Vui lòng đăng nhập lại.",17)); }
    }
    private void change(JSONObject line,int qty) {
        try {
            JSONObject p=product(line.getString("productId"));
            if(qty>0 && (p==null || qty>available(p))) throw new Exception("Số lượng vượt số hàng đang có trong máy.");
            if(!CheckoutRules.uuid(line.getString("id"))) throw new Exception("Mã món trong giỏ không hợp lệ.");
            mutate("PUT","/cart/me/items/"+line.getString("id"),new JSONObject().put("quantity",qty));
        } catch(Exception e) { checkout.showError(e); }
    }
    private void mutate(final String method,final String path,final JSONObject body) {
        if(loading || token==null || checkout.busy()) return;
        final String access=token; final int session=epoch; loading=true; touch(); render();
        checkout.work(new CheckoutFlow.Work() { public Object run() throws Exception {
            String message=null;
            try { checkout.api.request(false,method,path,body,access,null); }
            catch(CheckoutApi.Failure e) { if(e.code==401) throw e; message=CheckoutFlow.message(e); }
            catch(java.io.IOException e) { message="Kết nối bị gián đoạn. Giỏ hàng đã được tải lại; vui lòng kiểm tra số lượng."; }
            return new JSONObject().put("cart",checkout.api.request(false,"GET","/cart/me",null,access,null)).put("notice",message);
        }},new CheckoutFlow.Done() {
            public void ok(Object value) {
                if(closed || session!=epoch) return;
                JSONObject result=(JSONObject)value; cart=result.optJSONObject("cart"); loading=false; touch(); render();
                if(!result.isNull("notice")) checkout.showError(new Exception(result.optString("notice")));
            }
            public void error(Exception e) { if(!closed && session==epoch) { loading=false; logout(CheckoutFlow.message(e)); } }
        });
    }
    private JSONArray jobs(JSONObject current) throws Exception {
        JSONArray lines=current.getJSONArray("items"), jobs=new JSONArray(); long total=0;
        java.util.HashSet<String> ids=new java.util.HashSet<String>();
        for(int i=0;i<lines.length();i++) {
            JSONObject line=lines.getJSONObject(i); String id=line.getString("productId"); int qty=line.getInt("quantity");
            JSONObject p=product(id); Shop.Item item=Shop.item(PaymentSettings.slot(host,id));
            long price=CheckoutRules.money(line.get("unitPrice"));
            if(!CheckoutRules.uuid(id) || !ids.add(id) || p==null || !Shop.sellable(item) || qty<1 || qty>available(p) || qty>100 ||
                price<=0 || price!=CheckoutRules.money(p.get("price")) || CheckoutRules.money(line.get("subtotal"))!=price*qty)
                throw new Exception("Giá hoặc số lượng món đã thay đổi. Vui lòng kiểm tra lại giỏ hàng.");
            for(int j=0;j<qty;j++) jobs.put(new JSONObject().put("slot",item.slot).put("price",tcn.protocol.CommonMachine.encode(item.price.toPlainString())).put("productId",id).put("amount",price));
            total+=price*qty;
        }
        if(total<=0 || total!=CheckoutRules.money(current.get("totalAmount")) || jobs.length()>100) throw new Exception("Tổng giỏ hàng không hợp lệ.");
        return jobs;
    }
    private void checkout() {
        if(loading || checkout.busy() || token==null) return;
        final String access=token; final int session=epoch;
        final String expected=cart.toString(); loading=true; touch(); render();
        checkout.work(new CheckoutFlow.Work() { public Object run() throws Exception { return checkout.api.request(false,"GET","/cart/me",null,access,null); }},new CheckoutFlow.Done() {
            public void ok(Object value) {
                if(closed || session!=epoch) return;
                try {
                    JSONObject current=(JSONObject)value; JSONArray lines=jobs(current);
                    // A shared student cart can change elsewhere. Require a fresh review before charging it.
                    if(!sameCart(new JSONObject(expected),current)) { cart=current; loading=false; render(); throw new Exception("Giỏ hàng vừa thay đổi. Vui lòng kiểm tra rồi bấm thanh toán."); }
                    checkout.student(lines,CheckoutRules.money(current.get("totalAmount")),access,new Runnable() { public void run() { loading=false; logout(""); }});
                    if(!checkout.busy()) { loading=false; render(); }
                } catch(Exception e) { loading=false; render(); checkout.showError(e); }
            }
            public void error(Exception e) { if(!closed && session==epoch) { loading=false; logout(CheckoutFlow.message(e)); } }
        });
    }
    private boolean sameCart(JSONObject a,JSONObject b) throws Exception {
        JSONArray x=a.getJSONArray("items"), y=b.getJSONArray("items"); if(x.length()!=y.length() || CheckoutRules.money(a.get("totalAmount"))!=CheckoutRules.money(b.get("totalAmount"))) return false;
        for(int i=0;i<x.length();i++) { JSONObject item=x.getJSONObject(i); boolean found=false;
            for(int j=0;j<y.length();j++) { JSONObject other=y.getJSONObject(j); if(item.getString("id").equals(other.getString("id")) && item.getString("productId").equals(other.getString("productId")) && item.getInt("quantity")==other.getInt("quantity") && CheckoutRules.money(item.get("unitPrice"))==CheckoutRules.money(other.get("unitPrice"))) found=true; }
            if(!found) return false;
        } return true;
    }
    void logout(String message) {
        epoch++; token=null; name=null; profile=null; cart=new JSONObject(); products=new JSONArray(); loading=false;
        loginView(message);
    }
    void close() { closed=true; logout(""); }
}
