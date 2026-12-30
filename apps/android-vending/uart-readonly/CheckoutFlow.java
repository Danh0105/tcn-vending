package vn.tcn.vending.uartread;

import android.app.AlertDialog;
import android.os.Handler;
import android.os.SystemClock;
import android.view.View;
import android.widget.*;
import org.json.*;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import tcn.protocol.CashlessSession;
import tcn.protocol.CheckoutRules;

/** UI coordinates network work; only the UART service can send commands to the machine. */
final class CheckoutFlow {
    interface Work { Object run() throws Exception; }
    interface Done { void ok(Object value); void error(Exception error); }
    final Shop host;
    final CheckoutApi api;
    final Handler main=new Handler();
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final PaymentLedger ledger;
    private static boolean recovered;
    private volatile boolean disposed;
    private boolean busy,ending,paid,submitted;
    private String id,reference,kind,token;
    private JSONArray jobs;
    private int index;
    private long amount,deadline,reserveDeadline,jobDeadline;
    private CashlessSession hardware;
    private AlertDialog dialog;
    private TextView notice;
    private ImageView qrImage;
    private Runnable onDone;
    private String finalMessage;
    CheckoutFlow(Shop host) {
        this.host=host; api=new CheckoutApi(host); ledger=new PaymentLedger(host);
        synchronized(CheckoutFlow.class) { if(!recovered) { ledger.recover(); recovered=true; } }
    }
    boolean busy() { return busy; }
    void work(final Work task,final Done done) {
        if(disposed) return;
        worker.execute(new Runnable() { public void run() {
            if(disposed) return;
            Object value=null; Exception error=null;
            try { value=task.run(); } catch(Exception e) { error=e; }
            final Object answer=value; final Exception failure=error;
            main.post(new Runnable() { public void run() {
                if(disposed) return;
                if(failure==null) done.ok(answer); else done.error(failure);
            }});
        }});
    }
    static String message(Exception e) {
        if(e instanceof CheckoutApi.Failure) return e.getMessage();
        if(e instanceof javax.net.ssl.SSLException) return "Không thiết lập được kết nối bảo mật. Vui lòng liên hệ nhân viên.";
        if(e instanceof java.io.IOException) return "Mất kết nối với dịch vụ. Vui lòng liên hệ nhân viên kiểm tra.";
        return e.getMessage()==null ? "Không xử lý được giao dịch. Vui lòng liên hệ nhân viên." : e.getMessage();
    }
    private void popup(String title) {
        LinearLayout box=new LinearLayout(host); box.setOrientation(1); box.setPadding(28,20,28,20); box.setGravity(1);
        notice=new TextView(host); notice.setTextSize(19); notice.setGravity(1); notice.setText("Đang chuẩn bị thanh toán…"); box.addView(notice,-1,-2);
        qrImage=new ImageView(host); qrImage.setAdjustViewBounds(true); qrImage.setVisibility(View.GONE);
        box.addView(qrImage,new LinearLayout.LayoutParams(-1,Math.min(host.getResources().getDisplayMetrics().heightPixels/2,560)));
        dialog=new AlertDialog.Builder(host).setTitle(title).setView(box).setCancelable(false).setNegativeButton("Hủy",null).create(); dialog.show();
        dialog.getButton(-2).setOnClickListener(new View.OnClickListener() { public void onClick(View v) { cancel(); }});
    }
    private void button(String label,boolean enabled) { if(dialog!=null) { dialog.getButton(-2).setText(label); dialog.getButton(-2).setEnabled(enabled); } }
    void qr(final Shop.Item item) {
        if(busy || !Shop.sellable(item)) return;
        String code=PaymentSettings.product(host,item.slot,"qr");
        if(code.isEmpty() || PaymentSettings.prefs(host).getString("qr_token","").isEmpty()) {
            new AlertDialog.Builder(host).setTitle("Thanh toán QR").setMessage("Sản phẩm này chưa được cấu hình thanh toán QR. Vui lòng chọn tiền mặt hoặc liên hệ nhân viên.").setPositiveButton("Đóng",null).show(); return;
        }
        try {
            JSONArray lines=new JSONArray().put(new JSONObject().put("slot",item.slot).put("price",tcn.protocol.CommonMachine.encode(item.price.toPlainString()))
                .put("productId",code).put("amount",Shop.dong(item.price)));
            start("QR",lines,Shop.dong(item.price),null,null);
        } catch(Exception e) { showError(e); }
    }
    void card(Shop.Item item,String code) {
        if(busy || !Shop.sellable(item)) return;
        try {
            long total=Shop.dong(item.price);
            JSONObject job=new JSONObject().put("slot",item.slot).put("price",tcn.protocol.CommonMachine.encode(item.price.toPlainString()))
                .put("amount",total);
            start("CARD",new JSONArray().put(job),total,code,null);
        } catch(Exception e) { showError(e); }
    }
    private void reserveCard() {
        final String request=id, code=token;
        final long total=amount;
        final int slot=jobs.optJSONObject(0).optInt("slot");
        token=null;
        notice.setText("Đang kiểm tra hạn mức thẻ…");
        work(new Work() { public Object run() throws Exception {
            return api.card(new JSONObject().put("action","reserve").put("id",request)
                .put("slot",slot).put("amount",total).put("code",code));
        }},new Done() {
            public void ok(Object value) {
                if(ending || !request.equals(id)) return;
                try {
                    JSONObject result=(JSONObject)value;
                    if(!id.equals(result.getString("id")) || !"RESERVED".equals(result.getString("state")) ||
                            result.getInt("slot")!=slot || result.getLong("amount")!=total ||
                            !PaymentSettings.device(host).equals(result.getString("machine")))
                        throw new Exception("Phản hồi thẻ không khớp.");
                    reference=id;
                    validateStock();
                    if(hardware!=ReadProbe.cashless || hardware.state()!=CashlessSession.State.READY ||
                            Shop.dong(Shop.item(slot).price)!=total) throw new Exception("Trạng thái máy đã thay đổi.");
                    accepted();
                } catch(Exception e) { finish(false,message(e)+"\nCần kiểm tra giao dịch "+id); }
            }
            public void error(Exception e) {
                if(e instanceof CheckoutApi.Failure && ((CheckoutApi.Failure)e).code>=400 && ((CheckoutApi.Failure)e).code<500) submitted=false;
                finish(false,message(e)+(submitted ? "\nChưa giao hàng. Mã kiểm tra: "+id : ""));
            }
        });
    }
    void student(JSONArray lines,long total,String accessToken,Runnable done) {
        if(busy) return;
        try { start("CANTEEN",lines,total,accessToken,done); } catch(Exception e) { showError(e); }
    }
    private void start(String method,JSONArray lines,long total,String accessToken,Runnable done) throws Exception {
        if(ReadProbe.paymentBusy() || !ReadProbe.listening || Shop.admin || Shop.storageError || lines.length()==0 || total<=0)
            throw new Exception("Máy chưa sẵn sàng. Vui lòng thử lại khi máy kết thúc giao dịch hiện tại.");
        id=UUID.randomUUID().toString(); kind=method; jobs=lines; amount=total; token=accessToken; onDone=done;
        reference=null; paid=submitted=ending=sent=false; index=0; hardware=null;
        ledger.create(id,kind,amount,jobs); busy=true;
        popup(("QR".equals(kind) ? "Quét QR" : "CARD".equals(kind) ? "Thẻ trả sau" : "Thanh toán căn tin")+" · "+Shop.money(amount));
        reserveDeadline=SystemClock.elapsedRealtime()+12000;
        main.post(reserve);
    }
    private final Runnable reserve=new Runnable() { public void run() {
        if(!busy || ending || disposed) return;
        if(SystemClock.elapsedRealtime()>=reserveDeadline) { finish(false,"Máy chưa sẵn sàng thanh toán. Vui lòng kiểm tra số dư tiền mặt và liên hệ nhân viên."); return; }
        if(hardware==null) {
            if(ReadProbe.reservePayment(host,id)) hardware=ReadProbe.cashless;
        }
        if(hardware!=null) {
            if(hardware!=ReadProbe.cashless || hardware.state()==CashlessSession.State.REVIEW) { finish(false,"Không xác nhận được trạng thái máy. Chưa gửi yêu cầu thanh toán."); return; }
            if(hardware.state()==CashlessSession.State.READY) {
                try { validateStock(); }
                catch(Exception e) { finish(false,message(e)); return; }
                submitted=true; button("Đang xử lý",false);
                if("QR".equals(kind)) createQr(); else if("CARD".equals(kind)) reserveCard(); else completeStudent();
                return;
            }
        }
        main.postDelayed(this,100);
    }};
    private void validateStock() throws Exception {
        java.util.HashMap<Integer,Integer> counts=new java.util.HashMap<Integer,Integer>();
        for(int i=0;i<jobs.length();i++) {
            JSONObject job=jobs.getJSONObject(i); int slot=job.getInt("slot"); Shop.Item item=Shop.item(slot);
            Integer count=counts.get(slot); int quantity=count==null ? 1 : count+1; counts.put(slot,quantity);
            if(!Shop.sellable(item) || item.quantity<quantity || tcn.protocol.CommonMachine.encode(item.price.toPlainString())!=job.getInt("price"))
                throw new Exception("Giá hoặc số hàng trong máy đã thay đổi. Chưa gửi yêu cầu thanh toán; vui lòng chọn lại sản phẩm.");
        }
    }
    private void createQr() {
        work(new Work() { public Object run() throws Exception {
            return api.request(true,"POST","/api/orders",new JSONObject().put("deviceId",PaymentSettings.device(host))
                .put("productCode",jobs.getJSONObject(0).getString("productId")).put("quantity",1),null,id);
        }},new Done() {
            public void ok(Object value) {
                try {
                    JSONObject order=(JSONObject)value; checkQr(order); reference=Long.toString(order.getLong("orderId"));
                    ledger.update(id,"PENDING",reference,null); deadline=SystemClock.elapsedRealtime()+PaymentSettings.timeout(host)*1000L;
                    if(!"PENDING".equals(order.getString("status"))) { handleQr(order); return; }
                    long expires=order.optLong("expiresAt",0)-System.currentTimeMillis();
                    if(expires<=0) throw new Exception("Mã QR đã hết hạn.");
                    deadline=Math.min(deadline,SystemClock.elapsedRealtime()+expires);
                    notice.setText("Quét mã bằng ứng dụng ngân hàng\n"+Shop.money(amount)+"\nMã đơn: "+reference+"\nKhông đưa tiền mặt trong lúc thanh toán QR.");
                    button("Hủy thanh toán",true);
                    work(new Work() { public Object run() throws Exception { return api.qrImage(Long.parseLong(reference)); }},new Done() {
                        public void ok(Object image) { if(ending) return; qrImage.setImageBitmap((android.graphics.Bitmap)image); qrImage.setVisibility(View.VISIBLE); main.post(poll); }
                        public void error(Exception e) { finish(false,message(e)+"\nMã đơn: "+reference); }
                    });
                } catch(Exception e) { finish(false,message(e)); }
            }
            public void error(Exception e) { finish(false,message(e)+"\nKhông thanh toán lại. Mã kiểm tra: "+id); }
        });
    }
    private void checkQr(JSONObject o) throws Exception {
        JSONObject j=jobs.getJSONObject(0);
        if(o.getLong("orderId")<=0 || (reference!=null && !reference.equals(Long.toString(o.getLong("orderId")))) ||
            CheckoutRules.money(o.get("amount"))!=amount || o.getInt("slot")!=j.getInt("slot") ||
            o.getInt("quantity")!=1 || !j.getString("productId").equals(o.getString("productCode")))
            throw new Exception("Thông tin thanh toán không khớp sản phẩm. Vui lòng liên hệ nhân viên.");
    }
    private void handleQr(JSONObject order) throws Exception {
        checkQr(order); String status=order.getString("status");
        if("PENDING".equals(status)) { main.postDelayed(poll,3000); return; }
        if(!"PAID".equals(status)) { finish(false,"Giao dịch chưa hoàn tất. Mã đơn: "+reference+"\nVui lòng liên hệ nhân viên nếu đã chuyển tiền."); return; }
        paid=true; qrImage.setVisibility(View.GONE); button("Đang xác nhận",false); notice.setText("Đã nhận thanh toán. Đang xác nhận đơn…");
        work(new Work() { public Object run() throws Exception { return api.request(true,"POST","/api/orders/"+reference+"/claim",null,null,null); }},new Done() {
            public void ok(Object value) {
                try { JSONObject claimed=(JSONObject)value; checkQr(claimed);
                    if(!"DISPENSING".equals(claimed.getString("status"))) throw new Exception("Chưa xác nhận quyền giao hàng.");
                    accepted();
                } catch(Exception e) { finish(false,message(e)); }
            }
            public void error(Exception e) { finish(false,"Đã thanh toán nhưng chưa giao hàng. Mã đơn: "+reference+"\nVui lòng liên hệ nhân viên."); }
        });
    }
    private void completeStudent() {
        notice.setText("Đang thanh toán…\nVui lòng chờ và không quẹt thẻ lần nữa.");
        work(new Work() { public Object run() throws Exception {
            return api.request(false,"POST","/cart/me/complete",new JSONObject().put("paymentMethod","WALLET").put("orderType","TAKEAWAY"),token,null);
        }},new Done() {
            public void ok(Object value) {
                try {
                    JSONObject result=(JSONObject)value, order=result.getJSONObject("order");
                    reference=order.getString("id"); if(!CheckoutRules.uuid(reference)) throw new Exception("Mã đơn không hợp lệ.");
                    ledger.update(id,"PENDING",reference,null); validateStudentOrder(order);
                    String action=result.getString("nextAction");
                    if(CheckoutRules.studentPaid(action,order.optString("paymentStatus"))) { accepted(); return; }
                    if("WAITING_FOR_AUTO_DEBIT".equals(action)) {
                        deadline=SystemClock.elapsedRealtime()+PaymentSettings.timeout(host)*1000L;
                        notice.setText("Đang chờ ngân hàng xác nhận…\nMã đơn: "+reference); main.postDelayed(poll,3000); return;
                    }
                    finish(false,"Đơn chưa được thanh toán. Vui lòng đến quầy căn tin.\nMã đơn: "+reference);
                } catch(Exception e) { finish(false,message(e)); }
            }
            public void error(Exception e) { finish(false,message(e)+"\nKhông thanh toán lại. Nhờ nhân viên kiểm tra mã: "+id); }
        });
    }
    private void validateStudentOrder(JSONObject order) throws Exception {
        if(CheckoutRules.money(order.get("totalAmount"))!=amount) throw new Exception("Tổng tiền đơn hàng đã thay đổi.");
        java.util.HashMap<String,Integer> expected=new java.util.HashMap<String,Integer>();
        java.util.HashMap<String,Long> prices=new java.util.HashMap<String,Long>();
        for(int i=0;i<jobs.length();i++) { JSONObject j=jobs.getJSONObject(i); String product=j.getString("productId");
            Integer count=expected.get(product); expected.put(product,count==null ? 1 : count+1); prices.put(product,j.getLong("amount")); }
        JSONArray lines=order.getJSONArray("items");
        for(int i=0;i<lines.length();i++) { JSONObject line=lines.getJSONObject(i); String product=line.getString("productId");
            Integer count=expected.remove(product);
            if(count==null || count!=line.getInt("quantity") || prices.get(product)!=CheckoutRules.money(line.get("unitPrice"))) throw new Exception("Món trong đơn không khớp giỏ hàng."); }
        if(!expected.isEmpty()) throw new Exception("Đơn hàng thiếu sản phẩm.");
    }
    private final Runnable poll=new Runnable() { public void run() {
        if(!busy || ending || disposed) return;
        if(SystemClock.elapsedRealtime()>=deadline || hardware==null || hardware!=ReadProbe.cashless || hardware.state()!=CashlessSession.State.READY) {
            finish(false,"Chưa xác nhận được thanh toán hoặc trạng thái máy.\nMã đơn: "+reference+"\nVui lòng gặp nhân viên; không thanh toán lại."); return;
        }
        work(new Work() { public Object run() throws Exception {
            return api.request("QR".equals(kind),"GET","QR".equals(kind) ? "/api/orders/"+reference : "/auto-debit/orders/"+reference,null,token,null);
        }},new Done() {
            public void ok(Object value) {
                if(ending) return;
                try {
                    JSONObject result=(JSONObject)value;
                    if("QR".equals(kind)) { handleQr(result); return; }
                    if(!reference.equals(result.getString("orderId")) || CheckoutRules.money(result.get("amount"))!=amount) throw new Exception("Thông tin trích nợ không khớp đơn.");
                    String status=result.getString("status");
                    if(CheckoutRules.debitPaid(status)) accepted();
                    else if("PENDING".equals(status)) main.postDelayed(poll,3000);
                    else finish(false,(result.isNull("errorDesc") ? "Thanh toán không thành công. Vui lòng đến quầy." : result.getString("errorDesc"))+"\nMã đơn: "+reference);
                } catch(Exception e) { finish(false,message(e)); }
            }
            public void error(Exception e) { finish(false,message(e)+"\nMã đơn: "+reference+"\nKhông thanh toán lại; vui lòng gặp nhân viên."); }
        });
    }};
    private void accepted() {
        if(ending || disposed) return;
        paid=true; ledger.paid(id,reference); token=null; clearStudent(); index=0; jobDeadline=SystemClock.elapsedRealtime()+10000;
        button("Đang giao hàng",false); main.post(dispense);
    }
    private boolean sent;
    private final Runnable dispense=new Runnable() { public void run() {
        if(!busy || ending || disposed) return;
        if(hardware==null || hardware!=ReadProbe.cashless) { finish(false,"Mất kết nối máy. Vui lòng gặp nhân viên để kiểm tra đơn "+reference); return; }
        CashlessSession.State state=hardware.state();
        if(state==CashlessSession.State.REVIEW || state==CashlessSession.State.LOCKED) { finish(false,"Không xác nhận được hàng đã ra. Vui lòng gặp nhân viên để xử lý đơn "+reference); return; }
        if(state==CashlessSession.State.SOLD && sent) {
            index++; sent=false;
            if(index==jobs.length()) { finish(true,"Thanh toán thành công. Vui lòng nhận hàng."); return; }
            hardware.next(id,SystemClock.elapsedRealtime());
            jobDeadline=SystemClock.elapsedRealtime()+10000;
        }
        if(!sent && hardware.state()==CashlessSession.State.READY) {
            if(SystemClock.elapsedRealtime()>=jobDeadline) { finish(false,"Chưa giao được hàng. Vui lòng gặp nhân viên kiểm tra đơn "+reference); return; }
            try {
                JSONObject job=jobs.getJSONObject(index);
                sent=ReadProbe.paidVend(host,id,id+"/"+index,job.getInt("slot"),job.getInt("price"));
                if(sent) notice.setText("Đang giao hàng "+(index+1)+" / "+jobs.length()+"\nVui lòng lấy hàng ở cửa nhận.");
            } catch(Exception e) { finish(false,message(e)); return; }
        }
        main.postDelayed(this,150);
    }};
    private void cancel() {
        if(ending) { if(!busy) { dialog.dismiss(); dialog=null; } return; }
        if(paid || submitted && !"QR".equals(kind)) return;
        finish(false,submitted ? "Đã dừng thanh toán. Nếu đã chuyển tiền, vui lòng gặp nhân viên và cung cấp mã đơn "+reference : "Đã hủy lựa chọn.");
    }
    private void finish(final boolean success,String message) {
        if(ending || disposed) return;
        ending=true; token=null; sent=false; finalMessage=message;
        clearStudent();
        main.removeCallbacks(poll); main.removeCallbacks(reserve); main.removeCallbacks(dispense);
        ledger.update(id,success ? "DELIVERED" : submitted ? "REVIEW" : "CANCELLED",reference,null);
        if(qrImage!=null) qrImage.setVisibility(View.GONE);
        notice.setText(message+"\nĐang kết thúc phiên…"); button("Vui lòng chờ",false);
        if("CARD".equals(kind) && reference!=null) {
            if(success) finalMessage="Đã giao hàng · Thẻ trả sau "+Shop.money(amount)+". Vui lòng nhận hàng.";
            work(new Work() { public Object run() throws Exception {
                PaymentLedger payments=new PaymentLedger(host);
                try { payments.syncCards(api); } finally { payments.close(); }
                return null;
            }},new Done() {
                public void ok(Object value) { main.post(release); }
                public void error(Exception e) { finalMessage+="\nMáy sẽ gửi lại kết quả khi có mạng."; main.post(release); }
            });
        } else if("QR".equals(kind) && reference!=null) {
            final String path="/api/orders/"+reference+(success ? "/delivered" : paid ? "/review" : "/cancel");
            work(new Work() { public Object run() throws Exception { return api.request(true,"POST",path,null,null,null); }},new Done() {
                public void ok(Object value) { main.post(release); }
                public void error(Exception e) { finalMessage+="\nĐã lưu trên máy để nhân viên đối soát."; main.post(release); }
            });
        } else main.post(release);
    }
    private final Runnable release=new Runnable() { public void run() {
        if(disposed) return;
        if(hardware!=null && hardware==ReadProbe.cashless) {
            hardware.release(id,SystemClock.elapsedRealtime());
            CashlessSession.State state=hardware.state();
            if(state!=CashlessSession.State.IDLE && state!=CashlessSession.State.LOCKED) { main.postDelayed(this,200); return; }
            if(state==CashlessSession.State.LOCKED) finalMessage+="\nMáy cần nhân viên kiểm tra trước khi tiếp tục.";
        }
        hardware=null; busy=false; notice.setText(finalMessage); button("Đóng",true);
        clearStudent();
        onDone=null;
        final AlertDialog completed=dialog;
        main.postDelayed(new Runnable() { public void run() { if(completed!=null && completed.isShowing()) completed.dismiss(); }},15000);
    }};
    private void clearStudent() { if(onDone!=null) onDone.run(); }
    void showError(Exception e) { new AlertDialog.Builder(host).setMessage(message(e)).setPositiveButton("Đóng",null).show(); }
    void dispose() {
        if(disposed) return;
        disposed=true; main.removeCallbacksAndMessages(null); token=null;
        if(busy && id!=null) {
            ledger.update(id,"REVIEW",reference,null);
            if(hardware!=null) hardware.release(id,SystemClock.elapsedRealtime());
        }
        if(dialog!=null) dialog.dismiss();
        worker.shutdown(); ledger.close();
    }
}
