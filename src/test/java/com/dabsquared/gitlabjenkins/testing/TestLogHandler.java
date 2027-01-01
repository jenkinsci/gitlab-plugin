package com.dabsquared.gitlabjenkins.testing;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;

public class TestLogHandler extends Handler {

    private final List<LogRecord> records = new ArrayList<>();

    public TestLogHandler() {
        setLevel(Level.ALL);
    }

    @Override
    public void publish(LogRecord record) {
        if (isLoggable(record)) {
            records.add(record);
        }
    }

    @Override
    public void flush() {}

    @Override
    public void close() {}

    public List<LogRecord> getRecords() {
        return records;
    }
}
