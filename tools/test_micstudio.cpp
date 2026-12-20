#include "../app/src/main/cpp/MicStudio.h"
#include <cstdio>
#include <vector>
#include <random>
using namespace studio;
static const int SR=48000;
static double rms(const std::vector<float>&v,int a,int b){double s=0;for(int i=a;i<b;i++)s+=v[i]*v[i];return std::sqrt(s/(b-a));}
static double db(double x){return 20*std::log10(x+1e-12);}
// sinyal uji: 0-2s hiss saja (-52 dBFS rms), 2-3.5s "suara": 220Hz + harmonik (-20 dB) + hiss, 3.5-4.5s "s" (7 kHz noise band) + hiss, 4.5-6s hiss
std::vector<float> make(){
  std::mt19937 g(1); std::normal_distribution<float> n(0,1);
  std::vector<float> x(SR*6);
  // hiss: noise di-highpass kasar (selisih) rms ~ -52 dB
  float prev=0;
  for(int i=0;i<(int)x.size();i++){ float w=n(g); float hf=w-prev*0.5f; prev=w; x[i]=hf*0.0017f; }
  for(int i=2*SR;i<(int)(3.5*SR);i++){ double t=i/(double)SR; float v=0; for(int h=1;h<=8;h++) v+=std::sin(2*M_PI*220*h*t)/h; x[i]+=0.08f*v; }
  prev=0;
  for(int i=(int)(3.5*SR);i<(int)(4.5*SR);i++){ float w=n(g); float hf=w-prev*0.9f; prev=w; x[i]+=hf*0.03f; }
  return x;
}
int main(){
  auto x=make(); std::vector<float> y(x.size());
  MicStudio m; m.prepare(SR);
  // 1) semua OFF -> identik
  m.setParams(false,0.5f,0.5f,0,0,0,0,0,0); 
  for(size_t i=0;i<x.size();i+=128){ m.beginBlock(); for(size_t k=i;k<i+128&&k<x.size();k++){ float v=m.processClean(x[k]); v=m.processDeEss(v); y[k]=m.processShape(v);} }
  double maxd=0; for(size_t i=0;i<x.size();i++) maxd=std::fmax(maxd,std::fabs(y[i]-x[i]));
  printf("OFF: max selisih = %.3g (harus 0)\n",maxd);
  // 2) NR saja
  for(float amt: {0.35f,0.7f,1.0f}){
    MicStudio a; a.prepare(SR); a.setParams(true,amt,0,0,0,0,0,0,0);
    for(size_t i=0;i<x.size();i+=128){ a.beginBlock(); for(size_t k=i;k<i+128&&k<x.size();k++) y[k]=a.processClean(x[k]); }
    printf("NR %.2f: hiss sela(0.5-1.9s) %.1f -> %.1f dB (%.1f dB) | suara(2.2-3.4s) %.1f -> %.1f dB | 's'(3.6-4.4s) %.1f -> %.1f dB | hiss akhir(5-6s) %.1f -> %.1f\n",amt,
      db(rms(x,SR/2,SR*19/10)),db(rms(y,SR/2,SR*19/10)),db(rms(y,SR/2,SR*19/10))-db(rms(x,SR/2,SR*19/10)),
      db(rms(x,SR*22/10,SR*34/10)),db(rms(y,SR*22/10,SR*34/10)),
      db(rms(x,SR*36/10,SR*44/10)),db(rms(y,SR*36/10,SR*44/10)),
      db(rms(x,5*SR,6*SR)),db(rms(y,5*SR,6*SR)));
  }
  // 3) De-esser saja
  for(float amt: {0.4f,1.0f}){
    MicStudio a; a.prepare(SR); a.setParams(true,0,amt,0,0,0,0,0,0);
    for(size_t i=0;i<x.size();i+=128){ a.beginBlock(); for(size_t k=i;k<i+128&&k<x.size();k++){ float v=a.processClean(x[k]); y[k]=a.processDeEss(v);} }
    printf("DEESS %.2f: suara %.1f -> %.1f dB | 's' %.1f -> %.1f dB (%.1f)\n",amt,db(rms(x,SR*22/10,SR*34/10)),db(rms(y,SR*22/10,SR*34/10)),
      db(rms(x,SR*36/10,SR*44/10)),db(rms(y,SR*36/10,SR*44/10)),db(rms(y,SR*36/10,SR*44/10))-db(rms(x,SR*36/10,SR*44/10)));
  }
  // 4) default penuh + cek NaN/inf, puncak, limiter
  MicStudio d; d.prepare(SR); d.setParams(true,0.35f,0.4f,1.0f,-2.7f,2.1f,1.8f,0.25f,-2.8f);
  std::vector<float> loud=x; for(auto&v:loud) v*=8.0f;   // dorong keras buat uji limiter
  float peak=0; bool bad=false;
  for(size_t i=0;i<loud.size();i+=100){ d.beginBlock(); for(size_t k=i;k<i+100&&k<loud.size();k++){ float v=d.processClean(loud[k]); v=d.processDeEss(v); v=d.processShape(v); if(!std::isfinite(v)) bad=true; peak=std::fmax(peak,std::fabs(v)); y[k]=v; } }
  printf("DEFAULT keras: puncak keluar %.3f (limit -2.8 dB = %.3f), NaN/inf: %s\n",peak,std::pow(10.f,-2.8f/20),bad?"ADA":"tidak");
  // 5) knob digeser cepat + toggle on/off berulang: stabil?
  MicStudio e; e.prepare(SR); bad=false; std::mt19937 g(5); std::uniform_real_distribution<float> u(0,1);
  for(size_t i=0;i<x.size();i+=64){ e.setParams(u(g)>0.3f,u(g),u(g),(u(g)-.5f)*10,-9*u(g),6*u(g),6*u(g),u(g),-12+11.5f*u(g)); e.beginBlock(); for(size_t k=i;k<i+64&&k<x.size();k++){ float v=e.processClean(x[k]*4); v=e.processDeEss(v); v=e.processShape(v); if(!std::isfinite(v)||std::fabs(v)>4) bad=true; } }
  printf("Acak param + on/off: %s\n",bad?"TIDAK STABIL":"stabil");
  // 6) respons frekuensi shaper (sinus): body+mud+pres+air
  MicStudio f; f.prepare(SR); f.setParams(true,0,0,5,-9,6,6,0,0); // limit 0 dB
  for(float fr: {100.f,170.f,320.f,1000.f,3300.f,8000.f,12000.f}){
    MicStudio h; h.prepare(SR); h.setParams(true,0,0,5,-9,6,6,0,0); std::vector<float> s(SR),o(SR);
    for(int i=0;i<SR;i++) s[i]=0.05f*std::sin(2*M_PI*fr*i/SR);
    for(int i=0;i<SR;i+=128){ h.beginBlock(); for(int k=i;k<i+128&&k<SR;k++){ float v=h.processClean(s[k]); v=h.processDeEss(v); o[k]=h.processShape(v);} }
    printf("shaper max @%5.0f Hz: %+.1f dB\n",fr,db(rms(o,SR/2,SR))-db(rms(s,SR/2,SR)));
  }
}
