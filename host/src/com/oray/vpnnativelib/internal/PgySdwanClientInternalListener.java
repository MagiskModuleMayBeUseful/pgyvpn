package com.oray.vpnnativelib.internal;

public interface PgySdwanClientInternalListener {
    void onPromptMessage(int code, String title, String content, int a, int b);

    void onTokenStaleDated();

    void onUpdateStrategies(String strategies);
}
