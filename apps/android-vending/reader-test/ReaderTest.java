package vn.tcn.vending.uartread;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.view.*;
import android.widget.*;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;

/** Test the same input parser as checkout, isolated from all payment and UART code. */
public final class ReaderTest extends Activity {
    private final Handler main=new Handler();
    private CardReader reader=new CardReader();
    private int device=-1, reads;
    private TextView connection, status, detail, count;
    private LinearLayout page;
    private TextView line(String text,int size,int color) {
        TextView t=new TextView(this);
        t.setText(text); t.setTextSize(size); t.setGravity(Gravity.CENTER);
        t.setTextColor(color); t.setTypeface(Typeface.DEFAULT_BOLD); t.setPadding(16,18,16,18);
        page.addView(t,-1,-2);
        return t;
    }
    private void reset() {
        reader=new CardReader();
        main.removeCallbacks(incomplete);
        status.setText(device<0?"Chưa thấy đầu đọc":"Mời quẹt thẻ");
        detail.setText(device<0?"Cắm đầu đọc USB vào máy bán hàng.":"Quẹt một thẻ nội bộ qua đầu đọc.");
    }
    private final Runnable incomplete=new Runnable(){public void run(){
        reset(); status.setText("Mã chưa hoàn chỉnh");
        detail.setText("Chưa nhận phím kết thúc Enter hoặc Tab. Hãy quẹt lại.");
    }};
    private final Runnable poll=new Runnable(){public void run(){
        int found=-1;
        for(int id:InputDevice.getDeviceIds()) if(CardReader.matches(InputDevice.getDevice(id))) {found=id;break;}
        if(found!=device) {
            device=found;
            connection.setText(device<0?"USB  ·  Chưa kết nối":"USB  ·  IC Reader đã kết nối");
            reset();
        }
        main.postDelayed(this,750);
    }};
    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON|WindowManager.LayoutParams.FLAG_SECURE);
        page=new LinearLayout(this); page.setOrientation(LinearLayout.VERTICAL);
        page.setGravity(Gravity.CENTER); page.setBackgroundColor(0xff073f35);
        page.setPadding(48,20,48,20);
        line("KIDO    /    KIỂM TRA THẺ",26,0xffa2f4ce);
        connection=line("USB  ·  Chưa kết nối",24,0xffffffff);
        status=line("",48,0xffc7ffe2); detail=line("",26,0xffffffff);
        count=line("Đã đọc thành công  ·  0 lượt",22,0xffa2f4ce);
        line("Không ghi nợ  ·  Không xuất hàng\nKhông lưu hoặc gửi mã thẻ",22,0xffc4dfd3);
        TextView back=line("Quay lại máy bán hàng",27,0xff073f35);
        GradientDrawable bg=new GradientDrawable(); bg.setCornerRadius(24); bg.setColor(0xffb9f8d9);
        back.setBackground(bg);
        back.setOnClickListener(new View.OnClickListener(){public void onClick(View v){finish();}});
        setContentView(page); reset(); poll.run();
    }
    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if(!reader.owns(event)) return super.dispatchKeyEvent(event);
        if(device!=event.getDeviceId()) {
            device=event.getDeviceId(); connection.setText("USB  ·  IC Reader đã kết nối"); reset();
        }
        if(event.getAction()!=KeyEvent.ACTION_DOWN) return true;
        main.removeCallbacks(incomplete);
        String code=reader.read(event);
        if(code==null) { main.postDelayed(incomplete,1200); return true; }
        if(code.isEmpty()) {
            status.setText("Mã không hợp lệ"); detail.setText("Thẻ nội bộ cần 4–32 chữ hoặc số.");
        } else {
            status.setText("Đọc thẻ thành công");
            detail.setText("•••"+code.substring(code.length()-3)+"  ·  "+code.length()+" ký tự\nCó thể quẹt tiếp để thử lại.");
            count.setText("Đã đọc thành công  ·  "+(++reads)+" lượt");
            android.util.Log.i("KidoReaderTest","Accepted count="+reads);
        }
        return true;
    }
    @Override protected void onDestroy(){main.removeCallbacksAndMessages(null);super.onDestroy();}
}
