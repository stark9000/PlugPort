// PlugPort - a small serial port library for Java, with plug and unplug detection.
// Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
// Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
/* Linux side of the same JNI interface. Written against the kernel and POSIX APIs. */
#define _GNU_SOURCE
#include <jni.h>
#include <asm/termbits.h>   /* termios2: any baud rate */
#include <asm/ioctls.h>
#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <glob.h>
#include <limits.h>
#include <poll.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/eventfd.h>
#include <sys/file.h>
#include <sys/inotify.h>
#include <time.h>
#include <unistd.h>

extern int ioctl(int fd, unsigned long request, ...);  /* sys/ioctl.h clashes with termbits */

/* JNI fixes the parameter lists, so some parameters are unused by design. */
#pragma GCC diagnostic ignored "-Wunused-parameter"

#ifndef TIOCM_DTR          /* normally in asm/termios.h, which clashes too */
#define TIOCM_DTR 0x002
#define TIOCM_RTS 0x004
#endif

#define CHUNK 4096
#define MAXPORTS 256
typedef struct { int fd, stop; } Conn;
typedef struct { char name[256], desc[256], id[512]; } Port;

static void fail(JNIEnv *env, const char *what, int err) {
    char msg[200];
    snprintf(msg, sizeof msg, "%s failed (Linux error %d: %s)", what, err, strerror(err));
    jclass c = (*env)->FindClass(env, "stark/plugport/SerialException");
    if (c) (*env)->ThrowNew(env, c, msg);
}

/* First line of dir/file, or "". */
static void attr(const char *dir, const char *file, char *out, size_t size) {
    char path[PATH_MAX + 64];
    out[0] = 0;
    snprintf(path, sizeof path, "%s/%s", dir, file);
    FILE *f = fopen(path, "r");
    if (!f) return;
    if (fgets(out, (int)size, f)) out[strcspn(out, "\r\n")] = 0;
    fclose(f);
}

/* Fills p from sysfs. Returns 0 if the tty is not a real port. */
static int probe(const char *tty, Port *p) {
    char base[PATH_MAX], link[PATH_MAX + 16], dir[PATH_MAX];
    char type[16], vid[8], pid[8], serial[128];
    snprintf(base, sizeof base, "/sys/class/tty/%s", tty);
    snprintf(link, sizeof link, "%s/device", base);
    if (!realpath(link, dir)) return 0;            /* virtual console and the like */
    attr(base, "type", type, sizeof type);
    if (strcmp(type, "0") == 0) return 0;          /* ttyS with no hardware */
    memset(p, 0, sizeof *p);
    snprintf(p->name, sizeof p->name, "/dev/%s", tty);
    snprintf(p->id, sizeof p->id, "SYS\\%s", tty);
    while (strlen(dir) > 4) {                      /* walk up to the USB device */
        attr(dir, "idVendor", vid, sizeof vid);
        if (vid[0]) {
            attr(dir, "idProduct", pid, sizeof pid);
            attr(dir, "serial", serial, sizeof serial);
            attr(dir, "product", p->desc, sizeof p->desc);
            /* Same shape as a Windows instance ID, so PortInfo can parse it. */
            snprintf(p->id, sizeof p->id, "USB\\VID_%s&PID_%s\\%s", vid, pid,
                     serial[0] ? serial : "&none");
            break;
        }
        char *slash = strrchr(dir, '/');
        if (!slash) break;
        *slash = 0;
    }
    return 1;
}

JNIEXPORT jobjectArray JNICALL Java_stark_plugport_Native_list(JNIEnv *env, jclass cls) {
    Port *p = calloc(MAXPORTS, sizeof *p);
    int n = 0;
    if (!p) return NULL;
    DIR *d = opendir("/sys/class/tty");
    if (d) {
        struct dirent *e;
        while (n < MAXPORTS && (e = readdir(d)) != NULL)
            if (e->d_name[0] != '.' && probe(e->d_name, &p[n])) n++;
        closedir(d);
    }
    /* Optional virtual ports, e.g. PLUGPORT_EXTRA=/dev/ttyVT* */
    const char *extra = getenv("PLUGPORT_EXTRA");
    glob_t g;
    if (extra && glob(extra, 0, NULL, &g) == 0) {
        for (size_t i = 0; i < g.gl_pathc && n < MAXPORTS; i++, n++) {
            memset(&p[n], 0, sizeof p[n]);
            snprintf(p[n].name, sizeof p[n].name, "%s", g.gl_pathv[i]);
            snprintf(p[n].desc, sizeof p[n].desc, "virtual port");
        }
        globfree(&g);
    }
    jclass str = (*env)->FindClass(env, "java/lang/String");
    jobjectArray out = (*env)->NewObjectArray(env, n * 4, str, NULL);
    for (int i = 0; out && i < n; i++) {
        const char *f[4] = { p[i].name, p[i].desc, p[i].id, "" };  /* no parent ID needed */
        for (int k = 0; k < 4; k++) {
            jstring s = (*env)->NewStringUTF(env, f[k]);
            (*env)->SetObjectArrayElement(env, out, i * 4 + k, s);
            (*env)->DeleteLocalRef(env, s);
        }
    }
    free(p);
    return out;
}

static int changes = -1;

JNIEXPORT void JNICALL Java_stark_plugport_Native_watchStart(JNIEnv *env, jclass cls) {
    if (changes >= 0) return;
    changes = inotify_init1(IN_NONBLOCK | IN_CLOEXEC);
    if (changes >= 0) inotify_add_watch(changes, "/dev", IN_CREATE | IN_DELETE);
}

JNIEXPORT void JNICALL Java_stark_plugport_Native_watchWait(JNIEnv *env, jclass cls, jint ms) {
    struct pollfd p = { changes, POLLIN, 0 };      /* fd -1 just sleeps */
    if (poll(&p, 1, ms) > 0) {
        char buf[CHUNK];
        usleep(300000);                            /* let udev set permissions */
        while (read(changes, buf, sizeof buf) > 0) { }
    }
}

JNIEXPORT jlong JNICALL Java_stark_plugport_Native_open(JNIEnv *env, jclass cls, jstring name,
        jint baud, jint bits, jint stop, jint parity, jboolean dtr, jboolean rts) {
    const char *path = (*env)->GetStringUTFChars(env, name, NULL);
    if (!path) return 0;
    int fd = open(path, O_RDWR | O_NOCTTY | O_NONBLOCK | O_CLOEXEC);
    int err = errno;
    (*env)->ReleaseStringUTFChars(env, name, path);
    if (fd < 0) { fail(env, "open", err); return 0; }
    if (flock(fd, LOCK_EX | LOCK_NB) != 0) { err = errno; close(fd); fail(env, "open", err); return 0; }

    struct termios2 t;
    if (ioctl(fd, TCGETS2, &t) != 0) goto bad;
    t.c_iflag = parity ? INPCK : 0;
    t.c_oflag = 0;
    t.c_lflag = 0;
    t.c_cflag = CREAD | CLOCAL | BOTHER;
    t.c_cflag |= bits == 5 ? CS5 : bits == 6 ? CS6 : bits == 7 ? CS7 : CS8;
    if (stop == 2) t.c_cflag |= CSTOPB;
    if (parity == 1) t.c_cflag |= PARENB | PARODD;
    if (parity == 2) t.c_cflag |= PARENB;
    t.c_ispeed = t.c_ospeed = (speed_t)baud;
    t.c_cc[VMIN] = 0;
    t.c_cc[VTIME] = 0;
    if (ioctl(fd, TCSETS2, &t) != 0) goto bad;

    /* The kernel turns both lines on in open(). Virtual ports have none, so ignore errors. */
    int off = (dtr ? 0 : TIOCM_DTR) | (rts ? 0 : TIOCM_RTS);
    if (off) ioctl(fd, TIOCMBIC, &off);

    Conn *c = malloc(sizeof *c);
    if (!c) goto bad;
    c->fd = fd;
    c->stop = eventfd(0, EFD_CLOEXEC);
    if (c->stop < 0) { free(c); goto bad; }
    return (jlong)(intptr_t)c;
bad:
    err = errno;
    close(fd);
    fail(env, "configure", err);
    return 0;
}

static long long now_ms(void) {
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return t.tv_sec * 1000LL + t.tv_nsec / 1000000;
}

/* 1 = ready, 0 = timeout or abort, -1 = error. ms < 0 waits forever. */
static int ready(Conn *c, short events, int ms) {
    struct pollfd p[2] = { { c->fd, events, 0 }, { c->stop, POLLIN, 0 } };
    int r = poll(p, 2, ms);
    if (r < 0) return errno == EINTR ? 0 : -1;
    if (r == 0 || p[1].revents) return 0;
    return 1;
}

JNIEXPORT jint JNICALL Java_stark_plugport_Native_read(JNIEnv *env, jclass cls, jlong h,
        jbyteArray b, jint off, jint len, jint ms) {
    Conn *c = (Conn *)(intptr_t)h;
    jbyte buf[CHUNK];
    int r = ready(c, POLLIN, ms);
    if (r < 0) { fail(env, "read", errno); return 0; }
    if (r == 0) return 0;
    ssize_t n = read(c->fd, buf, len > CHUNK ? CHUNK : (size_t)len);
    if (n < 0 && (errno == EAGAIN || errno == EINTR)) return 0;
    if (n <= 0) { fail(env, "device removed; read", n < 0 ? errno : EIO); return 0; }
    (*env)->SetByteArrayRegion(env, b, off, (jsize)n, buf);
    return (jint)n;
}

JNIEXPORT void JNICALL Java_stark_plugport_Native_write(JNIEnv *env, jclass cls, jlong h,
        jbyteArray b, jint off, jint len, jint ms) {
    Conn *c = (Conn *)(intptr_t)h;
    jbyte buf[CHUNK];
    long long end = now_ms() + ms;
    while (len > 0) {
        int left = -1;
        if (ms) {
            long long l = end - now_ms();
            if (l <= 0) { fail(env, "write", ETIMEDOUT); return; }
            left = (int)l;
        }
        int r = ready(c, POLLOUT, left);
        if (r < 0) { fail(env, "write", errno); return; }
        if (r == 0) {
            struct pollfd s = { c->stop, POLLIN, 0 };
            if (poll(&s, 1, 0) > 0) return;        /* aborted: Java reports why */
            continue;                              /* the loop top handles timeout */
        }
        jsize chunk = len > CHUNK ? CHUNK : len;
        (*env)->GetByteArrayRegion(env, b, off, chunk, buf);
        ssize_t n = write(c->fd, buf, (size_t)chunk);
        if (n < 0 && (errno == EAGAIN || errno == EINTR)) continue;
        if (n < 0) { fail(env, "write", errno); return; }
        off += (jint)n;
        len -= (jint)n;
    }
}

JNIEXPORT void JNICALL Java_stark_plugport_Native_setLine(JNIEnv *env, jclass cls, jlong h,
        jboolean dtr, jboolean on) {
    Conn *c = (Conn *)(intptr_t)h;
    int bit = dtr ? TIOCM_DTR : TIOCM_RTS;
    if (ioctl(c->fd, on ? TIOCMBIS : TIOCMBIC, &bit) != 0) fail(env, "set line", errno);
}

JNIEXPORT jint JNICALL Java_stark_plugport_Native_available(JNIEnv *env, jclass cls, jlong h) {
    int n = 0;
    if (ioctl(((Conn *)(intptr_t)h)->fd, FIONREAD, &n) != 0) fail(env, "available", errno);
    return n;
}

JNIEXPORT void JNICALL Java_stark_plugport_Native_abort(JNIEnv *env, jclass cls, jlong h) {
    uint64_t one = 1;
    ssize_t n = write(((Conn *)(intptr_t)h)->stop, &one, sizeof one);
    (void)n;
}

JNIEXPORT void JNICALL Java_stark_plugport_Native_free(JNIEnv *env, jclass cls, jlong h) {
    Conn *c = (Conn *)(intptr_t)h;
    close(c->fd);
    close(c->stop);
    free(c);
}
