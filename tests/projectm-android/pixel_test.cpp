#include "pixel_policy.h"
#include <cassert>
#include <limits>
#include <cstdlib>
#include <iostream>
int main() {
    unsigned char rgb[3]={0,255,255};
    assert(bounded_pixel(rgb,0,1,true)==0xff005050u);
    assert(bounded_pixel(rgb,0,0,true)==0xff001818u);
    assert(bounded_pixel(rgb,0,std::numeric_limits<float>::quiet_NaN(),true)==0xff001818u);
    assert(bounded_pixel(rgb,0,1,false)==0xff000a0au);
    for(int a=0;a<256;a++) for(int old=0;old<=80;old++) for(float env: {-10.f,0.f,.5f,1.f,10.f}) {
        rgb[0]=rgb[1]=rgb[2]=static_cast<unsigned char>(a);
        const uint32_t before=0xff000000u|(old<<16)|(old<<8)|old;
        const uint32_t color=bounded_pixel(rgb,before,env,false);
        assert((color>>24)==255);
        for(int shift: {0,8,16}) {
            int after=(color>>shift)&255;
            assert(after<=80&&std::abs(after-old)<=10);
        }
    }
    std::cout << "103680 frame-bound cases passed\n";
}
