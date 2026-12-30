#include "hnsw_core.hpp"
#include <array>
#include <chrono>
#include <cstdint>
#include <fstream>
#include <iostream>
constexpr int D=384, NOTES=42000, N=277477;
struct Xor32 {
    uint32_t s;
    uint32_t next(){s^=s<<13;s^=s>>17;s^=s<<5;return s;}
    int index(){return int(next()&0x7fffffffu)%D;}
    float sign(){return (next()&1u)?0.125f:-0.125f;}
};
std::array<float,D> vectorFor(int note,int chunk) {
    std::array<float,D> vec{};
    Xor32 shared{uint32_t((note-1)%128+1)*0x9E3779B9u};
    for(int i=0;i<48;i++){int j;do{j=shared.index();}while(vec[j]!=0);vec[j]=shared.sign();}
    Xor32 varied{uint32_t(note)*0x85EBCA6Bu+uint32_t(chunk+1)*0xC2B2AE35u};
    if(!varied.s)varied.s=1;
    for(int i=0;i<16;i++){int j;do{j=varied.index();}while(vec[j]!=0);vec[j]=varied.sign();}
    return vec;
}
int main(int argc,char**argv){
  if(argc!=3)return 2;
  // Existing production graph implementation; fixture only, not app/user data.
  auto start=std::chrono::steady_clock::now();
  markvault::Hnsw graph(D,N);
  for(int note=1;note<=NOTES;note++){
    int chunks=6+(note<=N-6*NOTES);
    for(int c=0;c<chunks;c++){auto v=vectorFor(note,c); graph.add((uint64_t(note)<<32)|uint32_t(c),v.data(),D);}
    if(note%5000==0)std::cout<<"fixture notes "<<note<<std::endl;
  }
  if(graph.size()!=N)return 3;
  {std::ofstream f(argv[1],std::ios::binary);}
  graph.append(argv[1]);
  std::ofstream sample(argv[2],std::ios::binary);
  for(auto p: {std::pair<int,int>{1,0},{12345,3},{42000,5}}){
    auto v=vectorFor(p.first,p.second); sample.write(reinterpret_cast<const char*>(v.data()),D*sizeof(float));
  }
  std::cout<<"fixture graph ready, "<<graph.size()<<" passages; build ms "<<std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now()-start).count()<<std::endl;
}
