package com.shale.ui.services;

/** The subset of employee settings used by the existing dashboard. */
public interface DashboardPreferences {
    boolean getBoolean(String key, boolean fallback);
    void putBoolean(String key, boolean value);
    String getString(String key, String fallback);
    void putString(String key, String value);
}
