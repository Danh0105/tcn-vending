package vn.tcn.admin;

import android.app.Activity;
import android.content.Intent;
import vn.tcn.vending.AdminPinActivity;
import vn.tcn.vending.AdminSession;

/** Base for every internal admin screen in the unified app: requires AdminSession to be unlocked,
 *  and re-locks the whole admin area after a period of inactivity anywhere inside it. */
public abstract class AdminBaseActivity extends Activity {
    @Override protected void onResume() {
        super.onResume();
        if (!AdminSession.isUnlocked()) {
            startActivity(new Intent(this, AdminPinActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
            finish();
            return;
        }
        AdminSession.touch();
    }

    @Override public void onUserInteraction() {
        super.onUserInteraction();
        if (AdminSession.isUnlocked()) AdminSession.touch();
    }
}
