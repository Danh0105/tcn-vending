package vn.tcn.diagnostic;

import android.app.Activity;
import android.app.Application;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Spinner;
import android.widget.TextView;
import java.util.concurrent.atomic.AtomicReference;
import tcn.protocol.VendSession;
import vn.tcn.diagnostic.core.DiagnosticController;
import vn.tcn.diagnostic.transport.ConnectionState;
import vn.tcn.diagnostic.transport.TransportFactory;

/** Same-package instrumentation for the debug APK. Installation needs only the diagnostic package. */
public final class DiagnosticInstrumentation extends Instrumentation {
    private final Bundle results = new Bundle();
    private int passed;

    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        start();
    }

    @Override public void onStart() {
        try {
            modelTests();
            activityTests();
            cashActivityLocked();
            int hardwareGroups = HardwareRuntimeTests.run(getTargetContext());
            results.putInt("phase2", passed);
            results.putInt("phase3", hardwareGroups);
            passed += hardwareGroups;
            results.putString("stream", "\nPASS: " + passed + " Android Diagnostic test groups\n");
            results.putInt("passed", passed);
            results.putInt("failed", 0);
            finish(Activity.RESULT_OK, results);
        } catch (Throwable error) {
            results.putString("stream", "\nFAIL after " + passed + " groups: " + error + "\n"
                    + android.util.Log.getStackTraceString(error));
            results.putInt("passed", passed);
            results.putInt("failed", 1);
            finish(Activity.RESULT_CANCELED, results);
        }
    }

    private void cashActivityLocked() {
        Intent intent = new Intent(getTargetContext(), CommonCashDiagnosticsActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        final Activity screen = startActivitySync(intent);
        awaitText(screen, "Đã khóa UART · Cần phiên bảo trì được duyệt");
        runOnMainSync(new Runnable() {
            @Override public void run() {
                View query = findText(screen.getWindow().getDecorView(), "Chạy truy vấn chỉ đọc");
                require(query != null && !query.isEnabled(), "Cash query enabled without maintenance authorization");
                screen.finish();
            }
        });
        passed++;
    }

    private void modelTests() {
        TestClock clock = new TestClock();
        DiagnosticController model = new DiagnosticController(clock);
        require(model.snapshot().slots.size() == 2 && "MOCK-TCN".equals(model.snapshot().machineId)
                && model.snapshot().connection == ConnectionState.MOCK_CONNECTED, "SDK fixtures failed");
        passed++;

        require(TransportFactory.simulationMode && !TransportFactory.enableHardwareCommands
                && !TransportFactory.allowRemoteVend && TransportFactory.hardware().poll() == null
                && TransportFactory.hardware().state() == ConnectionState.HARDWARE_LOCKED, "Hardware is not locked");
        try {
            TransportFactory.hardware().write(new byte[]{0});
            throw new AssertionError("Hardware write accepted");
        } catch (IllegalStateException expected) {
            passed++;
        }

        checkScenario(clock, DiagnosticController.Scenario.SUCCESS_10, VendSession.State.SUCCESS, 1, 0, false);
        checkScenario(clock, DiagnosticController.Scenario.SUCCESS_16, VendSession.State.SUCCESS, 1, 0, true);
        checkScenario(clock, DiagnosticController.Scenario.FAILURE, VendSession.State.FAILED, 1, 0, false);
        checkScenario(clock, DiagnosticController.Scenario.SELECT_TIMEOUT, VendSession.State.TIMEOUT, 0, 0, true);
        checkScenario(clock, DiagnosticController.Scenario.VEND_TIMEOUT, VendSession.State.TIMEOUT, 1, 0, false);
        checkScenario(clock, DiagnosticController.Scenario.UNKNOWN, VendSession.State.UNKNOWN, 1, 0, true);
        checkScenario(clock, DiagnosticController.Scenario.BAD_CHECKSUM, VendSession.State.TIMEOUT, 0, 1, false);
        checkScenario(clock, DiagnosticController.Scenario.WRONG_SLOT, VendSession.State.TIMEOUT, 0, 0, true);

        model.setMotorFault(true);
        model.select(DiagnosticController.Scenario.SUCCESS_10, 11, false);
        model.vend();
        require(model.snapshot().state == VendSession.State.FAILED, "Motor fixture did not affect MOCK vend");
        model.newSession(false);
        model.setEmptySlot(true);
        model.select(DiagnosticController.Scenario.SUCCESS_10, 11, false);
        require(model.snapshot().state == VendSession.State.IDLE
                && "0".equals(model.snapshot().slots.get(0).stock), "Out-of-stock fixture failed");
        passed++;

        model.togglePause();
        int frozen = model.snapshot().visibleEvents.size();
        model.refresh();
        require(model.snapshot().visibleEvents.size() == frozen && model.exportLog().contains("HEX")
                && model.exportLog().contains("[MOCK RX_CHUNK]"), "Pause or export lost log information");
        model.togglePause();
        require(model.snapshot().visibleEvents.size() > frozen, "Resume did not reveal new trace");
        for (int i = 0; i < 30; i++) {
            model.refresh();
        }
        require(model.snapshot().visibleEvents.size() == 160, "Trace ring exceeded capacity");
        model.clearLog();
        require(model.exportLog().isEmpty(), "Clear failed");
        passed++;
    }

    private void checkScenario(TestClock clock, DiagnosticController.Scenario scenario,
                               VendSession.State expected, int frames, long rejected, boolean legacy) {
        clock.time = 0;
        DiagnosticController model = new DiagnosticController(clock);
        model.vend();
        require(model.snapshot().vendFrames == 0, "Vend before select");
        model.select(scenario, 11, legacy);
        if (model.snapshot().state == VendSession.State.SELECTED) {
            require(model.exportLog().contains("Checksum OK · SELECTED"), "Missing ACK 27");
            model.vend();
        }
        clock.time = DiagnosticController.SELECT_MS + DiagnosticController.VEND_MS;
        model.tick();
        model.vend();
        model.select(DiagnosticController.Scenario.SUCCESS_10, 11, legacy);
        require(model.snapshot().state == expected && model.snapshot().vendFrames == frames
                && model.snapshot().rejectedFrames == rejected, "Unexpected final result for " + scenario);
        passed++;
    }

    private void activityTests() {
        Intent intent = new Intent(getTargetContext(), DiagnosticActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        final Activity screen = startActivitySync(intent);
        final DiagnosticApplication app = (DiagnosticApplication) screen.getApplication();
        awaitText(screen, "TCN Common · Sẵn sàng");
        click(screen, "Thông tin máy");
        awaitText(screen, "MOCK-TCN");
        click(screen, "Thông tin khay");
        awaitText(screen, "Khay 11 · MOCK-11");
        click(screen, "Phần cứng");
        awaitText(screen, "Chế độ phần cứng đã khóa");
        click(screen, "Giám sát Serial");
        awaitText(screen, "Nhật ký serial GIẢ LẬP");
        click(screen, "Tạm dừng");
        awaitText(screen, "Tiếp tục");
        click(screen, "Tiếp tục");
        click(screen, "Xuất log");
        long cutoff = SystemClock.uptimeMillis() + 5000;
        while (!LogStore.trace(app).isFile() && SystemClock.uptimeMillis() < cutoff) {
            SystemClock.sleep(50);
        }
        require(LogStore.trace(app).length() > 0, "App-private trace export failed");
        try {
            android.os.ParcelFileDescriptor trace = app.getContentResolver().openFileDescriptor(LogProvider.TRACE, "r");
            require(trace != null && trace.getStatSize() > 0, "Read-only export URI failed");
            trace.close();
        } catch (java.io.IOException failure) {
            throw new AssertionError(failure);
        }
        passed++;

        click(screen, "Giả lập");
        click(screen, "Chọn khay GIẢ LẬP");
        awaitText(screen, "SELECTED");
        click(screen, "Giả lập nhả hàng");
        awaitText(screen, "SUCCESS");
        click(screen, "Giả lập nhả hàng");
        awaitText(screen, "Nhả hàng bị chặn · cần phản hồi 27 khớp, hoặc phiên đang khóa");
        passed++;

        final AtomicReference<Activity> replacement = new AtomicReference<Activity>();
        final Application.ActivityLifecycleCallbacks lifecycle = new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityCreated(Activity activity, Bundle state) {}
            @Override public void onActivityStarted(Activity activity) {}
            @Override public void onActivityResumed(Activity activity) {
                if (activity instanceof DiagnosticActivity && activity != screen) {
                    replacement.set(activity);
                }
            }
            @Override public void onActivityPaused(Activity activity) {}
            @Override public void onActivityStopped(Activity activity) {}
            @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) {}
            @Override public void onActivityDestroyed(Activity activity) {}
        };
        runOnMainSync(new Runnable() {
            @Override public void run() {
                app.registerActivityLifecycleCallbacks(lifecycle);
                screen.recreate();
            }
        });
        cutoff = SystemClock.uptimeMillis() + 5000;
        while (replacement.get() == null && SystemClock.uptimeMillis() < cutoff) {
            SystemClock.sleep(50);
        }
        final Activity recreated = replacement.get();
        require(recreated != null, "Activity did not recreate");
        awaitText(recreated, "SUCCESS");
        awaitText(recreated, "Giả lập nhả hàng");
        require(snapshotOnMain(app).vendFrames == 1, "Recreate sent duplicate data");
        passed++;

        click(recreated, "Phiên GIẢ LẬP mới");
        awaitText(recreated, "IDLE");
        runOnMainSync(new Runnable() {
            @Override public void run() {
                Spinner choice = (Spinner) findDescription(recreated.getWindow().getDecorView(), "Tình huống phản hồi");
                require(choice != null, "Missing simulator scenario picker");
                choice.setSelection(DiagnosticController.Scenario.BAD_CHECKSUM.ordinal());
            }
        });
        click(recreated, "Chọn khay GIẢ LẬP");
        awaitText(recreated, "SELECTING");
        awaitText(recreated, "TIMEOUT", 12000);
        click(recreated, "Giả lập nhả hàng");
        awaitText(recreated, "Nhả hàng bị chặn · cần phản hồi 27 khớp, hoặc phiên đang khóa");
        DiagnosticController.Snapshot timedOut = snapshotOnMain(app);
        require(timedOut.vendFrames == 0 && timedOut.rejectedFrames == 1,
                "Real worker timeout accepted an invalid checksum");
        runOnMainSync(new Runnable() {
            @Override public void run() {
                app.unregisterActivityLifecycleCallbacks(lifecycle);
                recreated.finish();
            }
        });
        passed++;
    }

    private DiagnosticController.Snapshot snapshotOnMain(final DiagnosticApplication app) {
        final AtomicReference<DiagnosticController.Snapshot> result =
                new AtomicReference<DiagnosticController.Snapshot>();
        runOnMainSync(new Runnable() {
            @Override public void run() { result.set(app.latest()); }
        });
        return result.get();
    }

    private void awaitText(final Activity screen, final String text) {
        awaitText(screen, text, 5000);
    }

    private void awaitText(final Activity screen, final String text, long waitMs) {
        long deadline = SystemClock.uptimeMillis() + waitMs;
        final AtomicReference<View> result = new AtomicReference<View>();
        do {
            runOnMainSync(new Runnable() {
                @Override public void run() { result.set(findText(screen.getWindow().getDecorView(), text)); }
            });
            if (result.get() != null) {
                return;
            }
            SystemClock.sleep(50);
        } while (SystemClock.uptimeMillis() < deadline);
        DiagnosticController.Snapshot state = snapshotOnMain((DiagnosticApplication) screen.getApplication());
        throw new AssertionError("Missing screen text: " + text + "; model " + state.state + " / " + state.message);
    }

    private void click(final Activity screen, final String text) {
        awaitText(screen, text);
        runOnMainSync(new Runnable() {
            @Override public void run() {
                View hit = findText(screen.getWindow().getDecorView(), text);
                require(hit != null && hit.performClick(), "Cannot click " + text);
            }
        });
    }

    private static View findText(View view, String value) {
        if (view instanceof TextView && value.contentEquals(((TextView) view).getText())) {
            return view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) view;
            for (int i = 0; i < parent.getChildCount(); i++) {
                View found = findText(parent.getChildAt(i), value);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static View findDescription(View view, String value) {
        if (value.equals(view.getContentDescription())) {
            return view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) view;
            for (int i = 0; i < parent.getChildCount(); i++) {
                View found = findDescription(parent.getChildAt(i), value);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static void require(boolean condition, String detail) {
        if (!condition) {
            throw new AssertionError(detail);
        }
    }

    private static final class TestClock implements DiagnosticController.Clock {
        long time;
        @Override public long elapsed() { return time; }
        @Override public long wall() { return 1767225600000L + time; }
    }
}
