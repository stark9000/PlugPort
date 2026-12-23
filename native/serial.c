// PlugPort - a small serial port library for Java, with plug and unplug detection.
// Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
// Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
/* Written against the Win32 API. Windows 8 or later. */
#define UNICODE
#define _UNICODE
#include <windows.h>
#include <setupapi.h>
#include <cfgmgr32.h>
#include <jni.h>
#include <wchar.h>
#include <stdio.h>

/* JNI fixes the parameter lists, so some parameters are unused by design. */
#ifdef _MSC_VER
#pragma warning(disable: 4100)
#else
#pragma GCC diagnostic ignored "-Wunused-parameter"
#endif

#define CHUNK 4096

static const GUID COMPORT_GUID =
    {0x86E0D1E0,0x8089,0x11D0,{0x9C,0xE4,0x08,0x00,0x3E,0x30,0x1F,0x73}};

#define MAXPORTS 256
typedef struct { WCHAR name[64], desc[256], id[512], parent[512]; } Port;
typedef struct { HANDLE h, stop, rd, wr; } Conn;

static void fail(JNIEnv *env, const char *what, DWORD err) {
    char msg[160];
    snprintf(msg, sizeof msg, "%s failed (Windows error %lu)", what, (unsigned long)err);
    jclass c = (*env)->FindClass(env, "stark/plugport/SerialException");
    if (c) (*env)->ThrowNew(env, c, msg);
}

/* fail() for an open port. These codes are what drivers return after an unplug. */
static void io_fail(JNIEnv *env, const char *what, DWORD err) {
    char msg[80];
    int gone = err == ERROR_FILE_NOT_FOUND || err == ERROR_ACCESS_DENIED || err == ERROR_BAD_COMMAND
            || err == ERROR_GEN_FAILURE || err == 433 /* ERROR_NO_SUCH_DEVICE */
            || err == ERROR_OPERATION_ABORTED || err == ERROR_DEVICE_NOT_CONNECTED
            || err == 1617 /* ERROR_DEVICE_REMOVED */;
    snprintf(msg, sizeof msg, "%s%s", gone ? "device removed or not responding; " : "", what);
    fail(env, msg, err);
}

static int known(Port *p, int n, const WCHAR *name) {
    for (int i = 0; i < n; i++) if (_wcsicmp(p[i].name, name) == 0) return 1;
    return 0;
}

JNIEXPORT jobjectArray JNICALL Java_stark_plugport_Native_list(JNIEnv *env, jclass cls) {
    Port *p = HeapAlloc(GetProcessHeap(), HEAP_ZERO_MEMORY, sizeof(Port) * MAXPORTS);
    int n = 0;
    if (!p) return NULL;

    /* 1. Devices with the COM port interface, which gives details. */
    HDEVINFO set = SetupDiGetClassDevsW(&COMPORT_GUID, NULL, NULL,
                                        DIGCF_PRESENT | DIGCF_DEVICEINTERFACE);
    if (set != INVALID_HANDLE_VALUE) {
        SP_DEVINFO_DATA dev;
        dev.cbSize = sizeof dev;
        for (DWORD i = 0; n < MAXPORTS && SetupDiEnumDeviceInfo(set, i, &dev); i++) {
            HKEY key = SetupDiOpenDevRegKey(set, &dev, DICS_FLAG_GLOBAL, 0, DIREG_DEV, KEY_READ);
            if (key == INVALID_HANDLE_VALUE) continue;
            DWORD size = sizeof p[n].name - sizeof(WCHAR), type = 0;
            LONG rc = RegQueryValueExW(key, L"PortName", NULL, &type, (BYTE *)p[n].name, &size);
            RegCloseKey(key);
            if (rc != ERROR_SUCCESS || type != REG_SZ) { p[n].name[0] = 0; continue; }
            SetupDiGetDeviceRegistryPropertyW(set, &dev, SPDRP_FRIENDLYNAME, NULL,
                    (BYTE *)p[n].desc, sizeof p[n].desc - sizeof(WCHAR), NULL);
            SetupDiGetDeviceInstanceIdW(set, &dev, p[n].id, 511, NULL);
            /* One function of a multi-function device: the parent has the serial number. */
            DEVINST up;
            if (wcsstr(p[n].id, L"&MI_") && CM_Get_Parent(&up, dev.DevInst, 0) == CR_SUCCESS)
                CM_Get_Device_IDW(up, p[n].parent, 511, 0);
            n++;
        }
        SetupDiDestroyDeviceInfoList(set);
    }

    /* 2. Other ports listed in SERIALCOMM, such as some virtual drivers. */
    HKEY key;
    if (RegOpenKeyExW(HKEY_LOCAL_MACHINE, L"HARDWARE\\DEVICEMAP\\SERIALCOMM",
                      0, KEY_READ, &key) == ERROR_SUCCESS) {
        for (DWORD i = 0; n < MAXPORTS; i++) {
            WCHAR value[256], data[64] = {0};
            DWORD vlen = 256, size = sizeof data - sizeof(WCHAR), type = 0;
            LONG rc = RegEnumValueW(key, i, value, &vlen, NULL, &type, (BYTE *)data, &size);
            if (rc == ERROR_MORE_DATA) continue;      /* too long to be a port name */
            if (rc != ERROR_SUCCESS) break;           /* end of list, or key deleted */
            if (type != REG_SZ || known(p, n, data)) continue;
            lstrcpynW(p[n++].name, data, 64);
        }
        RegCloseKey(key);
    }

    jclass str = (*env)->FindClass(env, "java/lang/String");
    jobjectArray out = (*env)->NewObjectArray(env, n * 4, str, NULL);
    for (int i = 0; out && i < n; i++) {
        const WCHAR *f[4];
        f[0] = p[i].name;
        f[1] = p[i].desc;
        f[2] = p[i].id;
        f[3] = p[i].parent;
        for (int k = 0; k < 4; k++) {
            jstring s = (*env)->NewString(env, (const jchar *)f[k], (jsize)wcslen(f[k]));
            (*env)->SetObjectArrayElement(env, out, i * 4 + k, s);
            (*env)->DeleteLocalRef(env, s);
        }
    }
    HeapFree(GetProcessHeap(), 0, p);
    return out;
}

/* Plug/unplug notification. Declared here because some SDK headers lack it. */
typedef struct {
    DWORD cbSize, Flags, FilterType, Reserved;
    union { GUID ClassGuid; WCHAR InstanceId[200]; } u;
} NotifyFilter;
typedef DWORD (CALLBACK *NotifyCallback)(HANDLE, void *, int, void *, DWORD);
typedef DWORD (WINAPI *RegisterFn)(NotifyFilter *, void *, NotifyCallback, HANDLE *);

static HANDLE changed, notification;

static DWORD CALLBACK on_change(HANDLE n, void *ctx, int action, void *data, DWORD size) {
    SetEvent(changed);
    return ERROR_SUCCESS;
}

JNIEXPORT void JNICALL Java_stark_plugport_Native_watchStart(JNIEnv *env, jclass cls) {
    if (changed) return;
    changed = CreateEventW(NULL, FALSE, FALSE, NULL);
    HMODULE m = LoadLibraryW(L"cfgmgr32.dll");
    RegisterFn reg = m ? (RegisterFn)(void (*)(void))GetProcAddress(m, "CM_Register_Notification") : NULL;
    if (reg) {
        NotifyFilter f;
        ZeroMemory(&f, sizeof f);
        f.cbSize = sizeof f;           /* FilterType 0 = device interface */
        f.u.ClassGuid = COMPORT_GUID;
        reg(&f, NULL, on_change, &notification);
    }
    /* If this fails, the 2 second poll still finds changes. */
}

JNIEXPORT void JNICALL Java_stark_plugport_Native_watchWait(JNIEnv *env, jclass cls, jint ms) {
    if (WaitForSingleObject(changed, (DWORD)ms) == WAIT_OBJECT_0) {
        Sleep(300);                    /* let the port name settle */
        ResetEvent(changed);
    }
}

static void destroy(Conn *c) {
    if (c->h != INVALID_HANDLE_VALUE) CloseHandle(c->h);
    if (c->stop) CloseHandle(c->stop);
    if (c->rd) CloseHandle(c->rd);
    if (c->wr) CloseHandle(c->wr);
    HeapFree(GetProcessHeap(), 0, c);
}

JNIEXPORT jlong JNICALL Java_stark_plugport_Native_open(JNIEnv *env, jclass cls, jstring name,
        jint baud, jint bits, jint stop, jint parity, jboolean dtr, jboolean rts) {
    WCHAR path[80] = L"\\\\.\\";
    jsize len = (*env)->GetStringLength(env, name);
    if (len > 60) { fail(env, "open", ERROR_INVALID_NAME); return 0; }
    (*env)->GetStringRegion(env, name, 0, len, (jchar *)path + 4);
    path[4 + len] = 0;

    Conn *c = HeapAlloc(GetProcessHeap(), HEAP_ZERO_MEMORY, sizeof *c);
    if (!c) { fail(env, "open", ERROR_OUTOFMEMORY); return 0; }
    c->h = CreateFileW(path, GENERIC_READ | GENERIC_WRITE, 0, NULL, OPEN_EXISTING,
                       FILE_FLAG_OVERLAPPED, NULL);
    if (c->h == INVALID_HANDLE_VALUE) {
        fail(env, "open", GetLastError());
        destroy(c);
        return 0;
    }
    c->stop = CreateEventW(NULL, TRUE, FALSE, NULL);
    c->rd = CreateEventW(NULL, TRUE, FALSE, NULL);
    c->wr = CreateEventW(NULL, TRUE, FALSE, NULL);

    DCB d;
    ZeroMemory(&d, sizeof d);
    d.DCBlength = sizeof d;
    if (!c->stop || !c->rd || !c->wr || !GetCommState(c->h, &d)) goto bad;
    d.BaudRate = baud;
    d.ByteSize = (BYTE)bits;
    d.StopBits = (BYTE)stop;
    d.Parity = (BYTE)parity;
    d.fBinary = TRUE;
    d.fParity = parity != NOPARITY;
    d.fOutxCtsFlow = d.fOutxDsrFlow = d.fDsrSensitivity = FALSE;
    d.fOutX = d.fInX = d.fNull = d.fErrorChar = d.fAbortOnError = FALSE;
    d.fDtrControl = dtr ? DTR_CONTROL_ENABLE : DTR_CONTROL_DISABLE;
    d.fRtsControl = rts ? RTS_CONTROL_ENABLE : RTS_CONTROL_DISABLE;
    if (!SetCommState(c->h, &d)) goto bad;
    return (jlong)(INT_PTR)c;
bad:
    fail(env, "configure", GetLastError());
    destroy(c);
    return 0;
}

/* Waits for the operation, a timeout (0 = none) or abort. */
static DWORD finish(Conn *c, OVERLAPPED *o, DWORD ms, DWORD *done) {
    HANDLE ev[2];
    DWORD w;
    ev[0] = o->hEvent;
    ev[1] = c->stop;
    w = WaitForMultipleObjects(2, ev, FALSE, ms ? ms : INFINITE);
    if (w != WAIT_OBJECT_0) CancelIo(c->h);
    /* Always collect the result, so Windows is finished with the buffer. */
    if (!GetOverlappedResult(c->h, o, done, TRUE)) {
        DWORD e = GetLastError();
        /* An abort we did not ask for comes from the driver: the device is gone. */
        if (e != ERROR_OPERATION_ABORTED || w == WAIT_OBJECT_0) return e;
    }
    return ERROR_SUCCESS;
}

JNIEXPORT jint JNICALL Java_stark_plugport_Native_read(JNIEnv *env, jclass cls, jlong h,
        jbyteArray b, jint off, jint len, jint ms) {
    Conn *c = (Conn *)(INT_PTR)h;
    jbyte buf[CHUNK];
    DWORD want = len > CHUNK ? CHUNK : (DWORD)len, done = 0, err = 0;
    COMMTIMEOUTS t;
    ZeroMemory(&t, sizeof t);
    t.ReadIntervalTimeout = MAXDWORD;
    t.ReadTotalTimeoutMultiplier = MAXDWORD;
    t.ReadTotalTimeoutConstant = (DWORD)ms;
    if (!SetCommTimeouts(c->h, &t)) { io_fail(env, "read", GetLastError()); return 0; }

    OVERLAPPED o;
    ZeroMemory(&o, sizeof o);
    o.hEvent = c->rd;
    ResetEvent(c->rd);
    if (!ReadFile(c->h, buf, want, NULL, &o) && GetLastError() != ERROR_IO_PENDING)
        err = GetLastError();
    else
        /* COMMTIMEOUTS ends the read. The extra 500 ms is for drivers that ignore it. */
        err = finish(c, &o, (DWORD)ms + 500, &done);
    if (err) { io_fail(env, "read", err); return 0; }
    if (done) (*env)->SetByteArrayRegion(env, b, off, (jsize)done, buf);
    return (jint)done;
}

JNIEXPORT void JNICALL Java_stark_plugport_Native_write(JNIEnv *env, jclass cls, jlong h,
        jbyteArray b, jint off, jint len, jint ms) {
    Conn *c = (Conn *)(INT_PTR)h;
    jbyte buf[CHUNK];
    ULONGLONG end = GetTickCount64() + (DWORD)ms;
    while (len > 0) {
        DWORD chunk = len > CHUNK ? CHUNK : (DWORD)len, done = 0, err = 0, left = 0;
        if (ms) {
            ULONGLONG now = GetTickCount64();
            if (now >= end) { fail(env, "write timeout:", WAIT_TIMEOUT); return; }
            left = (DWORD)(end - now);
        }
        (*env)->GetByteArrayRegion(env, b, off, (jsize)chunk, buf);
        OVERLAPPED o;
        ZeroMemory(&o, sizeof o);
        o.hEvent = c->wr;
        ResetEvent(c->wr);
        if (!WriteFile(c->h, buf, chunk, NULL, &o) && GetLastError() != ERROR_IO_PENDING)
            err = GetLastError();
        else
            err = finish(c, &o, left, &done);
        if (err) { io_fail(env, "write", err); return; }
        if (WaitForSingleObject(c->stop, 0) == WAIT_OBJECT_0) return;  /* Java reports why */
        if (done == 0) { fail(env, "write timeout:", WAIT_TIMEOUT); return; }
        off += done;
        len -= done;
    }
}

JNIEXPORT void JNICALL Java_stark_plugport_Native_setLine(JNIEnv *env, jclass cls, jlong h,
        jboolean dtr, jboolean on) {
    Conn *c = (Conn *)(INT_PTR)h;
    DWORD f = dtr ? (on ? SETDTR : CLRDTR) : (on ? SETRTS : CLRRTS);
    if (!EscapeCommFunction(c->h, f)) io_fail(env, "set line", GetLastError());
}

JNIEXPORT jint JNICALL Java_stark_plugport_Native_available(JNIEnv *env, jclass cls, jlong h) {
    COMSTAT s;
    DWORD errors;
    if (!ClearCommError(((Conn *)(INT_PTR)h)->h, &errors, &s)) {
        io_fail(env, "available", GetLastError());
        return 0;
    }
    return (jint)s.cbInQue;
}

JNIEXPORT void JNICALL Java_stark_plugport_Native_abort(JNIEnv *env, jclass cls, jlong h) {
    SetEvent(((Conn *)(INT_PTR)h)->stop);
}

JNIEXPORT void JNICALL Java_stark_plugport_Native_free(JNIEnv *env, jclass cls, jlong h) {
    destroy((Conn *)(INT_PTR)h);
}
