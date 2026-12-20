#include <cstdio>
#include <vector>
#include "../app/src/main/cpp/MicCast.h"
#include "../app/src/main/cpp/MicDynamics.h"
using namespace std;
static double gainRipple(vector<float>& in, vector<float>& out, int from) {
    // rasio |out|/|in| pada puncak tiap siklus -> sebar gain dalam satu keadaan tunak
    double mn=1e9, mx=0;
    for (size_t i=from;i<in.size();++i) if (fabs(in[i])>0.9*0.1) { double r=fabs(out[i])/fabs(in[i]); mn=min(mn,r); mx=max(mx,r);}
    return 20*log10(mx/mn);
}
int main(){
    const int sr=48000, N=sr*3;
    for (float f : {100.f, 180.f, 800.f}) {
        vector<float> in(N), a(N), b(N);
        for (int i=0;i<N;i++) in[i]=0.1f*sinf(6.2831853f*f*i/sr);
        studio::MicCast c; c.prepare(sr); c.setParams(true,1.0f,0.0f,0.0f); c.beginBlock();
        MicCompressor o; o.prepare(sr); o.setParams(true,-20.f,3.5f,6.3f,150.f,3.f);
        for (int i=0;i<N;i++){ a[i]=c.processLevel(in[i]); b[i]=o.process(in[i]); }
        printf("f=%4.0f Hz  gain ripple dalam 1 siklus (tunak): LAMA %.2f dB | BARU %.3f dB\n", f, gainRipple(in,b,sr*2), gainRipple(in,a,sr*2));
    }
    // tingkat: bicara kecil vs keras
    for (float amp : {0.01f, 0.03f, 0.1f, 0.3f}) {
        vector<float> in(N), a(N);
        for (int i=0;i<N;i++) in[i]=amp*sinf(6.2831853f*200.f*i/sr);
        studio::MicCast c; c.prepare(sr); c.setParams(true,1.0f,0.f,0.f); c.beginBlock();
        for (int i=0;i<N;i++) a[i]=c.processLevel(in[i]);
        double si=0,so=0; for(int i=sr*2;i<N;i++){si+=in[i]*in[i];so+=a[i]*a[i];}
        printf("masuk %6.1f dBFS RMS -> keluar %6.1f dBFS RMS (selisih %+.1f dB)\n", 10*log10(si/(N-sr*2)+1e-12), 10*log10(so/(N-sr*2)+1e-12), 10*log10(so/si));
    }
    // noise lantai tidak terangkat
    { vector<float> a(N); studio::MicCast c; c.prepare(sr); c.setParams(true,1.f,0.f,0.f); c.beginBlock(); unsigned s=1; double so=0,si=0;
      for(int i=0;i<N;i++){ s=s*1664525u+1013904223u; float n=((s>>8)/(float)(1<<24)-0.5f)*0.004f; float y=c.processLevel(n); if(i>sr){si+=n*n;so+=y*y;} }
      printf("noise lantai: selisih %+.2f dB\n", 10*log10(so/si)); }
    return 0;
}
