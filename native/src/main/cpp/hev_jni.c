#include <dlfcn.h>
#include <jni.h>
#include <unistd.h>

typedef int (*hev_main_func)(const char *, int);
typedef void (*hev_quit_func)(void);

static void *hev_handle;

static void *hev_symbol(const char *name) {
    void *symbol = dlsym(RTLD_DEFAULT, name);
    if (symbol != 0) {
        return symbol;
    }
    if (hev_handle == 0) {
        hev_handle = dlopen("libhev-socks5-tunnel.so", RTLD_NOW | RTLD_GLOBAL);
    }
    return hev_handle == 0 ? 0 : dlsym(hev_handle, name);
}

static int file_descriptor_value(JNIEnv *env, jobject file_descriptor) {
    jclass cls = (*env)->GetObjectClass(env, file_descriptor);
    if (cls == 0) {
        return -1;
    }
    jfieldID field = (*env)->GetFieldID(env, cls, "descriptor", "I");
    if (field == 0) {
        (*env)->ExceptionClear(env);
        field = (*env)->GetFieldID(env, cls, "fd", "I");
    }
    if (field == 0) {
        (*env)->ExceptionClear(env);
        return -1;
    }
    return (*env)->GetIntField(env, file_descriptor, field);
}

JNIEXPORT jint JNICALL
Java_com_github_shadowsocks_nativebridge_HevSocks5Tunnel_run(
        JNIEnv *env,
        jobject thiz,
        jstring config_path,
        jobject tun_file_descriptor) {
    (void) thiz;

    hev_main_func hev_main = (hev_main_func) hev_symbol("hev_socks5_tunnel_main");
    if (hev_main == 0) {
        return -2;
    }

    const char *path = (*env)->GetStringUTFChars(env, config_path, 0);
    if (path == 0) {
        return -3;
    }

    int fd = file_descriptor_value(env, tun_file_descriptor);
    int tun_fd = fd < 0 ? -1 : dup(fd);
    if (tun_fd < 0) {
        (*env)->ReleaseStringUTFChars(env, config_path, path);
        return -4;
    }

    int result = hev_main(path, tun_fd);
    close(tun_fd);
    (*env)->ReleaseStringUTFChars(env, config_path, path);
    return result;
}

JNIEXPORT void JNICALL
Java_com_github_shadowsocks_nativebridge_HevSocks5Tunnel_quit(
        JNIEnv *env,
        jobject thiz) {
    (void) env;
    (void) thiz;

    hev_quit_func hev_quit = (hev_quit_func) hev_symbol("hev_socks5_tunnel_quit");
    if (hev_quit != 0) {
        hev_quit();
    }
}
