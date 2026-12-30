package vn.tcn.vending.uartread;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;

/** Public launcher and boot entry for the standalone Universal kiosk. */
public final class KioskEntry extends Activity {
    private static void openShop(Context context) {
        // Never forward caller extras: Shop also accepts privileged admin and test modes.
        Intent customer = new Intent(context, Shop.class);
        customer.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        context.startActivity(customer);
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (Intent.ACTION_MAIN.equals(getIntent().getAction())) openShop(this);
        finish();
    }

    public static final class Boot extends BroadcastReceiver {
        @Override public void onReceive(Context context, Intent intent) {
            if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
            openShop(context);
            Log.i("TcnKiosk", "BOOT_COMPLETED: opened customer screen");
        }
    }
}
