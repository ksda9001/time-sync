package com.norns.timesync.shizuku;

interface IPrivilegedTimeService {
    boolean setSystemTime(long referenceTimeMillis, long referenceElapsedRealtimeMillis);
    boolean setNtpServer(String serverSpec);
    boolean restoreNtpServer();
    String getCurrentNtpServerOverride();
    boolean refreshNetworkTime();
    String getGlobalSetting(String key);
    String dumpNetworkTimeService();
}