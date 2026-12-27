package org.telegram.messenger;

/** Local privacy defaults for this private build. */
public final class PrivateMode {
    private PrivateMode() {}
    public static boolean manualMediaOnly() { return true; }
    public static boolean silentMessages() { return true; }
}
