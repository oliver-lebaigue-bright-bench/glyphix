// SPDX-License-Identifier: MIT
// No audio device, file input, network, or light output. Offscreen pixels only.
#include <jni.h>
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES3/gl3.h>
#include <projectM-4/projectM.h>
#include <algorithm>
#include <array>
#include <chrono>
#include <cmath>
#include <cstdint>
#include <memory>
#include <new>
#include "preset.h"
#include "pixel_policy.h"
namespace {
constexpr int W=256, H=144;
constexpr int N=W*H;
void failed(const char*, const char*, void* data) { *static_cast<bool*>(data)=true; }
struct Preview {
    EGLDisplay display=EGL_NO_DISPLAY;
    EGLSurface surface=EGL_NO_SURFACE;
    EGLContext context=EGL_NO_CONTEXT;
    projectm_handle pm=nullptr;
    bool failure=false, first=true;
    std::array<unsigned char,N*4> raw{};
    std::array<jint,N> output{};
    std::chrono::steady_clock::time_point next{};
    bool bind() const { return eglMakeCurrent(display,surface,surface,context)==EGL_TRUE; }
    void unbind() const { eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT); }
    struct Unbind { Preview* preview; ~Unbind(){preview->unbind();} };
    bool open() {
        display=eglGetDisplay(EGL_DEFAULT_DISPLAY);
        if(display==EGL_NO_DISPLAY || !eglInitialize(display,nullptr,nullptr) ||
           !eglBindAPI(EGL_OPENGL_ES_API)) return false;
        EGLConfig config=nullptr; EGLint count=0;
        const EGLint configAttrs[]={EGL_SURFACE_TYPE,EGL_PBUFFER_BIT,EGL_RENDERABLE_TYPE,EGL_OPENGL_ES3_BIT_KHR,
            EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_ALPHA_SIZE,8,EGL_NONE};
        if(!eglChooseConfig(display,configAttrs,&config,1,&count)||count<1) return false;
        const EGLint surfaceAttrs[]={EGL_WIDTH,W,EGL_HEIGHT,H,EGL_NONE};
        surface=eglCreatePbufferSurface(display,config,surfaceAttrs);
        const EGLint ctxAttrs[]={EGL_CONTEXT_CLIENT_VERSION,3,EGL_NONE};
        context=eglCreateContext(display,config,EGL_NO_CONTEXT,ctxAttrs);
        if(surface==EGL_NO_SURFACE||context==EGL_NO_CONTEXT||!bind()) return false;
        Unbind current{this};
        pm=projectm_create();
        if(!pm) return false;
        int major=0,minor=0,patch=0; projectm_get_version_components(&major,&minor,&patch);
        if(major!=4||minor!=1||patch!=8) return false;
        projectm_set_window_size(pm,W,H); projectm_set_mesh_size(pm,32,24);
        projectm_set_fps(pm,2); projectm_set_hard_cut_enabled(pm,false);
        projectm_set_preset_locked(pm,true);
        projectm_set_preset_switch_failed_event_callback(pm,failed,&failure);
        projectm_load_preset_data(pm,preset,false);
        return !failure;
    }
    bool render(float energy) {
        const auto now=std::chrono::steady_clock::now();
        if(!first&&now<next) return true;
        if(!bind()) return false;
        Unbind current{this};
        next=now+std::chrono::milliseconds(500);
        // Levels are visual metadata, not waveform samples. Render the preset with
        // silence and map the existing envelope only to the dim output gain.
        static const std::array<int16_t,512> silence{};
        if(projectm_pcm_get_max_samples()<silence.size()) return false;
        projectm_pcm_add_int16(pm,silence.data(),silence.size(),PROJECTM_MONO);
        projectm_opengl_render_frame(pm);
        for(int i=0;i<16&&glGetError()!=GL_NO_ERROR;i++) {}
        glBindFramebuffer(GL_READ_FRAMEBUFFER,0);
        glReadBuffer(GL_BACK);
        glPixelStorei(GL_PACK_ALIGNMENT,1);
        glReadPixels(0,0,W,H,GL_RGBA,GL_UNSIGNED_BYTE,raw.data());
        const bool ok=glGetError()==GL_NO_ERROR&&!failure;
        if(!ok) return false;
        for(int y=0;y<H;y++) for(int x=0;x<W;x++) {
            const int dst=y*W+x, src=((H-1-y)*W+x)*4;
            output[dst]=static_cast<jint>(bounded_pixel(raw.data()+src,
                static_cast<uint32_t>(output[dst]), energy, first));
        }
        first=false;
        return true;
    }
    ~Preview() {
        if(pm&&bind()) { projectm_destroy(pm); unbind(); }
        if(display!=EGL_NO_DISPLAY) {
            if(context!=EGL_NO_CONTEXT) eglDestroyContext(display,context);
            if(surface!=EGL_NO_SURFACE) eglDestroySurface(display,surface);
            // Do not eglTerminate the process-wide default display; Compose may share it.
        }
    }
};
}
extern "C" JNIEXPORT jlong JNICALL Java_com_glyphix_app_logic_worlds_ProjectMPreview_nativeOpen(JNIEnv*,jclass) {
    try { auto p=std::make_unique<Preview>(); if(!p->open()) return 0; return reinterpret_cast<jlong>(p.release()); }
    catch(...) { return 0; }
}
extern "C" JNIEXPORT jboolean JNICALL Java_com_glyphix_app_logic_worlds_ProjectMPreview_nativeRender(JNIEnv* env,jclass,jlong handle,jfloat energy,jintArray out) {
    try {
        auto* p=reinterpret_cast<Preview*>(handle);
        if(!p||!out||env->GetArrayLength(out)!=N||!p->render(energy)) return JNI_FALSE;
        env->SetIntArrayRegion(out,0,N,p->output.data());
        return env->ExceptionCheck()?JNI_FALSE:JNI_TRUE;
    } catch(...) { return JNI_FALSE; }
}
extern "C" JNIEXPORT void JNICALL Java_com_glyphix_app_logic_worlds_ProjectMPreview_nativeClose(JNIEnv*,jclass,jlong handle) {
    delete reinterpret_cast<Preview*>(handle);
}
