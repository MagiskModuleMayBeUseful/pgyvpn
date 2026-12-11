package dev.pgyvpn.host;

final class Native {
    private Native() {
    }

    static native int createTun(String ifname, String address, int prefix, int mtu);

    static native boolean setMachineCode(String sdkLibPath, String code);

    static native boolean protectFd(int fd, String ifname, int mark);

    static native void closeFd(int fd);

    static native String lastError();
}
