package vn.tcn.diagnostic;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.nio.charset.Charset;
import java.util.ArrayDeque;

final class MotorHistoryRepository {
    private final File file;

    MotorHistoryRepository(File directory) {
        file = new File(directory, "motor-history.txt");
    }

    void append(String event) throws IOException {
        if (file.length() >= 131072) throw new IOException("Motor history is full; archive it before testing");
        FileOutputStream output = new FileOutputStream(file, true);
        try {
            output.write((event + "\n").getBytes(Charset.forName("UTF-8")));
            output.getFD().sync();
        } finally {
            output.close();
        }
    }

    String recent() throws IOException {
        if (!file.isFile()) return "";
        ArrayDeque<String> lines = new ArrayDeque<String>();
        BufferedReader reader = new BufferedReader(new FileReader(file));
        try {
            String line;
            while ((line = reader.readLine()) != null) {
                if (lines.size() >= 20) lines.removeFirst();
                lines.addLast(line);
            }
        } finally {
            reader.close();
        }
        StringBuilder result = new StringBuilder();
        for (String line : lines) result.append(line).append('\n');
        return result.toString();
    }
}
