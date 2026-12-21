package vn.tcn.vending;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Typeface;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.concurrent.atomic.AtomicBoolean;

final class BoardErrorUi {
    private BoardErrorUi() {}
    private static boolean active(Activity a) {
        return !a.isFinishing() && !a.isDestroyed() && AdminSession.isUnlocked();
    }
    static void inspect(final Activity a, final VendController.BoardProbe probe,
                        final VendController.BoardResult result) {
        if(!active(a) || probe.stopped) { result.show("Đã dừng hoặc hết quyền quản trị."); return; }
        final boolean pending=a.getSharedPreferences("p98",0).getBoolean("pending",false);
        new AlertDialog.Builder(a).setTitle("Mainboard & CBA9 · MB3")
            .setCancelable(false)
            .setItems(new String[]{"Chỉ đọc thông tin Mainboard","Xóa lỗi và kiểm tra lại","Đặt O68 = 500000","Khôi phục O68 = 60000",pending?"P98 · Phục hồi EXIT":"P98 · Kiểm tra tiền giấy"},
                new DialogInterface.OnClickListener(){
                    @Override public void onClick(DialogInterface d,int w){
                        if(probe.stopped || !active(a)){ result.show("Đã dừng hoặc hết quyền quản trị."); return; }
                        if(w==4) {
                            new AlertDialog.Builder(a).setTitle(pending?"P98 · Chỉ gửi EXIT":"P98 · Nạp thử 20 giây")
                              .setMessage(pending?"Chỉ phục hồi trên cùng bo, máy đang bảo trì. Kiểm tra lại tiền sau khi thoát.":
                                "Bảo trì, cửa máy đóng, không khách, không giao dịch. Cần G=0 và O66=0. Giữ màn hình mở. Chỉ thử 1 tờ 10.000đ khi thấy ĐƯỢC THỬ. Máy có thể giữ tiền, không tự hoàn. Dừng sẽ yêu cầu EXIT.")
                              .setCancelable(false)
                              .setNegativeButton("Hủy",new DialogInterface.OnClickListener(){
                                  public void onClick(DialogInterface x,int i){result.show("Đã hủy.");}
                              })
                              .setPositiveButton(pending?"Gửi EXIT":"Xác nhận ENTER",new DialogInterface.OnClickListener(){
                                  public void onClick(DialogInterface x,int i){start(a,probe,result,pending?-2:-1);}
                              }).show();
                        } else if(pending) result.show("Cần phục hồi P98 EXIT trước.");
                        else if(w==0) VendingActivity.inspectFromAdmin(probe,result);
                        else if(w>=1 && w<=3) confirm(a,probe,result,w==1?0:w==2?500000:60000);
                    }
                })
            .setNegativeButton("Đóng",new DialogInterface.OnClickListener(){
                @Override public void onClick(DialogInterface d,int w){ result.show("Đã hủy. Chưa gửi lệnh."); }
            }).show();
    }
    private static void confirm(final Activity a, final VendController.BoardProbe probe,
                                final VendController.BoardResult result, final int target) {
        new AlertDialog.Builder(a).setTitle(target==0?"Xác nhận xóa O63 và O64":"Ghi O68 = "+target+"?")

            .setMessage(target!=0?"Chỉ dùng khi bảo trì, đã ngừng giao dịch và nhận tiền. Giá trị theo đơn vị bo, chưa xác nhận quy đổi VND hoặc giới hạn firmware. Ghi một lần, kiểm tra ACK và đọc lại. Chỉ khôi phục trên cùng bo.":"Chỉ tiếp tục khi máy đang bảo trì, không có khách, tiền, đơn hoặc motor đang xử lý. "
              +"P63 và P64 sẽ ghi 0 một lần, làm mất mã lỗi cũ trên bo. "
              +"Không đưa tiền vào máy. Giữ màn hình này mở khoảng 60 giây.")
            .setCancelable(false)
            .setNegativeButton("Hủy",new DialogInterface.OnClickListener(){
                @Override public void onClick(DialogInterface d,int w){ result.show("Đã hủy. Chưa gửi lệnh."); }
            })
            .setPositiveButton(target==0?"Xác nhận xóa":"Ghi "+target,new DialogInterface.OnClickListener(){
                @Override public void onClick(DialogInterface d,int w){ start(a,probe,result,target); }
            }).show();
    }
    private static void start(final Activity a, final VendController.BoardProbe source,
                              final VendController.BoardResult result, final int target) {
        if(!active(a) || source.stopped){ result.show("Phiên không hợp lệ.");return; }
        final VendController.BoardProbe p=new VendController.BoardProbe();
        p.limitTarget=target;
        if(target<0) p.fillStore=a.getSharedPreferences("p98",0);
        if(target>0){
            final android.content.SharedPreferences store=a.getSharedPreferences("tcn_limit68_v1",0);
            p.savedLimit=new BoardErrorCheck.SavedLimit(){
                @Override public boolean save(){return store.edit().putInt("before",60000).commit();}
                @Override public boolean available(){return store.getInt("before",-1)==60000;}
            };
        }
        final AtomicBoolean done=new AtomicBoolean();
        final ScrollView pane=new ScrollView(a);
        final TextView text=new TextView(a);
        text.setTypeface(Typeface.MONOSPACE);
        text.setTextSize(13);
        text.setPadding(16,16,16,16);
        pane.addView(text);
        final AlertDialog dlg=new AlertDialog.Builder(a).setTitle(target<0?"P98 · đang chạy":target==0?"O63 / O64 · đang đo":"O68 · đang kiểm tra")
            .setView(pane).setNegativeButton("Dừng",null).create();
        dlg.setCanceledOnTouchOutside(false); if(target<0) dlg.setCancelable(false);
        dlg.setOnDismissListener(new DialogInterface.OnDismissListener(){
            @Override public void onDismiss(DialogInterface d){ p.stopped=true; }
        });
        dlg.show();
        dlg.getButton(DialogInterface.BUTTON_NEGATIVE).setOnClickListener(new android.view.View.OnClickListener(){
            @Override public void onClick(android.view.View v){
                if(done.get()) dlg.dismiss();
                else {p.stopped=true; v.setEnabled(false); if(target<0) text.append("DỪNG · Không đưa tiền.\n");}
            }
        });
        p.errorProgress=new VendController.BoardResult(){
            @Override public void show(final String line){
                a.runOnUiThread(new Runnable(){
                    @Override public void run(){
                        if(!done.get() && dlg.isShowing() && !(p.stopped && line.startsWith("ĐƯỢC THỬ"))) text.append(line+"\n");
                    }
                });
            }
        };
        text.postDelayed(new Runnable(){
            @Override public void run(){
                if(done.get() || !dlg.isShowing()) return;
                if(source.stopped || !active(a) || dlg.getWindow()==null || !dlg.getWindow().getDecorView().hasWindowFocus()) {p.stopped=true; dlg.dismiss();return;}
                text.postDelayed(this,200);
            }
        },250);
        VendingActivity.inspectFromAdmin(p,new VendController.BoardResult(){
            @Override public void show(String report){
                done.set(true);
                if(!a.isFinishing() && !a.isDestroyed()) result.show(report);
                if(!dlg.isShowing() || a.isFinishing() || a.isDestroyed()) return;
                dlg.setTitle(target<0?"P98 · kết quả":target==0?"O63 / O64 · kết quả":"O68 · kết quả");
                text.setText(report);
                dlg.getButton(DialogInterface.BUTTON_NEGATIVE).setEnabled(true);
                dlg.getButton(DialogInterface.BUTTON_NEGATIVE).setText("Đóng");
            }
        });
    }
}
