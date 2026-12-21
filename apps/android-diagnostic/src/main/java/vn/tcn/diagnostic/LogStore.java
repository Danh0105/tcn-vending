package vn.tcn.diagnostic;

import android.content.Context;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;

final class LogStore {
    static final String NAME = "tcn-diagnostic-mock.txt";
    private static final Charset UTF8 = Charset.forName("UTF-8");

    private LogStore() {}

    static File trace(Context context) { return new File(context.getFilesDir(), NAME); }

    static void save(Context context, String trace) throws IOException {
        File temporary = new File(context.getFilesDir(), NAME + ".tmp");
        FileOutputStream output = new FileOutputStream(temporary);
        try {
            output.write(("[MOCK] TCN Diagnostic serial trace\n" + trace).getBytes(UTF8));
        } finally {
            output.close();
        }
        if (!temporary.renameTo(trace(context))) {
            throw new IOException("Could not publish the trace file");
        }
    }
}
