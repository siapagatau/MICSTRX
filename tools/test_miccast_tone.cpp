#include <cstdio>
#include <vector>
#include <complex>
#include "../app/src/main/cpp/MicCast.h"
using namespace std;
// suara-mirip: f0 150 Hz, harmonik 1/n, + sedikit "s" (desis) diabaikan; ukur gain per pita lewat DFT pada harmonik
static void run(const char* name, float h, float j, float f0, bool sib){
    const int sr=48000,N=sr*2; vector<float> in(N),out(N);
    for(int i=0;i<N;i++){ double v=0; for(int n=1;n*f0<14000;n++) v+=sin(6.2831853*f0*n*i/sr+n)/ (n*(sib&&n*f0>3400&&n*f0<6000?0.35:1.0)); in[i]=0.05f*(float)v; }
    studio::MicCast c; c.prepare(sr); c.setParams(true,0.0f,h,j); c.beginBlock();
    for(int i=0;i<N;i++) { float t=c.processLevel(in[i]); out[i]=c.processTone(t); }
    printf("%-28s", name);
    double bands[][2]={{80,200},{250,400},{700,1200},{2000,3200},{3400,6000},{7000,11000}};
    for(auto&b:bands){ double ei=0,eo=0; for(int n=1;n*f0<14000;n++){ double f=n*f0; if(f<b[0]||f>=b[1])continue;
        complex<double> a=0,o=0; for(int i=sr;i<N;i++){ complex<double> w=polar(1.0,-6.2831853*f*i/sr); a+=(double)in[i]*w; o+=(double)out[i]*w;} ei+=norm(a); eo+=norm(o);}
        printf(" %5.1f", ei>0?10*log10(eo/ei):0.0); }
    printf("\n");
}
int main(){
    printf("%-28s  80-200 250-400 .7-1.2k 2-3.2k 3.4-6k 7-11k  (dB)\n","");
    run("netral (h0 j0)",0,0,150,false);
    run("PREMIUM (h.55 j.55)",0.55f,0.55f,150,false);
    run("HANGAT (h.8 j.3)",0.8f,0.3f,150,false);
    run("TEGAS (h.45 j.7)",0.45f,0.7f,150,false);
    run("TEGAS, suara tinggi menusuk",0.45f,0.7f,260,true);
    run("maks (h1 j1)",1,1,150,false);
}
