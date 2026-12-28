// JNI bridge for libmpv's OpenGL Render API (vo=libmpv) into Skiko's OpenGL context.
// Dynamically resolves g_mpv (from libplayer), mpv_render_context_* (from libmpv),
// and GL/GLX entry points at runtime so no extra build-time headers are required.

#include <jni.h>

#include <atomic>
#include <condition_variable>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <mutex>

#if defined(__linux__)
#include <dlfcn.h>
#include <link.h>

namespace {

// Minimal libmpv render.h / render_gl.h ABI definitions (stable since mpv 0.29).
enum mpv_render_param_type {
    MPV_RENDER_PARAM_INVALID = 0,
    MPV_RENDER_PARAM_API_TYPE = 1,
    MPV_RENDER_PARAM_OPENGL_INIT_PARAMS = 2,
    MPV_RENDER_PARAM_OPENGL_FBO = 3,
    MPV_RENDER_PARAM_FLIP_Y = 4,
    MPV_RENDER_PARAM_X11_DISPLAY = 8,
    MPV_RENDER_PARAM_BLOCK_FOR_TARGET_TIME = 12,
};

struct mpv_render_param {
    enum mpv_render_param_type type;
    void *data;
};

struct mpv_opengl_init_params {
    void *(*get_proc_address)(void *ctx, const char *name);
    void *get_proc_address_ctx;
};

struct mpv_opengl_fbo {
    int fbo;
    int w;
    int h;
    int internal_format;
};

constexpr const char *MPV_RENDER_API_TYPE_OPENGL = "opengl";
constexpr uint64_t MPV_RENDER_UPDATE_FRAME = 1ULL << 0;

// Minimal OpenGL / GLX constants.
using GLenum = unsigned int;
using GLuint = unsigned int;
using GLint = int;
using GLsizei = int;

constexpr GLenum GL_TEXTURE_2D = 0x0DE1;
constexpr GLenum GL_RGBA = 0x1908;
constexpr GLenum GL_RGBA8 = 0x8058;
constexpr GLenum GL_UNSIGNED_BYTE = 0x1401;
constexpr GLenum GL_TEXTURE_MIN_FILTER = 0x2801;
constexpr GLenum GL_TEXTURE_MAG_FILTER = 0x2800;
constexpr GLenum GL_TEXTURE_WRAP_S = 0x2802;
constexpr GLenum GL_TEXTURE_WRAP_T = 0x2803;
constexpr GLint GL_LINEAR = 0x2601;
constexpr GLint GL_CLAMP_TO_EDGE = 0x812F;
constexpr GLenum GL_FRAMEBUFFER = 0x8D40;
constexpr GLenum GL_COLOR_ATTACHMENT0 = 0x8CE0;
constexpr GLenum GL_FRAMEBUFFER_COMPLETE = 0x8CD5;
constexpr GLenum GL_FRAMEBUFFER_BINDING = 0x8CA6;
constexpr GLenum GL_FRAMEBUFFER_SRGB = 0x8DB9;
constexpr GLenum GL_UNPACK_ALIGNMENT = 0x0CF5;
constexpr GLenum GL_UNPACK_ROW_LENGTH = 0x0CF2;
constexpr GLenum GL_UNPACK_SKIP_ROWS = 0x0CF3;
constexpr GLenum GL_UNPACK_SKIP_PIXELS = 0x0CF4;
using GLboolean = unsigned char;

// Function pointer types.
using fn_mpv_render_context_create = int (*)(void **res, void *mpv, mpv_render_param *params);
using fn_mpv_render_context_set_update_callback = void (*)(void *ctx, void (*cb)(void *), void *cb_ctx);
using fn_mpv_render_context_update = uint64_t (*)(void *ctx);
using fn_mpv_render_context_render = int (*)(void *ctx, mpv_render_param *params);
using fn_mpv_render_context_report_swap = void (*)(void *ctx);
using fn_mpv_render_context_free = void (*)(void *ctx);

using fn_glXGetProcAddressARB = void *(*)(const unsigned char *);
using fn_glXGetCurrentContext = void *(*)();
using fn_glXGetCurrentDisplay = void *(*)();
using fn_glXGetCurrentDrawable = unsigned long (*)();
using fn_glXMakeCurrent = int (*)(void *dpy, unsigned long drawable, void *ctx);

using fn_glGenTextures = void (*)(GLsizei, GLuint *);
using fn_glBindTexture = void (*)(GLenum, GLuint);
using fn_glTexImage2D = void (*)(GLenum, GLint, GLint, GLsizei, GLsizei, GLint, GLenum, GLenum, const void *);
using fn_glTexParameteri = void (*)(GLenum, GLenum, GLint);
using fn_glDeleteTextures = void (*)(GLsizei, const GLuint *);
using fn_glGenFramebuffers = void (*)(GLsizei, GLuint *);
using fn_glBindFramebuffer = void (*)(GLenum, GLuint);
using fn_glFramebufferTexture2D = void (*)(GLenum, GLenum, GLenum, GLuint, GLint);
using fn_glCheckFramebufferStatus = GLenum (*)(GLenum);
using fn_glDeleteFramebuffers = void (*)(GLsizei, const GLuint *);
using fn_glGetIntegerv = void (*)(GLenum, GLint *);
using fn_glPixelStorei = void (*)(GLenum, GLint);
using fn_glIsEnabled = GLboolean (*)(GLenum);
using fn_glEnable = void (*)(GLenum);
using fn_glDisable = void (*)(GLenum);

struct LibSymbols {
    bool resolved = false;
    void **g_mpv_ptr = nullptr;
    fn_mpv_render_context_create create = nullptr;
    fn_mpv_render_context_set_update_callback set_update_callback = nullptr;
    fn_mpv_render_context_update update = nullptr;
    fn_mpv_render_context_render render = nullptr;
    fn_mpv_render_context_report_swap report_swap = nullptr;
    fn_mpv_render_context_free free_ctx = nullptr;

    void *gl_handle = nullptr;
    fn_glXGetProcAddressARB glXGetProcAddressARB = nullptr;
    fn_glXGetCurrentContext glXGetCurrentContext = nullptr;
    fn_glXGetCurrentDisplay glXGetCurrentDisplay = nullptr;
    fn_glXGetCurrentDrawable glXGetCurrentDrawable = nullptr;
    fn_glXMakeCurrent glXMakeCurrent = nullptr;

    fn_glGenTextures glGenTextures = nullptr;
    fn_glBindTexture glBindTexture = nullptr;
    fn_glTexImage2D glTexImage2D = nullptr;
    fn_glTexParameteri glTexParameteri = nullptr;
    fn_glDeleteTextures glDeleteTextures = nullptr;
    fn_glGenFramebuffers glGenFramebuffers = nullptr;
    fn_glBindFramebuffer glBindFramebuffer = nullptr;
    fn_glFramebufferTexture2D glFramebufferTexture2D = nullptr;
    fn_glCheckFramebufferStatus glCheckFramebufferStatus = nullptr;
    fn_glDeleteFramebuffers glDeleteFramebuffers = nullptr;
    fn_glGetIntegerv glGetIntegerv = nullptr;
    fn_glPixelStorei glPixelStorei = nullptr;
    fn_glIsEnabled glIsEnabled = nullptr;
    fn_glEnable glEnable = nullptr;
    fn_glDisable glDisable = nullptr;
};

struct PhdrSearch {
    const char *needle;
    char found[1024];
};

int phdr_cb(struct dl_phdr_info *info, size_t, void *data) {
    auto *s = static_cast<PhdrSearch *>(data);
    if (info->dlpi_name && std::strstr(info->dlpi_name, s->needle)) {
        std::snprintf(s->found, sizeof(s->found), "%s", info->dlpi_name);
        return 1;
    }
    return 0;
}

void *find_loaded_lib(const char *needle) {
    PhdrSearch s{needle, {}};
    dl_iterate_phdr(phdr_cb, &s);
    if (s.found[0] != '\0') {
        return dlopen(s.found, RTLD_LAZY | RTLD_NOLOAD);
    }
    return nullptr;
}

LibSymbols g_sym;

void *resolve_gl_proc(void *, const char *name) {
    void *p = nullptr;
    if (g_sym.glXGetProcAddressARB) {
        p = g_sym.glXGetProcAddressARB(reinterpret_cast<const unsigned char *>(name));
    }
    if (!p && g_sym.gl_handle) {
        p = dlsym(g_sym.gl_handle, name);
    }
    if (!p) {
        p = dlsym(RTLD_DEFAULT, name);
    }
    return p;
}

bool ensure_symbols() {
    if (g_sym.resolved) return true;

    void *player_h = find_loaded_lib("libplayer.so");
    if (!player_h) {
        std::fprintf(stderr, "[mpv-render-jni] libplayer.so not loaded yet\n");
        return false;
    }
    g_sym.g_mpv_ptr = static_cast<void **>(dlsym(player_h, "g_mpv"));
    if (!g_sym.g_mpv_ptr) {
        std::fprintf(stderr, "[mpv-render-jni] g_mpv symbol not found in libplayer.so\n");
        return false;
    }

    void *mpv_h = find_loaded_lib("libmpv.so");
    if (!mpv_h) {
        mpv_h = dlopen("libmpv.so.2", RTLD_LAZY | RTLD_NOLOAD);
    }
    if (!mpv_h) {
        std::fprintf(stderr, "[mpv-render-jni] libmpv.so not loaded yet\n");
        return false;
    }

    g_sym.create = reinterpret_cast<fn_mpv_render_context_create>(dlsym(mpv_h, "mpv_render_context_create"));
    g_sym.set_update_callback = reinterpret_cast<fn_mpv_render_context_set_update_callback>(dlsym(mpv_h, "mpv_render_context_set_update_callback"));
    g_sym.update = reinterpret_cast<fn_mpv_render_context_update>(dlsym(mpv_h, "mpv_render_context_update"));
    g_sym.render = reinterpret_cast<fn_mpv_render_context_render>(dlsym(mpv_h, "mpv_render_context_render"));
    g_sym.report_swap = reinterpret_cast<fn_mpv_render_context_report_swap>(dlsym(mpv_h, "mpv_render_context_report_swap"));
    g_sym.free_ctx = reinterpret_cast<fn_mpv_render_context_free>(dlsym(mpv_h, "mpv_render_context_free"));

    if (!g_sym.create || !g_sym.render || !g_sym.free_ctx || !g_sym.set_update_callback || !g_sym.update) {
        std::fprintf(stderr, "[mpv-render-jni] missing mpv_render_context_* symbols\n");
        return false;
    }

    g_sym.gl_handle = dlopen("libGL.so.1", RTLD_LAZY | RTLD_NOLOAD);
    if (!g_sym.gl_handle) g_sym.gl_handle = dlopen("libGL.so.1", RTLD_LAZY);
    if (!g_sym.gl_handle) {
        std::fprintf(stderr, "[mpv-render-jni] failed to open libGL.so.1\n");
        return false;
    }

    g_sym.glXGetProcAddressARB = reinterpret_cast<fn_glXGetProcAddressARB>(dlsym(g_sym.gl_handle, "glXGetProcAddressARB"));
    if (!g_sym.glXGetProcAddressARB) {
        g_sym.glXGetProcAddressARB = reinterpret_cast<fn_glXGetProcAddressARB>(dlsym(g_sym.gl_handle, "glXGetProcAddress"));
    }
    g_sym.glXGetCurrentContext = reinterpret_cast<fn_glXGetCurrentContext>(dlsym(g_sym.gl_handle, "glXGetCurrentContext"));
    g_sym.glXGetCurrentDisplay = reinterpret_cast<fn_glXGetCurrentDisplay>(dlsym(g_sym.gl_handle, "glXGetCurrentDisplay"));
    g_sym.glXGetCurrentDrawable = reinterpret_cast<fn_glXGetCurrentDrawable>(dlsym(g_sym.gl_handle, "glXGetCurrentDrawable"));
    g_sym.glXMakeCurrent = reinterpret_cast<fn_glXMakeCurrent>(dlsym(g_sym.gl_handle, "glXMakeCurrent"));

    g_sym.glGenTextures = reinterpret_cast<fn_glGenTextures>(resolve_gl_proc(nullptr, "glGenTextures"));
    g_sym.glBindTexture = reinterpret_cast<fn_glBindTexture>(resolve_gl_proc(nullptr, "glBindTexture"));
    g_sym.glTexImage2D = reinterpret_cast<fn_glTexImage2D>(resolve_gl_proc(nullptr, "glTexImage2D"));
    g_sym.glTexParameteri = reinterpret_cast<fn_glTexParameteri>(resolve_gl_proc(nullptr, "glTexParameteri"));
    g_sym.glDeleteTextures = reinterpret_cast<fn_glDeleteTextures>(resolve_gl_proc(nullptr, "glDeleteTextures"));
    g_sym.glGenFramebuffers = reinterpret_cast<fn_glGenFramebuffers>(resolve_gl_proc(nullptr, "glGenFramebuffers"));
    g_sym.glBindFramebuffer = reinterpret_cast<fn_glBindFramebuffer>(resolve_gl_proc(nullptr, "glBindFramebuffer"));
    g_sym.glFramebufferTexture2D = reinterpret_cast<fn_glFramebufferTexture2D>(resolve_gl_proc(nullptr, "glFramebufferTexture2D"));
    g_sym.glCheckFramebufferStatus = reinterpret_cast<fn_glCheckFramebufferStatus>(resolve_gl_proc(nullptr, "glCheckFramebufferStatus"));
    g_sym.glDeleteFramebuffers = reinterpret_cast<fn_glDeleteFramebuffers>(resolve_gl_proc(nullptr, "glDeleteFramebuffers"));
    g_sym.glGetIntegerv = reinterpret_cast<fn_glGetIntegerv>(resolve_gl_proc(nullptr, "glGetIntegerv"));
    g_sym.glPixelStorei = reinterpret_cast<fn_glPixelStorei>(resolve_gl_proc(nullptr, "glPixelStorei"));
    g_sym.glIsEnabled = reinterpret_cast<fn_glIsEnabled>(resolve_gl_proc(nullptr, "glIsEnabled"));
    g_sym.glEnable = reinterpret_cast<fn_glEnable>(resolve_gl_proc(nullptr, "glEnable"));
    g_sym.glDisable = reinterpret_cast<fn_glDisable>(resolve_gl_proc(nullptr, "glDisable"));

    if (!g_sym.glGenFramebuffers || !g_sym.glBindFramebuffer || !g_sym.glFramebufferTexture2D || !g_sym.glGenTextures) {
        std::fprintf(stderr, "[mpv-render-jni] missing OpenGL FBO symbols\n");
        return false;
    }

    g_sym.resolved = true;
    return true;
}

// Active render context state (one player at a time, matching libplayer's global g_mpv).
std::mutex g_state_mutex;
void *g_render_ctx = nullptr;
GLuint g_fbo = 0;
GLuint g_tex = 0;
int g_fbo_w = 0;
int g_fbo_h = 0;
void *g_glx_dpy = nullptr;
unsigned long g_glx_drawable = 0;
void *g_glx_ctx = nullptr;

std::mutex g_wakeup_mutex;
std::condition_variable g_wakeup_cv;
bool g_wakeup_pending = false;
std::atomic<bool> g_needs_render{false};
std::atomic<bool> g_alive{false};

void mpv_update_callback(void *) {
    g_needs_render.store(true, std::memory_order_release);
    {
        std::lock_guard<std::mutex> lk(g_wakeup_mutex);
        g_wakeup_pending = true;
    }
    g_wakeup_cv.notify_one();
}

void destroy_fbo_locked(bool delete_texture) {
    if (g_fbo != 0) {
        g_sym.glDeleteFramebuffers(1, &g_fbo);
        g_fbo = 0;
    }
    if (delete_texture && g_tex != 0) {
        g_sym.glDeleteTextures(1, &g_tex);
    }
    g_tex = 0;
    g_fbo_w = 0;
    g_fbo_h = 0;
}

} // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_desktop_player_MpvRenderBridge_nativeIsSupported(JNIEnv *, jclass) {
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_desktop_player_MpvRenderBridge_nativeNeedsRender(JNIEnv *, jclass) {
    return g_needs_render.load(std::memory_order_acquire) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_desktop_player_MpvRenderBridge_nativeHasCurrentGlContext(JNIEnv *, jclass) {
    std::lock_guard<std::mutex> lk(g_state_mutex);
    if (!ensure_symbols() || !g_sym.glXGetCurrentContext) return JNI_FALSE;
    return g_sym.glXGetCurrentContext() != nullptr ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_desktop_player_MpvRenderBridge_nativeInit(JNIEnv *, jclass) {
    std::lock_guard<std::mutex> lk(g_state_mutex);
    if (!ensure_symbols()) return -1;
    if (g_render_ctx != nullptr) return 0;

    void *mpv = g_sym.g_mpv_ptr ? *g_sym.g_mpv_ptr : nullptr;
    if (!mpv) {
        std::fprintf(stderr, "[mpv-render-jni] g_mpv is null\n");
        return -2;
    }
    if (!g_sym.glXGetCurrentContext || g_sym.glXGetCurrentContext() == nullptr) {
        std::fprintf(stderr, "[mpv-render-jni] no current GLX context in nativeInit\n");
        return -3;
    }

    g_glx_ctx = g_sym.glXGetCurrentContext();
    g_glx_dpy = g_sym.glXGetCurrentDisplay ? g_sym.glXGetCurrentDisplay() : nullptr;
    g_glx_drawable = g_sym.glXGetCurrentDrawable ? g_sym.glXGetCurrentDrawable() : 0;

    mpv_opengl_init_params gl_init{resolve_gl_proc, nullptr};
    mpv_render_param params[4];
    int idx = 0;
    params[idx++] = {MPV_RENDER_PARAM_API_TYPE, const_cast<char *>(MPV_RENDER_API_TYPE_OPENGL)};
    params[idx++] = {MPV_RENDER_PARAM_OPENGL_INIT_PARAMS, &gl_init};
    if (g_glx_dpy) {
        params[idx++] = {MPV_RENDER_PARAM_X11_DISPLAY, g_glx_dpy};
    }
    params[idx++] = {MPV_RENDER_PARAM_INVALID, nullptr};

    void *ctx = nullptr;
    int err = g_sym.create(&ctx, mpv, params);
    if (err < 0 || !ctx) {
        std::fprintf(stderr, "[mpv-render-jni] mpv_render_context_create failed: %d\n", err);
        return err < 0 ? err : -4;
    }

    g_render_ctx = ctx;
    g_alive.store(true, std::memory_order_release);
    g_needs_render.store(true, std::memory_order_release);
    {
        std::lock_guard<std::mutex> wlk(g_wakeup_mutex);
        g_wakeup_pending = true;
    }
    g_sym.set_update_callback(g_render_ctx, mpv_update_callback, nullptr);
    std::fprintf(stderr, "[mpv-render-jni] initialized OpenGL render context=%p\n", g_render_ctx);
    return 0;
}

// Ensures an FBO + GL_RGBA8 texture of size (w, h) exists.
// Returns the OpenGL texture ID (> 0), or 0 on error.
// NOTE: When resizing, caller MUST close its previous Skia adopted Image FIRST
// (Skia deletes the previous texture on close), so we only delete the old FBO here.
JNIEXPORT jint JNICALL
Java_desktop_player_MpvRenderBridge_nativeEnsureFbo(JNIEnv *, jclass, jint w, jint h) {
    if (!g_sym.resolved || w <= 0 || h <= 0) return 0;
    std::lock_guard<std::mutex> lk(g_state_mutex);
    if (g_fbo != 0 && g_tex != 0 && g_fbo_w == w && g_fbo_h == h) {
        return static_cast<jint>(g_tex);
    }

    GLint prev_fbo = 0;
    if (g_sym.glGetIntegerv) g_sym.glGetIntegerv(GL_FRAMEBUFFER_BINDING, &prev_fbo);

    // Caller owns old texture lifetime via Skia Image.adoptTextureFrom -> only delete FBO.
    destroy_fbo_locked(/*delete_texture=*/false);

    GLuint tex = 0;
    g_sym.glGenTextures(1, &tex);
    g_sym.glBindTexture(GL_TEXTURE_2D, tex);
    g_sym.glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
    g_sym.glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    g_sym.glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    g_sym.glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    g_sym.glTexImage2D(GL_TEXTURE_2D, 0, static_cast<GLint>(GL_RGBA8), w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, nullptr);
    g_sym.glBindTexture(GL_TEXTURE_2D, 0);

    GLuint fbo = 0;
    g_sym.glGenFramebuffers(1, &fbo);
    g_sym.glBindFramebuffer(GL_FRAMEBUFFER, fbo);
    g_sym.glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, tex, 0);
    GLenum status = g_sym.glCheckFramebufferStatus(GL_FRAMEBUFFER);
    g_sym.glBindFramebuffer(GL_FRAMEBUFFER, static_cast<GLuint>(prev_fbo));

    if (status != GL_FRAMEBUFFER_COMPLETE) {
        std::fprintf(stderr, "[mpv-render-jni] incomplete FBO status=0x%x (%dx%d)\n", status, w, h);
        g_sym.glDeleteFramebuffers(1, &fbo);
        g_sym.glDeleteTextures(1, &tex);
        return 0;
    }

    g_fbo = fbo;
    g_tex = tex;
    g_fbo_w = w;
    g_fbo_h = h;
    g_needs_render.store(true, std::memory_order_release);
    return static_cast<jint>(g_tex);
}

// Renders the current mpv frame into the active FBO.
// Returns 1 if rendered, 0 if skipped/not ready, <0 on error.
JNIEXPORT jint JNICALL
Java_desktop_player_MpvRenderBridge_nativeRender(JNIEnv *, jclass, jboolean force) {
    if (!g_sym.resolved) return 0;
    std::lock_guard<std::mutex> lk(g_state_mutex);
    if (!g_render_ctx || g_fbo == 0 || g_fbo_w <= 0 || g_fbo_h <= 0) return 0;

    bool should_render = force == JNI_TRUE || g_needs_render.exchange(false, std::memory_order_acq_rel);
    if (should_render) {
        uint64_t flags = g_sym.update(g_render_ctx);
        if (!force && (flags & MPV_RENDER_UPDATE_FRAME) == 0) {
            return 0;
        }
    } else {
        return 0;
    }

    GLint prev_fbo = 0;
    GLint prev_unpack_align = 4, prev_unpack_row = 0, prev_unpack_skip_rows = 0, prev_unpack_skip_px = 0;
    GLboolean prev_srgb = 0;
    if (g_sym.glGetIntegerv) {
        g_sym.glGetIntegerv(GL_FRAMEBUFFER_BINDING, &prev_fbo);
        g_sym.glGetIntegerv(GL_UNPACK_ALIGNMENT, &prev_unpack_align);
        g_sym.glGetIntegerv(GL_UNPACK_ROW_LENGTH, &prev_unpack_row);
        g_sym.glGetIntegerv(GL_UNPACK_SKIP_ROWS, &prev_unpack_skip_rows);
        g_sym.glGetIntegerv(GL_UNPACK_SKIP_PIXELS, &prev_unpack_skip_px);
    }
    if (g_sym.glIsEnabled) {
        prev_srgb = g_sym.glIsEnabled(GL_FRAMEBUFFER_SRGB);
    }

    mpv_opengl_fbo fbo_param{
        static_cast<int>(g_fbo),
        g_fbo_w,
        g_fbo_h,
        static_cast<int>(GL_RGBA8),
    };
    int flip_y = 0;
    int block_for_target = 0;
    mpv_render_param params[] = {
        {MPV_RENDER_PARAM_OPENGL_FBO, &fbo_param},
        {MPV_RENDER_PARAM_FLIP_Y, &flip_y},
        {MPV_RENDER_PARAM_BLOCK_FOR_TARGET_TIME, &block_for_target},
        {MPV_RENDER_PARAM_INVALID, nullptr},
    };

    int err = g_sym.render(g_render_ctx, params);
    if (g_sym.report_swap) {
        g_sym.report_swap(g_render_ctx);
    }
    g_sym.glBindFramebuffer(GL_FRAMEBUFFER, static_cast<GLuint>(prev_fbo));
    if (g_sym.glPixelStorei) {
        g_sym.glPixelStorei(GL_UNPACK_ALIGNMENT, prev_unpack_align);
        g_sym.glPixelStorei(GL_UNPACK_ROW_LENGTH, prev_unpack_row);
        g_sym.glPixelStorei(GL_UNPACK_SKIP_ROWS, prev_unpack_skip_rows);
        g_sym.glPixelStorei(GL_UNPACK_SKIP_PIXELS, prev_unpack_skip_px);
    }
    if (g_sym.glEnable && g_sym.glDisable) {
        if (prev_srgb) g_sym.glEnable(GL_FRAMEBUFFER_SRGB);
        else g_sym.glDisable(GL_FRAMEBUFFER_SRGB);
    }
    return err < 0 ? err : 1;
}

// Blocks a Java daemon waiter thread until mpv signals a new frame or shutdown.
// Returns JNI_TRUE if a frame is ready, JNI_FALSE if shutting down.
JNIEXPORT jboolean JNICALL
Java_desktop_player_MpvRenderBridge_nativeWaitForUpdate(JNIEnv *, jclass) {
    std::unique_lock<std::mutex> lk(g_wakeup_mutex);
    g_wakeup_cv.wait(lk, [] {
        return !g_alive.load(std::memory_order_acquire) || g_wakeup_pending;
    });
    g_wakeup_pending = false;
    return g_alive.load(std::memory_order_acquire) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_desktop_player_MpvRenderBridge_nativeDestroy(JNIEnv *, jclass, jboolean deleteTexture) {
    g_alive.store(false, std::memory_order_release);
    g_needs_render.store(false, std::memory_order_release);
    {
        std::lock_guard<std::mutex> wlk(g_wakeup_mutex);
        g_wakeup_pending = false;
    }
    g_wakeup_cv.notify_all();

    std::lock_guard<std::mutex> lk(g_state_mutex);
    if (!g_render_ctx && g_fbo == 0) return;

    bool made_current = false;
    if (g_sym.glXGetCurrentContext && g_sym.glXGetCurrentContext() == nullptr &&
        g_sym.glXMakeCurrent && g_glx_dpy && g_glx_drawable && g_glx_ctx) {
        if (g_sym.glXMakeCurrent(g_glx_dpy, g_glx_drawable, g_glx_ctx)) {
            made_current = true;
        }
    }

    if (g_render_ctx) {
        g_sym.set_update_callback(g_render_ctx, nullptr, nullptr);
        g_sym.free_ctx(g_render_ctx);
        g_render_ctx = nullptr;
    }
    destroy_fbo_locked(deleteTexture == JNI_TRUE);

    if (made_current && g_sym.glXMakeCurrent && g_glx_dpy) {
        g_sym.glXMakeCurrent(g_glx_dpy, 0, nullptr);
    }
    g_glx_dpy = nullptr;
    g_glx_drawable = 0;
    g_glx_ctx = nullptr;
}

// Sends an EWMH _NET_WM_STATE ClientMessage for _NET_WM_STATE_FULLSCREEN to the X11 root window.
// Works natively on X11 and XWayland compositors (niri, Hyprland, Sway, GNOME, KDE) without
// recreating the AWT peer or breaking Skiko's OpenGL context.
JNIEXPORT jboolean JNICALL
Java_desktop_player_MpvRenderBridge_nativeSetX11Fullscreen(JNIEnv *, jclass, jlong xid, jboolean fullscreen) {
    if (xid == 0) return JNI_FALSE;
    void *x11 = dlopen("libX11.so.6", RTLD_LAZY | RTLD_NOLOAD);
    if (!x11) x11 = dlopen("libX11.so.6", RTLD_LAZY);
    if (!x11) return JNI_FALSE;

    using fn_XOpenDisplay = void *(*)(const char *);
    using fn_XCloseDisplay = int (*)(void *);
    using fn_XDefaultRootWindow = unsigned long (*)(void *);
    using fn_XInternAtom = unsigned long (*)(void *, const char *, int);
    using fn_XSendEvent = int (*)(void *, unsigned long, int, long, void *);
    using fn_XFlush = int (*)(void *);

    auto pOpen = reinterpret_cast<fn_XOpenDisplay>(dlsym(x11, "XOpenDisplay"));
    auto pClose = reinterpret_cast<fn_XCloseDisplay>(dlsym(x11, "XCloseDisplay"));
    auto pRoot = reinterpret_cast<fn_XDefaultRootWindow>(dlsym(x11, "XDefaultRootWindow"));
    auto pAtom = reinterpret_cast<fn_XInternAtom>(dlsym(x11, "XInternAtom"));
    auto pSend = reinterpret_cast<fn_XSendEvent>(dlsym(x11, "XSendEvent"));
    auto pFlush = reinterpret_cast<fn_XFlush>(dlsym(x11, "XFlush"));
    if (!pOpen || !pClose || !pRoot || !pAtom || !pSend || !pFlush) return JNI_FALSE;

    void *dpy = pOpen(nullptr);
    if (!dpy) return JNI_FALSE;

    unsigned long root = pRoot(dpy);
    unsigned long wm_state = pAtom(dpy, "_NET_WM_STATE", 0);
    unsigned long wm_fullscreen = pAtom(dpy, "_NET_WM_STATE_FULLSCREEN", 0);
    if (!wm_state || !wm_fullscreen) {
        pClose(dpy);
        return JNI_FALSE;
    }

    struct XClientMessageEventCompat {
        int type;
        unsigned long serial;
        int send_event;
        void *display;
        unsigned long window;
        unsigned long message_type;
        int format;
        long l[5];
        long pad[14];
    };
    XClientMessageEventCompat ev{};
    ev.type = 33; // ClientMessage
    ev.window = static_cast<unsigned long>(xid);
    ev.message_type = wm_state;
    ev.format = 32;
    ev.l[0] = fullscreen == JNI_TRUE ? 1L : 0L; // _NET_WM_STATE_ADD : _NET_WM_STATE_REMOVE
    ev.l[1] = static_cast<long>(wm_fullscreen);
    ev.l[2] = 0L;
    ev.l[3] = 1L; // normal application source indication
    ev.l[4] = 0L;

    // SubstructureRedirectMask (1 << 20) | SubstructureNotifyMask (1 << 19)
    pSend(dpy, root, 0, (1L << 20) | (1L << 19), &ev);
    pFlush(dpy);
    pClose(dpy);
    return JNI_TRUE;
}

} // extern "C"

#else
// Non-Linux stubs so CMake builds cleanly on Windows/macOS.
extern "C" {
JNIEXPORT jboolean JNICALL Java_desktop_player_MpvRenderBridge_nativeIsSupported(JNIEnv *, jclass) { return JNI_FALSE; }
JNIEXPORT jboolean JNICALL Java_desktop_player_MpvRenderBridge_nativeNeedsRender(JNIEnv *, jclass) { return JNI_FALSE; }
JNIEXPORT jboolean JNICALL Java_desktop_player_MpvRenderBridge_nativeHasCurrentGlContext(JNIEnv *, jclass) { return JNI_FALSE; }
JNIEXPORT jint JNICALL Java_desktop_player_MpvRenderBridge_nativeInit(JNIEnv *, jclass) { return -1; }
JNIEXPORT jint JNICALL Java_desktop_player_MpvRenderBridge_nativeEnsureFbo(JNIEnv *, jclass, jint, jint) { return 0; }
JNIEXPORT jint JNICALL Java_desktop_player_MpvRenderBridge_nativeRender(JNIEnv *, jclass, jboolean) { return 0; }
JNIEXPORT jboolean JNICALL Java_desktop_player_MpvRenderBridge_nativeWaitForUpdate(JNIEnv *, jclass) { return JNI_FALSE; }
JNIEXPORT void JNICALL Java_desktop_player_MpvRenderBridge_nativeDestroy(JNIEnv *, jclass, jboolean) {}
JNIEXPORT jboolean JNICALL Java_desktop_player_MpvRenderBridge_nativeSetX11Fullscreen(JNIEnv *, jclass, jlong, jboolean) { return JNI_FALSE; }
}
#endif
