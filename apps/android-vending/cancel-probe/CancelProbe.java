package vn.tcn.vending.cancelprobe;

import android.app.Activity;
import android.app.ActivityManager;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Arrays;
import tcn.protocol.CancelTrial;
import tcn.protocol.Frame;
import tcn.protocol.Response;
import tcn.protocol.StreamingParser;

public final class CancelProbe extends Activity implements Runnable {
    static { System.loadLibrary("cancelprobe"); }
    private static native int openInput(int port);
    private static native int readInput(int fd,byte[] data);
    private static native boolean probe(int fd,boolean cancel);
    private static native void closeInput(int fd);
    private static final String TAG="TcnCancel";
    private final CancelTrial trial = new CancelTrial();
    private volatile boolean active, pressed;
    private Button button;
    private TextView amount, notice;
    private String last = "";
    private TextView line(LinearLayout layout,String label,int size) {
        TextView view = new TextView(this);
        view.setGravity(Gravity.CENTER);
        view.setTextSize(size);
        view.setTextColor(0xffeefaff);
        view.setText(label);
        view.setPadding(18,28,18,28);
        layout.addView(view,-1,-2);
        return view;
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setGravity(Gravity.CENTER);
        page.setBackgroundColor(0xff102b3b);
        page.setPadding(48,30,48,30);
        line(page,"INBOX310  •  THỬ CANCEL",28);
        amount = line(page,"—",62);
        notice = line(page,"Đang kiểm tra • Chưa nạp tiền",25);
        button = new Button(this);
        button.setText("Thử hoàn 5.000 đ");
        button.setTextSize(28);
        button.setEnabled(false);
        button.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { button.setEnabled(false); pressed = true; }
        });
        page.addView(button,-1,150);
        line(page,"Chỉ thử một lần • Không chọn khay",21);
        setContentView(page);
        active = true;
        new Thread(this,TAG).start();
    }
    @Override protected void onPause() {
        active = false;
        button.setEnabled(false);
        super.onPause();
        finish();
    }
    private boolean exclusive() {
        ActivityManager manager=(ActivityManager)getSystemService(ACTIVITY_SERVICE);
        for (ActivityManager.RunningAppProcessInfo p : manager.getRunningAppProcesses())
            if (p.processName.startsWith("com.tcn.vending") ||
                    (p.processName.startsWith("vn.tcn.vending.") && !p.processName.equals(getPackageName())))
                return false;
        return true;
    }
    private void render() {
        final CancelTrial.Stage stage=trial.stage();
        final String value=trial.balance()==null ? "—" : trial.balance().toPlainString()+" đơn vị";
        if (last.equals(stage+value)) return;
        last=stage+value;
        Log.i(TAG,"stage="+stage+" balance="+value);
        runOnUiThread(new Runnable() {
            public void run() {
                if (!active) return;
                amount.setText(value);
                button.setEnabled(stage==CancelTrial.Stage.NOTE && !pressed);
                switch (stage) {
                    case READY: notice.setText("Sẵn sàng • Nạp một tờ 5.000 đ"); break;
                    case NOTE: notice.setText("Đã nhận 5.000 đ • Chạm nút để thử"); break;
                    case ARMED: case CHECK: notice.setText("Đang đối chiếu số dư"); break;
                    case SENT: case CHECK_END: notice.setText("Đã gửi Cancel • Chờ tiền ra, không bấm lại"); break;
                    case RETURNED: notice.setText("Bo báo đã trả • Kiểm tra tiền thực nhận"); break;
                    case STOP: notice.setText("Đã dừng • Kiểm tra số dư và cửa trả tiền. Không nạp thêm."); break;
                    default: break;
                }
            }
        });
    }
    @Override public void run() {
        int fd=-1;
        try {
            if (!"INBOX310".equals(android.os.Build.MODEL) || !exclusive() ||
                    getSharedPreferences("once",0).contains("sent")) { trial.stop(); return; }
            fd=openInput(1);
            if (fd<0) { trial.stop(); return; }
            byte[] input=new byte[256];
            StreamingParser parser=new StreamingParser();
            long lastByte=SystemClock.elapsedRealtime();
            while (active) {
                int n=readInput(fd,input);
                long now=SystemClock.elapsedRealtime();
                if (n<0) { trial.stop(); break; }
                if (n>0) {
                    lastByte=now;
                    for (Frame f:parser.feed(Arrays.copyOf(input,n))) {
                        Response r=Response.decode(f);
                        if (r.kind != Response.Kind.CONFIG_INFO && r.kind != Response.Kind.SLOT_INFO)
                            Log.i(TAG,"RX "+f.wire);
                        trial.receive(r,now);
                    }
                    if (parser.rejectedFrames()>0) trial.stop();
                } else if (!parser.hasPartialFrame()) {
                    CancelTrial.Action action=trial.tick(now,pressed);
                    if (action!=CancelTrial.Action.NONE) {
                        boolean cancel=action==CancelTrial.Action.CANCEL;
                        if (!active || !exclusive() || (cancel && !getSharedPreferences("once",0).edit()
                                .putBoolean("sent",true).commit())) { trial.stop(); break; }
                        if (!active || !probe(fd,cancel)) { trial.stop(); break; }
                        Log.i(TAG,"TX "+Frame.build(cancel ? "|H|K|11|" : "|G|").wire);
                    }
                } else if (now-lastByte>1500) trial.stop();
                render();
            }
        } catch (RuntimeException problem) {
            trial.stop();
            Log.e(TAG,"Stopped",problem);
        } finally {
            if (fd>=0) closeInput(fd);
            render();
            Log.i(TAG,"Closed");
        }
    }
}
