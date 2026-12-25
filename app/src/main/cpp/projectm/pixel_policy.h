// SPDX-License-Identifier: MIT
#pragma once
#include <algorithm>
#include <cmath>
#include <cstdint>

inline uint32_t bounded_pixel(const unsigned char* rgb, uint32_t previous, float energy, bool first) {
    constexpr int MAX_LEVEL=80, MAX_DELTA=10;
    const float safe=std::isfinite(energy)?std::clamp(energy,0.f,1.f):0.f;
    const int cap=24+static_cast<int>(safe*(MAX_LEVEL-24));
    uint32_t pixel=0xff000000u;
    for(int ch=0;ch<3;ch++) {
        const int shift=16-8*ch, old=(previous>>shift)&255;
        int value=rgb[ch]*cap/255;
        if(!first) value=std::clamp(value,std::max(0,old-MAX_DELTA),std::min(MAX_LEVEL,old+MAX_DELTA));
        pixel|=static_cast<uint32_t>(value)<<shift;
    }
    return pixel;
}
