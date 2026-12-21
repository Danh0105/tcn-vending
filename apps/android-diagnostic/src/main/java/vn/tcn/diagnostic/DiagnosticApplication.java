package vn.tcn.diagnostic;

import android.app.Application;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import java.io.IOException;
import vn.tcn.diagnostic.core.DiagnosticController;

public final class DiagnosticApplication extends Application {
    public static final String TAG = "TCNDiagnostic";

    interface Observer {
        void onSnapshot(DiagnosticController.Snapshot snapshot);
    }

    interface Action {
        void run(DiagnosticController model);
    }

    interface ExportCallback {
        void onExportFinished(boolean saved);
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private Handler worker;
    private HardwareBench hardware;
    private DiagnosticController model;
    private Observer observer;
    private DiagnosticController.Snapshot snapshot;

    private final Runnable timeout = new Runnable() {
        @Override public void run() {
            model.tick();
            publishAndSchedule();
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        hardware = new HardwareBench(this);
        HandlerThread thread = new HandlerThread("tcn-diagnostic");
        thread.start();
        worker = new Handler(thread.getLooper());
        worker.post(new Runnable() {
            @Override public void run() {
                model = new DiagnosticController(new DiagnosticController.Clock() {
                    @Override public long elapsed() { return SystemClock.elapsedRealtime(); }
                    @Override public long wall() { return System.currentTimeMillis(); }
                });
                Log.i(TAG, "SDK ready; MOCK connected; hardware locked");
                publishAndSchedule();
            }
        });
    }

    void observe(Observer next) {
        observer = next;
        if (snapshot != null) {
            observer.onSnapshot(snapshot);
        }
    }

    void removeObserver(Observer current) {
        if (observer == current) {
            observer = null;
        }
    }

    void submit(final Action action) {
        worker.post(new Runnable() {
            @Override public void run() {
                model.tick();
                action.run(model);
                publishAndSchedule();
            }
        });
    }

    void exportTrace(final ExportCallback result) {
        worker.post(new Runnable() {
            @Override public void run() {
                boolean success = false;
                try {
                    LogStore.save(DiagnosticApplication.this, model.exportLog());
                    success = true;
                } catch (IOException failure) {
                    Log.w(TAG, "Could not save MOCK trace", failure);
                }
                final boolean saved = success;
                main.post(new Runnable() {
                    @Override public void run() { result.onExportFinished(saved); }
                });
            }
        });
    }

    DiagnosticController.Snapshot latest() {
        return snapshot;
    }

    HardwareBench hardware() { return hardware; }

    private void publishAndSchedule() {
        final DiagnosticController.Snapshot next = model.snapshot();
        main.post(new Runnable() {
            @Override public void run() {
                snapshot = next;
                if (observer != null) {
                    observer.onSnapshot(next);
                }
            }
        });
        worker.removeCallbacks(timeout);
        long deadline = model.deadline();
        if (deadline != 0) {
            worker.postDelayed(timeout, Math.max(1, deadline - SystemClock.elapsedRealtime()));
        }
    }
}
