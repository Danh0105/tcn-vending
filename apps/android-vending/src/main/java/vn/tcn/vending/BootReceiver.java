package vn.tcn.vending;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Launches the Customer screen automatically after the kiosk device boots. */
public final class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        Intent launch = new Intent(context, VendingActivity.class);
        launch.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(launch);
    }
}
