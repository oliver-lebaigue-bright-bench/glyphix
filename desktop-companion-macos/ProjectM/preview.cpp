// SPDX-License-Identifier: MIT
// Fixed-size screen-only projectM renderer. No audio device, file input or network.
#define SDL_MAIN_HANDLED
#define GL_SILENCE_DEPRECATION
#include <SDL.h>
#ifdef __APPLE__
#include <OpenGL/gl3.h>
#else
#include <SDL_opengl.h>
#include <SDL_opengl_glext.h>
#endif
#ifdef _WIN32
#include <fcntl.h>
#include <io.h>
#endif
#include <projectM-4/projectM.h>
#include <algorithm>
#include <array>
#include <chrono>
#include <cstdint>
#include <cstdio>
#include <thread>

namespace {
constexpr int W=320, H=180;
constexpr size_t Samples=512, Bytes=W*H*3;
constexpr int MaxLevel=80, MaxDelta=10;
// Original Glyphix visual-only MilkDrop preset. No textures, files, scripts from users,
// or imported preset pack. It is rendered solely through projectM's preset engine.
constexpr const char* preset=R"MILK([preset00]
fRating=3.0
fDecay=0.92
fGammaAdj=1.0
fVideoEchoZoom=1.0
fVideoEchoAlpha=0.0
nWaveMode=0
bAdditiveWaves=0
bWaveDots=0
bWaveThick=0
bModWaveAlphaByVolume=1
bMaximizeWaveColor=0
bTexWrap=0
bDarkenCenter=0
bRedBlueStereo=0
bBrighten=0
bDarken=0
bSolarize=0
bInvert=0
fWaveAlpha=0.32
fWaveScale=0.8
fWaveSmoothing=0.8
fModWaveAlphaStart=0.4
fModWaveAlphaEnd=1.5
fWarpAnimSpeed=0.05
fWarpScale=1.0
fZoomExponent=1.0
zoom=1.002
rot=0.002
cx=0.5
cy=0.5
dx=0
dy=0
warp=0.004
sx=1
sy=1
wave_r=0.17
wave_g=0.40
wave_b=0.48
wave_x=0.5
wave_y=0.5
ob_size=0.0
ib_size=0.0
shapecode_0_enabled=1
shapecode_0_sides=6
shapecode_0_additive=0
shapecode_0_thickOutline=1
shapecode_0_textured=0
shapecode_0_x=0.5
shapecode_0_y=0.5
shapecode_0_rad=0.20
shapecode_0_ang=0.0
shapecode_0_r=0.11
shapecode_0_g=0.22
shapecode_0_b=0.29
shapecode_0_a=0.70
shapecode_0_r2=0.06
shapecode_0_g2=0.16
shapecode_0_b2=0.19
shapecode_0_a2=0.5
shapecode_0_border_r=0.46
shapecode_0_border_g=0.61
shapecode_0_border_b=0.22
shapecode_0_border_a=0.9
shape_0_per_frame1=rad=0.21+0.035*min(2,max(0,bass));
shape_0_per_frame2=ang=0.08*time;
shapecode_1_enabled=1
shapecode_1_sides=6
shapecode_1_additive=0
shapecode_1_thickOutline=1
shapecode_1_textured=0
shapecode_1_x=0.5
shapecode_1_y=0.5
shapecode_1_rad=0.11
shapecode_1_ang=0.5
shapecode_1_r=0.22
shapecode_1_g=0.16
shapecode_1_b=0.28
shapecode_1_a=0.5
shapecode_1_r2=0.1
shapecode_1_g2=0.13
shapecode_1_b2=0.2
shapecode_1_a2=0.5
shapecode_1_border_r=0.30
shapecode_1_border_g=0.36
shapecode_1_border_b=0.49
shapecode_1_border_a=0.8
shape_1_per_frame1=rad=0.115+0.02*min(2,max(0,mid));
shape_1_per_frame2=ang=0.5-0.09*time;
per_frame_1=rot=0.002+0.0015*min(2,max(0,treb));
)MILK";
void preset_failed(const char*, const char*, void* data) { *static_cast<bool*>(data)=true; }
int render() {
    SDL_SetMainReady();
    SDL_SetHint(SDL_HINT_MAC_BACKGROUND_APP,"1");
    SDL_SetHint(SDL_HINT_NO_SIGNAL_HANDLERS,"1");
    // Initializing video only; never initialize audio or request capture.
    if (SDL_Init(SDL_INIT_VIDEO)!=0) return 2;
    struct Quit { ~Quit(){SDL_Quit();} } quit;
#ifdef __APPLE__
    SDL_GL_SetAttribute(SDL_GL_CONTEXT_MAJOR_VERSION,4);
    SDL_GL_SetAttribute(SDL_GL_CONTEXT_MINOR_VERSION,1);
#else
    SDL_GL_SetAttribute(SDL_GL_CONTEXT_MAJOR_VERSION,3);
    SDL_GL_SetAttribute(SDL_GL_CONTEXT_MINOR_VERSION,3);
#endif
    SDL_GL_SetAttribute(SDL_GL_CONTEXT_PROFILE_MASK,SDL_GL_CONTEXT_PROFILE_CORE);
    SDL_GL_SetAttribute(SDL_GL_CONTEXT_FLAGS,SDL_GL_CONTEXT_FORWARD_COMPATIBLE_FLAG);
    SDL_GL_SetAttribute(SDL_GL_DOUBLEBUFFER,1);
    auto* w=SDL_CreateWindow("Glyphix projectM offscreen",SDL_WINDOWPOS_UNDEFINED,SDL_WINDOWPOS_UNDEFINED,W,H,SDL_WINDOW_OPENGL|SDL_WINDOW_HIDDEN);
    if(!w) return 3;
    struct Window{SDL_Window* w;~Window(){SDL_DestroyWindow(w);}} window{w};
    auto c=SDL_GL_CreateContext(w);
    if(!c) return 4;
#ifndef __APPLE__
    // GL 3.3 functions are extension-loaded on Windows and portable Linux contexts.
    auto bindFramebuffer=reinterpret_cast<PFNGLBINDFRAMEBUFFERPROC>(SDL_GL_GetProcAddress("glBindFramebuffer"));
    if(!bindFramebuffer) return 4;
#endif
    struct Context{SDL_GLContext c;~Context(){SDL_GL_DeleteContext(c);}} context{c};
    int width=0,height=0; SDL_GL_GetDrawableSize(w,&width,&height);
    if(width!=W||height!=H) return 5;
    auto pm=projectm_create(); if(!pm) return 6;
    struct ProjectM{projectm_handle h;~ProjectM(){projectm_destroy(h);}} guard{pm};
    int major=0,minor=0,patch=0; projectm_get_version_components(&major,&minor,&patch);
    if(major!=4||minor!=1||patch!=8) return 7;
    if(projectm_pcm_get_max_samples()<Samples) return 8;
    projectm_set_window_size(pm,W,H); projectm_set_mesh_size(pm,32,24);
    projectm_set_fps(pm,2); projectm_set_hard_cut_enabled(pm,false);
    projectm_set_preset_locked(pm,true);
    bool failed=false; projectm_set_preset_switch_failed_event_callback(pm,preset_failed,&failed);
    projectm_load_preset_data(pm,preset,false); if(failed) return 9;
    std::array<unsigned char,Samples*2> raw{};
    std::array<int16_t,Samples> samples{};
    std::array<unsigned char,Bytes> pixels{},previous{};
    bool first=true;
    auto next=std::chrono::steady_clock::now();
    while(true) {
        const auto count=std::fread(raw.data(),1,raw.size(),stdin);
        if(count==0 && std::feof(stdin)) return 0;
        if(count!=raw.size()) return 12;
        std::this_thread::sleep_until(next);
        next=std::chrono::steady_clock::now()+std::chrono::milliseconds(500);
        for(size_t i=0;i<Samples;i++) {
            int v=int(raw[2*i]) | (int(raw[2*i+1])<<8);
            samples[i]=int16_t(v>=32768?v-65536:v);
        }
        projectm_pcm_add_int16(pm,samples.data(),Samples,PROJECTM_MONO);
        // Clear pending errors from rendering, then check our bounded pixel read.
        projectm_opengl_render_frame(pm);
        for(int i=0;i<16 && glGetError()!=GL_NO_ERROR;i++) {}
#ifdef __APPLE__
        glBindFramebuffer(GL_READ_FRAMEBUFFER,0);
#else
        bindFramebuffer(GL_READ_FRAMEBUFFER,0);
#endif
        glReadBuffer(GL_BACK); glPixelStorei(GL_PACK_ALIGNMENT,1);
        glReadPixels(0,0,W,H,GL_RGB,GL_UNSIGNED_BYTE,pixels.data());
        if(glGetError()!=GL_NO_ERROR||failed) return 10;
        // Dim the complete frame and limit temporal contrast per channel. Output is
        // only an embedded preview, never a full screen or physical-light command.
        for(size_t i=0;i<Bytes;i++) {
            int value=int(pixels[i])*MaxLevel/255;
            if(!first) value=std::clamp(value,std::max(0,int(previous[i])-MaxDelta),std::min(MaxLevel,int(previous[i])+MaxDelta));
            previous[i]=pixels[i]=static_cast<unsigned char>(value);
        }
        first=false;
        if(std::fwrite(pixels.data(),1,Bytes,stdout)!=Bytes||std::fflush(stdout)!=0) return 11;
        SDL_PumpEvents();
    }
}
}
int main(){
#ifdef _WIN32
    // Pipes carry arbitrary binary PCM/RGB bytes; CR/LF and Ctrl-Z must not be interpreted by CRT.
    if(_setmode(_fileno(stdin),_O_BINARY)==-1 || _setmode(_fileno(stdout),_O_BINARY)==-1) return 1;
#endif
    const int status=render(); if(status) std::fprintf(stderr,"Glyphix projectM renderer failed (stage %d)\n",status); return status;
}
