#include <jni.h>

#include <arpa/inet.h>
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <net/if.h>
#include <netinet/in.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/socket.h>
#include <unistd.h>

#include <linux/if_tun.h>

#ifndef SO_MARK
#define SO_MARK 36
#endif
#ifndef SO_BINDTODEVICE
#define SO_BINDTODEVICE 25
#endif

static __thread char g_last_error[256];

static void set_error(const char *what) {
    int saved = errno;
    snprintf(g_last_error, sizeof(g_last_error), "%s: %s (errno=%d)",
             what, strerror(saved), saved);
}

static void set_error_text(const char *text) {
    snprintf(g_last_error, sizeof(g_last_error), "%s", text);
}

static void fill_ifr(struct ifreq *ifr, const char *ifname) {
    memset(ifr, 0, sizeof(*ifr));
    strncpy(ifr->ifr_name, ifname, IFNAMSIZ - 1);
    ifr->ifr_name[IFNAMSIZ - 1] = '\0';
}

static int configure_tun(const char *ifname, const char *address, int prefix, int mtu) {
    int fd = socket(AF_INET, SOCK_DGRAM, 0);
    if (fd < 0) {
        set_error("socket(AF_INET)");
        return -errno;
    }
    int rc = 0;

    struct ifreq ifr;
    fill_ifr(&ifr, ifname);
    struct sockaddr_in *sin = (struct sockaddr_in *) &ifr.ifr_addr;
    sin->sin_family = AF_INET;
    if (inet_pton(AF_INET, address, &sin->sin_addr) != 1) {
        set_error_text("invalid IPv4 address");
        close(fd);
        return -EINVAL;
    }
    if (ioctl(fd, SIOCSIFADDR, &ifr) < 0) {
        rc = -errno;
        set_error("SIOCSIFADDR");
        goto out;
    }

    fill_ifr(&ifr, ifname);
    sin = (struct sockaddr_in *) &ifr.ifr_netmask;
    sin->sin_family = AF_INET;
    uint32_t mask = prefix <= 0 ? 0 : htonl(0xffffffffu << (32 - prefix));
    sin->sin_addr.s_addr = mask;
    if (ioctl(fd, SIOCSIFNETMASK, &ifr) < 0) {
        rc = -errno;
        set_error("SIOCSIFNETMASK");
        goto out;
    }

    fill_ifr(&ifr, ifname);
    ifr.ifr_mtu = mtu;
    if (ioctl(fd, SIOCSIFMTU, &ifr) < 0) {
        rc = -errno;
        set_error("SIOCSIFMTU");
        goto out;
    }

    fill_ifr(&ifr, ifname);
    if (ioctl(fd, SIOCGIFFLAGS, &ifr) < 0) {
        rc = -errno;
        set_error("SIOCGIFFLAGS");
        goto out;
    }
    ifr.ifr_flags = (short) (ifr.ifr_flags | IFF_UP);
    if (ioctl(fd, SIOCSIFFLAGS, &ifr) < 0) {
        rc = -errno;
        set_error("SIOCSIFFLAGS");
        goto out;
    }

out:
    close(fd);
    return rc;
}

JNIEXPORT jint JNICALL
Java_dev_pgyvpn_host_Native_createTun(JNIEnv *env, jclass clazz,
                                      jstring jifname, jstring jaddress,
                                      jint prefix, jint mtu) {
    (void) clazz;
    g_last_error[0] = '\0';
    if (jifname == NULL || jaddress == NULL) {
        set_error_text("ifname/address is null");
        return -EINVAL;
    }
    if (prefix < 0 || prefix > 32 || mtu < 576 || mtu > 65535) {
        set_error_text("invalid prefix or mtu");
        return -EINVAL;
    }
    const char *ifname = (*env)->GetStringUTFChars(env, jifname, NULL);
    const char *address = (*env)->GetStringUTFChars(env, jaddress, NULL);
    if (ifname == NULL || address == NULL) {
        if (ifname != NULL) {
            (*env)->ReleaseStringUTFChars(env, jifname, ifname);
        }
        set_error_text("GetStringUTFChars failed");
        return -ENOMEM;
    }

    int fd = open("/dev/net/tun", O_RDWR | O_CLOEXEC);
    if (fd < 0) {
        set_error("open /dev/net/tun");
        (*env)->ReleaseStringUTFChars(env, jifname, ifname);
        (*env)->ReleaseStringUTFChars(env, jaddress, address);
        return -errno;
    }

    struct ifreq ifr;
    fill_ifr(&ifr, ifname);
    ifr.ifr_flags = (short) (IFF_TUN | IFF_NO_PI);
    if (ioctl(fd, TUNSETIFF, &ifr) < 0) {
        set_error("TUNSETIFF");
        int saved = errno;
        close(fd);
        (*env)->ReleaseStringUTFChars(env, jifname, ifname);
        (*env)->ReleaseStringUTFChars(env, jaddress, address);
        return -saved;
    }

    int rc = configure_tun(ifr.ifr_name, address, (int) prefix, (int) mtu);
    (*env)->ReleaseStringUTFChars(env, jifname, ifname);
    (*env)->ReleaseStringUTFChars(env, jaddress, address);
    if (rc != 0) {
        close(fd);
        return rc;
    }
    return fd;
}

JNIEXPORT jboolean JNICALL
Java_dev_pgyvpn_host_Native_setMachineCode(JNIEnv *env, jclass clazz,
                                           jstring jlib_path, jstring jcode) {
    (void) clazz;
    g_last_error[0] = '\0';
    if (jlib_path == NULL || jcode == NULL) {
        set_error_text("lib path/code is null");
        return JNI_FALSE;
    }
    const char *path = (*env)->GetStringUTFChars(env, jlib_path, NULL);
    const char *code = (*env)->GetStringUTFChars(env, jcode, NULL);
    if (path == NULL || code == NULL) {
        set_error_text("GetStringUTFChars failed");
        return JNI_FALSE;
    }
    void *handle = dlopen(path, RTLD_NOW | RTLD_NOLOAD);
    if (handle == NULL) {
        handle = dlopen(path, RTLD_NOW);
    }
    if (handle == NULL) {
        set_error("dlopen sdk");
        (*env)->ReleaseStringUTFChars(env, jlib_path, path);
        (*env)->ReleaseStringUTFChars(env, jcode, code);
        return JNI_FALSE;
    }
    typedef void (*set_machine_code_fn)(const char *);
    set_machine_code_fn fn = (set_machine_code_fn) dlsym(handle, "pgy_sdwan_set_machinecode");
    if (fn == NULL) {
        set_error_text("pgy_sdwan_set_machinecode not found");
        (*env)->ReleaseStringUTFChars(env, jlib_path, path);
        (*env)->ReleaseStringUTFChars(env, jcode, code);
        return JNI_FALSE;
    }
    fn(code);
    (*env)->ReleaseStringUTFChars(env, jlib_path, path);
    (*env)->ReleaseStringUTFChars(env, jcode, code);
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_dev_pgyvpn_host_Native_protectFd(JNIEnv *env, jclass clazz,
                                      jint fd, jstring jifname, jint mark) {
    (void) clazz;
    g_last_error[0] = '\0';
    if (fd < 0) {
        set_error_text("invalid fd");
        return JNI_FALSE;
    }
    int ok = 1;
    if (jifname != NULL) {
        const char *ifname = (*env)->GetStringUTFChars(env, jifname, NULL);
        if (ifname == NULL) {
            set_error_text("GetStringUTFChars failed");
            return JNI_FALSE;
        }
        if (ifname[0] != '\0') {
            if (setsockopt(fd, SOL_SOCKET, SO_BINDTODEVICE, ifname,
                           (socklen_t) (strlen(ifname) + 1)) < 0) {
                set_error("SO_BINDTODEVICE");
                ok = 0;
            }
        }
        (*env)->ReleaseStringUTFChars(env, jifname, ifname);
    }
    if (mark != 0) {
        int value = (int) mark;
        if (setsockopt(fd, SOL_SOCKET, SO_MARK, &value, sizeof(value)) < 0) {
            set_error("SO_MARK");
            ok = 0;
        }
    }
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_dev_pgyvpn_host_Native_closeFd(JNIEnv *env, jclass clazz, jint fd) {
    (void) env;
    (void) clazz;
    if (fd >= 0) {
        close(fd);
    }
}

JNIEXPORT jstring JNICALL
Java_dev_pgyvpn_host_Native_lastError(JNIEnv *env, jclass clazz) {
    (void) clazz;
    if (g_last_error[0] == '\0') {
        strncpy(g_last_error, "no error recorded", sizeof(g_last_error) - 1);
    }
    return (*env)->NewStringUTF(env, g_last_error);
}
