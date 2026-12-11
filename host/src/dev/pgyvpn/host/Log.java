package dev.pgyvpn.host;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

final class Log {
    private static final long MAX_BYTES = 5L * 1024 * 1024;

    private final File file;
    private final Object lock = new Object();
    private final SimpleDateFormat format = new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US);

    private Log(File file) {
        this.file = file;
    }

    static Log open(File file) {
        File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            file = new File("/data/local/tmp/pgy-host.log");
        }
        return new Log(file);
    }

    void info(String message) {
        write("I", message);
    }

    void warn(String message) {
        write("W", message);
    }

    void error(String message) {
        write("E", message);
    }

    void debug(String message) {
        write("D", message);
    }

    private void write(String level, String message) {
        synchronized (lock) {
            String line;
            synchronized (format) {
                line = format.format(new Date()) + " " + level + " " + message;
            }
            System.out.println(line);
            rotateIfNeeded();
            PrintWriter writer = null;
            try {
                writer = new PrintWriter(new OutputStreamWriter(
                        new FileOutputStream(file, true), StandardCharsets.UTF_8));
                writer.println(line);
                writer.flush();
            } catch (IOException e) {
                System.out.println("log write failed: " + e);
            } finally {
                if (writer != null) {
                    writer.close();
                }
            }
        }
    }

    private void rotateIfNeeded() {
        if (file.length() <= MAX_BYTES) {
            return;
        }
        File old = new File(file.getPath() + ".1");
        if (old.exists() && !old.delete()) {
            return;
        }
        if (!file.renameTo(old)) {
            // keep appending rather than losing lines
        }
    }

    static String stack(Throwable throwable) {
        StringWriter buffer = new StringWriter();
        throwable.printStackTrace(new PrintWriter(buffer));
        return buffer.toString();
    }
}
