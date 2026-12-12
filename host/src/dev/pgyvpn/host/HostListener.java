package dev.pgyvpn.host;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

final class HostListener implements InvocationHandler {
    private final OfficialSdk sdk;
    private final Log log;
    private final Runnable refreshRoutes;
    private final Runnable forceRelogin;
    private final Runnable refreshMembers;

    private volatile CountDownLatch attemptLatch = new CountDownLatch(1);
    private volatile CountDownLatch memberLatch = new CountDownLatch(1);
    private volatile boolean loginOk;
    private volatile String loginError = "";
    private volatile int loginErrorCode = -1;
    private volatile Object session;
    private volatile boolean logoutSeen;
    private volatile long logoutAt;
    private volatile boolean membersReady;
    private volatile int consecutiveLoginErrors;
    private volatile boolean restartRequested;

    HostListener(OfficialSdk sdk, Log log, Runnable refreshRoutes, Runnable forceRelogin,
            Runnable refreshMembers) {
        this.sdk = sdk;
        this.log = log;
        this.refreshRoutes = refreshRoutes;
        this.forceRelogin = forceRelogin;
        this.refreshMembers = refreshMembers;
    }

    Object proxy() {
        return sdk.newListener(this);
    }

    void beginAttempt() {
        loginOk = false;
        loginError = "";
        loginErrorCode = -1;
        session = null;
        logoutSeen = false;
        membersReady = false;
        consecutiveLoginErrors = 0;
        restartRequested = false;
        memberLatch = new CountDownLatch(1);
        attemptLatch = new CountDownLatch(1);
    }

    boolean awaitLogin(int seconds) {
        try {
            return attemptLatch.await(seconds, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    boolean awaitMembers(int seconds) {
        try {
            return memberLatch.await(seconds, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    boolean loginOk() {
        return loginOk;
    }

    String loginError() {
        return loginError;
    }

    int loginErrorCode() {
        return loginErrorCode;
    }

    Object session() {
        return session;
    }

    boolean membersReady() {
        return membersReady;
    }

    boolean loggedOutLongerThan(long millis) {
        return logoutSeen && System.currentTimeMillis() - logoutAt > millis;
    }

    boolean restartRequested() {
        return restartRequested;
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) {
        String name = method.getName();
        try {
            switch (name) {
                case "onLogin":
                    session = args[0];
                    loginOk = true;
                    logoutSeen = false;
                    log.info("callback onLogin: " + describeSession(args[0]));
                    attemptLatch.countDown();
                    return null;
                case "onLoginError":
                    loginError = "msg=" + args[0] + ", code=" + args[1]
                            + ", flag=" + args[2] + ", extraCode=" + args[3];
                    loginErrorCode = args[1] instanceof Integer ? (Integer) args[1] : -1;
                    consecutiveLoginErrors++;
                    if (consecutiveLoginErrors >= 3) {
                        restartRequested = true;
                    }
                    log.error("callback onLoginError: " + loginError);
                    attemptLatch.countDown();
                    return null;
                case "onLogout":
                    loginOk = false;
                    logoutSeen = true;
                    logoutAt = System.currentTimeMillis();
                    log.warn("callback onLogout: " + args[0]);
                    return null;
                case "onMemberUpdate":
                    membersReady = true;
                    consecutiveLoginErrors = 0;
                    memberLatch.countDown();
                    log.info("callback onMemberUpdate: " + count(args[0]) + " members");
                    refreshRoutes.run();
                    return null;
                case "onMemberAdd":
                    log.info("callback onMemberAdd");
                    refreshRoutes.run();
                    return null;
                case "onMemberDel":
                    log.info("callback onMemberDel");
                    refreshRoutes.run();
                    return null;
                case "onMemberModify":
                    log.info("callback onMemberModify");
                    refreshRoutes.run();
                    return null;
                case "onGroupSuccess":
                    membersReady = true;
                    consecutiveLoginErrors = 0;
                    memberLatch.countDown();
                    log.info("callback onGroupSuccess");
                    refreshRoutes.run();
                    return null;
                case "onGroupInfoUpdate":
                    log.info("callback onGroupInfoUpdate: " + count(args[0]) + " groups");
                    refreshRoutes.run();
                    return null;
                case "onGroupNameChanged":
                    log.info("callback onGroupNameChanged");
                    refreshMembers.run();
                    return null;
                case "onSubGroupUpdate":
                    log.info("callback onSubGroupUpdate: " + count(args[0]) + " subgroups");
                    refreshMembers.run();
                    return null;
                case "onBypassChanged":
                    log.info("callback onBypassChanged: " + count(args[0]) + " routes");
                    refreshRoutes.run();
                    return null;
                case "onForceRelogin":
                    log.warn("callback onForceRelogin");
                    forceRelogin.run();
                    return null;
                case "onError":
                    log.error("callback onError: " + args[0]);
                    return null;
                case "onGroupDisconnect":
                    log.warn("callback onGroupDisconnect: code=" + args[0]
                            + ", a=" + args[1] + ", b=" + args[2] + ", extra=" + args[3]);
                    return null;
                case "onMemberConnectTypeChanged":
                    log.info("callback onMemberConnectTypeChanged: id=" + args[0]
                            + ", type=" + args[1] + ", preset=" + args[2]);
                    refreshMembers.run();
                    return null;
                default:
                    log.debug("callback " + name + " " + Arrays.toString(args));
                    return null;
            }
        } catch (Throwable t) {
            log.error("listener callback " + name + " failed: " + Log.stack(t));
            return null;
        }
    }

    private String describeSession(Object value) {
        if (value == null) {
            return "null";
        }
        try {
            return sdk.sessionInfo(value).describe();
        } catch (Throwable t) {
            return String.valueOf(value);
        }
    }

    private int count(Object array) {
        return array instanceof Object[] ? ((Object[]) array).length : -1;
    }
}
